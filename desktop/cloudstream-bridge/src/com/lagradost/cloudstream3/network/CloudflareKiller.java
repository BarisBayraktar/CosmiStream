package com.lagradost.cloudstream3.network;

import app.cosmistream.CloudflareSolver;
import app.cosmistream.csbridge.CfGate;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import okhttp3.Interceptor;
import okhttp3.Response;

/**
 * Desktop version of the Android app's {@code CloudflareKiller}. Instead of a hidden WebView it uses
 * {@link CloudflareSolver}: the challenged page opens in a real browser (Chromium/Chrome/Brave/Edge),
 * and its {@code cf_clearance} cookie plus user agent are reused for the request.
 */
public class CloudflareKiller implements Interceptor {
  public CloudflareKiller() {}

  @Override
  public Response intercept(Interceptor.Chain chain) throws IOException {
    return CfGate.handle(chain, true);
  }

  /** Cookie and User-Agent headers for {@code url} once it has been cleared, else empty. */
  public Map<String, String> getCookieHeaders(String url) {
    Map<String, String> h = new LinkedHashMap<>();
    try {
      CloudflareSolver.Clearance c = CloudflareSolver.cached(java.net.URI.create(url).getHost());
      if (c != null) {
        h.put("Cookie", c.cookieHeader());
        h.put("User-Agent", c.userAgent());
      }
    } catch (IllegalArgumentException ignored) {}
    return h;
  }
}
