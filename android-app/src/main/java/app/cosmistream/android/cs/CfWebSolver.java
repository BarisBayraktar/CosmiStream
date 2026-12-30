package app.cosmistream.android.cs;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.lang.ref.WeakReference;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Android counterpart of CloudStream's {@code CloudflareKiller} (phones and tablets only; off in CosmiStream TV): a challenged page is loaded in a WebView
 * (off screen first; shown in a dialog when the check needs a tap). Once Cloudflare sets
 * {@code cf_clearance}, that cookie and the WebView's user agent (the cookie is bound to it) are reused
 * for the site's requests. Clearances are cached until they expire; a site that could not be cleared is
 * not retried for a few minutes.
 */
public final class CfWebSolver {
  public static final class Clearance {
    public final String userAgent;
    public final Map<String, String> cookies;
    final long expiresAt;

    Clearance(String userAgent, Map<String, String> cookies, long expiresAt) {
      this.userAgent = userAgent;
      this.cookies = cookies;
      this.expiresAt = expiresAt;
    }

    public String cookieHeader() {
      StringBuilder sb = new StringBuilder();
      for (Map.Entry<String, String> e : cookies.entrySet()) {
        if (sb.length() > 0) sb.append("; ");
        sb.append(e.getKey()).append('=').append(e.getValue());
      }
      return sb.toString();
    }
  }

  private static final long AUTO_WAIT_MS = 12_000;
  private static final long TOTAL_WAIT_MS = 120_000;
  private static final long CLEARANCE_TTL_MS = 30 * 60_000L;
  private static final long FAILURE_BACKOFF_MS = 5 * 60_000L;

  private static final Map<String, Clearance> CACHE = new ConcurrentHashMap<>();
  private static final Map<String, Long> FAILED_UNTIL = new ConcurrentHashMap<>();
  private static final Handler MAIN = new Handler(Looper.getMainLooper());
  private static volatile WeakReference<Activity> activity = new WeakReference<>(null);
  private static volatile Context appContext;

  private static volatile java.util.function.Function<String, Clearance> remote;

  private CfWebSolver() {}

  /** In the isolated plugin process, which cannot show a WebView: the app solves the check instead. */
  static void useRemote(java.util.function.Function<String, Clearance> solver) {
    remote = solver;
  }

  /** The activity whose window may show the check dialog (call from onResume). */
  public static void attach(Activity a) {
    activity = new WeakReference<>(a);
    appContext = a == null ? appContext : a.getApplicationContext();
  }

  public static void detach(Activity a) {
    Activity cur = activity.get();
    if (cur == null || cur == a) activity = new WeakReference<>(null);
  }

  public static Clearance cached(String host) {
    if (host == null) return null;
    String h = host.toLowerCase(Locale.ROOT);
    long now = System.currentTimeMillis();
    for (Map.Entry<String, Clearance> e : CACHE.entrySet()) {
      if ((h.equals(e.getKey()) || h.endsWith("." + e.getKey())) && e.getValue().expiresAt > now) return e.getValue();
    }
    return null;
  }

  public static boolean isChallenge(int status, String server, String cfMitigated, String bodyStart) {
    if (status != 403 && status != 503 && status != 429) return false;
    if (cfMitigated != null && cfMitigated.toLowerCase(Locale.ROOT).contains("challenge")) return true;
    boolean cf = server != null && server.toLowerCase(Locale.ROOT).contains("cloudflare");
    String b = bodyStart == null ? "" : bodyStart.toLowerCase(Locale.ROOT);
    return cf && (b.contains("challenge-platform") || b.contains("cf-turnstile") || b.contains("just a moment")
        || b.contains("cf_chl_") || b.contains("verify you are human") || b.contains("attention required"));
  }

  /** Blocking (never call on the main thread): clears {@code url}'s site or returns null. */
  public static Clearance solve(String url) {
    if (Looper.myLooper() == Looper.getMainLooper()) return null;
    // CosmiStream TV: no Cloudflare check at all. Each one loaded a full Chromium page (and could pop up a dialog
    // with it), which a TV box's CPU and memory pay for on every details screen; such a CloudStream source is
    // skipped there instead, as if the site were down.
    if (app.cosmistream.android.BuildConfig.TV_BUILD) return null;
    String host;
    try {
      URI parsed = URI.create(url);
      String scheme = parsed.getScheme();
      if (scheme == null || !"https".equalsIgnoreCase(scheme)) return null;
      host = parsed.getHost();
    } catch (IllegalArgumentException e) {
      return null;
    }
    if (host == null || (appContext == null && remote == null)) return null;
    host = host.toLowerCase(Locale.ROOT);
    Clearance have = cached(host);
    if (have != null) return have;
    Long until = FAILED_UNTIL.get(host);
    if (until != null && until > System.currentTimeMillis()) return null;
    synchronized (CfWebSolver.class) {
      have = cached(host);
      if (have != null) return have;
      Long lockedUntil = FAILED_UNTIL.get(host);
      if (lockedUntil != null && lockedUntil > System.currentTimeMillis()) return null;
      java.util.function.Function<String, Clearance> r = remote;
      Clearance c = r != null ? r.apply(url) : run(url, host);
      if (c == null) {
        FAILED_UNTIL.put(host, System.currentTimeMillis() + FAILURE_BACKOFF_MS);
        return null;
      }
      FAILED_UNTIL.remove(host);
      CACHE.put(host.replaceFirst("^www\\.", ""), c);
      return c;
    }
  }

  @SuppressLint("SetJavaScriptEnabled")
  private static Clearance run(String url, String host) {
    final WebView[] web = {null};
    final AlertDialog[] dialog = {null};
    final String[] ua = {null};
    final AtomicBoolean dismissed = new AtomicBoolean(false);
    final AtomicBoolean finished = new AtomicBoolean(false);
    final String baseHost = host.replaceFirst("^www\\.", "");
    CountDownLatch started = new CountDownLatch(1);
    MAIN.post(() -> {
      try {
        if (finished.get()) return;
        Activity a = activity.get();
        Context ctx = (a != null && !a.isFinishing() && !a.isDestroyed()) ? a : appContext;
        if (ctx == null) return;
        WebView w = new WebView(ctx);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        ua[0] = s.getUserAgentString();
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
        w.setWebViewClient(new WebViewClient() {
          @Override
          public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            if (request == null || request.getUrl() == null) return true;
            String sc = request.getUrl().getScheme();
            String h = request.getUrl().getHost();
            if (!"https".equalsIgnoreCase(sc) || h == null) return true;
            String hl = h.toLowerCase(Locale.ROOT);
            boolean allowed = hl.equals(baseHost) || hl.endsWith("." + baseHost)
                || hl.equals("challenges.cloudflare.com") || hl.endsWith(".cloudflare.com");
            return !allowed;
          }
        });
        w.loadUrl(url);
        web[0] = w;
      } catch (Throwable ignored) {
        // No WebView provider on this device.
      } finally {
        started.countDown();
      }
    });
    try {
      if (!started.await(10, TimeUnit.SECONDS) || web[0] == null) {
        finished.set(true);
        return null;
      }
      long start = System.currentTimeMillis();
      boolean shown = false;
      while (System.currentTimeMillis() - start < TOTAL_WAIT_MS) {
        Map<String, String> jar = cookiesFor(url);
        if (jar.containsKey("cf_clearance")) {
          Map<String, String> cfOnly = new LinkedHashMap<>();
          cfOnly.put("cf_clearance", jar.get("cf_clearance"));
          return new Clearance(ua[0] == null ? WebSettings.getDefaultUserAgent(appContext) : ua[0], cfOnly,
              System.currentTimeMillis() + CLEARANCE_TTL_MS);
        }
        if (!shown && System.currentTimeMillis() - start > AUTO_WAIT_MS) {
          shown = true;
          MAIN.post(() -> {
            if (finished.get()) return;
            Activity a = activity.get();
            if (a == null || a.isFinishing() || a.isDestroyed() || web[0] == null) {
              dismissed.set(true);
              return;
            }
            try {
              if (web[0].getParent() instanceof ViewGroup) ((ViewGroup) web[0].getParent()).removeView(web[0]);
              AlertDialog d = new AlertDialog.Builder(a)
                  .setTitle("Quick check for " + host)
                  .setMessage("Complete the check below so this CloudStream source can load.")
                  .setView(web[0])
                  .setNegativeButton("Cancel", null)
                  .create();
              d.setOnDismissListener(di -> dismissed.set(true));
              d.show();
              dialog[0] = d;
            } catch (Throwable ignored) {
              dismissed.set(true);
            }
          });
        }
        if (dismissed.get()) return null;
        Thread.sleep(700);
      }
      return null;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    } finally {
      finished.set(true);
      MAIN.post(() -> {
        try {
          if (dialog[0] != null && dialog[0].isShowing()) dialog[0].dismiss();
          if (web[0] != null) {
            web[0].stopLoading();
            web[0].destroy();
          }
        } catch (Throwable ignored) {}
      });
    }
  }

  private static Map<String, String> cookiesFor(String url) {
    Map<String, String> out = new LinkedHashMap<>();
    String all = CookieManager.getInstance().getCookie(url);
    if (all == null) return out;
    for (String part : all.split(";")) {
      int eq = part.indexOf('=');
      if (eq > 0) out.put(part.substring(0, eq).trim(), part.substring(eq + 1).trim());
    }
    return out;
  }
}
