package app.cosmistream;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The theater, opera and ballet streaming services: a row of them on the Theater page, and, for a filmed stage
 * production, its page on those that publish their catalog as a sitemap; as the Android app's StagePlatforms.kt.
 * Blocking lookups, never on the EDT.
 */
final class StagePlatforms {
  static final List<WatchPlatforms.Platform> SERVICES = List.of(
      new WatchPlatforms.Platform("BroadwayHD", "https://www.broadwayhd.com/"),
      new WatchPlatforms.Platform("National Theatre at Home", "https://www.ntathome.com/"),
      new WatchPlatforms.Platform("Marquee TV", "https://marquee.tv/"),
      new WatchPlatforms.Platform("Globe Player", "https://player.shakespearesglobe.com/"),
      new WatchPlatforms.Platform("Digital Theatre", "https://www.digitaltheatre.com/"),
      new WatchPlatforms.Platform("Met Opera on Demand", "https://ondemand.metopera.org/"),
      new WatchPlatforms.Platform("Royal Ballet and Opera Stream", "https://www.rbo.org.uk/stream"),
      new WatchPlatforms.Platform("Glyndebourne Encore", "https://www.glyndebourne.com/encore/"),
      new WatchPlatforms.Platform("OperaVision", "https://operavision.eu/"),
      new WatchPlatforms.Platform("medici.tv", "https://www.medici.tv/en"),
      new WatchPlatforms.Platform("STAGE+", "https://www.stage-plus.com/"));

  static final String NATIONAL = "National Theatre at Home";
  static final String GLOBE = "Globe Player";
  static final String MARQUEE = "Marquee TV";

  /** A release series: how its titles begin, the service that has it, and what the service's page names say of it. */
  private record Label(Pattern title, String service, List<String> marks) {}

  private static Label label(String start, String service, String... marks) {
    return new Label(Pattern.compile("^(?:" + start + ")[:\\s-]+(.+)$", Pattern.CASE_INSENSITIVE), service, List.of(marks));
  }

  private static final List<Label> LABELS = List.of(
      label("National Theatre Live|NT Live", NATIONAL),
      label("Globe on Screen|Shakespeare's Globe(?: Theatre)?", GLOBE),
      label("Matthew Bourne's", MARQUEE, "matthew-bournes"),
      label("RSC Live|Royal Shakespeare Company", MARQUEE, "royal-shakespeare-company", "rsc"),
      label("Royal Opera House|(?:The )?Royal Ballet", MARQUEE, "royal-ballet", "royal-opera"),
      label("English National Ballet", MARQUEE, "english-national-ballet"),
      label("Glyndebourne", MARQUEE, "glyndebourne"));
  /** Service: its sitemap, and what its productions' addresses begin with. */
  private static final Map<String, String[]> SITEMAPS = Map.of(
      NATIONAL, new String[]{"https://www.ntathome.com/sitemap.xml", "https://www.ntathome.com/"},
      GLOBE, new String[]{"https://player.shakespearesglobe.com/sitemap.xml", "https://player.shakespearesglobe.com/productions/"},
      MARQUEE, new String[]{"https://marquee.tv/server-sitemap.xml", "https://marquee.tv/videos/"});
  /** Pages about a production rather than the production. */
  private static final Set<String> EXTRAS = Set.of("interview", "interviews", "rehearsal", "rehearsals", "trailer", "bts", "making",
      "qa", "behind", "scenes", "uncovered", "talk", "talks", "introduction", "insight", "documentary", "excerpt", "clip", "extract",
      "highlights", "webinars");
  private static final Map<String, List<String>> CATALOGS = new ConcurrentHashMap<>();

  private StagePlatforms() {}

  static WatchPlatforms.Platform find(String title, int year) {
    String clean = title == null ? "" : title.replace('\u2019', '\'').trim();
    for (Label l : LABELS) {
      Matcher m = l.title().matcher(clean);
      if (!m.find()) continue;
      List<String> pages = catalog(l.service());
      String page = pages == null ? null : match(l.service(), l.marks(), m.group(1), year, pages);
      return page == null ? null : new WatchPlatforms.Platform(l.service(), SITEMAPS.get(l.service())[1] + page);
    }
    return null;
  }

  /** The page name of the production {@code name} among a service's {@code pages}, or null when none is surely it. */
  static String match(String service, List<String> marks, String name, int year, List<String> pages) {
    String slug = slug(name);
    if (slug.isEmpty()) return null;
    if (service.equals(NATIONAL)) {
      return pages.contains(slug) ? slug : pages.stream().filter(p -> p.startsWith(slug + "-with-")).findFirst().orElse(null);
    }
    if (service.equals(GLOBE)) { // each staging has its year; the film came out in that year or soon after
      for (int back = 0; back <= 2; back++) if (pages.contains(slug + "-" + (year - back))) return slug + "-" + (year - back);
      return null;
    }
    List<String> words = Arrays.stream(slug.split("-")).filter(x -> !x.equals("the")).toList();
    return pages.stream().filter(page -> {
      List<String> have = List.of(page.split("-"));
      if (marks.stream().noneMatch(k -> ("-" + page + "-").contains("-" + k + "-")) || !have.containsAll(words)) return false;
      for (String h : have) {
        if (EXTRAS.contains(h) || h.matches("s\\d+e\\d+")) return false;
        if (year > 0 && h.matches("(19|20)\\d\\d") && (Integer.parseInt(h) < year - 2 || Integer.parseInt(h) > year + 1)) return false;
      }
      return true;
    }).min(Comparator.comparingInt(String::length)).orElse(null);
  }

  static String slug(String s) {
    return Normalizer.normalize(s.toLowerCase(Locale.ROOT), Normalizer.Form.NFD).replaceAll("[\\p{M}'\u2019]", "")
        .replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
  }

  private static List<String> catalog(String service) {
    List<String> known = CATALOGS.get(service);
    if (known != null) return known;
    String[] s = SITEMAPS.get(service);
    String xml = WikiSummaries.get(s[0], "application/xml");
    if (xml == null) return null;
    List<String> names = pageNames(xml, s[1]);
    if (!names.isEmpty()) CATALOGS.put(service, names);
    return names;
  }

  /** The one-part page names below {@code base} in a sitemap. */
  static List<String> pageNames(String xml, String base) {
    List<String> out = new ArrayList<>();
    Matcher m = Pattern.compile("<loc>" + Pattern.quote(base) + "([a-z0-9-]+)/?\\s*<").matcher(xml);
    while (m.find()) out.add(m.group(1));
    return out;
  }
}
