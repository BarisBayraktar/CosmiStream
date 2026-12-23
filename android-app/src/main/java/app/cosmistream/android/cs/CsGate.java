package app.cosmistream.android.cs;

import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Cloudflare handling for plugin traffic (Android): requests to an already-cleared site carry its
 * cookies and the WebView's user agent; a challenge from a provider's own site (or from any site when
 * the plugin uses {@code CloudflareKiller}) is passed to {@link CfWebSolver} and retried once cleared.
 */
public final class CsGate {
  static final Set<String> PROVIDER_HOSTS = ConcurrentHashMap.newKeySet();
  static final Interceptor GLOBAL = chain -> handle(chain, false);

  private CsGate() {}

  static void addProviderHost(String mainUrl) {
    try {
      String h = java.net.URI.create(mainUrl).getHost();
      if (h != null) PROVIDER_HOSTS.add(h.toLowerCase(Locale.ROOT).replaceFirst("^www\\.", ""));
    } catch (IllegalArgumentException ignored) {}
  }

  public static Response handle(Interceptor.Chain chain, boolean alwaysSolve) throws IOException {
    Request req = chain.request();
    String host = req.url().host().toLowerCase(Locale.ROOT);
    boolean isHttps = req.url().isHttps();
    CfWebSolver.Clearance have = isHttps ? CfWebSolver.cached(host) : null;
    Response resp = chain.proceed(have != null ? withClearance(req, have) : req);
    if (!isHttps || !challenged(resp)) return resp;
    if (!alwaysSolve && !isProviderHost(host)) return resp;
    CfWebSolver.Clearance c = CfWebSolver.solve(req.url().toString());
    if (c == null || c == have) return resp;
    resp.close();
    return chain.proceed(withClearance(req, c));
  }

  private static boolean isProviderHost(String host) {
    String h = host.replaceFirst("^www\\.", "");
    for (String p : PROVIDER_HOSTS) if (h.equals(p) || h.endsWith("." + p)) return true;
    return false;
  }

  private static boolean challenged(Response r) {
    int code = r.code();
    if (code != 403 && code != 503 && code != 429) return false;
    String body;
    try {
      body = r.peekBody(48 * 1024).string();
    } catch (IOException e) {
      body = "";
    }
    return CfWebSolver.isChallenge(code, r.header("server"), r.header("cf-mitigated"), body);
  }

  public static Request withClearance(Request req, CfWebSolver.Clearance c) {
    String existing = req.header("Cookie");
    String cookies = c.cookieHeader();
    String merged = existing == null || existing.isEmpty() ? cookies : existing + "; " + cookies;
    return req.newBuilder().header("User-Agent", c.userAgent).header("Cookie", merged).build();
  }
}
