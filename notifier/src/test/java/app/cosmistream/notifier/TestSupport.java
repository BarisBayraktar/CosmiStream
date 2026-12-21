package app.cosmistream.notifier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Shared test helpers: a fake push service (WebPush receiver) and a fake UnifiedPush subscriber. */
final class TestSupport {
    private TestSupport() {}

    static Path tempDir() throws IOException {
        Path p = Files.createTempDirectory("notifier-test");
        p.toFile().deleteOnExit();
        return p;
    }

    /** A subscriber key pair + auth secret, as the UnifiedPush connector would generate. */
    static final class Subscriber {
        final KeyPair keys = WebPushCrypto.generateKeyPair();
        final byte[] auth = new byte[16];

        Subscriber() {
            new SecureRandom().nextBytes(auth);
        }

        byte[] publicRaw() {
            return WebPushCrypto.rawPublicKey((ECPublicKey) keys.getPublic());
        }

        String p256dh() {
            return WebPushCrypto.b64url(publicRaw());
        }

        String authB64() {
            return WebPushCrypto.b64url(auth);
        }

        Map<String, Object> decrypt(byte[] body) {
            byte[] plain = WebPushCrypto.decrypt(body, (ECPrivateKey) keys.getPrivate(), publicRaw(), auth);
            assertTrue("payload <= 3 KB", plain.length <= Payloads.MAX_BYTES);
            return Json.parseObject(new String(plain, StandardCharsets.UTF_8));
        }
    }

    static final class Received {
        final String path;
        final Headers headers;
        final byte[] body;

        Received(String path, Headers headers, byte[] body) {
            this.path = path;
            this.headers = headers;
            this.body = body;
        }
    }

    /** Records POSTed push messages; per-path response status can be configured (default 201). */
    static final class FakePushService implements AutoCloseable {
        final HttpServer server;
        final List<Received> received = Collections.synchronizedList(new ArrayList<>());
        final Map<String, Integer> statusByPath = new ConcurrentHashMap<>();

        FakePushService() throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", ex -> {
                byte[] body;
                try (InputStream in = ex.getRequestBody()) {
                    body = in.readAllBytes();
                }
                String path = ex.getRequestURI().getPath();
                received.add(new Received(path, ex.getRequestHeaders(), body));
                int status = statusByPath.getOrDefault(path, 201);
                ex.sendResponseHeaders(status, -1);
                ex.close();
            });
            server.start();
        }

        String url(String path) {
            return "http://127.0.0.1:" + server.getAddress().getPort() + path;
        }

        List<Received> drain() {
            synchronized (received) {
                List<Received> out = new ArrayList<>(received);
                received.clear();
                return out;
            }
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    /** Asserts WebPush/VAPID headers and verifies the VAPID JWT signature with the server's public key. */
    static void assertWebPushHeaders(Received r, String vapidPublicKey, String expectedAudience) throws Exception {
        assertEquals("aes128gcm", r.headers.getFirst("Content-Encoding"));
        assertEquals("86400", r.headers.getFirst("TTL"));
        assertEquals("normal", r.headers.getFirst("Urgency"));
        String auth = r.headers.getFirst("Authorization");
        assertTrue(auth, auth.startsWith("vapid t="));
        String t = auth.substring("vapid t=".length(), auth.indexOf(", k="));
        String k = auth.substring(auth.indexOf(", k=") + 4);
        assertEquals(vapidPublicKey, k);
        String[] parts = t.split("\\.");
        Map<String, Object> claims = Json.parseObject(new String(WebPushCrypto.b64urlDecode(parts[1]), StandardCharsets.UTF_8));
        assertEquals(expectedAudience, claims.get("aud"));
        long exp = (Long) claims.get("exp");
        long now = System.currentTimeMillis() / 1000;
        assertTrue(exp > now && exp <= now + 24 * 3600);
        Signature v = Signature.getInstance("SHA256withECDSAinP1363Format");
        v.initVerify(WebPushCrypto.publicKeyFromRaw(WebPushCrypto.b64urlDecode(k)));
        v.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
        assertTrue("VAPID signature verifies", v.verify(WebPushCrypto.b64urlDecode(parts[2])));
    }
}
