package app.cosmistream;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The community CloudStream repositories listed on the CloudStream wiki, for the Marketplace. Read from the wiki when the
 * user asks for it; none is added by itself (anyone can edit a wiki, and plugins are other people's code). Android's
 * CloudStreamDirectory.kt reads it the same way.
 */
final class CloudStreamDirectory {
  static final String PAGE = "https://cloudstream.miraheze.org/wiki/List_of_extensions";
  private static final String API =
      "https://cloudstream.miraheze.org/w/api.php?action=parse&page=List_of_extensions&prop=wikitext&format=json&formatversion=2";
  private static final int MAX_BYTES = 1_000_000, MAX_ENTRIES = 200;

  /** {@code url}: the repository's https address; {@code warned}: listed under "Repositories with anti-features". */
  record Entry(String name, String group, String url, boolean warned, String description, String icon) {
    boolean matches(String query) {
      String q = query.trim().toLowerCase(Locale.ROOT);
      return q.isEmpty() || (name + "\n" + description + "\n" + origin()).toLowerCase(Locale.ROOT).contains(q);
    }

    /** "Phisher98 · raw.githubusercontent.com": tells repositories of the same name apart. */
    String origin() {
      String[] p = url.substring("https://".length()).split("/");
      return p.length > 2 ? p[1] + " \u00B7 " + p[0] : p[0];
    }
  }

  private static final Pattern PART =
      Pattern.compile("(?m)^(={2,3})\\s*([^=].*?)\\s*\\1\\s*$|\\{\\{Extensions list/install\\|\\s*([^}|\\s]+)");

  private CloudStreamDirectory() {}

  /** Blocking. */
  static List<Entry> fetch() throws IOException {
    String json = new String(StremioAddons.fetchBytes(API, "application/json", MAX_BYTES), StandardCharsets.UTF_8);
    try {
      Map<String, Object> root = Json.obj(Json.parse(json, MAX_BYTES));
      Map<String, Object> page = root == null ? null : Json.obj(root.get("parse"));
      String text = page == null ? null : Json.str(page, "wikitext");
      List<Entry> found = text == null ? List.of() : parse(text);
      if (found.isEmpty()) throw new IOException("the wiki's list couldn't be read");
      return found;
    } catch (Json.ParseException e) {
      throw new IOException("the wiki's list couldn't be read", e);
    }
  }

  /** The entries with what each repository's own repo.json says of it; one that can't be read stays as it is. Blocking. */
  static List<Entry> withDetails(List<Entry> entries) {
    java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(6, r -> {
      Thread t = new Thread(r, "cosmistream-cs-directory");
      t.setDaemon(true);
      return t;
    });
    try {
      List<java.util.concurrent.Callable<Entry>> jobs = new ArrayList<>();
      for (Entry e : entries) {
        jobs.add(() -> describe(e, new String(StremioAddons.fetchBytes(e.url(), "application/json, */*", 200_000), StandardCharsets.UTF_8)));
      }
      List<Entry> out = new ArrayList<>();
      List<java.util.concurrent.Future<Entry>> done = pool.invokeAll(jobs, 25, java.util.concurrent.TimeUnit.SECONDS);
      for (int i = 0; i < done.size(); i++) {
        try {
          out.add(done.get(i).get());
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.CancellationException ex) {
          out.add(entries.get(i));
        }
      }
      return out;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return entries;
    } finally {
      pool.shutdownNow();
    }
  }

  static Entry describe(Entry e, String repoJson) {
    Map<String, Object> m;
    try {
      m = Json.obj(Json.parse(repoJson, 200_000));
    } catch (Json.ParseException ex) {
      return e;
    }
    if (m == null) return e;
    String about = Json.str(m, "description"), icon = Json.str(m, "iconUrl");
    return new Entry(e.name(), e.group(), e.url(), e.warned(), about == null ? "" : about.replaceAll("\\s+", " ").trim(),
        icon != null && CloudStreamRepos.isHttpsUrl(icon) ? icon : "");
  }

  /** The page's wikitext: "== Group ==", "=== Repository ===" and {{Extensions list/install|cloudstreamrepo://…}}. */
  static List<Entry> parse(String wikitext) {
    Map<String, Entry> out = new LinkedHashMap<>();
    String group = "", name = "";
    Matcher m = PART.matcher(wikitext);
    while (m.find() && out.size() < MAX_ENTRIES) {
      if (m.group(3) == null) {
        if (m.group(1).length() == 2) { group = plain(m.group(2)); name = ""; } else name = plain(m.group(2));
        continue;
      }
      String kind = group.toLowerCase(Locale.ROOT);
      // CloudStream's own list is in the Marketplace already; a "loader" only adds every other repository.
      if (name.isEmpty() || kind.equals("official") || kind.contains("loader")) continue;
      String url = CloudStreamRepos.normalizeRepoUrl(m.group(3));
      if (!CloudStreamRepos.isHttpsUrl(url)) continue;
      out.putIfAbsent(url.toLowerCase(Locale.ROOT), new Entry(name, group, url, kind.contains("anti-features"), "", ""));
    }
    return new ArrayList<>(out.values());
  }

  /** A heading without its markup, one line, not too long. */
  private static String plain(String s) {
    String t = s.replaceAll("<[^>]*>", "").replaceAll("\\[\\[(?:[^\\]|]*\\|)?([^\\]]*)\\]\\]", "$1")
        .replaceAll("\\{\\{[^}]*\\}\\}", "").replace("'''", "").replace("''", "").replaceAll("\\s+", " ").trim();
    return t.length() > 80 ? t.substring(0, 79) + "\u2026" : t;
  }
}
