package app.cosmistream;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Machine translation of English biographies and plot summaries into the app language, through Google Translate's
 * keyless web endpoint ({@code translate.googleapis.com}, client {@code gtx}). Only used when Settings → Sync &amp;
 * Ratings → Translate Biographies &amp; Plots is on (off by default): then only that public text is sent, nothing
 * about the user. Unofficial, so it can stop working; callers keep the English text then. Cached in memory;
 * blocking, never on the EDT. The Android app has the same (Translator.kt).
 */
final class Translator {
  static final String PREF = "meta.translateText";

  private static final Map<String, String> CACHE = new ConcurrentHashMap<>();
  private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6))
      .followRedirects(HttpClient.Redirect.NORMAL).build();
  /** Google's web endpoint takes about 5,000 characters per request; paragraphs go in chunks well under that. */
  private static final int CHUNK = 1800;

  private Translator() {}

  /** {@code text} (English) in {@code lang} (ISO 639-1), or null when it can't be translated right now. */
  static String translate(String text, String lang) {
    String l = MultiLangTitles.normalizeLang(lang);
    if (text == null || text.isBlank() || l.isEmpty() || l.equals("en")) return null;
    if (l.equals("zh")) l = "zh-CN";
    String key = l + "|" + text.hashCode() + "|" + text.length();
    String hit = CACHE.get(key);
    if (hit != null) return hit;
    StringBuilder out = new StringBuilder();
    for (String chunk : chunks(text.trim())) {
      String t = translateChunk(chunk, l);
      if (t == null) return null;
      if (out.length() > 0) out.append("\n\n");
      out.append(t.trim());
    }
    String result = out.toString();
    if (result.isBlank()) return null;
    CACHE.put(key, result);
    return result;
  }

  /** Paragraphs, packed into pieces of at most {@link #CHUNK} characters (a longer paragraph by sentences). */
  private static List<String> chunks(String text) {
    List<String> out = new ArrayList<>();
    StringBuilder cur = new StringBuilder();
    for (String para : text.split("\\n\\s*\\n")) {
      List<String> parts = para.length() <= CHUNK ? List.of(para) : List.of(para.split("(?<=[.!?])\\s+"));
      for (String p : parts) {
        if (cur.length() > 0 && cur.length() + p.length() + 2 > CHUNK) {
          out.add(cur.toString());
          cur.setLength(0);
        }
        if (cur.length() > 0) cur.append(parts.size() == 1 ? "\n\n" : " ");
        cur.append(p);
      }
    }
    if (cur.length() > 0) out.add(cur.toString());
    return out;
  }

  private static String translateChunk(String text, String lang) {
    try {
      String form = "client=gtx&sl=en&tl=" + URLEncoder.encode(lang, StandardCharsets.UTF_8) + "&dt=t&q="
          + URLEncoder.encode(text, StandardCharsets.UTF_8);
      HttpResponse<byte[]> r = HTTP.send(HttpRequest.newBuilder(URI.create("https://translate.googleapis.com/translate_a/single"))
              .timeout(Duration.ofSeconds(12))
              .header("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
              .header("User-Agent", "Mozilla/5.0")
              .POST(HttpRequest.BodyPublishers.ofString(form)).build(),
          HttpResponse.BodyHandlers.ofByteArray());
      if (r.statusCode() != 200 || r.body().length > 1024 * 1024) return null;
      // [[["translated part","original part",...], ...], ...]
      List<Object> root = Json.arr(Json.parse(new String(r.body(), StandardCharsets.UTF_8)));
      List<Object> segs = root == null || root.isEmpty() ? null : Json.arr(root.get(0));
      if (segs == null) return null;
      StringBuilder sb = new StringBuilder();
      for (Object seg : segs) {
        List<Object> s = Json.arr(seg);
        if (s != null && !s.isEmpty() && s.get(0) instanceof String part) sb.append(part);
      }
      return sb.length() == 0 ? null : sb.toString();
    } catch (java.io.IOException | Json.ParseException | RuntimeException e) {
      return null;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    }
  }
}
