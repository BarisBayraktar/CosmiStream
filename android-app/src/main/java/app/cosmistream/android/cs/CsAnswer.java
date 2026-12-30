package app.cosmistream.android.cs;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/** One search waiting in the app for the plugin process's answer. */
final class CsAnswer {
  final CompletableFuture<String> future = new CompletableFuture<>();
  private final AtomicBoolean claimed = new AtomicBoolean();

  /** True once only: every accepted answer costs a thread and a buffer, and the plugin decides how often it calls. */
  boolean claim() {
    return claimed.compareAndSet(false, true);
  }

  /** Reads the claimed answer. Fails the search on anything, as an uncaught error here would end the app. */
  void read(InputStream in) {
    try (InputStream from = in) {
      future.complete(new String(CsProtocol.readCapped(from, CsProtocol.MAX_RESULT_BYTES), StandardCharsets.UTF_8));
    } catch (Throwable t) {
      future.completeExceptionally(new IOException("the plugin process sent an unreadable answer"));
    }
  }
}
