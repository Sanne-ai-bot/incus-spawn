package dev.incusspawn.proxy;

import dev.incusspawn.BuildInfo;
import dev.incusspawn.Environment;
import dev.incusspawn.util.BuildOutput;
import dev.incusspawn.util.RecordingOutput;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class DriftRestartRecordTest {

    @TempDir
    Path tempDir;

    private String originalHome;

    @BeforeEach
    void isolateHome() {
        originalHome = System.getProperty("user.home");
        System.setProperty("user.home", tempDir.toString());
    }

    @AfterEach
    void restoreHome() {
        System.setProperty("user.home", originalHome);
    }

    private static final BuildInfo CLI = BuildInfo.instance();

    private Path installedProxy(String content) throws IOException {
        var binary = tempDir.resolve("isx-proxy");
        Files.writeString(binary, content);
        return binary;
    }

    /** What restartAlreadyTried() compares against, minus the `which isx` lookup. */
    private static boolean recordedFor(Path binary) throws IOException {
        var recorded = DriftRestartRecord.Stamp.parse(Files.readString(Environment.proxyDriftRestartFile()));
        return recorded != null && recorded.equals(DriftRestartRecord.Stamp.of(CLI, binary.toString()));
    }

    @Test
    void nothingIsRecordedAtFirst() {
        assertNull(DriftRestartRecord.restartAlreadyTried());
    }

    @Test
    void aRecordedRestartMatchesTheSameCliAndBinary() throws IOException {
        var binary = installedProxy("v1");
        DriftRestartRecord.write(binary.toString());
        assertTrue(recordedFor(binary));
    }

    @Test
    void reinstallingTheProxyIsANewBinary() throws IOException {
        var binary = installedProxy("v1");
        DriftRestartRecord.write(binary.toString());

        installedProxy("v2 is a longer build");
        assertFalse(recordedFor(binary), "a new size is a new binary");

        DriftRestartRecord.write(binary.toString());
        Files.setLastModifiedTime(binary, FileTime.fromMillis(Files.getLastModifiedTime(binary).toMillis() + 60_000));
        assertFalse(recordedFor(binary), "a new mtime is a new binary");
    }

    @Test
    void aRecordFromAnotherCliBuildIsIgnoredWithoutResolvingTheBinary() throws IOException {
        var binary = installedProxy("v1");
        var other = new DriftRestartRecord.Stamp(CLI.version(), "another-cli-sha", binary.toString(),
                Files.getLastModifiedTime(binary).toMillis(), Files.size(binary));
        Files.createDirectories(Environment.proxyDriftRestartFile().getParent());
        Files.writeString(Environment.proxyDriftRestartFile(), other.serialize());
        assertNull(DriftRestartRecord.restartAlreadyTried());
    }

    @Test
    void aMissingBinaryIsNeitherStampedNorRecorded() {
        assertNull(DriftRestartRecord.Stamp.of(CLI, null));
        DriftRestartRecord.write(tempDir.resolve("absent").toString());
        assertFalse(Files.exists(Environment.proxyDriftRestartFile()));
    }

    @Test
    void aCorruptRecordMatchesNothing() throws IOException {
        Files.createDirectories(Environment.proxyDriftRestartFile().getParent());
        Files.writeString(Environment.proxyDriftRestartFile(), "cliVersion=0.0.2\nsize=not-a-number\n");
        assertNull(DriftRestartRecord.restartAlreadyTried());
    }

    @Test
    void aLinkAtTheRecordsNameIsReplacedNeverWrittenThrough() throws IOException {
        var binary = installedProxy("v1");
        var record = Environment.proxyDriftRestartFile();
        Files.createDirectories(record.getParent());
        var elsewhere = Files.writeString(tempDir.resolve("elsewhere"), "someone else's file\n");
        Files.createSymbolicLink(record, elsewhere);

        DriftRestartRecord.write(binary.toString());

        assertEquals("someone else's file\n", Files.readString(elsewhere));
        assertFalse(Files.isSymbolicLink(record));
        assertTrue(recordedFor(binary));
    }

    /** A record that cannot be written means the next command restarts the proxy again: said, with what fixes it (#3114). */
    @Test
    void aRecordThatCannotBeWrittenSaysTheProxyMayRestartAgainAndWhatFixesIt() throws IOException {
        assumeFalse("root".equals(System.getProperty("user.name")), "root is refused nothing by a mode");
        var binary = installedProxy("v1");
        var dir = Environment.proxyDriftRestartFile().getParent();
        Files.createDirectories(dir);
        Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("r-x------"));
        var said = new RecordingOutput();
        try (var ignored = BuildOutput.bind(said)) {
            DriftRestartRecord.write(binary.toString());
        } finally {
            Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"));
        }

        assertEquals(1, said.events().size(), said.events().toString());
        var warning = said.events().getFirst();
        assertEquals(RecordingOutput.Kind.WARN, warning.kind());
        assertTrue(warning.msg().contains("may restart it again"), warning.msg());
        assertEquals(1, warning.details().size(), warning.details().toString());
        assertTrue(warning.details().getFirst().contains("chmod u+rwx '" + dir.toRealPath() + "'"),
                warning.details().getFirst());
        assertFalse(Files.exists(Environment.proxyDriftRestartFile()));
    }

    @Test
    void stampsSurviveARoundTrip() {
        var stamp = new DriftRestartRecord.Stamp("0.0.2", "cli7654321", "/path with spaces/isx-proxy", 123L, 456L);
        assertEquals(stamp, DriftRestartRecord.Stamp.parse(stamp.serialize()));
    }
}
