package app.cosmistream;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The watchlist ↔ Library merge must never delete what Trakt didn't take, and watches must survive a server outage.
 * Runs against a loopback mock of the API. Run like {@link CastRelayTest}.
 */
public final class TraktSyncTest {
  private static int failures;

  // The mock account.
  private static final Set<String> remote = new LinkedHashSet<>();
  private static final Set<String> unknownToTrakt = new LinkedHashSet<>();
  private static final List<String> historyBodies = new ArrayList<>();
  private static int limit = 100;
  private static int failStatus; // answers every write and watchlist change with this
  private static boolean tokenExpired;
  private static int tokenStatus = 200;

  public static void main(String[] args) throws Exception {
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", TraktSyncTest::handle);
    server.start();
    // Before anything touches Trakt: its API address is fixed when the class loads.
    System.setProperty("TRAKT_API_URL", "http://127.0.0.1:" + server.getAddress().getPort());
    if (!Trakt.API.startsWith("http://127.0.0.1:")) throw new AssertionError("not pointed at the mock");
    pure();
    try {
      limitRefusal();
      offlineAndNotFound();
      oldSnapshot();
      discardedResult();
      refusedRemoval();
      queuedWatches();
      profiles();
    } finally {
      server.stop(0);
    }
    if (failures > 0) throw new AssertionError(failures + " check(s) failed");
    System.out.println("TraktSyncTest: ok");
  }

  private static void pure() {
    Set<String> lib = set("tt1", "tt2", "tt3", "local-only");
    Set<String> rem = set("tt2", "tt4", "tt5");
    Trakt.WatchlistPlan p = Trakt.planWatchlist(lib, rem, set("tt2", "tt3", "tt5"));
    check(p.addLocal().equals(set("tt4")), "new on Trakt is added");
    check(p.removeLocal().equals(set("tt3")), "only an id from the base is removed here");
    check(p.pushAdd().equals(set("tt1")), "new in the Library is pushed");
    check(p.pushRemove().equals(set("tt5")), "removed in the app is pushed");
    p = Trakt.planWatchlist(lib, rem, null);
    check(p.removeLocal().isEmpty() && p.pushRemove().isEmpty(), "no base, nothing removed");
    check(p.pushAdd().equals(set("tt1", "tt3")) && p.addLocal().equals(set("tt4", "tt5")), "no base is a union");
    check(Trakt.nextBase(rem, lib, Set.of()).equals(set("tt2")), "base is what both sides have");
    check(Trakt.nextBase(rem, lib, set("tt5", "tt9")).equals(set("tt2", "tt5")), "a refused removal stays while on Trakt");
  }

  private static void limitRefusal() throws Exception {
    reset();
    limit = 2;
    Trakt t = signedIn(dir());
    Set<String> lib = set("tt1", "tt2", "tt3");
    remote.add("tt9");
    for (int i = 0; i < 3; i++) apply(lib, sync(t, lib));
    check(lib.equals(set("tt1", "tt2", "tt3", "tt9")), "a 420 limit deletes nothing: " + lib);
    limit = 100;
    apply(lib, sync(t, lib));
    check(remote.containsAll(lib), "pushed once there is room: " + remote);
    remote.remove("tt2");
    apply(lib, sync(t, lib));
    check(lib.equals(set("tt1", "tt3", "tt9")) && !remote.contains("tt2"), "a removal on Trakt still works: " + lib);
    lib.remove("tt3");
    apply(lib, sync(t, lib));
    check(!remote.contains("tt3") && !lib.contains("tt3"), "a removal in the app still works: " + remote);
  }

  private static void offlineAndNotFound() throws Exception {
    reset();
    Trakt t = signedIn(dir());
    Set<String> lib = set("tt1", "tt2");
    unknownToTrakt.add("tt2");
    apply(lib, sync(t, lib));
    apply(lib, sync(t, lib));
    check(lib.equals(set("tt1", "tt2")), "not_found is not a removal: " + lib);

    failStatus = 503;
    lib.add("tt3");
    apply(lib, sync(t, lib)); // the push is queued
    apply(lib, sync(t, lib));
    check(lib.equals(set("tt1", "tt2", "tt3")), "a queued add deletes nothing: " + lib);
    check(t.queued() == 1, "one queued change: " + t.queued());
    lib.remove("tt1"); // removed in the app while Trakt is down
    t.watchlist(Trakt.Ref.movie("tt1"), false);
    apply(lib, sync(t, lib));
    check(!lib.contains("tt1"), "a queued removal doesn't come back: " + lib);
    failStatus = 0;
    apply(lib, sync(t, lib));
    check(!remote.contains("tt1") && remote.contains("tt3") && lib.equals(set("tt2", "tt3")), "delivered: " + remote + lib);
    check(t.queued() == 0, "queue empty");
  }

  private static void oldSnapshot() throws Exception {
    reset();
    Path d = dir();
    signedIn(d);
    Files.writeString(d.resolve("trakt_state.json"), "{\"watchlist\":[\"tt1\",\"tt2\"],\"queue\":[]}", StandardCharsets.UTF_8);
    Trakt t = new Trakt(d);
    failStatus = 0;
    remote.add("tt2");
    Set<String> lib = set("tt1", "tt2");
    apply(lib, sync(t, lib));
    check(lib.equals(set("tt1", "tt2")) && remote.contains("tt1"), "an old snapshot removes nothing: " + lib + remote);
    check(Files.readString(d.resolve("trakt_state.json")).contains("\"watchlistV\":2"), "snapshot versioned");
  }

  private static void discardedResult() throws Exception {
    reset();
    Trakt t = signedIn(dir());
    Set<String> lib = set();
    remote.add("tt7");
    sync(t, lib); // result thrown away
    apply(lib, sync(t, lib));
    check(lib.equals(set("tt7")) && remote.contains("tt7"), "an unapplied add is offered again: " + lib + remote);
    apply(lib, sync(t, lib));
    lib.remove("tt7");
    apply(lib, sync(t, lib));
    check(remote.isEmpty() && lib.isEmpty(), "and then removes normally: " + lib + remote);
  }

  private static void refusedRemoval() throws Exception {
    reset();
    Trakt t = signedIn(dir());
    Set<String> lib = set("tt1");
    remote.add("tt1");
    apply(lib, sync(t, lib));
    lib.clear();
    failStatus = 403;
    apply(lib, sync(t, lib));
    check(lib.isEmpty() && remote.contains("tt1"), "a refused removal doesn't bring the item back: " + lib);
    failStatus = 0;
    apply(lib, sync(t, lib));
    check(lib.isEmpty() && remote.isEmpty(), "and is tried again: " + remote);
  }

  private static void queuedWatches() throws Exception {
    reset();
    Trakt t = signedIn(dir());
    failStatus = 502;
    t.scrobble("stop", media(), 95);
    failStatus = 429;
    t.history(List.of(Trakt.Ref.episode("tt5", 1, 2)), true);
    check(t.queued() == 2, "5xx and 429 are queued: " + t.queued());
    failStatus = 0;
    t.flushQueue();
    check(historyBodies.size() == 2 && historyBodies.stream().allMatch(b -> b.contains("watched_at")),
        "delivered with their time: " + historyBodies);
    tokenExpired = true;
    tokenStatus = 503;
    t.history(List.of(Trakt.Ref.movie("tt6")), true);
    check(t.queued() == 1 && t.signedIn(), "401 with a failing refresh is queued: " + t.queued());
  }

  private static void profiles() throws Exception {
    reset();
    Path d = dir();
    Trakt t = new Trakt(d);
    t.useProfile("a", false);
    t.exchangeCode("code", Trakt.newPkce());
    Object a = t.profile();
    java.util.concurrent.CountDownLatch hold = new java.util.concurrent.CountDownLatch(1);
    Object[] seen = new Object[2];
    Trakt.IO.execute(() -> {
      try {
        hold.await();
      } catch (InterruptedException ignored) {
        // not interrupted here
      }
    });
    Trakt.IO.execute(() -> {
      seen[0] = t.profile();
      seen[1] = t.signedIn();
    });
    t.useProfile("b", false);
    hold.countDown();
    Trakt.IO.submit(() -> { }).get();
    check(seen[0] == a && Boolean.TRUE.equals(seen[1]), "a queued task keeps its profile");
    check(!t.signedIn() && !t.isCurrent(a) && t.isCurrent(t.profile()), "the new profile is current");
    t.useProfile("a", false);
    check(t.signedIn(), "back again");
  }

  // ---- helpers ----

  private static PlayerOverlay.Media media() {
    return new PlayerOverlay.Media("movie", "tt4", null, null, null, "Film", null, null);
  }

  private static Trakt.WatchlistChanges sync(Trakt t, Set<String> lib) throws IOException {
    try {
      t.flushQueue();
    } catch (IOException ignored) {
      // Trakt is down: sync() carries on the same way
    }
    return t.syncWatchlist(new LinkedHashSet<>(lib), id -> "movie");
  }

  /** What CosmiStream does with a result. */
  private static void apply(Set<String> lib, Trakt.WatchlistChanges c) {
    lib.addAll(c.add());
    lib.removeAll(c.remove());
  }

  private static void reset() {
    remote.clear();
    unknownToTrakt.clear();
    historyBodies.clear();
    limit = 100;
    failStatus = 0;
    tokenExpired = false;
    tokenStatus = 200;
  }

  private static Path dir() throws IOException {
    Path d = Files.createTempDirectory(Path.of(System.getProperty("user.home")), "trakt");
    d.toFile().deleteOnExit();
    return d;
  }

  private static Trakt signedIn(Path d) throws IOException {
    Trakt t = new Trakt(d);
    t.exchangeCode("code", Trakt.newPkce());
    return t;
  }

  private static Set<String> set(String... ids) {
    return new LinkedHashSet<>(List.of(ids));
  }

  private static void handle(HttpExchange x) throws IOException {
    String path = x.getRequestURI().getPath();
    String body = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    if (path.equals("/oauth/token")) {
      if (tokenStatus == 200) tokenExpired = false;
      send(x, tokenStatus, "{\"access_token\":\"a\",\"refresh_token\":\"r\",\"expires_in\":86400}");
    } else if (tokenExpired) {
      send(x, 401, "");
    } else if (path.equals("/users/settings")) {
      send(x, 200, "{\"user\":{\"username\":\"u\"}}");
    } else if (path.startsWith("/sync/watchlist/") && x.getRequestMethod().equals("GET")) {
      List<String> out = new ArrayList<>();
      if (path.endsWith("/movies")) for (String id : remote) out.add("{\"movie\":{\"ids\":{\"imdb\":\"" + id + "\"}}}");
      send(x, 200, "[" + String.join(",", out) + "]");
    } else if (failStatus != 0) {
      send(x, failStatus, "");
    } else if (path.equals("/sync/watchlist")) {
      List<String> ids = ids(body);
      if (remote.size() + ids.size() > limit) {
        send(x, 420, "");
        return;
      }
      for (String id : ids) if (!unknownToTrakt.contains(id)) remote.add(id);
      send(x, 201, "{}");
    } else if (path.equals("/sync/watchlist/remove")) {
      remote.removeAll(ids(body));
      send(x, 200, "{}");
    } else {
      if (path.equals("/sync/history")) historyBodies.add(body);
      send(x, 201, "{}");
    }
  }

  private static List<String> ids(String body) {
    List<String> out = new ArrayList<>();
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("tt\\d+").matcher(body);
    while (m.find()) out.add(m.group());
    return out;
  }

  private static void send(HttpExchange x, int status, String body) throws IOException {
    byte[] b = body.getBytes(StandardCharsets.UTF_8);
    x.sendResponseHeaders(status, b.length == 0 ? -1 : b.length);
    if (b.length > 0) x.getResponseBody().write(b);
    x.close();
  }

  private static void check(boolean ok, String what) {
    if (ok) return;
    failures++;
    System.out.println("FAILED: " + what);
  }
}
