package app.cosmistream.notifier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class CheckerTest {
    private static final long H = 3600_000L;
    private static final long D = 24 * H;
    private static final long T0 = Instant.parse("2027-01-10T12:00:00Z").toEpochMilli();

    private HttpServer cinemetaServer;
    private final Map<String, String> metas = new ConcurrentHashMap<>();
    private final AtomicInteger fetches = new AtomicInteger();
    private TestSupport.FakePushService push;
    private Store store;
    private Path dataDir;
    private Checker checker;
    private PushSender sender;
    private final AtomicLong now = new AtomicLong(T0);

    @Before
    public void setUp() throws Exception {
        cinemetaServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        // Cinemeta answers with a 307 redirect first, like the real service.
        cinemetaServer.createContext("/meta/", ex -> {
            ex.getResponseHeaders().set("Location", "/real" + ex.getRequestURI().getPath());
            ex.sendResponseHeaders(307, -1);
            ex.close();
        });
        cinemetaServer.createContext("/real/meta/", ex -> {
            fetches.incrementAndGet();
            String key = ex.getRequestURI().getPath().substring("/real/meta/".length()).replace(".json", "");
            String body = metas.get(key);
            byte[] out = (body == null ? "{\"meta\":null}" : body).getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(body == null ? 404 : 200, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        cinemetaServer.start();
        push = new TestSupport.FakePushService();
        dataDir = TestSupport.tempDir();
        store = Store.open(dataDir);
        sender = new PushSender(Store.loadOrCreateVapid(dataDir), "mailto:ops@example.org", true);
        Cinemeta cinemeta = new Cinemeta("http://127.0.0.1:" + cinemetaServer.getAddress().getPort(), 0);
        checker = new Checker(store, sender, cinemeta, now::get, 24);
    }

    @After
    public void tearDown() {
        cinemetaServer.stop(0);
        push.close();
    }

    private static String video(int s, int e, long released, String name) {
        return "{\"id\":\"tt0903747:" + s + ":" + e + "\",\"season\":" + s + ",\"episode\":" + e
                + ",\"released\":\"" + Payloads.iso(released) + "\",\"name\":\"" + name + "\"}";
    }

    private void series(String id, String name, String... videos) {
        metas.put("series/" + id, "{\"meta\":{\"id\":\"" + id + "\",\"type\":\"series\",\"name\":\"" + name
                + "\",\"poster\":\"https://img.example/" + id + ".jpg\",\"videos\":[" + String.join(",", videos) + "]}}");
    }

    private void movie(String id, String name, long released) {
        metas.put("movie/" + id, "{\"meta\":{\"id\":\"" + id + "\",\"type\":\"movie\",\"name\":\"" + name
                + "\",\"released\":\"" + Payloads.iso(released) + "\"}}");
    }

    @Test
    public void baselineNewEpisodesMoviesAndCleanup() throws Exception {
        series("tt0903747", "Breaking Bad",
                video(1, 1, T0 - 10 * D, "Pilot"),                 // already out when followed: baseline
                video(1, 2, T0 + D, "Cat's in the Bag"),
                video(1, 3, T0 + D + H, "And the Bag's in the River"),
                video(0, 1, T0 + D, "Special"),                    // season 0 is skipped
                video(2, 1, T0 + 30 * D, "Seven Thirty-Seven"));
        movie("tt1000001", "Future Film", T0 + 3 * D);
        movie("tt1000002", "Old Film", T0 - 5 * D);

        TestSupport.Subscriber a = new TestSupport.Subscriber();
        TestSupport.Subscriber b = new TestSupport.Subscriber();
        List<Store.Follow> follows = List.of(
                new Store.Follow("tt0903747", "series", "Breaking Bad", 0),
                new Store.Follow("tt1000001", "movie", "Future Film", 0),
                new Store.Follow("tt1000002", "movie", "Old Film", 0),
                new Store.Follow("kitsu:1", "series", "Not on Cinemeta", 0));
        store.upsert("device-aaaa", push.url("/up/a"), a.p256dh(), a.authB64(), "en", follows, T0);
        store.upsert("device-bbbb", push.url("/up/b"), b.p256dh(), b.authB64(), "en", follows.subList(0, 1), T0);

        // T0 + 1h: nothing new (S1E1 baselined, the rest is in the future).
        now.set(T0 + H);
        Checker.Stats s = checker.runCycle();
        assertEquals(3, fetches.get()); // one fetch per distinct id, kitsu id skipped
        assertEquals(0, s.sent);
        assertTrue(push.drain().isEmpty());

        // T0 + 2d: S1E2 and S1E3 are out -> one combined push per device; movie is within 24 h -> upcoming.
        now.set(T0 + 2 * D + H);
        push.statusByPath.put("/up/b", 429); // device b's distributor is rate limiting
        s = checker.runCycle();
        assertEquals(6, fetches.get());
        assertEquals(2, s.sent);
        assertEquals(1, s.failed);
        List<TestSupport.Received> got = push.drain();
        assertEquals(3, got.size());
        Map<String, Object> ep = null, up = null;
        for (TestSupport.Received r : got) {
            if (!r.path.equals("/up/a")) continue;
            TestSupport.assertWebPushHeaders(r, sender.vapidPublicKey(), push.url("").replaceAll("/$", ""));
            Map<String, Object> p = a.decrypt(r.body);
            if ("episode".equals(p.get("kind"))) ep = p;
            if ("upcoming".equals(p.get("kind"))) up = p;
        }
        assertEquals("Breaking Bad", ep.get("title"));
        assertEquals("tt0903747", ep.get("id"));
        assertEquals("series", ep.get("type"));
        assertEquals(1L, ep.get("season"));
        assertEquals(3L, ep.get("episode"));
        assertEquals(2L, ep.get("count"));
        assertEquals("And the Bag's in the River", ep.get("episodeTitle"));
        assertEquals(Payloads.iso(T0 + D + H), ep.get("released"));
        assertEquals("https://img.example/tt0903747.jpg", ep.get("poster"));
        assertEquals("cosmistream://details/series/tt0903747?season=1&episode=3", ep.get("deepLink"));
        assertEquals("movie", up.get("type"));
        assertEquals("tt1000001", up.get("id"));
        assertEquals("cosmistream://details/movie/tt1000001", up.get("deepLink"));

        // Same time again: a is up to date; b is retried (now succeeds) and gets its episodes.
        push.statusByPath.remove("/up/b");
        s = checker.runCycle();
        assertEquals(1, s.sent);
        got = push.drain();
        assertEquals(1, got.size());
        assertEquals("/up/b", got.get(0).path);
        Map<String, Object> pb = b.decrypt(got.get(0).body);
        assertEquals("episode", pb.get("kind"));
        assertEquals(2L, pb.get("count"));

        // Movie released -> "movie" once; the old movie never notifies.
        now.set(T0 + 3 * D + H);
        s = checker.runCycle();
        got = push.drain();
        assertEquals(1, got.size());
        Map<String, Object> mv = a.decrypt(got.get(0).body);
        assertEquals("movie", mv.get("kind"));
        assertEquals("Future Film", mv.get("title"));
        assertEquals(Payloads.iso(T0 + 3 * D), mv.get("released"));
        assertEquals(0, checker.runCycle().sent);
        assertTrue(push.drain().isEmpty());

        // State survives a restart (sent keys persisted).
        Store reloaded = Store.open(dataDir);
        assertTrue(reloaded.get("device-aaaa").sent.contains("tt0903747:1:3"));
        assertTrue(reloaded.get("device-aaaa").sent.contains("tt1000001:movie"));
        assertFalse(reloaded.get("device-aaaa").sent.contains("tt0903747:0:1"));

        // A single new episode -> no count field. Device a's distributor says 410 -> device removed.
        now.set(T0 + 31 * D);
        push.statusByPath.put("/up/a", 410);
        s = checker.runCycle();
        assertEquals(1, s.removed);
        assertEquals(1, s.sent);
        assertNull(store.get("device-aaaa"));
        assertTrue(store.exists("device-bbbb"));
        for (TestSupport.Received r : push.drain()) {
            if (r.path.equals("/up/b")) {
                Map<String, Object> p = b.decrypt(r.body);
                assertEquals(2L, p.get("season"));
                assertEquals(1L, p.get("episode"));
                assertFalse(p.containsKey("count"));
            }
        }
        assertFalse(Store.open(dataDir).exists("device-aaaa"));
    }

    @Test
    public void reRegistrationKeepsBaselineAndNewFollowIsBaselined() throws Exception {
        series("tt0903747", "Breaking Bad", video(1, 1, T0 + D, "Pilot"));
        series("tt0000002", "Other", video(1, 1, T0 + D, "Other pilot"));
        TestSupport.Subscriber a = new TestSupport.Subscriber();
        store.upsert("device-aaaa", push.url("/up/a"), a.p256dh(), a.authB64(), "en",
                List.of(new Store.Follow("tt0903747", "series", "BB", 0)), T0);
        // Re-register two days later (same follow + a new one): BB keeps its old baseline, Other is baselined now.
        store.upsert("device-aaaa", push.url("/up/a"), a.p256dh(), a.authB64(), "en",
                List.of(new Store.Follow("tt0903747", "series", "BB", 0), new Store.Follow("tt0000002", "series", "O", 0)),
                T0 + 2 * D);
        now.set(T0 + 2 * D + H);
        assertEquals(1, checker.runCycle().sent);
        Map<String, Object> p = a.decrypt(push.drain().get(0).body);
        assertEquals("tt0903747", p.get("id"));
    }

    @Test
    public void parsesCinemetaShapes() {
        Cinemeta.Meta m = Cinemeta.parse("{\"meta\":{\"name\":\"X\",\"released\":\"2027-01-14T00:00:00.000Z\",\"videos\":["
                + "{\"season\":1,\"number\":2,\"firstAired\":\"2027-01-01T00:00:00.000Z\",\"title\":\"T\"},"
                + "{\"season\":1,\"episode\":3,\"released\":\"2027-01-02\"},"
                + "{\"season\":1,\"episode\":4}]}}");
        assertEquals(Long.valueOf(Instant.parse("2027-01-14T00:00:00Z").toEpochMilli()), m.released);
        assertEquals(2, m.episodes.size());
        assertEquals(2, m.episodes.get(0).episode);
        assertEquals("T", m.episodes.get(0).title);
        assertEquals(Instant.parse("2027-01-02T00:00:00Z").toEpochMilli(), m.episodes.get(1).released);
        assertNull(Cinemeta.parse("{\"meta\":null}"));
    }

    @Test
    public void payloadStaysSmall() {
        String longTitle = "x".repeat(5000);
        byte[] p = Payloads.episode("tt1", longTitle, new Cinemeta.Episode(1, 1, T0, longTitle), 3, "https://p/" + longTitle);
        assertTrue(p.length <= Payloads.MAX_BYTES);
        assertEquals("episode", Json.parseObject(new String(p, StandardCharsets.UTF_8)).get("kind"));
    }

    @Test
    public void oneBadDeviceDoesntStopTheOthers() throws Exception {
        series("tt0903747", "Breaking Bad", video(1, 1, T0 + D, "Pilot"));
        List<Store.Follow> follows = List.of(new Store.Follow("tt0903747", "series", "Breaking Bad", 0));
        TestSupport.Subscriber sub = new TestSupport.Subscriber();
        // Saved by an older version, which accepted such an address.
        store.upsert("device-aaaa", push.url("/up/\u00e9"), sub.p256dh(), sub.authB64(), "en", follows, T0);
        store.upsert("device-bbbb", push.url("/up/b"), "AAAA", "AAAA", "en", follows, T0);
        store.upsert("device-cccc", push.url("/up/c"), sub.p256dh(), sub.authB64(), "en", follows, T0);
        now.set(T0 + 2 * D);
        Checker.Stats s = checker.runCycle();
        assertEquals(1, s.sent);
        assertEquals(2, s.failed);
        List<TestSupport.Received> got = push.drain();
        assertEquals(1, got.size());
        assertEquals("/up/c", got.get(0).path);
    }

    @Test
    public void aTricklingServerIsCutOff() throws Exception {
        long before = PushSender.deadlineMs;
        try (java.net.ServerSocket slow = new java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
            Thread t = new Thread(() -> {
                try (java.net.Socket c = slow.accept()) {
                    for (int i = 0; i < 200; i++) { // always within the read timeout, never an answer
                        c.getOutputStream().write('H');
                        c.getOutputStream().flush();
                        Thread.sleep(50);
                    }
                } catch (Exception ignored) {
                    // cut off, as it should be
                }
            });
            t.setDaemon(true);
            t.start();
            PushSender.deadlineMs = 500;
            TestSupport.Subscriber sub = new TestSupport.Subscriber();
            long start = System.nanoTime();
            PushSender.Result r = sender.send("http://127.0.0.1:" + slow.getLocalPort() + "/x", sub.p256dh(), sub.authB64(), new byte[10]);
            assertEquals(-1, r.status);
            long ms = (System.nanoTime() - start) / 1_000_000;
            org.junit.Assert.assertTrue("took " + ms + " ms", ms >= 400 && ms < 5_000);
        } finally {
            PushSender.deadlineMs = before;
        }
    }
}
