import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

// AES-256/CTR round trips with a fresh Cipher per call and a random IV.
// Every round trip must return the plaintext.
// Usage: java StressAes.java [totalRoundTrips] [threads]
public class StressAes {
  public static void main(String[] args) throws Exception {
    long total = args.length > 0 ? Long.parseLong(args[0]) : 2_000_000L;
    int threads = args.length > 1 ? Integer.parseInt(args[1]) : 8;
    byte[] digest = MessageDigest.getInstance("SHA-256").digest("stress-key".getBytes(StandardCharsets.UTF_8));
    SecretKeySpec key = new SecretKeySpec(digest, "AES");

    AtomicLong badEncrypt = new AtomicLong();
    AtomicLong badDecrypt = new AtomicLong();
    Thread[] workers = new Thread[threads];
    for (int t = 0; t < threads; t++) {
      workers[t] = new Thread(() -> {
        try {
          ThreadLocalRandom random = ThreadLocalRandom.current();
          for (long i = 0; i < total / threads; i++) {
            byte[] plain = new byte[300 + random.nextInt(200)];
            random.nextBytes(plain);

            Cipher enc = Cipher.getInstance("AES/CTR/NoPadding");
            enc.init(Cipher.ENCRYPT_MODE, key);
            byte[] encrypted = enc.doFinal(plain);
            byte[] iv = enc.getIV();

            if (!Arrays.equals(decrypt(key, iv, encrypted), plain)) {
              // A second decrypt of the same bytes tells which side went wrong.
              if (Arrays.equals(decrypt(key, iv, encrypted), plain)) badDecrypt.incrementAndGet();
              else badEncrypt.incrementAndGet();
            }
          }
        } catch (Exception e) {
          throw new RuntimeException(e);
        }
      });
      workers[t].start();
    }
    for (Thread worker : workers) worker.join();

    System.out.println("round trips: " + total + ", bad encrypt: " + badEncrypt + ", bad decrypt (ok on retry): " + badDecrypt);
  }

  static byte[] decrypt(SecretKeySpec key, byte[] iv, byte[] encrypted) throws Exception {
    Cipher dec = Cipher.getInstance("AES/CTR/NoPadding");
    dec.init(Cipher.DECRYPT_MODE, key, new IvParameterSpec(iv));
    return dec.doFinal(encrypted);
  }
}
