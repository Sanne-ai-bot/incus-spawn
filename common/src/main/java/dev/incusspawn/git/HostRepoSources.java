package dev.incusspawn.git;

import dev.incusspawn.Environment;
import dev.incusspawn.OwnDirectory;
import dev.incusspawn.incus.IncusClient;
import dev.incusspawn.incus.Metadata;
import io.hyperfoil.tools.jjq.value.JqObject;
import io.hyperfoil.tools.jjq.value.JqValues;
import dev.incusspawn.util.HostFile;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** Resolved build associations and a host-owned cleanup record that survives instance deletion. */
public final class HostRepoSources {
    private HostRepoSources() {}

    public static Map<String, String> parse(String json) {
        var sources = new LinkedHashMap<String, String>();
        if (json == null || json.isBlank()) return sources;
        if (!(JqValues.parseStrict(json) instanceof JqObject object)) {
            throw new IllegalArgumentException("Invalid host repository associations");
        }
        object.forEach((guest, host) -> {
            if (!host.isString() || !Path.of(host.asText()).isAbsolute()) {
                throw new IllegalArgumentException("Invalid host repository source path");
            }
            sources.put(guest, host.asText());
        });
        return sources;
    }

    /** A derived template retains the resolved associations of the repositories it inherited. */
    public static void record(IncusClient incus, String instance, Map<String, String> added) {
        var sources = parse(incus.configGet(instance, Metadata.HOST_REPOSITORIES));
        sources.putAll(added);
        incus.configSet(instance, Metadata.HOST_REPOSITORIES, JqValues.serialize(JqValues.fromJavaObject(sources)));
    }

    static Path cleanupFile(String instance) {
        // Hashing also keeps this path safe for callers handling a vanished or malformed name.
        return Environment.dataDir().resolve("git-remotes").resolve(PreparationGit.hash(instance) + ".json");
    }

    /**
     * The host repositories {@code instance}'s remotes were added to; empty only when no record is
     * there, since a record that cannot be read would otherwise be rewritten without them.
     */
    static Map<String, String> remembered(String instance) throws IOException {
        return HostFile.readStringIfPresent(cleanupFile(instance))
                .map(HostRepoSources::parse).orElseGet(LinkedHashMap::new);
    }

    /**
     * Record before adding the remote, so interruption cannot leave an undiscoverable remote:
     * durably, as a power loss after the remote was added must not lose the record of it.
     */
    static void remember(String instance, Path source) throws IOException {
        var file = cleanupFile(instance);
        OwnDirectory.create(file.getParent());
        var paths = remembered(instance);
        paths.put(source.toString(), source.toString());
        HostFile.at(file).durable().notFollowingLinks().ownerOnly()
                .replace(JqValues.serialize(JqValues.fromJavaObject(paths)));
    }
}
