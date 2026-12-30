package app.cosmistream;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What the source searches of a title or episode found (memory only), so opening it again or coming back from the
 * player doesn't search again. A page rebuilt while a search runs waits for that search instead of starting another.
 */
final class SearchCache {
  /** Plugin links can carry tokens that run out; pages and torrents don't. */
  static final long LINKS_MS = 15 * 60_000L, PAGES_MS = 60 * 60_000L;
  private static final int MAX = 300;

  private record Found(List<?> list, long until) {}
  private static final Map<String, Found> FOUND = new ConcurrentHashMap<>();
  private static final Map<String, CompletableFuture<List<?>>> RUNNING = new ConcurrentHashMap<>();

  private SearchCache() {}

  /** Blocking. Nothing found, or a failure, is not kept: the next look asks again. */
  @SuppressWarnings("unchecked")
  static <T> List<T> get(String key, long keepMs, Callable<List<T>> search) {
    Found hit = FOUND.get(key);
    if (hit != null && System.currentTimeMillis() < hit.until()) return (List<T>) hit.list();
    CompletableFuture<List<?>> mine = new CompletableFuture<>();
    CompletableFuture<List<?>> running = RUNNING.putIfAbsent(key, mine);
    if (running != null) return (List<T>) running.join();
    try {
      List<T> list = List.copyOf(search.call());
      if (!list.isEmpty()) {
        long now = System.currentTimeMillis();
        if (FOUND.size() >= MAX) FOUND.values().removeIf(f -> now >= f.until());
        if (FOUND.size() >= MAX) FOUND.clear();
        FOUND.put(key, new Found(list, now + keepMs));
      }
      mine.complete(list);
      return list;
    } catch (Throwable ex) {
      mine.completeExceptionally(ex);
      throw ex instanceof CompletionException ce ? ce : new CompletionException(ex);
    } finally {
      RUNNING.remove(key, mine);
    }
  }
}
