package app.cosmistream.notifier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class ApiTest {
    private static final String TOKEN = "test-token-0123456789abcdef";
    private final HttpClient http = HttpClient.newHttpClient();
    private TestSupport.FakePushService push;
    private Api api;
    private Api strictApi;
    private Store store;
    private Path dataDir;
    private String base;
    private String strictBase;
    private PushSender sender;

    @Before
    public void setUp() throws Exception {
        push = new TestSupport.FakePushService();
        dataDir = TestSupport.tempDir();
        store = Store.open(dataDir);
        sender = new PushSender(Store.loadOrCreateVapid(dataDir), "mailto:ops@example.org", true);
        api = new Api(config(true, 3), store, sender);
        base = "http://127.0.0.1:" + api.start();
        // Same store, but private endpoints rejected (default behaviour).
        strictApi = new Api(config(false, 3), store,
                new PushSender(Store.loadOrCreateVapid(dataDir), "mailto:ops@example.org", false));
        strictBase = "http://127.0.0.1:" + strictApi.start();
    }

    private Config config(boolean allowPrivate, int maxDevices) {
        return new Config(TOKEN, "127.0.0.1", 0, dataDir, 180, 60, "mailto:ops@example.org", allowPrivate,
                maxDevices, 2000, "http://127.0.0.1:1", 24, false);
    }

    @After
    public void tearDown() {
        api.stop();
        strictApi.stop();
        push.close();
    }

    private HttpResponse<String> call(String method, String url, String token, String body) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url));
        if (token != null) b.header("Authorization", "Bearer " + token);
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (body != null) b.header("Content-Type", "application/json");
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static Map<String, Object> json(HttpResponse<String> r) {
        assertTrue(r.headers().firstValue("Content-Type").orElse("").startsWith("application/json"));
        return Json.parseObject(r.body());
    }

    private static String device(String endpoint, TestSupport.Subscriber s, int follows) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("endpoint", endpoint);
        m.put("p256dh", s.p256dh());
        m.put("auth", s.authB64());
        List<Object> list = new ArrayList<>();
        for (int i = 0; i < follows; i++) {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("id", "tt" + (1000000 + i));
            f.put("type", i % 2 == 0 ? "series" : "movie");
            f.put("title", "Title " + i);
            list.add(f);
        }
        m.put("follows", list);
        m.put("lang", "en");
        return Json.write(m);
    }

    @Test
    public void healthNeedsNoAuth() throws Exception {
        HttpResponse<String> r = call("GET", base + "/v1/health", null, null);
        assertEquals(200, r.statusCode());
        assertEquals(Boolean.TRUE, json(r).get("ok"));
        assertNotNull(json(r).get("version"));
    }

    @Test
    public void authIsRequired() throws Exception {
        assertEquals(401, call("GET", base + "/v1/vapid", null, null).statusCode());
        assertEquals(401, call("GET", base + "/v1/vapid", "wrong-token-0123456789abcdef", null).statusCode());
        assertEquals(401, call("GET", base + "/v1/vapid", TOKEN + "x", null).statusCode());
        HttpResponse<String> r = call("PUT", base + "/v1/devices/device-0001", null, "{}");
        assertEquals(401, r.statusCode());
        assertEquals(Boolean.FALSE, json(r).get("ok"));
        assertEquals("unauthorized", json(r).get("error"));
        assertEquals(401, call("DELETE", base + "/v1/devices/device-0001", "", null).statusCode());
        assertEquals(401, call("POST", base + "/v1/devices/device-0001/test", null, null).statusCode());
    }

    @Test
    public void vapidKeyIsPersistedAndStable() throws Exception {
        HttpResponse<String> r = call("GET", base + "/v1/vapid", TOKEN, null);
        assertEquals(200, r.statusCode());
        String key = (String) json(r).get("publicKey");
        assertEquals(65, WebPushCrypto.b64urlDecode(key).length);
        assertFalse(key.contains("="));
        assertEquals(key, sender.vapidPublicKey());
        assertEquals(key, new PushSender(Store.loadOrCreateVapid(dataDir), "mailto:x@y", false).vapidPublicKey());
        if (dataDir.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(dataDir.resolve("vapid.json"))));
        }
    }

    @Test
    public void validation() throws Exception {
        TestSupport.Subscriber s = new TestSupport.Subscriber();
        String ep = push.url("/up/a");
        assertEquals(400, call("PUT", base + "/v1/devices/short", TOKEN, device(ep, s, 1)).statusCode());
        assertEquals(400, call("PUT", base + "/v1/devices/bad.id!chars", TOKEN, device(ep, s, 1)).statusCode());
        assertEquals(400, call("PUT", base + "/v1/devices/device-0001", TOKEN, "not json").statusCode());
        assertEquals(400, call("PUT", base + "/v1/devices/device-0001", TOKEN, device("ftp://x/y", s, 1)).statusCode());
        assertEquals(400, call("PUT", base + "/v1/devices/device-0001", TOKEN,
                device(ep, s, 1).replace(s.p256dh(), "AAAA")).statusCode());
        assertEquals(400, call("PUT", base + "/v1/devices/device-0001", TOKEN,
                device(ep, s, 1).replace(s.authB64(), "AAAA")).statusCode());
        assertEquals(400, call("PUT", base + "/v1/devices/device-0001", TOKEN,
                device(ep, s, 1).replace("\"series\"", "\"anime\"")).statusCode());
        HttpResponse<String> many = call("PUT", base + "/v1/devices/device-0001", TOKEN, device(ep, s, 2001));
        assertEquals(json(many).toString(), 413, many.statusCode()); // > 64 KB body
        String big = "{\"endpoint\":\"" + ep + "\",\"p256dh\":\"" + s.p256dh() + "\",\"auth\":\"" + s.authB64()
                + "\",\"follows\":[" + "{\"id\":\"tt1\",\"type\":\"movie\"},".repeat(2000) + "{\"id\":\"tt2\",\"type\":\"movie\"}]}";
        assertTrue(big.length() < Api.MAX_BODY);
        HttpResponse<String> tooMany = call("PUT", base + "/v1/devices/device-0001", TOKEN, big);
        assertEquals(400, tooMany.statusCode());
        assertTrue(((String) json(tooMany).get("error")).contains("2000"));
        // SSRF guard: loopback endpoint is refused unless NOTIFIER_ALLOW_PRIVATE_ENDPOINTS=true
        HttpResponse<String> ssrf = call("PUT", strictBase + "/v1/devices/device-0001", TOKEN, device(ep, s, 1));
        assertEquals(400, ssrf.statusCode());
        assertTrue(((String) json(ssrf).get("error")).contains("private"));
        assertEquals(0, store.deviceCount());
        assertEquals(404, call("GET", base + "/v1/nope", TOKEN, null).statusCode());
        assertEquals(405, call("GET", base + "/v1/devices/device-0001", TOKEN, null).statusCode());
        assertEquals(404, call("POST", base + "/v1/devices/device-0001/test", TOKEN, null).statusCode());
    }

    @Test
    public void registerTestPushAndDelete() throws Exception {
        TestSupport.Subscriber s = new TestSupport.Subscriber();
        String ep = push.url("/up/dev1?token=abc");
        HttpResponse<String> r = call("PUT", base + "/v1/devices/device-0001", TOKEN, device(ep, s, 3));
        assertEquals(r.body(), 200, r.statusCode());
        assertEquals(Boolean.TRUE, json(r).get("ok"));
        assertEquals(3L, json(r).get("follows"));
        // Upsert with duplicates is de-duplicated
        String dup = device(ep, s, 1).replace("}]", "},{\"id\":\"tt1000000\",\"type\":\"series\"}]");
        assertEquals(1L, json(call("PUT", base + "/v1/devices/device-0001", TOKEN, dup)).get("follows"));
        assertEquals(1, store.deviceCount());
        if (dataDir.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(dataDir.resolve("state.json"))));
        }

        // End-to-end test push: decrypt with the receiver's private key
        r = call("POST", base + "/v1/devices/device-0001/test", TOKEN, null);
        assertEquals(r.body(), 200, r.statusCode());
        List<TestSupport.Received> got = push.drain();
        assertEquals(1, got.size());
        assertEquals("/up/dev1", got.get(0).path);
        TestSupport.assertWebPushHeaders(got.get(0), sender.vapidPublicKey(), push.url("").replaceAll("/$", ""));
        Map<String, Object> payload = s.decrypt(got.get(0).body);
        assertEquals(1L, payload.get("v"));
        assertEquals("test", payload.get("kind"));

        // Distributor error is surfaced with its status
        push.statusByPath.put("/up/dev1", 429);
        r = call("POST", base + "/v1/devices/device-0001/test", TOKEN, null);
        assertEquals(502, r.statusCode());
        assertEquals(429L, json(r).get("status"));
        assertTrue(store.exists("device-0001"));
        push.statusByPath.put("/up/dev1", 410);
        r = call("POST", base + "/v1/devices/device-0001/test", TOKEN, null);
        assertEquals(502, r.statusCode());
        assertEquals(410L, json(r).get("status"));
        assertFalse(store.exists("device-0001"));

        push.statusByPath.remove("/up/dev1");
        assertEquals(200, call("PUT", base + "/v1/devices/device-0001", TOKEN, device(ep, s, 1)).statusCode());
        r = call("DELETE", base + "/v1/devices/device-0001", TOKEN, null);
        assertEquals(200, r.statusCode());
        assertEquals(Boolean.TRUE, json(r).get("ok"));
        assertNull(store.get("device-0001"));
        // Persisted state survives a reload
        assertEquals(0, Store.open(dataDir).deviceCount());
    }

    @Test
    public void deviceLimit() throws Exception {
        TestSupport.Subscriber s = new TestSupport.Subscriber();
        for (int i = 0; i < 3; i++) {
            assertEquals(200, call("PUT", base + "/v1/devices/device-000" + i, TOKEN, device(push.url("/x" + i), s, 1)).statusCode());
        }
        assertEquals(403, call("PUT", base + "/v1/devices/device-0009", TOKEN, device(push.url("/x9"), s, 1)).statusCode());
        assertEquals(200, call("PUT", base + "/v1/devices/device-0001", TOKEN, device(push.url("/x1b"), s, 2)).statusCode());
        assertEquals(3, Store.open(dataDir).deviceCount());
    }
}
