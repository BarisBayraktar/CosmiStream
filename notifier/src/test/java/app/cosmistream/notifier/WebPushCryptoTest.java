package app.cosmistream.notifier;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.util.Map;
import org.junit.Test;

public class WebPushCryptoTest {
    // RFC 8291, Appendix A
    private static final String PLAINTEXT = "When I grow up, I want to be a watermelon";
    private static final String AS_PRIVATE = "yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw";
    private static final String AS_PUBLIC =
            "BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8";
    private static final String UA_PRIVATE = "q1dXpw3UpT5VOmu_cf_v6ih07Aems3njxI-JWgLcM94";
    private static final String UA_PUBLIC =
            "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4";
    private static final String SALT = "DGv6ra1nlYgDCS1FRnbzlw";
    private static final String AUTH_SECRET = "BTBZMqHH6r4Tts7J_aSIgg";
    private static final String CIPHERTEXT =
            "DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN";

    private static byte[] d(String s) {
        return WebPushCrypto.b64urlDecode(s);
    }

    @Test
    public void rfc8291AppendixAVector() {
        KeyPair as = WebPushCrypto.keyPairFromRaw(d(AS_PRIVATE), d(AS_PUBLIC));
        byte[] body = WebPushCrypto.encrypt(PLAINTEXT.getBytes(StandardCharsets.UTF_8), d(UA_PUBLIC), d(AUTH_SECRET), as, d(SALT));
        assertEquals(CIPHERTEXT, WebPushCrypto.b64url(body));
    }

    @Test
    public void rfc8291IntermediateKeys() {
        byte[][] cekNonce = WebPushCrypto.deriveCekNonce(d("kyrL1jIIOHEzg3sM2ZWRHDRB62YACZhhSlknJ672kSs"),
                d(AUTH_SECRET), d(UA_PUBLIC), d(AS_PUBLIC), d(SALT));
        assertEquals("oIhVW04MRdy2XN9CiKLxTg", WebPushCrypto.b64url(cekNonce[0]));
        assertEquals("4h_95klXJ5E_qnoN", WebPushCrypto.b64url(cekNonce[1]));
    }

    @Test
    public void rfc8291VectorDecrypts() {
        ECPrivateKey ua = WebPushCrypto.privateKeyFromRaw(d(UA_PRIVATE));
        byte[] plain = WebPushCrypto.decrypt(d(CIPHERTEXT), ua, d(UA_PUBLIC), d(AUTH_SECRET));
        assertEquals(PLAINTEXT, new String(plain, StandardCharsets.UTF_8));
    }

    @Test
    public void randomRoundTrip() {
        KeyPair ua = WebPushCrypto.generateKeyPair();
        byte[] uaPub = WebPushCrypto.rawPublicKey((ECPublicKey) ua.getPublic());
        byte[] auth = new byte[16];
        new java.security.SecureRandom().nextBytes(auth);
        byte[] payload = Payloads.test();
        byte[] body = WebPushCrypto.encrypt(payload, uaPub, auth);
        assertEquals(16 + 4 + 1 + 65 + payload.length + 1 + 16, body.length);
        assertEquals(0x41, body[20]);
        assertArrayEquals(payload, WebPushCrypto.decrypt(body, (ECPrivateKey) ua.getPrivate(), uaPub, auth));
    }

    @Test
    public void rejectsPointNotOnCurve() {
        byte[] bad = d(UA_PUBLIC);
        bad[64] ^= 1;
        assertThrows(IllegalArgumentException.class, () -> WebPushCrypto.publicKeyFromRaw(bad));
        assertThrows(IllegalArgumentException.class, () -> WebPushCrypto.publicKeyFromRaw(new byte[33]));
    }

    @Test
    public void vapidJwtVerifiesWithPublicKey() throws Exception {
        KeyPair vapid = WebPushCrypto.generateKeyPair();
        for (int i = 0; i < 50; i++) { // exercise DER r/s values with and without leading zero bytes
            String jwt = WebPushCrypto.vapidJwt("https://push.example.net", "mailto:admin@localhost", 1_900_000_000L,
                    (ECPrivateKey) vapid.getPrivate());
            String[] parts = jwt.split("\\.");
            assertEquals(3, parts.length);
            assertEquals("{\"typ\":\"JWT\",\"alg\":\"ES256\"}", new String(d(parts[0]), StandardCharsets.UTF_8));
            Map<String, Object> claims = Json.parseObject(new String(d(parts[1]), StandardCharsets.UTF_8));
            assertEquals("https://push.example.net", claims.get("aud"));
            assertEquals(1_900_000_000L, claims.get("exp"));
            assertEquals("mailto:admin@localhost", claims.get("sub"));
            byte[] raw = d(parts[2]);
            assertEquals(64, raw.length);
            Signature v = Signature.getInstance("SHA256withECDSA");
            v.initVerify(vapid.getPublic());
            v.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
            assertTrue(v.verify(WebPushCrypto.rawToDer(raw)));
            // P1363 format verification as an independent check of the raw R||S layout.
            Signature p1363 = Signature.getInstance("SHA256withECDSAinP1363Format");
            p1363.initVerify(vapid.getPublic());
            p1363.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
            assertTrue(p1363.verify(raw));
        }
    }

    @Test
    public void audienceIsOrigin() {
        assertEquals("https://ntfy.sh", PushSender.audience(java.net.URI.create("https://ntfy.sh/upAbc?up=1")));
        assertEquals("http://10.0.0.2:8080", PushSender.audience(java.net.URI.create("http://10.0.0.2:8080/up/x")));
        assertEquals("https://push.example", PushSender.audience(java.net.URI.create("https://Push.Example:443/x")));
    }

    @Test
    public void endpointGuard() {
        assertThrows(IllegalArgumentException.class, () -> EndpointGuard.validate("ftp://example.com/x", false));
        assertThrows(IllegalArgumentException.class, () -> EndpointGuard.validate("http://127.0.0.1:8080/x", false));
        assertThrows(IllegalArgumentException.class, () -> EndpointGuard.validate("http://192.168.1.5/x", false));
        assertThrows(IllegalArgumentException.class, () -> EndpointGuard.validate("http://[::1]/x", false));
        assertThrows(IllegalArgumentException.class, () -> EndpointGuard.validate("http://[fd00::1]/x", false));
        assertThrows(IllegalArgumentException.class, () -> EndpointGuard.validate("http://100.64.1.1/x", false));
        assertThrows(IllegalArgumentException.class, () -> EndpointGuard.validate("https://user:pw@8.8.8.8/x", false));
        EndpointGuard.validate("https://8.8.8.8/x", false);
        EndpointGuard.validate("http://192.168.1.5/x", true);
    }
}
