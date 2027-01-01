package app.cosmistream;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Automatic OS/device language recognition and UI localization for CosmiStream Desktop.
 *
 * Defaults to {@code "auto"} (detects the system locale via {@link Locale#getDefault()}) and also
 * resolves the default BCP-47 metadata language tag (e.g. {@code tr-TR}, {@code de-DE}) so the app
 * matches the user's device language out of the box.
 */
final class I18n {
  static final String PREF_KEY = "ui.language";
  static final String AUTO = "auto";

  record Language(String code, String nativeName, String metadataTag) {}

  static final List<Language> SUPPORTED = List.of(
      new Language("en", "English", "en-US"),
      new Language("tr", "Türkçe", "tr-TR"),
      new Language("de", "Deutsch", "de-DE"),
      new Language("es", "Español", "es-ES"),
      new Language("fr", "Français", "fr-FR"),
      new Language("it", "Italiano", "it-IT"),
      new Language("pt", "Português", "pt-BR"),
      new Language("ru", "Русский", "ru-RU"),
      new Language("nl", "Nederlands", "nl-NL"),
      new Language("pl", "Polski", "pl-PL"),
      new Language("ja", "日本語", "ja-JP"),
      new Language("ko", "한국어", "ko-KR"),
      new Language("zh", "中文", "zh-CN"),
      new Language("ar", "العربية", "ar-SA")
  );

  private static volatile String prefCode = AUTO;
  private static volatile String currentCode = resolveLanguageCode(Locale.getDefault());

  /** The app language's locale (case rules: Turkish "i" → "İ"). */
  static Locale locale() { return Locale.forLanguageTag(currentCode); }

  private static Locale dateLocale() { return Locale.forLanguageTag(languageByCode(currentCode).metadataTag()); }

  /** "Ocak", "January": a month on its own, starting with a capital as a heading does. */
  static String month(java.time.Month m, java.time.format.TextStyle style) { return heading(m.getDisplayName(style, locale())); }

  static String weekday(java.time.DayOfWeek d) { return heading(d.getDisplayName(java.time.format.TextStyle.FULL_STANDALONE, locale())); }

  private static String heading(String s) { return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(locale()) + s.substring(1); }

  /** "Thursday, January 14" the app language's way ("Perşembe, 14 Ocak"). */
  static String dayAndMonth(java.time.LocalDate d) {
    String pattern = switch (currentCode) {
      case "en" -> "EEEE, MMMM d";
      case "ja", "zh" -> "M月d日 EEEE";
      case "ko" -> "M월 d일 EEEE";
      case "de" -> "EEEE, d. MMMM";
      case "es", "pt" -> "EEEE, d 'de' MMMM";
      case "tr" -> "d MMMM EEEE";
      default -> "EEEE, d MMMM";
    };
    return heading(d.format(java.time.format.DateTimeFormatter.ofPattern(pattern, locale())));
  }

  /** A date the app language's way: "31 Tem 2006" in Turkish, "Jul 31, 2006" in English. */
  static String date(java.time.LocalDate d) {
    if (isEnglish()) return d.format(java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH));
    return java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(dateLocale()).format(d);
  }

  /** As {@link #date}, with the time: "31 Tem 2006 20:15". */
  static String dateTime(java.time.LocalDateTime t) {
    return date(t.toLocalDate()) + " " + t.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT));
  }

  private static final java.util.regex.Pattern GENERIC_EPISODE =
      java.util.regex.Pattern.compile("Episode #?\\d+(?:\\.\\d+)?", java.util.regex.Pattern.CASE_INSENSITIVE);

  /** An episode's name; without one of its own ("", "Episode 3", IMDb's "Episode #1.3") "Bölüm 3" in the app language. */
  static String episodeTitle(int number, String title) {
    boolean generic = title == null || title.isBlank() || GENERIC_EPISODE.matcher(title.trim()).matches();
    return generic ? t("Episode %d").formatted(number) : title;
  }

  private I18n() {}

  static void init(Properties prefs) {
    String saved = prefs == null ? AUTO : prefs.getProperty(PREF_KEY, AUTO);
    applyPref(saved, Locale.getDefault());
  }

  static void applyPref(String saved, Locale device) {
    prefCode = (saved == null || saved.isBlank()) ? AUTO : saved.trim().toLowerCase(Locale.ROOT);
    currentCode = resolveEffectiveCode(prefCode, device == null ? Locale.getDefault() : device);
    DISPLAY_CACHE.clear();
    UiTranslator.applyDefaults();
  }

  /** Languages that write decimals with a comma (23,4); the others keep the dot. Digits stay Latin everywhere. */
  private static final java.util.Set<String> COMMA_DECIMALS = java.util.Set.of("tr", "de", "es", "fr", "it", "pt", "ru", "nl", "pl");

  /** {@code v} with {@code decimals} digits after the app language's separator: 23,4 in Turkish, 23.4 in English. */
  static String num(double v, int decimals) {
    String s = String.format(Locale.US, "%." + decimals + "f", v);
    return COMMA_DECIMALS.contains(currentCode) ? s.replace('.', ',') : s;
  }

  /** A decimal from a source ("7.5", an IMDb rating) with the app language's separator. */
  static String decimal(String s) {
    if (s == null) return null;
    String t = s.trim();
    return COMMA_DECIMALS.contains(currentCode) && t.matches("\\d+\\.\\d+") ? t.replace('.', ',') : s;
  }

  /** Sizes in free text ("💾 47.05 GB") with the app language's separator. */
  private static final java.util.regex.Pattern SIZE_IN_TEXT =
      java.util.regex.Pattern.compile("(?<![\\d.,])(\\d+\\.\\d+)(\\s?(?:GB|MB|KB|GiB|MiB|KiB|TB)\\b)");

  /** {@code text} with every "47.05 GB" style size written with the app language's separator. */
  static String sizesIn(String text) {
    if (text == null || !COMMA_DECIMALS.contains(currentCode)) return text;
    return SIZE_IN_TEXT.matcher(text).replaceAll(m -> m.group(1).replace('.', ',') + java.util.regex.Matcher.quoteReplacement(m.group(2)));
  }

  // ---- runtimes ------------------------------------------------------------------------------------------------

  /** Hours and minutes units per language: {hours + minutes, minutes only}. */
  private static final Map<String, String[]> RUNTIME = Map.ofEntries(
      Map.entry("en", new String[]{"%dh %dm", "%dm"}),
      Map.entry("tr", new String[]{"%d sa %d dk", "%d dk"}),
      Map.entry("de", new String[]{"%d Std. %d Min.", "%d Min."}),
      Map.entry("es", new String[]{"%d h %d min", "%d min"}),
      Map.entry("fr", new String[]{"%d h %d min", "%d min"}),
      Map.entry("it", new String[]{"%d h %d min", "%d min"}),
      Map.entry("pt", new String[]{"%d h %d min", "%d min"}),
      Map.entry("ru", new String[]{"%d ч %d мин", "%d мин"}),
      Map.entry("nl", new String[]{"%d u %d min", "%d min"}),
      Map.entry("pl", new String[]{"%d godz. %d min", "%d min"}),
      Map.entry("ja", new String[]{"%d時間%d分", "%d分"}),
      Map.entry("ko", new String[]{"%d시간 %d분", "%d분"}),
      Map.entry("zh", new String[]{"%d小时%d分钟", "%d分钟"}),
      Map.entry("ar", new String[]{"%d س %d د", "%d د"}));

  /** {@code minutes} as "2h 47m" in the app language ("2 sa 47 dk" in Turkish); "" for none. */
  static String runtime(int minutes) {
    if (minutes <= 0) return "";
    String[] f = RUNTIME.getOrDefault(currentCode, RUNTIME.get("en"));
    if (minutes < 60) return String.format(Locale.ROOT, f[1], minutes);
    String full = String.format(Locale.ROOT, f[0], minutes / 60, minutes % 60);
    // Whole hours: "2 sa", not "2 sa 0 dk" (the hours part of the format, up to the minutes number).
    if (minutes % 60 == 0) return full.substring(0, full.lastIndexOf(String.valueOf(0))).trim();
    return full;
  }

  private static final java.util.regex.Pattern RUNTIME_H = java.util.regex.Pattern.compile("(\\d+)\\s*h");
  private static final java.util.regex.Pattern RUNTIME_M = java.util.regex.Pattern.compile("(\\d+)\\s*m");

  /** A runtime from metadata ("2h 47m", "167 min") in the app language; unknown text as is. */
  static String runtime(String raw) {
    if (raw == null || raw.isBlank()) return "";
    String l = raw.trim().toLowerCase(Locale.ROOT);
    java.util.regex.Matcher h = RUNTIME_H.matcher(l), m = RUNTIME_M.matcher(l);
    int mins = (h.find() ? Integer.parseInt(h.group(1)) * 60 : 0) + (m.find() ? Integer.parseInt(m.group(1)) : 0);
    if (mins == 0 && l.matches("\\d+")) mins = Integer.parseInt(l);
    return mins > 0 ? runtime(mins) : raw.trim();
  }

  // ---- genres -------------------------------------------------------------------------------------------------

  /** language -> (lowercase English genre / TMDB department -> translation), from /i18n/genres.tsv. */
  private static final Map<String, Map<String, String>> GENRES = loadGenres();

  private static Map<String, Map<String, String>> loadGenres() {
    Map<String, Map<String, String>> out = new java.util.HashMap<>();
    java.io.InputStream in = I18n.class.getResourceAsStream("/i18n/genres.tsv");
    if (in == null) return out;
    try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8))) {
      String header = r.readLine();
      if (header == null) return out;
      String[] cols = header.replaceFirst("^#", "").split("\t");
      String[] codes = new String[cols.length];
      for (int i = 1; i < cols.length; i++) {
        codes[i] = cols[i].trim().split(" ")[0];
        out.put(codes[i], new java.util.HashMap<>());
      }
      String line;
      while ((line = r.readLine()) != null) {
        if (line.isBlank() || line.startsWith("#")) continue;
        String[] c = line.split("\t");
        String en = c[0].trim().toLowerCase(Locale.ROOT);
        for (int i = 1; i < c.length && i < codes.length; i++) {
          if (!c[i].isBlank()) out.get(codes[i]).put(en, c[i].trim());
        }
      }
    } catch (java.io.IOException ignored) {
      // genres stay in English
    }
    return out;
  }

  /** A genre ("Drama", "Sci-Fi & Fantasy", "science-fiction") in the app language; as is otherwise. */
  static String genre(String name) {
    if (name == null || name.isBlank() || "en".equals(currentCode)) return name;
    Map<String, String> table = GENRES.get(currentCode);
    if (table == null) return name;
    String key = name.trim().toLowerCase(Locale.ROOT);
    String v = table.get(key);
    if (v == null) v = table.get(key.replace('-', ' '));
    return v == null ? name : v;
  }

  static List<String> genres(List<String> names) {
    List<String> out = new java.util.ArrayList<>(names.size());
    for (String n : names) out.add(genre(n));
    return out;
  }

  /** "Action, Drama" / "Action / Drama" as one line in the app language, joined with {@code sep}. */
  static String genreList(String joined, String sep) {
    if (joined == null || joined.isBlank()) return joined;
    return String.join(sep, genres(List.of(joined.trim().split("\\s*[,/\u2022|]\\s*"))));
  }

  static boolean isEnglish() { return "en".equals(currentCode) || !TABLES.containsKey(currentCode); }

  static String currentCode() { return currentCode; }
  static String prefCode() { return prefCode; }

  static String resolveLanguageCode(Locale locale) {
    if (locale == null) return "en";
    String lang = locale.getLanguage().toLowerCase(Locale.ROOT);
    for (Language l : SUPPORTED) if (l.code().equals(lang)) return l.code();
    return "en";
  }

  static String resolveEffectiveCode(String saved, Locale device) {
    String clean = saved == null ? "" : saved.trim().toLowerCase(Locale.ROOT);
    if (clean.isEmpty() || AUTO.equals(clean)) return resolveLanguageCode(device);
    String base = clean.split("[-_]")[0];
    for (Language l : SUPPORTED) if (l.code().equals(base)) return l.code();
    return resolveLanguageCode(device);
  }

  static String defaultMetadataLanguage() {
    return defaultMetadataLanguage(Locale.getDefault());
  }

  static String defaultMetadataLanguage(Locale device) {
    String lang = resolveLanguageCode(device);
    String country = device == null ? "" : device.getCountry().toUpperCase(Locale.ROOT);
    if (country.length() == 2) {
      String exact = lang + "-" + country;
      for (Language l : SUPPORTED) if (l.metadataTag().equals(exact)) return exact;
    }
    for (Language l : SUPPORTED) if (l.code().equals(lang)) return l.metadataTag();
    return "en-US";
  }

  static Language languageByCode(String code) {
    for (Language l : SUPPORTED) if (l.code().equals(code)) return l;
    return SUPPORTED.get(0);
  }

  static String[] languageChoices() {
    String[] out = new String[SUPPORTED.size() + 1];
    Language det = languageByCode(resolveLanguageCode(Locale.getDefault()));
    out[0] = t("System default") + " (" + det.nativeName() + ")";
    for (int i = 0; i < SUPPORTED.size(); i++) out[i + 1] = SUPPORTED.get(i).nativeName();
    return out;
  }

  static String currentChoiceLabel() {
    if (AUTO.equals(prefCode)) {
      Language det = languageByCode(resolveLanguageCode(Locale.getDefault()));
      return t("System default") + " (" + det.nativeName() + ")";
    }
    return languageByCode(currentCode).nativeName();
  }

  static String codeForChoiceLabel(String label) {
    if (label == null || label.startsWith(t("System default"))) return AUTO;
    for (Language l : SUPPORTED) if (l.nativeName().equals(label)) return l.code();
    return AUTO;
  }

  static String t(String english) {
    if (english == null || english.isEmpty() || "en".equals(currentCode)) return english;
    Map<String, String> table = TABLES.get(currentCode);
    if (table == null) return english;
    return table.getOrDefault(english, english);
  }

  // ---------------------------------------------------------------- display translation

  private static final Map<String, String> DISPLAY_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
  private static final Map<String, List<Template>> TEMPLATES = new java.util.concurrent.ConcurrentHashMap<>();
  private static final java.util.regex.Pattern LETTER = java.util.regex.Pattern.compile("\\p{L}");
  private static final java.util.regex.Pattern HTML_TEXT = java.util.regex.Pattern.compile(">([^<>]+)<");
  /** printf-style placeholders: %s, %d, %.1f, %1$s… */
  private static final java.util.regex.Pattern PLACEHOLDER = java.util.regex.Pattern.compile("%(?:(\\d+)\\$)?[-#+ 0,(]*\\d*(?:\\.\\d+)?([sdf])");

  /** A key with placeholders compiled to a regex; {@code args[i]} is the capture group of the i-th value placeholder. */
  private record Template(java.util.regex.Pattern pattern, String value, int literalLength) {}

  /**
   * Translation for text already on screen (labels, buttons, tooltips). Unlike {@link #t}, it also handles
   * surrounding whitespace, filled-in templates ({@code "3 found"} via the key {@code "%d found"}) and the
   * text nodes of {@code <html>} strings. Returns {@code text} unchanged when nothing matches.
   */
  static String display(String text) {
    if (text == null || text.isEmpty() || isEnglish() || !LETTER.matcher(text).find()) return text;
    String hit = DISPLAY_CACHE.get(text);
    if (hit != null) return hit;
    String out = computeDisplay(text);
    if (DISPLAY_CACHE.size() > 20_000) DISPLAY_CACHE.clear();
    DISPLAY_CACHE.put(text, out);
    return out;
  }

  private static String computeDisplay(String text) {
    Map<String, String> table = TABLES.get(currentCode);
    String exact = table.get(text);
    if (exact != null) return exact;
    if (text.regionMatches(true, 0, "<html>", 0, 6)) {
      java.util.regex.Matcher m = HTML_TEXT.matcher(text);
      StringBuilder sb = new StringBuilder();
      while (m.find()) {
        String node = m.group(1);
        m.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(">" + translateTrimmed(node, table) + "<"));
      }
      m.appendTail(sb);
      return sb.toString();
    }
    return translateTrimmed(text, table);
  }

  /** Looks up the trimmed core of {@code s} (exact, then templates) and keeps its surrounding whitespace. */
  private static String translateTrimmed(String s, Map<String, String> table) {
    int a = 0, b = s.length();
    while (a < b && Character.isWhitespace(s.charAt(a))) a++;
    while (b > a && Character.isWhitespace(s.charAt(b - 1))) b--;
    if (a == b) return s;
    String core = s.substring(a, b);
    String tr = table.get(core);
    if (tr == null) tr = fillTemplate(core);
    return tr == null ? s : s.substring(0, a) + tr + s.substring(b);
  }

  private static String fillTemplate(String core) {
    if (!LETTER.matcher(core).find()) return null;
    for (Template tp : TEMPLATES.computeIfAbsent(currentCode, I18n::compileTemplates)) {
      java.util.regex.Matcher m = tp.pattern().matcher(core);
      if (!m.matches()) continue;
      java.util.regex.Matcher v = PLACEHOLDER.matcher(tp.value().replace("%%", "\u0000"));
      StringBuilder sb = new StringBuilder();
      int seq = 0;
      while (v.find()) {
        int idx = v.group(1) != null ? Integer.parseInt(v.group(1)) : ++seq;
        String arg = idx >= 1 && idx <= m.groupCount() ? m.group(idx) : "";
        v.appendReplacement(sb, java.util.regex.Matcher.quoteReplacement(arg));
      }
      v.appendTail(sb);
      return sb.toString().replace("\u0000", "%");
    }
    return null;
  }

  /** Keys containing placeholders, as anchored regexes; longest literal text first so specific keys win. */
  private static List<Template> compileTemplates(String code) {
    List<Template> out = new java.util.ArrayList<>();
    Map<String, String> table = TABLES.get(code);
    if (table == null) return out;
    for (Map.Entry<String, String> e : table.entrySet()) {
      String key = e.getKey();
      if (key.indexOf('%') < 0) continue;
      java.util.regex.Matcher m = PLACEHOLDER.matcher(key);
      StringBuilder rx = new StringBuilder();
      StringBuilder literal = new StringBuilder();
      int last = 0, seq = 0, groups = 0;
      int[] groupOfArg = new int[16];
      boolean ok = true;
      while (m.find()) {
        String lit = key.substring(last, m.start()).replace("%%", "%");
        rx.append(java.util.regex.Pattern.quote(lit));
        literal.append(lit);
        int idx = m.group(1) != null ? Integer.parseInt(m.group(1)) : ++seq;
        if (idx < 1 || idx >= groupOfArg.length) { ok = false; break; }
        groupOfArg[idx] = ++groups;
        rx.append(switch (m.group(2)) {
          case "d" -> "(-?[\\d.,]+)";
          case "f" -> "(-?[\\d.,]+)";
          default -> "(.+?)";
        });
        last = m.end();
      }
      if (!ok || groups == 0) continue;
      String tail = key.substring(last).replace("%%", "%");
      rx.append(java.util.regex.Pattern.quote(tail));
      literal.append(tail);
      if (!LETTER.matcher(literal).find()) continue; // "%s" alone would match everything
      // Re-number the value's placeholders to capture groups (keys are matched left to right).
      String value = e.getValue();
      java.util.regex.Matcher vm = PLACEHOLDER.matcher(value.replace("%%", "\u0000"));
      StringBuilder vb = new StringBuilder();
      int vseq = 0;
      while (vm.find()) {
        int idx = vm.group(1) != null ? Integer.parseInt(vm.group(1)) : ++vseq;
        int g = idx >= 1 && idx < groupOfArg.length ? groupOfArg[idx] : 0;
        vm.appendReplacement(vb, java.util.regex.Matcher.quoteReplacement("%" + g + "$s"));
      }
      vm.appendTail(vb);
      out.add(new Template(java.util.regex.Pattern.compile(rx.toString(), java.util.regex.Pattern.DOTALL),
          vb.toString().replace("\u0000", "%%"), literal.length()));
    }
    out.sort((x, y) -> Integer.compare(y.literalLength(), x.literalLength()));
    return out;
  }

  /** Extra entries from {@code /i18n/<code>.tsv} ("english TAB translation", \n \t \\ escaped); code tables win. */
  private static void mergeResource(Map<String, Map<String, String>> all, String code) {
    java.io.InputStream in = I18n.class.getResourceAsStream("/i18n/" + code + ".tsv");
    if (in == null) return;
    Map<String, String> table = all.computeIfAbsent(code, k -> new LinkedHashMap<>());
    try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8))) {
      String line;
      while ((line = r.readLine()) != null) {
        if (line.isEmpty() || line.startsWith("#")) continue;
        int tab = line.indexOf('\t');
        if (tab <= 0) continue;
        table.putIfAbsent(unescapeTsv(line.substring(0, tab)), unescapeTsv(line.substring(tab + 1)));
      }
    } catch (java.io.IOException ignored) {
      // Missing extras only mean more English text.
    }
  }

  private static String unescapeTsv(String s) {
    if (s.indexOf('\\') < 0) return s;
    StringBuilder b = new StringBuilder(s.length());
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '\\' && i + 1 < s.length()) {
        char n = s.charAt(++i);
        b.append(n == 'n' ? '\n' : n == 't' ? '\t' : n);
      } else {
        b.append(c);
      }
    }
    return b.toString();
  }

  private static Map<String, String> mapOf(String... kv) {
    Map<String, String> m = new LinkedHashMap<>();
    for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
    return m;
  }

  private static final Map<String, Map<String, String>> TABLES = buildTables();

  private static Map<String, Map<String, String>> buildTables() {
    Map<String, Map<String, String>> all = new LinkedHashMap<>();
    all.put("tr", mapOf(
        "Home", "Ana Sayfa",
        "Cast", "Oyuncular",
        "Trailers", "Fragmanlar",
        "Trailer", "Fragman",
        "Teaser", "Tanıtım",
        "Clip", "Klip",
        "Featurette", "Özel Video",
        "Behind the Scenes", "Kamera Arkası",
        "Opening Credits", "Açılış Jeneriği",
        "Bloopers", "Çekim Hataları",
        "Recap", "Özet",
        "Filmography", "Filmografi",
        "Biography", "Biyografi",
        "Born", "Doğum",
        "Died", "Vefat",
        "Website", "Web Sitesi",
        "Show More", "Daha Fazla",
        "Show Less", "Daha Az",
        "No biography available.", "Biyografi bulunmuyor.",
        "Loading biography and filmography\u2026", "Biyografi ve filmografi yükleniyor\u2026",
        "Discover", "Keşfet",
        "Live TV", "Canlı TV",
        "YouTube", "YouTube",
        "Documentaries", "Belgeseller",
        "Cartoons", "Çizgi Filmler",
        "Free documentaries from IHavenoTV · plays in CosmiStream", "IHavenoTV'den ücretsiz belgeseller · CosmiStream'de oynar",
        "Classic cartoons from SuperCartoons · plays in CosmiStream", "SuperCartoons'tan klasik çizgi filmler · CosmiStream'de oynar",
        "Search documentaries", "Belgesel ara",
        "Search cartoons", "Çizgi film ara",
        "Latest", "En yeniler",
        "Newest", "En yeniler",
        "Recommended", "Önerilenler",
        "Characters", "Karakterler",
        "Series", "Dizi",
        "Load more", "Daha fazla yükle",
        "Open series", "Diziyi aç",
        "Open in browser", "Tarayıcıda aç",
        "Browse in app", "Uygulamada göz at",
        "Plays in CosmiStream", "CosmiStream'de oynar",
        "Preparing stream…", "Yayın hazırlanıyor…",
        "Couldn't play", "Oynatılamadı",
        "Couldn't load this page:", "Bu sayfa yüklenemedi:",
        "Couldn't load more:", "Daha fazlası yüklenemedi:",
        "Add to Library", "Kütüphaneye ekle",
        "Remove from Library", "Kütüphaneden kaldır",
        "Added to Library", "Kütüphaneye eklendi",
        "Removed from Library", "Kütüphaneden kaldırıldı",
        "Remove from history", "Geçmişten kaldır",
        "Sources", "Kaynaklar",
        "Ready to Install", "Kuruluma Hazır",
        "Install & Restart", "Kur ve Yeniden Başlat",
        "CosmiStream closes, installs the update and starts again by itself.", "CosmiStream kapanır, güncellemeyi kurar ve kendiliğinden yeniden başlar.",
        "Windows Backend", "Windows altyapısı",
        "macOS Backend", "macOS altyapısı",
        "Bundled mpv: gpu-next on Direct3D 11, HDR when Windows HDR is on, named-pipe IPC", "Paketli mpv: Direct3D 11 üzerinde gpu-next, Windows HDR açıkken HDR, adlandırılmış kanal IPC",
        "mpv from Homebrew / MacPorts: gpu-next, HDR (EDR) on HDR displays, own window, IPC socket", "Homebrew / MacPorts mpv: gpu-next, HDR ekranlarda HDR (EDR), ayrı pencere, IPC soketi",
        "What's new", "Yenilikler",
        "Signed and verified before installing", "Kurulmadan önce imzası doğrulanır",
        "Inside CosmiStream", "CosmiStream içinde",
        "Play inside the CosmiStream window, or in mpv's own window (the CosmiStream controls work as a remote)", "CosmiStream penceresinde veya mpv'nin kendi penceresinde oynat (CosmiStream denetimleri kumanda gibi çalışır)",
        "On macOS mpv plays in its own window; the CosmiStream controls work as a remote", "macOS'ta mpv kendi penceresinde oynatır; CosmiStream denetimleri kumanda gibi çalışır",
        "Remote & Controller Navigation", "Kumanda ve oyun kolu ile gezinme",
        "Arrow keys move a focus ring, Enter opens, Esc goes back (TV remotes, game controllers, air remotes). Auto: in TV mode", "Ok tuşları odak çerçevesini taşır, Enter açar, Esc geri gider (TV kumandası, oyun kolu, hava kumandası). Otomatik: TV modunda",
        "TV Mode on Plasma Bigscreen", "Plasma Bigscreen'de TV modu",
        "Start in the 10-foot TV UI, fullscreen, when running in Plasma Bigscreen", "Plasma Bigscreen'de çalışırken TV arayüzünde ve tam ekran başla",
        "CosmiStream Libre is updated by your distribution (e.g. guix pull && guix upgrade)", "CosmiStream Libre dağıtımınız tarafından güncellenir (ör. guix pull && guix upgrade)",
        "Custom VapourSynth (GNU/Linux)", "Özel VapourSynth (GNU/Linux)",
        "TV app (Samsung / LG)", "TV uygulaması (Samsung / LG)",
        "Serve the CosmiStream TV app", "CosmiStream TV uygulamasına hizmet ver",
        "Lets the TV app on your network play torrents, add-ons and CloudStream plugins through this PC", "Ağınızdaki TV uygulaması torrentleri, eklentileri ve CloudStream eklentilerini bu bilgisayar üzerinden oynatır",
        "Address to enter on the TV", "TV'ye girilecek adres",
        "Pairing PIN", "Eşleştirme PIN'i",
        "New PIN", "Yeni PIN",
        "Type one of these into the TV app's Settings \u2192 Streaming", "Bunlardan birini TV uygulamasında Ayarlar \u2192 Yayın'a yazın",
        "Enter it on the TV after the address", "Adresten sonra TV'de girin",
        "Audio & Subtitles", "Ses ve Altyazılar",
        "Audio and subtitle languages, and online subtitles from Stremio add-ons", "Ses ve altyazı dilleri, Stremio eklentilerinden çevrimiçi altyazılar",
        "Preferred Subtitle Languages", "Tercih edilen altyazı dilleri",
        "Preferred Audio Languages", "Tercih edilen ses dilleri",
        "Audio Languages", "Ses dilleri",
        "Preferred audio languages, first is chosen when a video has several", "Tercih edilen ses dilleri; bir videoda birden çok varsa ilki seçilir",
        "None: each video starts in its default track (usually the original)", "Yok: her video kendi varsayılan ses parçasıyla başlar (genellikle özgün)",
        "Use each video's default", "Her videonun varsayılanını kullan",
        "Language", "Dil",
        "Filter streams by audio / subtitle language", "Yayınları ses / altyazı diline göre süz",
        "dubbed", "dublaj",
        "subtitles", "altyazı",
        "Multi audio", "Çoklu ses",
        "Unspecified", "Belirtilmemiş",
        "Turkish", "Türkçe",
        "English", "İngilizce",
        "Italian", "İtalyanca",
        "Spanish", "İspanyolca",
        "French", "Fransızca",
        "German", "Almanca",
        "Russian", "Rusça",
        "Ukrainian", "Ukraynaca",
        "Portuguese", "Portekizce",
        "Hindi", "Hintçe",
        "Japanese", "Japonca",
        "Korean", "Korece",
        "Chinese", "Çince",
        "Arabic", "Arapça",
        "Polish", "Lehçe",
        "Dutch", "Felemenkçe",
        "Hungarian", "Macarca",
        "Czech", "Çekçe",
        "Greek", "Yunanca",
        "Hebrew", "İbranice",
        "Persian", "Farsça",
        "Swedish", "İsveççe",
        "Vietnamese", "Vietnamca",
        "Thai", "Tayca",
        "Indonesian", "Endonezce",
        "Norwegian", "Norveççe",
        "Danish", "Danca",
        "Finnish", "Fince",
        "Romanian", "Rumence",
        "Bulgarian", "Bulgarca",
        "Serbian", "Sırpça",
        "Croatian", "Hırvatça",
        "Slovak", "Slovakça",
        "Lithuanian", "Litvanca",
        "Latvian", "Letonca",
        "Estonian", "Estonca",
        "Malay", "Malayca",
        "Filipino", "Filipince",
        "Radio", "Radyo",
        "Live radio from around the world · keeps playing while you browse", "Dünyanın dört bir yanından canlı radyo · gezinirken çalmaya devam eder",
        "Search stations", "İstasyon ara",
        "Favourites", "Favoriler",
        "Recent", "Son çalınanlar",
        "Top", "En popüler",
        "Loading stations…", "İstasyonlar yükleniyor…",
        "Couldn't load stations:", "İstasyonlar yüklenemedi:",
        "No stations found.", "İstasyon bulunamadı.",
        "stations", "istasyon",
        "No favourites yet. Play a station and press ★ in the player, or right-click a station.", "Henüz favori yok. Bir istasyonu çalın ve oynatıcıda ★ tuşuna basın veya istasyona sağ tıklayın.",
        "Stations you play appear here.", "Çaldığınız istasyonlar burada görünür.",
        "Add to favourites", "Favorilere ekle",
        "Remove from favourites", "Favorilerden kaldır",
        "Added to favourites", "Favorilere eklendi",
        "Removed from favourites", "Favorilerden kaldırıldı",
        "LIVE", "CANLI",
        "PAUSED", "DURAKLATILDI",
        "Connecting…", "Bağlanıyor…",
        "Sleep", "Uyku",
        "Sleep: off", "Uyku: kapalı",
        "Radio stops in", "Radyo şu kadar sonra durur:",
        "Sleep timer: radio stopped", "Uyku zamanlayıcısı: radyo durduruldu",
        "This station isn't answering right now", "Bu istasyon şu anda yanıt vermiyor",
        "Radio playback stopped", "Radyo çalma durdu",
        "Volume", "Ses",
        "Pop", "Pop", "Rock", "Rock", "News", "Haberler", "Talk", "Sohbet", "Jazz", "Caz", "Classical", "Klasik",
        "Dance", "Dans", "Hits", "Hitler", "Chillout", "Chillout", "Lounge", "Lounge", "Metal", "Metal", "Hip hop", "Hip hop",
        "Electronic", "Elektronik", "Folk", "Halk müziği", "Oldies", "Eskiler", "Sports", "Spor", "Kids", "Çocuk", "Religious", "Dini",
        "Plays on film", "Filme alınmış oyunlar",
        "Films of Shakespeare, Chekhov, Ibsen, Miller… plays", "Shakespeare, Çehov, İbsen, Miller… oyunlarının filmleri",
        "Stage productions", "Sahne yapımları",
        "Filmed stage productions", "Kaydedilmiş sahne yapımları",
        "Full-length uploads", "Tam uzunlukta yüklemeler",
        "Full-length uploads on YouTube, Dailymotion and Odysee", "YouTube, Dailymotion ve Odysee'deki tam uzunlukta yüklemeler",
        "productions", "yapım",
        "uploads", "yükleme",
        "Shakespeare on stage", "Sahnede Shakespeare",
        "Royal Opera & Ballet", "Royal Opera ve Bale",
        "Filmed stage productions, opera & ballet · every source, plus full-length uploads", "Kaydedilmiş sahne yapımları, opera ve bale · tüm kaynaklar, ayrıca tam uzunlukta yüklemeler",
        "Stage productions in your Library & history", "Kütüphanenizdeki ve geçmişinizdeki sahne yapımları",
        "No plays yet. Watch a stage production (any source) or right-click → Add to Library on the Theater page.", "Henüz oyun yok. Herhangi bir kaynaktan bir sahne yapımı izleyin veya Tiyatro sayfasında sağ tık → Kütüphaneye ekle.",
        "Popular series", "Popüler diziler",
        "Popular films", "Popüler filmler",
        "Animated series", "Animasyon diziler",
        "Animated films", "Animasyon filmler",
        "Popular documentary series", "Popüler belgesel dizileri",
        "Popular animated series", "Popüler animasyon dizileri",
        "Documentary series & films · every source, IHavenoTV included", "Belgesel dizi ve filmleri · tüm kaynaklar, IHavenoTV dahil",
        "Animated series & films · every source, SuperCartoons included", "Animasyon dizi ve filmleri · tüm kaynaklar, SuperCartoons dahil",
        "Free", "Ücretsiz",
        "Nothing found for", "Bulunamadı:",
        "Documentaries in your Library & history", "Kütüphanenizdeki ve geçmişinizdeki belgeseller",
        "Animation in your Library & history", "Kütüphanenizdeki ve geçmişinizdeki animasyonlar",
        "Checking your Library & history for genres…", "Kütüphaneniz ve geçmişiniz türlere göre taranıyor…",
        "No documentaries yet. Watch one (any source) or right-click → Add to Library on the Documentaries page.", "Henüz belgesel yok. Herhangi bir kaynaktan birini izleyin veya Belgeseller sayfasında sağ tık → Kütüphaneye ekle.",
        "No cartoons yet. Watch one (any source) or right-click → Add to Library on the Cartoons page.", "Henüz çizgi film yok. Herhangi bir kaynaktan birini izleyin veya Çizgi Filmler sayfasında sağ tık → Kütüphaneye ekle.",
        "Original", "Orijinal",
        "The original upload", "Orijinal yükleme",
        "Theater", "Tiyatro",
        "Full stage plays, musicals, opera & ballet · YouTube, Dailymotion, Odysee", "Tam kayıt tiyatro oyunları, müzikaller, opera ve bale · YouTube, Dailymotion, Odysee",
        "Search plays & performances", "Oyun ve gösteri ara",
        "Stage plays", "Tiyatro oyunları",
        "Musicals", "Müzikaller",
        "Opera", "Opera",
        "Ballet", "Bale",
        "Comedy", "Komedi",
        "Kids' theater", "Çocuk tiyatrosu",
        "performances", "gösteri",
        "No full-length performances found for", "Tam uzunlukta gösteri bulunamadı:",
        "No plays yet. Play one or right-click → Add to Library on the Theater page.", "Henüz oyun yok. Tiyatro sayfasında birini oynatın veya sağ tık → Kütüphaneye ekle.",
        "Videos", "Videolar",
        "Type a search to find videos on YouTube, Dailymotion, Odysee, Bilibili and Mail.ru.", "YouTube, Dailymotion, Odysee, Bilibili ve Mail.ru'da video bulmak için arama yazın.",
        "No videos found for", "Video bulunamadı:",
        "plays in CosmiStream", "CosmiStream'de oynar",
        "No documentaries match", "Eşleşen belgesel yok:",
        "No cartoons match", "Eşleşen çizgi film yok:",
        "Opening", "Açılıyor:",
        "Details & sources", "Ayrıntılar ve kaynaklar",
        "Site", "Site",
        "on", "-",
        "Pick another source in the list.", "Listeden başka bir kaynak seçin.",
        "Stremio add-ons", "Stremio eklentileri",
        "Torrent search", "Torrent araması",
        "Looking the title up on IMDb…", "Başlık IMDb'de aranıyor…",
        "No Stremio stream add-ons (e.g. Torrentio) are enabled. Add them in Add-ons.", "Etkin Stremio yayın eklentisi (ör. Torrentio) yok. Eklentiler'den ekleyin.",
        "Stremio add-ons need the original title (clear the search box).", "Stremio eklentileri özgün başlığı ister (arama kutusunu temizleyin).",
        "No exact IMDb match for this title, so Stremio add-ons can't look it up.", "Bu başlık için tam IMDb eşleşmesi yok; Stremio eklentileri arayamıyor.",
        "Matched on IMDb:", "IMDb eşleşmesi:",
        "No streams from your add-ons for it.", "Eklentileriniz bunun için yayın bulamadı.",
        "Search torrents & plugins", "Torrent ve eklentilerde ara",
        "Play on", "Oynat:",
        "The site's own player", "Sitenin kendi oynatıcısı",
        "Torrents", "Torrentler",
        "Searching", "Aranıyor",
        "Searching…", "Aranıyor…",
        "sources…", "kaynak…",
        "No torrents found.", "Torrent bulunamadı.",
        "Nothing found.", "Hiçbir şey bulunamadı.",
        "Install Kodi or CloudStream plugins in Add-ons to search them here too.", "Burada da aramak için Eklentiler'den Kodi veya CloudStream eklentileri kurun.",
        "Other sources (torrents & plugins)…", "Diğer kaynaklar (torrent ve eklentiler)…",
        "Search torrents and your plugins for it instead?", "Bunun yerine torrentlerde ve eklentilerinizde aransın mı?",
        "Find other sources", "Diğer kaynakları bul",
        "Resolving", "Çözümleniyor:",
        "Couldn't play from", "Oynatılamadı:",
        "Saved", "Kaydedildi",
        "No documentaries yet. Play one or right-click → Add to Library on the Documentaries page.", "Henüz belgesel yok. Belgeseller sayfasında birini oynatın veya sağ tık → Kütüphaneye ekle.",
        "No cartoons yet. Play one or right-click → Add to Library on the Cartoons page.", "Henüz çizgi film yok. Çizgi Filmler sayfasında birini oynatın veya sağ tık → Kütüphaneye ekle.",
        "Library", "Kütüphane",
        "In Library", "Kütüphanede",
        "+ Library", "+ Kütüphane",
        "\u2713 In Library", "\u2713 Kütüphanede",
        "Add-ons", "Eklentiler",
        "Downloads", "İndirmeler",
        "Settings", "Ayarlar",
        "Search", "Ara",
        "Preferences", "Tercihler",
        "Integrations", "Entegrasyonlar",
        "This device", "Bu cihaz",
        "Account", "Hesap",
        "Interface", "Arayüz",
        "Player", "Oynatıcı",
        "Streaming", "Yayın",
        "Subtitles", "Altyazılar",
        "Metadata", "Meta Veriler",
        "Sync & Ratings", "Eşitleme ve Puanlar",
        "Sources & Add-ons", "Kaynaklar ve Eklentiler",
        "Trackers", "Takipçiler",
        "About", "Hakkında",
        "Manage Profiles", "Profilleri Yönet",
        "Themes", "Temalar",
        "Marketplace", "Mağaza",
        "Display", "Görünüm",
        "Streams", "Yayınlar",
        "Sources", "Kaynaklar",
        "Ready to Install", "Kuruluma Hazır",
        "Install & Restart", "Kur ve Yeniden Başlat",
        "CosmiStream closes, installs the update and starts again by itself.", "CosmiStream kapanır, güncellemeyi kurar ve kendiliğinden yeniden başlar.",
        "Windows Backend", "Windows altyapısı",
        "macOS Backend", "macOS altyapısı",
        "Bundled mpv: gpu-next on Direct3D 11, HDR when Windows HDR is on, named-pipe IPC", "Paketli mpv: Direct3D 11 üzerinde gpu-next, Windows HDR açıkken HDR, adlandırılmış kanal IPC",
        "mpv from Homebrew / MacPorts: gpu-next, HDR (EDR) on HDR displays, own window, IPC socket", "Homebrew / MacPorts mpv: gpu-next, HDR ekranlarda HDR (EDR), ayrı pencere, IPC soketi",
        "What's new", "Yenilikler",
        "Signed and verified before installing", "Kurulmadan önce imzası doğrulanır",
        "Inside CosmiStream", "CosmiStream içinde",
        "Play inside the CosmiStream window, or in mpv's own window (the CosmiStream controls work as a remote)", "CosmiStream penceresinde veya mpv'nin kendi penceresinde oynat (CosmiStream denetimleri kumanda gibi çalışır)",
        "On macOS mpv plays in its own window; the CosmiStream controls work as a remote", "macOS'ta mpv kendi penceresinde oynatır; CosmiStream denetimleri kumanda gibi çalışır",
        "Remote & Controller Navigation", "Kumanda ve oyun kolu ile gezinme",
        "Arrow keys move a focus ring, Enter opens, Esc goes back (TV remotes, game controllers, air remotes). Auto: in TV mode", "Ok tuşları odak çerçevesini taşır, Enter açar, Esc geri gider (TV kumandası, oyun kolu, hava kumandası). Otomatik: TV modunda",
        "TV Mode on Plasma Bigscreen", "Plasma Bigscreen'de TV modu",
        "Start in the 10-foot TV UI, fullscreen, when running in Plasma Bigscreen", "Plasma Bigscreen'de çalışırken TV arayüzünde ve tam ekran başla",
        "CosmiStream Libre is updated by your distribution (e.g. guix pull && guix upgrade)", "CosmiStream Libre dağıtımınız tarafından güncellenir (ör. guix pull && guix upgrade)",
        "Custom VapourSynth (GNU/Linux)", "Özel VapourSynth (GNU/Linux)",
        "TV app (Samsung / LG)", "TV uygulaması (Samsung / LG)",
        "Serve the CosmiStream TV app", "CosmiStream TV uygulamasına hizmet ver",
        "Lets the TV app on your network play torrents, add-ons and CloudStream plugins through this PC", "Ağınızdaki TV uygulaması torrentleri, eklentileri ve CloudStream eklentilerini bu bilgisayar üzerinden oynatır",
        "Address to enter on the TV", "TV'ye girilecek adres",
        "Pairing PIN", "Eşleştirme PIN'i",
        "New PIN", "Yeni PIN",
        "Audio & Subtitles", "Ses ve Altyazılar",
        "Audio and subtitle languages, and online subtitles from Stremio add-ons", "Ses ve altyazı dilleri, Stremio eklentilerinden çevrimiçi altyazılar",
        "Preferred Subtitle Languages", "Tercih edilen altyazı dilleri",
        "Preferred Audio Languages", "Tercih edilen ses dilleri",
        "Audio Languages", "Ses dilleri",
        "Preferred audio languages, first is chosen when a video has several", "Tercih edilen ses dilleri; bir videoda birden çok varsa ilki seçilir",
        "None: each video starts in its default track (usually the original)", "Yok: her video kendi varsayılan ses parçasıyla başlar (genellikle özgün)",
        "Use each video's default", "Her videonun varsayılanını kullan",
        "Language", "Dil",
        "Filter streams by audio / subtitle language", "Yayınları ses / altyazı diline göre süz",
        "dubbed", "dublaj",
        "subtitles", "altyazı",
        "Multi audio", "Çoklu ses",
        "Unspecified", "Belirtilmemiş",
        "Turkish", "Türkçe",
        "English", "İngilizce",
        "Italian", "İtalyanca",
        "Spanish", "İspanyolca",
        "French", "Fransızca",
        "German", "Almanca",
        "Russian", "Rusça",
        "Ukrainian", "Ukraynaca",
        "Portuguese", "Portekizce",
        "Hindi", "Hintçe",
        "Japanese", "Japonca",
        "Korean", "Korece",
        "Chinese", "Çince",
        "Arabic", "Arapça",
        "Polish", "Lehçe",
        "Dutch", "Felemenkçe",
        "Hungarian", "Macarca",
        "Czech", "Çekçe",
        "Greek", "Yunanca",
        "Hebrew", "İbranice",
        "Persian", "Farsça",
        "Swedish", "İsveççe",
        "Vietnamese", "Vietnamca",
        "Thai", "Tayca",
        "Indonesian", "Endonezce",
        "Norwegian", "Norveççe",
        "Danish", "Danca",
        "Finnish", "Fince",
        "Romanian", "Rumence",
        "Bulgarian", "Bulgarca",
        "Serbian", "Sırpça",
        "Croatian", "Hırvatça",
        "Slovak", "Slovakça",
        "Lithuanian", "Litvanca",
        "Latvian", "Letonca",
        "Estonian", "Estonca",
        "Malay", "Malayca",
        "Filipino", "Filipince",
        "Radio", "Radyo",
        "Live radio from around the world · keeps playing while you browse", "Dünyanın dört bir yanından canlı radyo · gezinirken çalmaya devam eder",
        "Search stations", "İstasyon ara",
        "Favourites", "Favoriler",
        "Recent", "Son çalınanlar",
        "Top", "En popüler",
        "Loading stations…", "İstasyonlar yükleniyor…",
        "Couldn't load stations:", "İstasyonlar yüklenemedi:",
        "No stations found.", "İstasyon bulunamadı.",
        "stations", "istasyon",
        "No favourites yet. Play a station and press ★ in the player, or right-click a station.", "Henüz favori yok. Bir istasyonu çalın ve oynatıcıda ★ tuşuna basın veya istasyona sağ tıklayın.",
        "Stations you play appear here.", "Çaldığınız istasyonlar burada görünür.",
        "Add to favourites", "Favorilere ekle",
        "Remove from favourites", "Favorilerden kaldır",
        "Added to favourites", "Favorilere eklendi",
        "Removed from favourites", "Favorilerden kaldırıldı",
        "LIVE", "CANLI",
        "PAUSED", "DURAKLATILDI",
        "Connecting…", "Bağlanıyor…",
        "Sleep", "Uyku",
        "Sleep: off", "Uyku: kapalı",
        "Radio stops in", "Radyo şu kadar sonra durur:",
        "Sleep timer: radio stopped", "Uyku zamanlayıcısı: radyo durduruldu",
        "This station isn't answering right now", "Bu istasyon şu anda yanıt vermiyor",
        "Radio playback stopped", "Radyo çalma durdu",
        "Volume", "Ses",
        "Pop", "Pop", "Rock", "Rock", "News", "Haberler", "Talk", "Sohbet", "Jazz", "Caz", "Classical", "Klasik",
        "Dance", "Dans", "Hits", "Hitler", "Chillout", "Chillout", "Lounge", "Lounge", "Metal", "Metal", "Hip hop", "Hip hop",
        "Electronic", "Elektronik", "Folk", "Halk müziği", "Oldies", "Eskiler", "Sports", "Spor", "Kids", "Çocuk", "Religious", "Dini",
        "Plays on film", "Filme alınmış oyunlar",
        "Films of Shakespeare, Chekhov, Ibsen, Miller… plays", "Shakespeare, Çehov, İbsen, Miller… oyunlarının filmleri",
        "Stage productions", "Sahne yapımları",
        "Filmed stage productions", "Kaydedilmiş sahne yapımları",
        "Full-length uploads", "Tam uzunlukta yüklemeler",
        "Full-length uploads on YouTube, Dailymotion and Odysee", "YouTube, Dailymotion ve Odysee'deki tam uzunlukta yüklemeler",
        "productions", "yapım",
        "uploads", "yükleme",
        "Shakespeare on stage", "Sahnede Shakespeare",
        "Royal Opera & Ballet", "Royal Opera ve Bale",
        "Filmed stage productions, opera & ballet · every source, plus full-length uploads", "Kaydedilmiş sahne yapımları, opera ve bale · tüm kaynaklar, ayrıca tam uzunlukta yüklemeler",
        "Stage productions in your Library & history", "Kütüphanenizdeki ve geçmişinizdeki sahne yapımları",
        "No plays yet. Watch a stage production (any source) or right-click → Add to Library on the Theater page.", "Henüz oyun yok. Herhangi bir kaynaktan bir sahne yapımı izleyin veya Tiyatro sayfasında sağ tık → Kütüphaneye ekle.",
        "Popular series", "Popüler diziler",
        "Popular films", "Popüler filmler",
        "Animated series", "Animasyon diziler",
        "Animated films", "Animasyon filmler",
        "Popular documentary series", "Popüler belgesel dizileri",
        "Popular animated series", "Popüler animasyon dizileri",
        "Documentary series & films · every source, IHavenoTV included", "Belgesel dizi ve filmleri · tüm kaynaklar, IHavenoTV dahil",
        "Animated series & films · every source, SuperCartoons included", "Animasyon dizi ve filmleri · tüm kaynaklar, SuperCartoons dahil",
        "Free", "Ücretsiz",
        "Nothing found for", "Bulunamadı:",
        "Documentaries in your Library & history", "Kütüphanenizdeki ve geçmişinizdeki belgeseller",
        "Animation in your Library & history", "Kütüphanenizdeki ve geçmişinizdeki animasyonlar",
        "Checking your Library & history for genres…", "Kütüphaneniz ve geçmişiniz türlere göre taranıyor…",
        "No documentaries yet. Watch one (any source) or right-click → Add to Library on the Documentaries page.", "Henüz belgesel yok. Herhangi bir kaynaktan birini izleyin veya Belgeseller sayfasında sağ tık → Kütüphaneye ekle.",
        "No cartoons yet. Watch one (any source) or right-click → Add to Library on the Cartoons page.", "Henüz çizgi film yok. Herhangi bir kaynaktan birini izleyin veya Çizgi Filmler sayfasında sağ tık → Kütüphaneye ekle.",
        "Original", "Orijinal",
        "The original upload", "Orijinal yükleme",
        "Theater", "Tiyatro",
        "Full stage plays, musicals, opera & ballet · YouTube, Dailymotion, Odysee", "Tam kayıt tiyatro oyunları, müzikaller, opera ve bale · YouTube, Dailymotion, Odysee",
        "Search plays & performances", "Oyun ve gösteri ara",
        "Stage plays", "Tiyatro oyunları",
        "Musicals", "Müzikaller",
        "Opera", "Opera",
        "Ballet", "Bale",
        "Comedy", "Komedi",
        "Kids' theater", "Çocuk tiyatrosu",
        "performances", "gösteri",
        "No full-length performances found for", "Tam uzunlukta gösteri bulunamadı:",
        "No plays yet. Play one or right-click → Add to Library on the Theater page.", "Henüz oyun yok. Tiyatro sayfasında birini oynatın veya sağ tık → Kütüphaneye ekle.",
        "Videos", "Videolar",
        "Type a search to find videos on YouTube, Dailymotion, Odysee, Bilibili and Mail.ru.", "YouTube, Dailymotion, Odysee, Bilibili ve Mail.ru'da video bulmak için arama yazın.",
        "No videos found for", "Video bulunamadı:",
        "plays in CosmiStream", "CosmiStream'de oynar",
        "No documentaries match", "Eşleşen belgesel yok:",
        "No cartoons match", "Eşleşen çizgi film yok:",
        "Opening", "Açılıyor:",
        "Details & sources", "Ayrıntılar ve kaynaklar",
        "Site", "Site",
        "on", "-",
        "Pick another source in the list.", "Listeden başka bir kaynak seçin.",
        "Stremio add-ons", "Stremio eklentileri",
        "Torrent search", "Torrent araması",
        "Looking the title up on IMDb…", "Başlık IMDb'de aranıyor…",
        "No Stremio stream add-ons (e.g. Torrentio) are enabled. Add them in Add-ons.", "Etkin Stremio yayın eklentisi (ör. Torrentio) yok. Eklentiler'den ekleyin.",
        "Stremio add-ons need the original title (clear the search box).", "Stremio eklentileri özgün başlığı ister (arama kutusunu temizleyin).",
        "No exact IMDb match for this title, so Stremio add-ons can't look it up.", "Bu başlık için tam IMDb eşleşmesi yok; Stremio eklentileri arayamıyor.",
        "Matched on IMDb:", "IMDb eşleşmesi:",
        "No streams from your add-ons for it.", "Eklentileriniz bunun için yayın bulamadı.",
        "Source", "Kaynak",
        "All", "Tümü",
        "Episodes", "Bölümler",
        "Play", "Oynat",
        "Resume", "Devam Et",
        "More info", "Daha fazla bilgi",
        "Update available", "Güncelleme mevcut",
        "Update", "Güncelle",
        "Continue Watching", "İzlemeye Devam Et",
        "Trending Movies", "Trend Filmler",
        "Trending Series", "Trend Diziler",
        "Popular Movies", "Popüler Filmler",
        "Popular Series", "Popüler Diziler",
        "Upcoming Movies", "Yakında Gelecek Filmler",
        "Upcoming Series", "Yakında Gelecek Diziler",
        "Up next on Trakt", "Trakt'ta Sıradaki",
        "Top 10 Today", "Bugün İlk 10",
        "Filter streams by add-on", "Yayınları eklentiye göre filtrele",
        "Layout", "Düzen",
        "Privacy", "Gizlilik",
        "App Language", "Uygulama Dili",
        "System default", "Sistem varsayılanı",
        "Automatically follows your device's language", "Cihazınızın dilini otomatik olarak izler",
        "Search settings", "Ayarlarda ara",
        "Saved on this device", "Bu cihazda kayıtlı",
        "Sync Status", "Eşitleme Durumu",
        "Connected Trackers", "Bağlı Takipçiler",
        "Sync all now", "Tümünü şimdi eşitle",
        "FOSS & Self-Hosted Trackers", "Açık Kaynak ve Kendi Sunucun Takipçileri",
        "Cloud Trackers", "Bulut Takipçileri",
        "Trakt Sync Options", "Trakt Eşitleme Seçenekleri",
        "Use your own Trakt API app", "Kendi Trakt API uygulamanı kullan",
        "Sign in", "Giriş yap",
        "Sign out", "Çıkış yap",
        "Connect", "Bağlan",
        "Disconnect", "Bağlantıyı kes",
        "Configure", "Yapılandır",
        "Play", "Oynat",
        "More info", "Daha fazla bilgi",
        "Cancel", "İptal",
        "Save", "Kaydet",
        "Open", "Aç",
        "Close", "Kapat",
        // Player: share & cast
        "Share, cast & open externally", "Paylaş, yayınla ve harici aç",
        "Copy magnet link", "Magnet bağlantısını kopyala",
        "Magnet link copied", "Magnet bağlantısı kopyalandı",
        "Copy download link", "İndirme bağlantısını kopyala",
        "Copy download link (includes access key)", "İndirme bağlantısını kopyala (erişim anahtarı dahil)",
        "Download link copied", "İndirme bağlantısı kopyalandı",
        "Download with torrent client", "Torrent istemcisiyle indir",
        "Download in browser", "Tarayıcıda indir",
        "Copied", "Kopyalandı",
        "No app is set up to open this link.\n\nIt was copied to the clipboard instead.",
        "Bu bağlantıyı açacak bir uygulama ayarlı değil.\n\nBunun yerine panoya kopyalandı.",
        "Cast controls\u2026", "Yayın kumandası\u2026",
        "Cast to Chromecast\u2026", "Chromecast'e yayınla\u2026",
        "Cast to FCast\u2026", "FCast'e yayınla\u2026",
        "Cast to %s", "%s'e yayınla",
        "Screen mirroring (Miracast)\u2026", "Ekran yansıtma (Miracast)\u2026",
        "Open in external player", "Harici oynatıcıda aç",
        "macOS mirrors over AirPlay, not Miracast:\nopen Control Center \u2192 Screen Mirroring and pick your TV.",
        "macOS, Miracast yerine AirPlay ile yansıtır:\nDenetim Merkezi \u2192 Ekran Yansıtma'yı açıp TV'nizi seçin.",
        "Miracast mirroring on GNU/Linux needs GNOME Network Displays.\n\nInstall it from Flathub (org.gnome.NetworkDisplays) or your distribution, then try again.",
        "GNU/Linux'ta Miracast yansıtma için GNOME Network Displays gerekir.\n\nFlathub'dan (org.gnome.NetworkDisplays) veya dağıtımınızdan kurup tekrar deneyin.",
        "Searching your network\u2026", "Ağınız taranıyor\u2026",
        "No %s receivers found. Same Wi-Fi? Or enter the IP address.",
        "Hiç %s alıcısı bulunamadı. Aynı Wi-Fi'de misiniz? Ya da IP adresini girin.",
        "%d found \u2014 pick one.", "%d bulundu \u2014 birini seçin.",
        "Enter IP\u2026", "IP gir\u2026",
        "%s receiver IP address (optionally ip:port):", "%s alıcısının IP adresi (isteğe bağlı ip:port):",
        "That doesn't look like an IP address or host name.", "Bu bir IP adresi veya ana makine adı gibi görünmüyor.",
        "Rescan", "Yeniden tara",
        "Start casting", "Yayını başlat",
        "Connecting to %s\u2026", "Bağlanılıyor: %s\u2026",
        "Casting to %s", "Yayınlanıyor: %s",
        "Chromecasts often can't play MKV / HEVC / AC3. If the TV stays black, pick another source.",
        "Chromecast'ler çoğu zaman MKV / HEVC / AC3 oynatamaz. TV siyah kalırsa başka bir kaynak seçin.",
        "Couldn't cast to %s:", "%s cihazına yayınlanamadı:",
        "Casting", "Yayın",
        "Casting to", "Yayınlanıyor:",
        "Connection lost", "Bağlantı koptu",
        "Pause", "Duraklat",
        "Stop casting", "Yayını durdur"
    ));
    all.put("de", mapOf(
        "Home", "Startseite",
        "Discover", "Entdecken",
        "Live TV", "Live-TV",
        "Library", "Mediathek",
        "+ Library", "+ Mediathek",
        "\u2713 In Library", "\u2713 In Mediathek",
        "Add-ons", "Add-ons",
        "Downloads", "Downloads",
        "Settings", "Einstellungen",
        "Search", "Suche",
        "Preferences", "Einstellungen",
        "Integrations", "Integrationen",
        "This device", "Dieses Gerät",
        "Account", "Konto",
        "Interface", "Oberfläche",
        "Player", "Player",
        "Subtitles", "Untertitel",
        "Metadata", "Metadaten",
        "Sync & Ratings", "Sync & Bewertungen",
        "Sources & Add-ons", "Quellen & Add-ons",
        "Trackers", "Tracker",
        "About", "Über",
        "Manage Profiles", "Profile verwalten",
        "Themes", "Designs",
        "Marketplace", "Marktplatz",
        "Display", "Anzeige",
        "Layout", "Layout",
        "Privacy", "Datenschutz",
        "App Language", "App-Sprache",
        "System default", "Systemstandard",
        "Automatically follows your device's language", "Folgt automatisch der Gerätesprache",
        "Search settings", "Einstellungen durchsuchen",
        "Sync Status", "Sync-Status",
        "Sync all now", "Alle synchronisieren",
        "Play", "Abspielen",
        "More info", "Mehr Infos"
    ));
    all.put("es", mapOf(
        "Home", "Inicio",
        "Discover", "Explorar",
        "Live TV", "TV en vivo",
        "Library", "Biblioteca",
        "+ Library", "+ Biblioteca",
        "\u2713 In Library", "\u2713 En biblioteca",
        "Add-ons", "Complementos",
        "Downloads", "Descargas",
        "Settings", "Ajustes",
        "Search", "Buscar",
        "Preferences", "Preferencias",
        "Integrations", "Integraciones",
        "This device", "Este dispositivo",
        "Account", "Cuenta",
        "Interface", "Interfaz",
        "Player", "Reproductor",
        "Subtitles", "Subtítulos",
        "Metadata", "Metadatos",
        "Sync & Ratings", "Sincronización y valoraciones",
        "Sources & Add-ons", "Fuentes y complementos",
        "Trackers", "Rastreadores",
        "About", "Acerca de",
        "Manage Profiles", "Gestionar perfiles",
        "Themes", "Temas",
        "Marketplace", "Tienda",
        "Display", "Pantalla",
        "Layout", "Diseño",
        "Privacy", "Privacidad",
        "App Language", "Idioma de la app",
        "System default", "Predeterminado del sistema",
        "Automatically follows your device's language", "Sigue automáticamente el idioma de tu dispositivo",
        "Search settings", "Buscar en los ajustes",
        "Play", "Reproducir",
        "More info", "Más info"
    ));
    all.put("fr", mapOf(
        "Home", "Accueil",
        "Discover", "Découvrir",
        "Live TV", "TV en direct",
        "Library", "Bibliothèque",
        "+ Library", "+ Bibliothèque",
        "\u2713 In Library", "\u2713 Dans la bibliothèque",
        "Add-ons", "Extensions",
        "Downloads", "Téléchargements",
        "Settings", "Paramètres",
        "Search", "Rechercher",
        "Preferences", "Préférences",
        "Integrations", "Intégrations",
        "This device", "Cet appareil",
        "Account", "Compte",
        "Interface", "Interface",
        "Player", "Lecteur",
        "Subtitles", "Sous-titres",
        "Metadata", "Métadonnées",
        "Trackers", "Suivi",
        "About", "À propos",
        "Manage Profiles", "Gérer les profils",
        "Themes", "Thèmes",
        "Marketplace", "Boutique",
        "Display", "Affichage",
        "Layout", "Disposition",
        "Privacy", "Confidentialité",
        "App Language", "Langue de l'application",
        "System default", "Langue du système",
        "Automatically follows your device's language", "Suit automatiquement la langue de votre appareil",
        "Search settings", "Rechercher dans les paramètres",
        "Play", "Lire",
        "More info", "Plus d'infos"
    ));
    all.put("it", mapOf(
        "Home", "Home", "Discover", "Scopri", "Live TV", "TV in diretta", "Library", "Libreria",
        "Downloads", "Download", "Settings", "Impostazioni", "Search", "Cerca",
        "Preferences", "Preferenze", "Integrations", "Integrazioni", "This device", "Questo dispositivo",
        "Interface", "Interfaccia", "Player", "Lettore", "Subtitles", "Sottotitoli",
        "Metadata", "Metadati", "Trackers", "Tracker", "About", "Informazioni",
        "Themes", "Temi", "App Language", "Lingua dell'app", "System default", "Predefinita di sistema",
        "Search settings", "Cerca nelle impostazioni", "Play", "Riproduci"
    ));
    all.put("pt", mapOf(
        "Home", "Início", "Discover", "Descobrir", "Live TV", "TV ao vivo", "Library", "Biblioteca",
        "Downloads", "Downloads", "Settings", "Configurações", "Search", "Pesquisar",
        "Preferences", "Preferências", "Integrations", "Integrações", "This device", "Este dispositivo",
        "Interface", "Interface", "Player", "Reprodutor", "Subtitles", "Legendas",
        "Metadata", "Metadados", "Trackers", "Rastreadores", "About", "Sobre",
        "Themes", "Temas", "App Language", "Idioma do aplicativo", "System default", "Padrão do sistema",
        "Search settings", "Pesquisar nas configurações", "Play", "Reproduzir"
    ));
    all.put("ru", mapOf(
        "Home", "Главная", "Discover", "Обзор", "Live TV", "ТВ онлайн", "Library", "Библиотека",
        "Downloads", "Загрузки", "Settings", "Настройки", "Search", "Поиск",
        "Preferences", "Основные", "Integrations", "Интеграции", "This device", "Это устройство",
        "Interface", "Интерфейс", "Player", "Плеер", "Subtitles", "Субтитры",
        "Metadata", "Метаданные", "Trackers", "Трекеры", "About", "О приложении",
        "Themes", "Темы", "App Language", "Язык приложения", "System default", "Системный",
        "Search settings", "Поиск по настройкам", "Play", "Смотреть"
    ));
    all.put("nl", mapOf(
        "Home", "Start", "Discover", "Ontdekken", "Live TV", "Live-tv", "Library", "Bibliotheek",
        "Settings", "Instellingen", "Search", "Zoeken", "Trackers", "Trackers",
        "App Language", "App-taal", "System default", "Systeemstandaard"
    ));
    all.put("pl", mapOf(
        "Home", "Główna", "Discover", "Odkrywaj", "Live TV", "TV na żywo", "Library", "Biblioteka",
        "Settings", "Ustawienia", "Search", "Szukaj", "Trackers", "Trackery",
        "App Language", "Język aplikacji", "System default", "Domyślny systemowy"
    ));
    all.put("ja", mapOf(
        "Home", "ホーム", "Discover", "見つける", "Live TV", "ライブTV", "Library", "ライブラリ",
        "Downloads", "ダウンロード", "Settings", "設定", "Search", "検索", "Trackers", "トラッカー",
        "App Language", "アプリの言語", "System default", "システム設定に従う"
    ));
    all.put("ko", mapOf(
        "Home", "홈", "Discover", "탐색", "Live TV", "라이브 TV", "Library", "라이브러리",
        "Downloads", "다운로드", "Settings", "설정", "Search", "검색", "Trackers", "트래커",
        "App Language", "앱 언어", "System default", "시스템 기본값"
    ));
    all.put("zh", mapOf(
        "Home", "首页", "Discover", "发现", "Live TV", "直播电视", "Library", "媒体库",
        "Downloads", "下载", "Settings", "设置", "Search", "搜索", "Trackers", "追踪器",
        "App Language", "应用语言", "System default", "跟随系统"
    ));
    all.put("ar", mapOf(
        "Home", "الرئيسية", "Discover", "استكشاف", "Live TV", "البث المباشر", "Library", "المكتبة",
        "Downloads", "التنزيلات", "Settings", "الإعدادات", "Search", "بحث", "Trackers", "المتتبعات",
        "App Language", "لغة التطبيق", "System default", "لغة النظام"
    ));
    for (Language l : SUPPORTED) if (!"en".equals(l.code())) mergeResource(all, l.code());
    return all;
  }
}
