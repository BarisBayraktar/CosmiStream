package app.cosmistream;

import java.awt.Color;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * <a href="https://sponsor.ajay.app">SponsorBlock</a> segments (community-submitted sponsor / intro / outro / ...
 * ranges) through the privacy-preserving hash-prefix API: only the first four hex digits of SHA-256(videoId) are
 * sent, and the matching video is picked locally. Blocking; call off the EDT.
 */
final class SponsorBlock {
  static final String API = "https://sponsor.ajay.app/api/skipSegments/";

  /** Category id, label, default mode, colour (SponsorBlock's own palette). */
  record Category(String id, String label, String defaultMode, Color color) {}

  static final List<Category> CATEGORIES = List.of(
      new Category("sponsor", "Sponsor", "skip", new Color(0, 212, 0)),
      new Category("selfpromo", "Self-promotion", "skip", new Color(255, 255, 0)),
      new Category("interaction", "Interaction reminder", "skip", new Color(204, 0, 255)),
      new Category("intro", "Intro", "button", new Color(0, 255, 255)),
      new Category("outro", "Endcards / credits", "button", new Color(2, 2, 237)),
      new Category("preview", "Preview / recap", "button", new Color(0, 143, 214)),
      new Category("music_offtopic", "Non-music section", "button", new Color(255, 153, 0)),
      new Category("filler", "Filler tangent", "off", new Color(115, 0, 255)));

  static final String[] MODES = {"skip", "button", "off"};

  private SponsorBlock() {}

  static boolean enabled(Properties prefs) { return !"false".equalsIgnoreCase(prefs.getProperty("sb.enabled", "true")); }

  static String mode(Properties prefs, Category c) {
    String m = prefs.getProperty("sb." + c.id(), c.defaultMode());
    return m.equals("skip") || m.equals("button") || m.equals("off") ? m : c.defaultMode();
  }

  static String hashPrefix(String videoId) {
    try {
      byte[] d = MessageDigest.getInstance("SHA-256").digest(videoId.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(d).substring(0, 4);
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException(ex);
    }
  }

  /** Segments of {@code videoId} in the categories that aren't off (empty when there are none). */
  static List<PlayerOverlay.SkipSegment> segments(String videoId, Properties prefs) throws IOException {
    if (!enabled(prefs) || videoId == null || !YouTube.VIDEO_ID.matcher(videoId).matches()) return List.of();
    List<String> cats = new ArrayList<>();
    for (Category c : CATEGORIES) if (!"off".equals(mode(prefs, c))) cats.add(c.id());
    if (cats.isEmpty()) return List.of();
    String url = API + hashPrefix(videoId) + "?categories=" + YouTube.enc(Json.write(new ArrayList<Object>(cats)))
        + "&actionTypes=" + YouTube.enc("[\"skip\",\"mute\"]");
    byte[] body;
    try {
      body = StremioAddons.fetchBytes(url, "application/json", 2 * 1024 * 1024);
    } catch (IOException ex) {
      if (ex.getMessage() != null && ex.getMessage().contains("HTTP 404")) return List.of(); // no segments
      throw ex;
    }
    return parse(new String(body, StandardCharsets.UTF_8), videoId, prefs);
  }

  static List<PlayerOverlay.SkipSegment> parse(String json, String videoId, Properties prefs) throws IOException {
    List<Object> arr;
    try {
      arr = Json.arr(Json.parse(json, 2 * 1024 * 1024));
    } catch (Json.ParseException ex) {
      throw new IOException("Invalid SponsorBlock answer");
    }
    List<PlayerOverlay.SkipSegment> out = new ArrayList<>();
    if (arr == null) return out;
    for (Object o : arr) {
      Map<String, Object> v = Json.obj(o);
      if (v == null || !videoId.equals(Json.str(v, "videoID"))) continue;
      List<Object> segs = Json.arr(v.get("segments"));
      if (segs == null) continue;
      for (Object so : segs) {
        Map<String, Object> s = Json.obj(so);
        List<Object> range = Json.arr(s == null ? null : s.get("segment"));
        String cat = Json.str(s, "category");
        if (range == null || range.size() != 2 || cat == null) continue;
        Category c = null;
        for (Category k : CATEGORIES) if (k.id().equals(cat)) c = k;
        if (c == null) continue;
        String mode = mode(prefs, c);
        if ("off".equals(mode)) continue;
        double a = range.get(0) instanceof Number n ? n.doubleValue() : -1;
        double b = range.get(1) instanceof Number n ? n.doubleValue() : -1;
        if (a < 0 || b <= a + 0.5) continue;
        out.add(new PlayerOverlay.SkipSegment(a, b, cat, c.label(), c.color(), "skip".equals(mode)));
      }
    }
    out.sort((x, y) -> Double.compare(x.start(), y.start()));
    return out;
  }
}
