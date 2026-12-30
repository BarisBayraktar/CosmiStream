package app.cosmistream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * {@link HttpClient#send} with a deadline for the whole exchange and a byte cap: {@link HttpRequest#timeout} stops
 * counting at the response headers, so a server that stalls in the body would otherwise hold the thread forever.
 * Not for live streams, which need an idle timeout instead.
 */
final class HttpBodies {
  private HttpBodies() {}

  /** The body went over the byte cap. */
  static final class TooLarge extends IOException {
    TooLarge(int max) { super("Response larger than " + (max / (1024 * 1024)) + " MB"); }
  }

  static HttpResponse<byte[]> bytes(HttpClient client, HttpRequest req, int maxBytes, Duration deadline)
      throws IOException, InterruptedException {
    Capped[] body = new Capped[1];
    CompletableFuture<HttpResponse<byte[]>> f =
        client.sendAsync(req, info -> body[0] = new Capped(maxBytes));
    try {
      return f.get(deadline.toMillis(), TimeUnit.MILLISECONDS);
    } catch (InterruptedException ex) {
      abort(f, body[0]);
      throw ex;
    } catch (TimeoutException ex) {
      abort(f, body[0]);
      throw new HttpTimeoutException("Timed out reading response");
    } catch (ExecutionException ex) {
      Throwable c = ex.getCause();
      if (c instanceof IOException io) throw io;
      throw new IOException(c == null ? "Request failed" : c.toString(), c);
    }
  }

  /** As {@link #bytes}, decoded with the response's charset (UTF-8 when it names none). */
  static HttpResponse<String> text(HttpClient client, HttpRequest req, int maxBytes, Duration deadline)
      throws IOException, InterruptedException {
    HttpResponse<byte[]> r = bytes(client, req, maxBytes, deadline);
    String s = new String(r.body(), charsetOf(r.headers()));
    return new HttpResponse<String>() {
      @Override public int statusCode() { return r.statusCode(); }
      @Override public HttpRequest request() { return r.request(); }
      @Override public java.util.Optional<HttpResponse<String>> previousResponse() { return java.util.Optional.empty(); }
      @Override public HttpHeaders headers() { return r.headers(); }
      @Override public String body() { return s; }
      @Override public java.util.Optional<javax.net.ssl.SSLSession> sslSession() { return r.sslSession(); }
      @Override public java.net.URI uri() { return r.uri(); }
      @Override public HttpClient.Version version() { return r.version(); }
    };
  }

  private static Charset charsetOf(HttpHeaders h) {
    String type = h.firstValue("Content-Type").orElse("");
    int i = type.toLowerCase(java.util.Locale.ROOT).indexOf("charset=");
    if (i < 0) return StandardCharsets.UTF_8;
    String name = type.substring(i + 8).split(";")[0].replace("\"", "").trim();
    try {
      return Charset.forName(name);
    } catch (RuntimeException ex) {
      return StandardCharsets.UTF_8;
    }
  }

  private static void abort(CompletableFuture<?> f, Capped body) {
    f.cancel(true);
    if (body != null) body.cancel(); // closes the connection even once the headers are in
  }

  /** Collects the body, failing (and cancelling the transfer) once it exceeds {@code max} bytes. */
  private static final class Capped implements HttpResponse.BodySubscriber<byte[]> {
    private final int max;
    private final ByteArrayOutputStream out = new ByteArrayOutputStream();
    private final CompletableFuture<byte[]> result = new CompletableFuture<>();
    private volatile Flow.Subscription subscription;

    Capped(int max) { this.max = max; }

    void cancel() {
      Flow.Subscription s = subscription;
      if (s != null) s.cancel();
    }

    @Override public CompletionStage<byte[]> getBody() { return result; }

    @Override public void onSubscribe(Flow.Subscription s) {
      subscription = s;
      s.request(Long.MAX_VALUE);
    }

    @Override public void onNext(List<ByteBuffer> items) {
      if (result.isDone()) return;
      for (ByteBuffer b : items) {
        if (out.size() + (long) b.remaining() > max) {
          subscription.cancel();
          result.completeExceptionally(new TooLarge(max));
          return;
        }
        byte[] chunk = new byte[b.remaining()];
        b.get(chunk);
        out.write(chunk, 0, chunk.length);
      }
    }

    @Override public void onError(Throwable t) { result.completeExceptionally(t); }

    @Override public void onComplete() { result.complete(out.toByteArray()); }
  }
}
