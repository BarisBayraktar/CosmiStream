package app.cosmistream;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.spec.NamedParameterSpec;
import java.security.spec.XECPrivateKeySpec;
import java.security.spec.XECPublicKeySpec;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The cryptography between this PC and the TV app (tv-app/src/js/crypto.js is the other half).
 *
 * <p>Pairing is CPace (draft-irtf-cfrg-cpace, X25519 + SHA-512): both sides turn the 6-digit PIN into a strong shared
 * key without sending it. Someone listening learns nothing they could test PINs against, and someone in between gets
 * one guess per attempt. After that every message is sealed with ChaCha20-Poly1305 under a key used once, derived
 * from the shared key and a random salt.
 */
final class TvCrypto {
  private static final BigInteger P = BigInteger.TWO.pow(255).subtract(BigInteger.valueOf(19));
  private static final BigInteger A = BigInteger.valueOf(486662);
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final String DSI = "CPace255";
  static final int SALT = 24;

  private TvCrypto() {}

  static byte[] random(int n) {
    byte[] b = new byte[n];
    RANDOM.nextBytes(b);
    return b;
  }

  static byte[] ascii(String s) { return s.getBytes(StandardCharsets.UTF_8); }

  static byte[] cat(byte[]... parts) {
    ByteArrayOutputStream o = new ByteArrayOutputStream();
    for (byte[] p : parts) o.writeBytes(p);
    return o.toByteArray();
  }

  /** Each part with its length in front (LEB128), so different splits never give the same bytes. */
  static byte[] lvCat(byte[]... parts) {
    ByteArrayOutputStream o = new ByteArrayOutputStream();
    for (byte[] p : parts) {
      int n = p.length;
      while (n >= 128) { o.write(n & 127 | 128); n >>>= 7; }
      o.write(n);
      o.writeBytes(p);
    }
    return o.toByteArray();
  }

  static byte[] sha512(byte[] b) throws GeneralSecurityException {
    return MessageDigest.getInstance("SHA-512").digest(b);
  }

  static byte[] hmac(byte[] key, byte[]... data) throws GeneralSecurityException {
    Mac m = Mac.getInstance("HmacSHA512");
    m.init(new SecretKeySpec(key, "HmacSHA512"));
    for (byte[] d : data) m.update(d);
    return m.doFinal();
  }

  // ---------- CPace ----------

  /** The base point both sides derive from the PIN. */
  static byte[] generator(byte[] pin, byte[] context, byte[] sid) throws GeneralSecurityException {
    byte[] dsi = ascii(DSI);
    int pad = Math.max(0, 128 - lvCat(pin).length - lvCat(dsi).length - 1);
    byte[] h = Arrays.copyOf(sha512(lvCat(dsi, pin, new byte[pad], context, sid)), 32);
    return encode(elligator2(decode(h)));
  }

  /** Maps a field element to the u coordinate of a point (Elligator 2, non-square 2). */
  private static BigInteger elligator2(BigInteger r) {
    BigInteger v = P.subtract(A).multiply(BigInteger.ONE.add(r.multiply(r).shiftLeft(1)).modInverse(P)).mod(P);
    BigInteger rhs = v.multiply(v).multiply(v.add(A)).add(v).mod(P);
    boolean square = rhs.modPow(P.subtract(BigInteger.ONE).shiftRight(1), P).compareTo(BigInteger.ONE) <= 0;
    return square ? v : P.subtract(v).subtract(A).mod(P);
  }

  private static BigInteger decode(byte[] little) {
    byte[] big = new byte[32];
    for (int i = 0; i < 32; i++) big[i] = little[31 - i];
    big[0] &= 0x7f;
    return new BigInteger(1, big).mod(P);
  }

  private static byte[] encode(BigInteger u) {
    byte[] big = u.toByteArray(), out = new byte[32];
    for (int i = 0; i < 32 && i < big.length; i++) out[i] = big[big.length - 1 - i];
    return out;
  }

  /** X25519; fails for a point that would make the result predictable (all zero). */
  static byte[] x25519(byte[] scalar, byte[] u) throws GeneralSecurityException {
    if (scalar.length != 32 || u.length != 32) throw new GeneralSecurityException("bad length");
    KeyFactory kf = KeyFactory.getInstance("XDH");
    KeyAgreement ka = KeyAgreement.getInstance("XDH");
    ka.init(kf.generatePrivate(new XECPrivateKeySpec(NamedParameterSpec.X25519, scalar)));
    ka.doPhase(kf.generatePublic(new XECPublicKeySpec(NamedParameterSpec.X25519, decode(u))), true);
    byte[] k = ka.generateSecret();
    if (MessageDigest.isEqual(k, new byte[32])) throw new GeneralSecurityException("bad point");
    return k;
  }

  /** The key both sides get when they used the same PIN; it covers everything they exchanged. */
  static byte[] sharedKey(byte[] sid, byte[] k, byte[] ya, byte[] ada, byte[] yb, byte[] adb) throws GeneralSecurityException {
    return sha512(cat(lvCat(ascii(DSI + "_ISK"), sid, k), lvCat(ya, ada), lvCat(yb, adb)));
  }

  // ---------- Messages ----------

  static byte[] seal(byte[] key, String use, byte[] salt, byte[] about, byte[] plain) throws GeneralSecurityException {
    return cipher(Cipher.ENCRYPT_MODE, key, use, salt, about, plain);
  }

  /** Throws when the message was not made with this key, or was changed. */
  static byte[] open(byte[] key, String use, byte[] salt, byte[] about, byte[] sealed) throws GeneralSecurityException {
    return cipher(Cipher.DECRYPT_MODE, key, use, salt, about, sealed);
  }

  private static byte[] cipher(int mode, byte[] key, String use, byte[] salt, byte[] about, byte[] in) throws GeneralSecurityException {
    byte[] once = hmac(key, lvCat(ascii(use), salt));
    Cipher c = Cipher.getInstance("ChaCha20-Poly1305");
    c.init(mode, new SecretKeySpec(once, 0, 32, "ChaCha20"), new IvParameterSpec(once, 32, 12));
    c.updateAAD(about);
    return c.doFinal(in);
  }
}
