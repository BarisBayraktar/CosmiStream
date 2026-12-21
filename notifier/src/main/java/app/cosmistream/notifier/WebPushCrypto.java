/*
 * CosmiStream Notifier
 * Copyright (C) 2026 CosmiStream contributors
 *
 * This program is free software: you can redistribute it and/or modify it under the terms of the
 * GNU General Public License as published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version. See the LICENSE file in the repository root.
 */
package app.cosmistream.notifier;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPrivateKeySpec;
import java.security.spec.ECPublicKeySpec;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * WebPush message encryption (RFC 8291, aes128gcm content coding of RFC 8188) and VAPID (RFC 8292)
 * JWT signing, using only JCA primitives.
 */
public final class WebPushCrypto {
    public static final int RECORD_SIZE = 4096;
    private static final int TAG_LENGTH = 16;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final ECParameterSpec P256;
    // P-256 curve constants for the on-curve check (y^2 = x^3 - 3x + b mod p).
    private static final BigInteger P = new BigInteger(
            "ffffffff00000001000000000000000000000000ffffffffffffffffffffffff", 16);
    private static final BigInteger B = new BigInteger(
            "5ac635d8aa3a93e7b3ebbd55769886bc651d06b0cc53b0f63bce3c3e27d2604b", 16);

    static {
        try {
            AlgorithmParameters params = AlgorithmParameters.getInstance("EC");
            params.init(new ECGenParameterSpec("secp256r1"));
            P256 = params.getParameterSpec(ECParameterSpec.class);
        } catch (GeneralSecurityException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private WebPushCrypto() {}

    // ---------------------------------------------------------------- base64url

    public static String b64url(byte[] data) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(data);
    }

    /** Decodes base64url (padding optional); also tolerates standard base64 characters. */
    public static byte[] b64urlDecode(String s) {
        String t = s.trim().replace('+', '-').replace('/', '_');
        while (t.endsWith("=")) t = t.substring(0, t.length() - 1);
        return Base64.getUrlDecoder().decode(t);
    }

    // ---------------------------------------------------------------- keys

    public static KeyPair generateKeyPair() {
        try {
            KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
            g.initialize(P256, RANDOM);
            return g.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Uncompressed SEC1 point encoding: 0x04 || X(32) || Y(32). */
    public static byte[] rawPublicKey(ECPublicKey key) {
        byte[] out = new byte[65];
        out[0] = 0x04;
        copyUnsigned(key.getW().getAffineX(), out, 1);
        copyUnsigned(key.getW().getAffineY(), out, 33);
        return out;
    }

    public static byte[] rawPrivateKey(ECPrivateKey key) {
        byte[] out = new byte[32];
        copyUnsigned(key.getS(), out, 0);
        return out;
    }

    private static void copyUnsigned(BigInteger v, byte[] out, int off) {
        byte[] b = v.toByteArray();
        int len = Math.min(b.length, 32);
        System.arraycopy(b, b.length - len, out, off + 32 - len, len);
    }

    /** Parses and validates an uncompressed P-256 public key. */
    public static ECPublicKey publicKeyFromRaw(byte[] raw) {
        if (raw == null || raw.length != 65 || raw[0] != 0x04) {
            throw new IllegalArgumentException("expected a 65-byte uncompressed P-256 point");
        }
        BigInteger x = new BigInteger(1, Arrays.copyOfRange(raw, 1, 33));
        BigInteger y = new BigInteger(1, Arrays.copyOfRange(raw, 33, 65));
        if (x.compareTo(P) >= 0 || y.compareTo(P) >= 0) throw new IllegalArgumentException("point out of range");
        BigInteger lhs = y.modPow(BigInteger.TWO, P);
        BigInteger rhs = x.modPow(BigInteger.valueOf(3), P).subtract(x.multiply(BigInteger.valueOf(3))).add(B).mod(P);
        if (!lhs.equals(rhs)) throw new IllegalArgumentException("point is not on P-256");
        try {
            return (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(new ECPoint(x, y), P256));
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("invalid public key", e);
        }
    }

    public static ECPrivateKey privateKeyFromRaw(byte[] raw) {
        try {
            return (ECPrivateKey) KeyFactory.getInstance("EC")
                    .generatePrivate(new ECPrivateKeySpec(new BigInteger(1, raw), P256));
        } catch (GeneralSecurityException e) {
            throw new IllegalArgumentException("invalid private key", e);
        }
    }

    public static KeyPair keyPairFromRaw(byte[] rawPrivate, byte[] rawPublic) {
        return new KeyPair(publicKeyFromRaw(rawPublic), privateKeyFromRaw(rawPrivate));
    }

    // ---------------------------------------------------------------- RFC 8291 encryption

    /** Encrypts with a fresh ephemeral key pair and random salt. */
    public static byte[] encrypt(byte[] plaintext, byte[] uaPublic, byte[] authSecret) {
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        return encrypt(plaintext, uaPublic, authSecret, generateKeyPair(), salt);
    }

    /**
     * Deterministic RFC 8291 encryption (used directly by the Appendix A test vector).
     * Returns the full aes128gcm body: salt(16) || rs(4) || idlen(1) || keyid(as_public, 65) || record.
     */
    public static byte[] encrypt(byte[] plaintext, byte[] uaPublic, byte[] authSecret, KeyPair asKeys, byte[] salt) {
        if (salt.length != 16) throw new IllegalArgumentException("salt must be 16 bytes");
        if (authSecret.length != 16) throw new IllegalArgumentException("auth secret must be 16 bytes");
        if (plaintext.length + 1 + TAG_LENGTH > RECORD_SIZE) throw new IllegalArgumentException("payload too large");
        ECPublicKey uaKey = publicKeyFromRaw(uaPublic);
        byte[] asPublic = rawPublicKey((ECPublicKey) asKeys.getPublic());
        byte[] ecdhSecret = ecdh((ECPrivateKey) asKeys.getPrivate(), uaKey);
        byte[][] cekNonce = deriveCekNonce(ecdhSecret, authSecret, uaPublic, asPublic, salt);
        byte[] padded = Arrays.copyOf(plaintext, plaintext.length + 1);
        padded[plaintext.length] = 0x02; // last-record padding delimiter, no further padding
        byte[] record = aesGcm(Cipher.ENCRYPT_MODE, cekNonce[0], cekNonce[1], padded);
        ByteBuffer out = ByteBuffer.allocate(16 + 4 + 1 + asPublic.length + record.length);
        out.put(salt).putInt(RECORD_SIZE).put((byte) asPublic.length).put(asPublic).put(record);
        return out.array();
    }

    /** Receiver-side decryption (used by tests and the local fake endpoint). */
    public static byte[] decrypt(byte[] body, ECPrivateKey uaPrivate, byte[] uaPublic, byte[] authSecret) {
        ByteBuffer in = ByteBuffer.wrap(body);
        byte[] salt = new byte[16];
        in.get(salt);
        in.getInt(); // record size; single record expected
        int idLen = in.get() & 0xff;
        byte[] asPublic = new byte[idLen];
        in.get(asPublic);
        byte[] record = new byte[in.remaining()];
        in.get(record);
        byte[] ecdhSecret = ecdh(uaPrivate, publicKeyFromRaw(asPublic));
        byte[][] cekNonce = deriveCekNonce(ecdhSecret, authSecret, uaPublic, asPublic, salt);
        byte[] padded = aesGcm(Cipher.DECRYPT_MODE, cekNonce[0], cekNonce[1], record);
        int end = padded.length - 1;
        while (end >= 0 && padded[end] == 0) end--;
        if (end < 0 || padded[end] != 0x02) throw new IllegalArgumentException("bad padding delimiter");
        return Arrays.copyOf(padded, end);
    }

    static byte[][] deriveCekNonce(byte[] ecdhSecret, byte[] authSecret, byte[] uaPublic, byte[] asPublic, byte[] salt) {
        // RFC 8291 section 3.4
        byte[] prkKey = hmac(authSecret, ecdhSecret);
        byte[] keyInfo = concat("WebPush: info\0".getBytes(StandardCharsets.US_ASCII), uaPublic, asPublic, new byte[] {1});
        byte[] ikm = hmac(prkKey, keyInfo); // HKDF-Expand with L = 32 is a single HMAC block
        // RFC 8188 section 2.2
        byte[] prk = hmac(salt, ikm);
        byte[] cek = Arrays.copyOf(hmac(prk, concat("Content-Encoding: aes128gcm\0".getBytes(StandardCharsets.US_ASCII), new byte[] {1})), 16);
        byte[] nonce = Arrays.copyOf(hmac(prk, concat("Content-Encoding: nonce\0".getBytes(StandardCharsets.US_ASCII), new byte[] {1})), 12);
        return new byte[][] {cek, nonce};
    }

    private static byte[] ecdh(ECPrivateKey priv, ECPublicKey pub) {
        try {
            KeyAgreement ka = KeyAgreement.getInstance("ECDH");
            ka.init(priv);
            ka.doPhase(pub, true);
            byte[] secret = ka.generateSecret();
            if (secret.length == 32) return secret;
            byte[] fixed = new byte[32];
            copyUnsigned(new BigInteger(1, secret), fixed, 0);
            return fixed;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("ECDH failed", e);
        }
    }

    private static byte[] aesGcm(int mode, byte[] key, byte[] nonce, byte[] data) {
        try {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_LENGTH * 8, nonce));
            return c.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("AES-GCM failed", e);
        }
    }

    static byte[] hmac(byte[] key, byte[] data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) out.writeBytes(p);
        return out.toByteArray();
    }

    // ---------------------------------------------------------------- VAPID (RFC 8292)

    /** Builds an ES256-signed VAPID JWT. */
    public static String vapidJwt(String audience, String subject, long expiresEpochSeconds, ECPrivateKey key) {
        String header = b64url("{\"typ\":\"JWT\",\"alg\":\"ES256\"}".getBytes(StandardCharsets.UTF_8));
        java.util.Map<String, Object> claims = new java.util.LinkedHashMap<>();
        claims.put("aud", audience);
        claims.put("exp", expiresEpochSeconds);
        claims.put("sub", subject);
        String body = b64url(Json.write(claims).getBytes(StandardCharsets.UTF_8));
        String signingInput = header + "." + body;
        try {
            Signature sig = Signature.getInstance("SHA256withECDSA");
            sig.initSign(key, RANDOM);
            sig.update(signingInput.getBytes(StandardCharsets.US_ASCII));
            return signingInput + "." + b64url(derToRaw(sig.sign()));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("JWT signing failed", e);
        }
    }

    /** Converts a DER ECDSA signature (SEQUENCE { INTEGER r, INTEGER s }) to raw R(32) || S(32). */
    public static byte[] derToRaw(byte[] der) {
        int i = 0;
        if (der[i++] != 0x30) throw new IllegalArgumentException("not a DER sequence");
        int seqLen = der[i++] & 0xff;
        if (seqLen == 0x81) i++; // long-form length (cannot exceed 255 for P-256)
        byte[] out = new byte[64];
        for (int part = 0; part < 2; part++) {
            if (der[i++] != 0x02) throw new IllegalArgumentException("DER integer expected");
            int len = der[i++] & 0xff;
            BigInteger v = new BigInteger(1, Arrays.copyOfRange(der, i, i + len));
            copyUnsigned(v, out, part * 32);
            i += len;
        }
        return out;
    }

    /** Converts raw R || S back to DER (for verifying JWTs with JCA in tests). */
    public static byte[] rawToDer(byte[] raw) {
        byte[] r = new BigInteger(1, Arrays.copyOfRange(raw, 0, 32)).toByteArray();
        byte[] s = new BigInteger(1, Arrays.copyOfRange(raw, 32, 64)).toByteArray();
        int len = 2 + r.length + 2 + s.length;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x30);
        if (len > 127) out.write(0x81);
        out.write(len);
        out.write(0x02);
        out.write(r.length);
        out.writeBytes(r);
        out.write(0x02);
        out.write(s.length);
        out.writeBytes(s);
        return out.toByteArray();
    }
}
