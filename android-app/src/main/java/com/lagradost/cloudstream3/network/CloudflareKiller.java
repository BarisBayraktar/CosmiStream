package com.lagradost.cloudstream3.network;

import app.cosmistream.android.cs.CfWebSolver;
import app.cosmistream.android.cs.CsGate;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import okhttp3.Interceptor;
import okhttp3.Response;

/**
 * CosmiStream's version of CloudStream's {@code CloudflareKiller}: challenged pages are cleared in a
 * WebView by {@link CfWebSolver} and the request is retried with the clearance cookie and user agent.
 */
public class CloudflareKiller implements Interceptor {
  public CloudflareKiller() {}

  @Override
  public Response intercept(Interceptor.Chain chain) throws IOException {
    return CsGate.handle(chain, true);
  }

  /** Cookie and User-Agent headers for {@code url} once its site has been cleared, else empty. */
  public Map<String, String> getCookieHeaders(String url) {
    Map<String, String> h = new LinkedHashMap<>();
    try {
      CfWebSolver.Clearance c = CfWebSolver.cached(java.net.URI.create(url).getHost());
      if (c != null) {
        h.put("Cookie", c.cookieHeader());
        h.put("User-Agent", c.userAgent);
      }
    } catch (IllegalArgumentException ignored) {}
    return h;
  }
}
