import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import java.util.Arrays;
import java.util.Random;

/**
 * Expands many random AES-256 keys and checks that two independently
 * initialised ciphers agree on the encryption of one block. They always
 * should; a disagreement means one key expansion
 * (com.sun.crypto.provider.AESCrypt.makeSessionKey) produced a wrong
 * schedule. Exits 1 on the first disagreement, 0 otherwise.
 *
 * Usage: java Aes256KeyScheduleRepro [iterations] [seed]
 */
public class Aes256KeyScheduleRepro {
    public static void main(String[] args) throws Exception {
        int iterations = args.length > 0 ? Integer.parseInt(args[0]) : 20_000;
        long seed = args.length > 1 ? Long.parseLong(args[1]) : System.nanoTime();
        Random random = new Random(seed);
        byte[] key = new byte[32];
        byte[] block = new byte[16];
        for (int i = 0; i < iterations; i++) {
            random.nextBytes(key);
            random.nextBytes(block);
            SecretKeySpec spec = new SecretKeySpec(key, "AES");
            Cipher a = Cipher.getInstance("AES/ECB/NoPadding");
            a.init(Cipher.ENCRYPT_MODE, spec);
            Cipher b = Cipher.getInstance("AES/ECB/NoPadding");
            b.init(Cipher.ENCRYPT_MODE, spec);
            byte[] x = a.doFinal(block);
            byte[] y = b.doFinal(block);
            if (!Arrays.equals(x, y)) {
                System.out.println("MISMATCH at iteration " + i + " (seed " + seed + ")");
                System.out.println("  key   " + hex(key));
                System.out.println("  block " + hex(block));
                System.out.println("  a     " + hex(x));
                System.out.println("  b     " + hex(y));
                Cipher c = Cipher.getInstance("AES/ECB/NoPadding");
                c.init(Cipher.ENCRYPT_MODE, spec);
                System.out.println("  fresh " + hex(c.doFinal(block)));
                System.exit(1);
            }
        }
        System.out.println("OK " + iterations + " keys (seed " + seed + ")");
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte v : bytes) sb.append(String.format("%02x", v));
        return sb.toString();
    }
}
