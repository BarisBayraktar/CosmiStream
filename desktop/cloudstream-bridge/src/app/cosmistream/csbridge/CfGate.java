package app.cosmistream.csbridge;

import app.cosmistream.CloudflareSolver;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Cloudflare handling for plugin traffic. Every request to a site that already has a clearance gets
 * its cookies and matching user agent; a challenge response from a plugin's own site (or from any site
 * when the plugin asked for {@code CloudflareKiller}) is passed to {@link CloudflareSolver}, which
 * opens the page in a real browser, and the request is retried with the clearance.
 */
public final class CfGate {
  /** Hosts of loaded providers' {@code mainUrl}s: challenges there are solved even without CloudflareKiller. */
  static final Set<String> PROVIDER_HOSTS = ConcurrentHashMap.newKeySet();

  /** App-wide interceptor (installed on NiceHttp's base client). */
  static final Interceptor GLOBAL = chain -> handle(chain, false);

  private CfGate() {}

  static void addProviderHost(String mainUrl) {
    try {
      String h = java.net.URI.create(mainUrl).getHost();
      if (h != null) PROVIDER_HOSTS.add(h.toLowerCase(Locale.ROOT).replaceFirst("^www\\.", ""));
    } catch (IllegalArgumentException ignored) {}
  }

  public static Response handle(Interceptor.Chain chain, boolean alwaysSolve) throws IOException {
    Request req = chain.request();
    String host = req.url().host().toLowerCase(Locale.ROOT);
    CloudflareSolver.Clearance have = CloudflareSolver.cached(host);
    Response resp = chain.proceed(have != null ? withClearance(req, have) : req);
    if (!looksChallenged(resp)) return resp;
    if (!alwaysSolve && !isProviderHost(host)) return resp;
    CloudflareSolver.Clearance c = CloudflareSolver.solve(req.url().toString());
    if (c == null || c == have) return resp;
    resp.close();
    return chain.proceed(withClearance(req, c));
  }

  private static boolean isProviderHost(String host) {
    String h = host.replaceFirst("^www\\.", "");
    for (String p : PROVIDER_HOSTS) if (h.equals(p) || h.endsWith("." + p)) return true;
    return false;
  }

  private static boolean looksChallenged(Response r) {
    int code = r.code();
    if (code != 403 && code != 503 && code != 429) return false;
    String body;
    try {
      body = r.peekBody(48 * 1024).string();
    } catch (IOException e) {
      body = "";
    }
    return CloudflareSolver.isChallenge(code, r.header("server"), r.header("cf-mitigated"), body);
  }

  static Request withClearance(Request req, CloudflareSolver.Clearance c) {
    String existing = req.header("Cookie");
    String cookies = c.cookieHeader();
    String merged = existing == null || existing.isBlank() ? cookies : existing + "; " + cookies;
    return req.newBuilder().header("User-Agent", c.userAgent()).header("Cookie", merged).build();
  }
}
