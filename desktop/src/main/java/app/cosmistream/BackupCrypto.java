package app.cosmistream;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Backups with a password: AES-256-GCM, the key from PBKDF2-HMAC-SHA256 (600,000 rounds, random salt). The same file
 * format as BackupCipher.kt in android-app, so a backup made on Android opens here and the other way round.
 */
final class BackupCrypto {
  static final String FORMAT = "cosmistream-backup-encrypted";
  private static final int ROUNDS = 600_000, MOST_ROUNDS = 5_000_000;

  /** Wrong password, or a changed file: the two can't be told apart. */
  static final class WrongPasswordException extends IOException {
    WrongPasswordException() { super("Wrong password, or the file is damaged"); }
  }

  private BackupCrypto() {}

  static String encrypt(String json, String password) throws IOException {
    byte[] salt = new byte[16], nonce = new byte[12];
    SecureRandom r = new SecureRandom();
    r.nextBytes(salt);
    r.nextBytes(nonce);
    return encrypt(json, password, salt, nonce, ROUNDS);
  }

  static String encrypt(String json, String password, byte[] salt, byte[] nonce, int rounds) throws IOException {
    Base64.Encoder b64 = Base64.getEncoder();
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("format", FORMAT);
    m.put("version", 1);
    m.put("kdf", "PBKDF2-HMAC-SHA256");
    m.put("iterations", rounds);
    m.put("salt", b64.encodeToString(salt));
    m.put("nonce", b64.encodeToString(nonce));
    try {
      m.put("data", b64.encodeToString(cipher(Cipher.ENCRYPT_MODE, password, salt, nonce, rounds, json.getBytes(StandardCharsets.UTF_8))));
    } catch (GeneralSecurityException e) {
      throw new IOException("Could not encrypt the backup", e);
    }
    return Json.write(m) + "\n";
  }

  static String decrypt(Map<String, Object> m, String password) throws IOException {
    Long version = Json.num(m, "version"), rounds = Json.num(m, "iterations");
    if (version == null || version != 1 || rounds == null || rounds < 1 || rounds > MOST_ROUNDS
        || !"PBKDF2-HMAC-SHA256".equals(Json.str(m, "kdf"))) {
      throw new IOException("This backup was made by a newer CosmiStream. Update the app to restore it.");
    }
    try {
      Base64.Decoder b64 = Base64.getDecoder();
      byte[] plain = cipher(Cipher.DECRYPT_MODE, password, b64.decode(Json.str(m, "salt")), b64.decode(Json.str(m, "nonce")),
          rounds.intValue(), b64.decode(Json.str(m, "data")));
      return new String(plain, StandardCharsets.UTF_8);
    } catch (GeneralSecurityException | RuntimeException e) {
      throw new WrongPasswordException();
    }
  }

  private static byte[] cipher(int mode, String password, byte[] salt, byte[] nonce, int rounds, byte[] in)
      throws GeneralSecurityException {
    // Hashed first, so what a system's PBKDF2 does with letters outside ASCII can't make two devices disagree.
    byte[] text = Normalizer.normalize(password, Normalizer.Form.NFC).getBytes(StandardCharsets.UTF_8);
    char[] ascii = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text)).toCharArray();
    byte[] key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(new PBEKeySpec(ascii, salt, rounds, 256)).getEncoded();
    Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
    c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
    c.updateAAD((FORMAT + " 1").getBytes(StandardCharsets.US_ASCII));
    return c.doFinal(in);
  }
}
