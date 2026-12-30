package app.cosmistream;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Source searches: asked once per title while the answer is fresh, and never twice at the same time. */
public final class SearchCacheTest {
  private static int failures;

  private static void check(String name, boolean ok) {
    System.out.println((ok ? "PASS " : "FAIL ") + name);
    if (!ok) failures++;
  }

  public static void main(String[] args) throws Exception {
    AtomicInteger calls = new AtomicInteger();
    for (int i = 0; i < 3; i++) SearchCache.get("a", 60_000, () -> { calls.incrementAndGet(); return List.of("x"); });
    check("a second look doesn't search", calls.get() == 1);
    check("another title does", SearchCache.get("b", 60_000, () -> List.of("y")).equals(List.of("y")));

    calls.set(0);
    for (int i = 0; i < 2; i++) SearchCache.get("empty", 60_000, () -> { calls.incrementAndGet(); return List.of(); });
    check("nothing found is asked again", calls.get() == 2);

    calls.set(0);
    for (int i = 0; i < 2; i++) SearchCache.get("old", 0, () -> { calls.incrementAndGet(); return List.of("x"); });
    check("an old answer is asked again", calls.get() == 2);

    boolean threw = false;
    try {
      SearchCache.get("bad", 60_000, () -> { throw new java.io.IOException("down"); });
    } catch (RuntimeException ex) {
      threw = true;
    }
    check("a failure is reported and not kept", threw && SearchCache.get("bad", 60_000, () -> List.of("ok")).size() == 1);

    calls.set(0);
    CountDownLatch started = new CountDownLatch(1), go = new CountDownLatch(1);
    CompletableFuture<List<String>> first = CompletableFuture.supplyAsync(() -> SearchCache.get("slow", 60_000, () -> {
      calls.incrementAndGet();
      started.countDown();
      go.await(10, TimeUnit.SECONDS);
      return List.of("s");
    }));
    started.await(10, TimeUnit.SECONDS);
    CompletableFuture<List<String>> second = CompletableFuture.supplyAsync(() ->
        SearchCache.get("slow", 60_000, () -> { calls.incrementAndGet(); return List.of("t"); }));
    Thread.sleep(200);
    go.countDown();
    check("a page rebuilt during a search shares it", first.get(10, TimeUnit.SECONDS).equals(List.of("s"))
        && second.get(10, TimeUnit.SECONDS).equals(List.of("s")) && calls.get() == 1);

    System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
    System.exit(failures == 0 ? 0 : 1);
  }
}
