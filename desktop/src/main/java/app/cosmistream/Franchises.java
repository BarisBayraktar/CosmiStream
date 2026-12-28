package app.cosmistream;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The Franchises page's data: for a franchise (Star Trek, Star Wars, …) its series and films from Wikidata
 * ({@code P8345} media franchise, with an IMDb id; labels in the app language) and its fan productions: Wikidata's
 * fan films (Q2301591) of that franchise or naming it, plus a hand-checked list of well-known fan series and films
 * (every id checked against Cinemeta). Keyless; cached in memory; blocking, never on the EDT. The Android app has the
 * same list (Franchises.kt).
 */
final class Franchises {
  /** A franchise: its Wikidata item (null for the "other fan films" group) and the words fan titles name it by. */
  record Franchise(String key, String name, String qid, List<String> keywords) {
    /** Its Wikidata items ("Q18281265|Q4869422": DC is the DC Extended Universe and Batman). */
    List<String> qids() { return qid == null ? List.of() : List.of(qid.split("\\|")); }
    /** The item its summary is read from (the first one). */
    String mainQid() { return qid == null ? null : qids().get(0); }
  }

  /** A title of a franchise. {@code kind}: "series", "movie" or "fan"; {@code series} for fan series. */
  record Entry(String imdbId, String title, int year, String kind, boolean series) {}

  static final List<Franchise> ALL = List.of(
      f("startrek", "Star Trek", "Q1092", "star trek", "starship", "axanar", "trek"),
      f("starwars", "Star Wars", "Q462", "star wars", "jedi", "sith", "vader", "darth", "mandalorian"),
      f("mcu", "Marvel Cinematic Universe", "Q642878", "marvel", "spider-man", "spiderman", "avengers", "punisher", "x-men"),
      f("dc", "DC", "Q18281265|Q4869422", "batman", "gotham", "nightwing", "joker", "grayson", "superman", "suicide squad", "lobo", "justice league", "wonder woman"),
      f("xmen", "X-Men", "Q43230964", "x-men", "wolverine", "deadpool"),
      f("middleearth", "Middle-earth", "Q142330074", "lord of the rings", "hobbit", "gollum", "middle-earth", "born of hope"),
      f("wizarding", "Wizarding World", "Q30739117", "harry potter", "voldemort", "hogwarts", "wizarding"),
      f("doctorwho", "Doctor Who", "Q98137611", "doctor who", "dalek", "tardis"),
      f("stargate", "Stargate", "Q11927", "stargate"),
      f("bsg", "Battlestar Galactica", "Q836013", "battlestar", "galactica", "cylon"),
      f("alien", "Alien", "Q1990792", "alien", "xenomorph"),
      f("predator", "Predator", "Q2138108", "predator"),
      f("jurassic", "Jurassic Park", "Q2336369", "jurassic"),
      f("bond", "James Bond", "Q59130", "james bond", "007"),
      f("mission", "Mission: Impossible", "Q87816991", "mission: impossible"),
      f("indiana", "Indiana Jones", "Q2562640", "indiana jones"),
      f("matrix", "The Matrix", "Q13014087", "matrix"),
      f("bttf", "Back to the Future", "Q98112763", "back to the future"),
      f("ghostbusters", "Ghostbusters", "Q2365168", "ghostbusters"),
      f("apes", "Planet of the Apes", "Q731663", "planet of the apes"),
      f("transformers", "Transformers", "Q1323565", "transformers", "autobot", "decepticon"),
      f("godzilla", "MonsterVerse", "Q21527684|Q28859760", "godzilla", "kaiju", "monsterverse", "kong", "monarch"),
      f("pokemon", "Pokémon", "Q864", "pokemon", "pokémon", "pikachu"),
      f("fast", "Fast & Furious", "Q1576873", "fast & furious", "fast and furious"),
      f("pirates", "Pirates of the Caribbean", "Q384426", "pirates of the caribbean"),
      f("madmax", "Mad Max", "Q3275141", "mad max"),
      f("toystory", "Toy Story", "Q2316015", "toy story"),
      f("other", "Other fan films", null));

  /**
   * Each franchise's own logo: the file Wikidata names (P154) on Wikimedia Commons, as Commons' 500 px PNG rendering
   * (SVGs too). Franchises whose logo isn't free to use show their name instead.
   */
  private static final Map<String, String> LOGO = pairs(new String[][]{
      {"xmen", "https://upload.wikimedia.org/wikipedia/commons/thumb/a/a2/Logo_X-Men_films.svg/500px-Logo_X-Men_films.svg.png"}, {"middleearth", "https://upload.wikimedia.org/wikipedia/commons/thumb/3/39/The_Lord_of_the_Rings_logo.svg/500px-The_Lord_of_the_Rings_logo.svg.png"}, {"mission", "https://upload.wikimedia.org/wikipedia/commons/thumb/2/26/Mission_Impossible_-_film_logo.svg/500px-Mission_Impossible_-_film_logo.svg.png"}, {"bttf", "https://upload.wikimedia.org/wikipedia/commons/thumb/2/23/Back-to-the-future-logo.svg/500px-Back-to-the-future-logo.svg.png"}, {"doctorwho", "https://upload.wikimedia.org/wikipedia/commons/thumb/7/75/Doctor_Who_Logo_Flux.png/500px-Doctor_Who_Logo_Flux.png"}, {"bond", "https://www.007.com/logo-1.png"}, 
      {"startrek", "https://upload.wikimedia.org/wikipedia/commons/thumb/4/46/Star_Trek_Logo_1.png/500px-Star_Trek_Logo_1.png"},
      {"starwars", "https://upload.wikimedia.org/wikipedia/commons/thumb/6/6c/Star_Wars_Logo.svg/500px-Star_Wars_Logo.svg.png"},
      {"mcu", "https://upload.wikimedia.org/wikipedia/commons/thumb/0/0c/Marvel_Cinematic_Universe_logo.png/500px-Marvel_Cinematic_Universe_logo.png"},
      {"dc", "https://upload.wikimedia.org/wikipedia/commons/thumb/0/04/DC_Extended_Universe_DCEU.jpg/500px-DC_Extended_Universe_DCEU.jpg"},
      {"wizarding", "https://upload.wikimedia.org/wikipedia/commons/thumb/e/e4/Wizarding_World_logo.svg/500px-Wizarding_World_logo.svg.png"},
      {"stargate", "https://upload.wikimedia.org/wikipedia/commons/thumb/e/e6/StargateGlyph01.svg/500px-StargateGlyph01.svg.png"},
      {"bsg", "https://upload.wikimedia.org/wikipedia/commons/thumb/8/8b/Battlestar_Galactica-logo-black.png/500px-Battlestar_Galactica-logo-black.png"},
      {"alien", "https://upload.wikimedia.org/wikipedia/commons/thumb/d/d8/Alien_%28franchise%29_logo.png/500px-Alien_%28franchise%29_logo.png"},
      {"predator", "https://upload.wikimedia.org/wikipedia/commons/thumb/c/c2/Predator_logo.jpg/500px-Predator_logo.jpg"},
      {"jurassic", "https://upload.wikimedia.org/wikipedia/commons/thumb/2/2b/Jurassic_Park_wordmark.svg/500px-Jurassic_Park_wordmark.svg.png"},
      {"indiana", "https://upload.wikimedia.org/wikipedia/commons/thumb/a/aa/Indiana_Jones_logo.svg/500px-Indiana_Jones_logo.svg.png"},
      {"ghostbusters", "https://upload.wikimedia.org/wikipedia/commons/thumb/5/57/Ghostbusters_%28franchise_text_logo%29.svg/500px-Ghostbusters_%28franchise_text_logo%29.svg.png"},
      {"apes", "https://upload.wikimedia.org/wikipedia/commons/thumb/7/75/Planet_of_the_Apes_%28logo%29.svg/500px-Planet_of_the_Apes_%28logo%29.svg.png"},
      {"transformers", "https://upload.wikimedia.org/wikipedia/commons/thumb/e/e3/Transformers_2014_logo.png/500px-Transformers_2014_logo.png"},
      {"godzilla", "https://upload.wikimedia.org/wikipedia/commons/thumb/7/7e/MonsterVerse_logo.svg/500px-MonsterVerse_logo.svg.png"},
      {"pokemon", "https://upload.wikimedia.org/wikipedia/commons/thumb/9/98/International_Pok%C3%A9mon_logo.svg/500px-International_Pok%C3%A9mon_logo.svg.png"},
      {"fast", "https://upload.wikimedia.org/wikipedia/commons/thumb/b/b8/Tfatf-logo.svg/500px-Tfatf-logo.svg.png"},
      {"pirates", "https://upload.wikimedia.org/wikipedia/commons/thumb/a/a7/Pirates_of_the_Caribbean_logo.svg/500px-Pirates_of_the_Caribbean_logo.svg.png"},
      {"madmax", "https://upload.wikimedia.org/wikipedia/commons/thumb/b/bc/Mad_Max_%28logo%29.png/500px-Mad_Max_%28logo%29.png"},
      {"toystory", "https://upload.wikimedia.org/wikipedia/commons/thumb/0/0a/Toy_Story_logo.svg/500px-Toy_Story_logo.svg.png"},
      {"mcu", "https://upload.wikimedia.org/wikipedia/commons/thumb/1/10/Marvel_Studios_2016_logo.svg/500px-Marvel_Studios_2016_logo.svg.png"}, {"stargate", "https://upload.wikimedia.org/wikipedia/commons/thumb/4/4a/Stargate-Logo.svg/500px-Stargate-Logo.svg.png"}, {"doctorwho", "https://images.metahub.space/logo/medium/tt0436992/img"}, {"bsg", "https://images.metahub.space/logo/medium/tt0407362/img"}});

  private static Map<String, String> pairs(String[][] kv) {
    Map<String, String> m = new java.util.HashMap<>();
    for (String[] e : kv) m.put(e[0], e[1]);
    return Map.copyOf(m);
  }

  /**
   * Logos Wiki (logos.fandom.com) for franchises whose logo isn't on Commons. Fandom's image server only answers
   * browsers, so these are fetched with a browser User-Agent (see {@link Artwork}).
   */
  private static final Map<String, String> FANDOM_LOGO = pairs(new String[][]{
      {"doctorwho", "https://static.wikia.nocookie.net/logopedia/images/8/87/DOCTOR_WHO_LOGO_2005.png/revision/latest/scale-to-width-down/500?cb=20130905165057"},
      {"matrix", "https://static.wikia.nocookie.net/logopedia/images/0/0c/Logo-matrix.png/revision/latest?cb=20110923002625"},
      {"xmen", "https://static.wikia.nocookie.net/logopedia/images/7/75/1992_X-Men_logo.png/revision/latest/scale-to-width-down/500?cb=20190813124311"},
      {"mission", "https://static.wikia.nocookie.net/logopedia/images/d/d2/Mission_Impossible_1996.svg/revision/latest/scale-to-width-down/500?cb=20161208070818"},
      {"bttf", "https://static.wikia.nocookie.net/logopedia/images/f/f0/Back_to_the_Future.svg/revision/latest/scale-to-width-down/500?cb=20200710074401"},
      {"bond", "https://static.wikia.nocookie.net/logopedia/images/7/7f/007.svg/revision/latest/scale-to-width-down/500?cb=20170912112819"},
      {"middleearth", "https://static.wikia.nocookie.net/logopedia/images/3/32/The_Lord_of_the_Rings.png/revision/latest/scale-to-width-down/500?cb=20220826013245"}});

  /** A best-known title per franchise: its backdrop (dimmed) is the picture behind the franchise's logo. */
  private static final Map<String, String> SHOWCASE = pairs(new String[][]{
      {"startrek", "tt0060028"}, {"starwars", "tt0076759"}, {"mcu", "tt0848228"}, {"dc", "tt0468569"}, {"xmen", "tt0120903"}, {"middleearth", "tt0120737"}, {"wizarding", "tt0241527"}, {"doctorwho", "tt0436992"}, {"stargate", "tt0118480"}, {"bsg", "tt0407362"}, {"alien", "tt0078748"}, {"predator", "tt0093773"}, {"jurassic", "tt0107290"}, {"bond", "tt0381061"}, {"mission", "tt0117060"}, {"indiana", "tt0082971"}, {"matrix", "tt0133093"}, {"bttf", "tt0088763"}, {"ghostbusters", "tt0087332"}, {"apes", "tt1318514"}, {"transformers", "tt0418279"}, {"godzilla", "tt0047034"}, {"pokemon", "tt0168366"}, {"fast", "tt0232500"}, {"pirates", "tt0325980"}, {"madmax", "tt1392190"}, {"toystory", "tt0114709"}, {"other", "tt4475970"}});

  /** Official pictures without a logo, used as the backdrop instead of a title's (Marvel on Disney+, the BBC's Doctors). */
  private static final Map<String, String> BACKDROP = pairs(new String[][]{
      {"mcu", "https://disney.images.edge.bamgrid.com/ripcut-delivery/v2/variant/disney/248D35590124EC7192F5368DA6BC2DE97E29F608D44FF3E829EC0064BD8402C4/scale?format=jpeg&width=1280"}, {"doctorwho", "https://ichef.bbci.co.uk/images/ic/1200x675/p0gpxrx6.jpg"}});

  /** The franchise's backdrop image (official, else Metahub's of its best-known title), or null. */
  static String backdrop(Franchise fr) {
    if (BACKDROP.containsKey(fr.key())) return BACKDROP.get(fr.key());
    String id = SHOWCASE.get(fr.key());
    return id == null ? null : "https://images.metahub.space/background/medium/" + id + "/img";
  }

  /** That title's own logo, used when the franchise's logo isn't available. */
  static String fallbackLogo(Franchise fr) {
    if (fr.qid() == null) return null; // "Other fan films" shows its name, not one film's logo
    String id = SHOWCASE.get(fr.key());
    return id == null ? null : "https://images.metahub.space/logo/medium/" + id + "/img";
  }

  /**
   * Official key art (the franchise sites' own sharing images: logo on a picture) where it is good: it fills the
   * tile on its own.
   */
  private static final Map<String, String> ART = pairs(new String[][]{
      {"startrek", "https://images.prismic.io/star-trek-untold/01c9c8ae-e7f4-4ba0-857f-5618f3067212_SocialSharingImage.png?auto=compress,format"},
      {"starwars", "https://lumiere-a.akamaihd.net/v1/images/og-generic_02031d2b.png?region=0%2C0%2C1200%2C1200"},
      {"dc", "https://static.dc.com/2024-07/dc_logo_4x3_2024.png"},
      {"wizarding", "https://www.harrypotter.com/images/og-image.jpg"},
      {"jurassic", "https://dx35vtwkllhj9.cloudfront.net/universalstudios/jurassic-world-rebirth/images/regions/us/share.png"},
      {"ghostbusters", "https://www.ghostbusters.com/images/share.jpg"},
      {"indiana", "https://www.lucasfilm.com/app/uploads/Indiana-Jones-Teaser-OG-1024x535-1.jpg"},
      {"matrix", "https://www.whatisthematrix.com/images/share.jpg"},
      {"pokemon", "https://www.pokemon.com/static-assets/app/static3/img/og-default-image.jpeg"}});

  /** The franchise's official key art, or null. */
  static String art(Franchise fr) { return ART.get(fr.key()); }

  /** The franchise's logo image URL, or null. */
  static String logo(Franchise fr) {
    String u = LOGO.get(fr.key());
    return u != null ? u : FANDOM_LOGO.get(fr.key());
  }

  /** Each franchise's fan wiki (Memory Alpha, Wookieepedia, …): {key, name, url}. */
  private static final String[][] WIKI = {
      {"startrek", "Memory Alpha", "https://memory-alpha.fandom.com/wiki/Star_Trek"},
      {"starwars", "Wookieepedia", "https://starwars.fandom.com/wiki/Star_Wars"},
      {"mcu", "MCU Wiki", "https://marvelcinematicuniverse.fandom.com/wiki/Marvel_Cinematic_Universe"},
      {"dc", "DC Database", "https://dc.fandom.com/wiki/DC_Comics_Database"},
      {"xmen", "X-Men Movies Wiki", "https://xmenmovies.fandom.com/wiki/X-Men_Movies_Wiki"},
      {"middleearth", "The One Wiki to Rule Them All", "https://lotr.fandom.com/wiki/Main_Page"},
      {"wizarding", "Harry Potter Wiki", "https://harrypotter.fandom.com/wiki/Wizarding_World"},
      {"doctorwho", "Tardis Wiki", "https://tardis.wiki/wiki/Doctor_Who"},
      {"stargate", "Stargate Wiki", "https://stargate.fandom.com/wiki/Stargate"},
      {"bsg", "Battlestar Wiki", "https://en.battlestarwiki.org/wiki/Main_Page"},
      {"alien", "Xenopedia", "https://avp.fandom.com/wiki/Alien_(franchise)"},
      {"predator", "Xenopedia", "https://avp.fandom.com/wiki/Predator_(franchise)"},
      {"jurassic", "Jurassic Park Wiki", "https://jurassicpark.fandom.com/wiki/Jurassic_Park_(franchise)"},
      {"bond", "James Bond Wiki", "https://jamesbond.fandom.com/wiki/James_Bond"},
      {"mission", "Mission: Impossible Wiki", "https://missionimpossible.fandom.com/wiki/Mission:_Impossible"},
      {"indiana", "Indiana Jones Wiki", "https://indianajones.fandom.com/wiki/Indiana_Jones"},
      {"matrix", "Matrix Wiki", "https://matrix.fandom.com/wiki/The_Matrix_(franchise)"},
      {"bttf", "Futurepedia", "https://backtothefuture.fandom.com/wiki/Back_to_the_Future_(franchise)"},
      {"ghostbusters", "Ghostbusters Wiki", "https://ghostbusters.fandom.com/wiki/Ghostbusters"},
      {"apes", "Planet of the Apes Wiki", "https://planetoftheapes.fandom.com/wiki/Planet_of_the_Apes"},
      {"transformers", "TFWiki", "https://tfwiki.net/wiki/Transformers"},
      {"godzilla", "Wikizilla", "https://wikizilla.org/wiki/Godzilla_(franchise)"},
      {"pokemon", "Bulbapedia", "https://bulbapedia.bulbagarden.net/wiki/Pok%C3%A9mon_franchise"},
      {"fast", "Fast & Furious Wiki", "https://fastandfurious.fandom.com/wiki/Fast_%26_Furious"},
      {"pirates", "Pirates of the Caribbean Wiki", "https://pirates.fandom.com/wiki/Pirates_of_the_Caribbean"},
      {"madmax", "Mad Max Wiki", "https://madmax.fandom.com/wiki/Mad_Max"},
      {"toystory", "Toy Story Wiki", "https://toystory.fandom.com/wiki/Toy_Story_(franchise)"},
      {"other", "Fan film (Wikipedia)", "https://en.wikipedia.org/wiki/Fan_film"}};

  /** {name, url} of the franchise's wiki, or null. */
  static String[] wiki(Franchise fr) {
    for (String[] w : WIKI) if (w[0].equals(fr.key())) return new String[]{w[1], w[2]};
    return null;
  }

  /**
   * A named row of directly playable videos: {title, year, URL, length in seconds or "", optional thumbnail URL}, all
   * by {@code by}. YouTube, Odysee and Internet Archive pages play.
   */
  record WatchGroup(String name, String by, String[][] videos) {
    /** Its videos as video-site hits (YouTube or the Internet Archive, by the URL). */
    List<WebVideos.Hit> hits() {
      List<WebVideos.Hit> out = new ArrayList<>();
      for (String[] v : videos) {
        String yt = YouTube.videoIdOf(v[2]);
        boolean odysee = v[2].startsWith("https://odysee.com/");
        String thumb = v.length > 4 ? v[4] : yt != null ? "https://i.ytimg.com/vi/" + yt + "/hqdefault.jpg"
            : "https://archive.org/services/img/" + v[2].substring(v[2].lastIndexOf('/') + 1);
        String len = v[3].isEmpty() ? null : YouTube.duration(Long.parseLong(v[3]));
        out.add(new WebVideos.Hit(yt != null ? "YouTube" : odysee ? "Odysee" : "Internet Archive", v[2], v[0], by, thumb, len));
      }
      return out;
    }
  }

  /**
   * Productions without an IMDb page, played straight from where their makers publish them: Axanar keeps its films
   * on the Internet Archive, the Roddenberry Archive (OTOY) on YouTube (765874: Unification is unlisted there, so no
   * search finds it).
   */
  private static final Map<String, List<WatchGroup>> WATCH = Map.of(
      "startrek", List.of(
      new WatchGroup("Axanar", "Axanar Productions", new String[][]{
          {"Axanar: Prelude to Axanar", "2014", "https://archive.org/details/axanar-prelude-to-axanar-hd-ondemand", ""},
          {"Axanar: The Vulcan Scene", "2015", "https://archive.org/details/axanar-the-vulcan-scene-hd-ondemand", ""},
          {"Axanar: Interlude", "2024", "https://archive.org/details/axanar-interlude-1080p-ondemand", ""},
          {"Axanar: The Icarus Maneuver", "2024", "https://archive.org/details/axanar-the-icarus-maneuver-hd-ondemand", ""},
          {"Axanar: The Decommissioning", "2024", "https://archive.org/details/axanar-the-decommissioning-hd-ondemand", ""},
          {"Axanar: Daedalus: Ships of the Four Years War", "2025", "https://archive.org/details/axanar-daedalus-hd-ondemand", ""},
          {"Axanar: The Gathering Storm", "2026", "https://archive.org/details/axanar-the-gathering-storm-720p-ondemand", ""}}),
      new WatchGroup("Roddenberry Archive", "OTOY · The Roddenberry Archive", new String[][]{
          {"765874: Unification", "2024", "https://www.youtube.com/watch?v=mgOZFny7F50", "645"},
          {"765874: Regeneration", "2023", "https://www.youtube.com/watch?v=_KXU2Ob8gYY", "125"},
          {"765874: Memory Wall", "2022", "https://www.youtube.com/watch?v=fzeznWVQu5o", "74"},
          {"The Further Adventures of James T. Kirk", "2025", "https://www.youtube.com/watch?v=P3pKl6ujOfA", "942"},
          {"Lost Voyages: Phase II and the Rebirth of Star Trek", "2025", "https://www.youtube.com/watch?v=JDmspn9k6Zg", "1867"},
          {"Return to Tomorrow (with \"Q\")", "2024", "https://www.youtube.com/watch?v=j881NIrfASY", "594"},
          {"Deep Space Nine... The World According to Quark", "2024", "https://www.youtube.com/watch?v=u2s0yrRSouI", "776"},
          {"The Next Generation (Returns)", "2023", "https://www.youtube.com/watch?v=KIt4ZglkHRo", "1015"},
          {"All the Enterprises - A to Z", "2023", "https://www.youtube.com/watch?v=ETVSm2AmYjc", "508"},
          {"The Cage (2022)", "2022", "https://www.youtube.com/watch?v=65ZtLReySGo", "449"},
          {"Behind The Scenes", "2022", "https://www.youtube.com/watch?v=0bDuT-4cFyg", "371"},
          {"William Shatner: In Conversation", "2024", "https://www.youtube.com/watch?v=9XgDzLd7Qlc", "1194"},
          {"Walter Koenig: In Conversation", "2025", "https://www.youtube.com/watch?v=Z3vzNfxpgZ8", "2189"},
          {"Nicholas Meyer: In Conversation", "2025", "https://www.youtube.com/watch?v=8rQjlaEp2BQ", "1913"},
          {"David Gerrold (Part One)", "2023", "https://www.youtube.com/watch?v=Wbl3wiAPb5I", "1306"},
          {"David Gerrold (Part Two)", "2023", "https://www.youtube.com/watch?v=fetcWmpkz14", "1647"},
          {"George Takei: A Remembrance of Gene's Gift", "2024", "https://www.youtube.com/watch?v=Lhu0DWPMJlw", "833"},
          {"Robin Curtis: Becoming Saavik", "2024", "https://www.youtube.com/watch?v=2FQ-L31pleQ", "503"}}),
      new WatchGroup("Inside the Roddenberry Archive", "Roddenberry", new String[][]{
          {"The True Story Behind TV's \"First\" Interracial Kiss", "2025", "https://www.youtube.com/watch?v=AbwJfTG0cCU", "689"},
          {"Is That Really V'ger?", "2025", "https://www.youtube.com/watch?v=WMjuCh5WKNg", "588"},
          {"We Found This Lost Actor from Star Trek: The Original Series", "2025", "https://www.youtube.com/watch?v=Fx9cTSyD8T8", "443"},
          {"What the Enterprise Could Have Looked Like in the 70s", "2025", "https://www.youtube.com/watch?v=5Dh-7pVcMZE", "631"},
          {"How One Fan Influenced Star Trek", "2025", "https://www.youtube.com/watch?v=_dmubpupi0A", "503"},
          {"Does Gene Roddenberry's Computer Still Work?", "2025", "https://www.youtube.com/watch?v=A71TsQn1cl4", "619"}})));

  /** The franchise's rows of directly playable videos (see {@link #WATCH}). */
  static List<WatchGroup> watchGroups(Franchise fr) { return WATCH.getOrDefault(fr.key(), List.of()); }

  /**
   * Official uploads a video search can't find (unlisted), by folded title and year: offered as the title's source
   * on its details page.
   */
  private static final Map<String, String[]> OFFICIAL = Map.of(
      "765874 unification|2024", new String[]{"765874 - Unification (4K)", "https://www.youtube.com/watch?v=mgOZFny7F50", "OTOY", "645"});

  /**
   * Official titles of a franchise that Wikidata doesn't link to it (765874: Unification, the Roddenberry Archive's
   * licensed Star Trek short, has no Wikidata entry): {imdb, title, year, "movie" | "series"}.
   */
  private static final Map<String, String[][]> EXTRA = Map.of("startrek", new String[][]{
      {"tt34710219", "765874: Unification", "2024", "movie"}},
      // The 2003 miniseries that started the new series, and the Sci Fi Channel's webisode series between its seasons.
      "bsg", new String[][]{{"tt0314979", "Battlestar Galactica: The Miniseries", "2003", "series"},
      {"tt0840800", "Battlestar Galactica: The Resistance", "2006", "series"},
      {"tt1338724", "Battlestar Galactica: The Face of the Enemy", "2008", "series"}},
      // The MonsterVerse films Wikidata files under the series rather than the franchise (Godzilla vs. Kong has no
      // English label there).
      "godzilla", new String[][]{{"tt3731562", "Kong: Skull Island", "2017", "movie"}, {"tt5034838", "Godzilla vs. Kong", "2021", "movie"}, {"tt32561550", "Godzilla x Kong: Supernova", "2027", "movie"}, {"tt13929756", "Skull Island", "2023", "series"}});

  /**
   * A word under the title on a details page, by IMDb id, where the title and logo alone are another production's
   * (the 2003 miniseries and the 2004 series are both "Battlestar Galactica").
   */
  private static final Map<String, String> TITLE_NOTE = Map.of("tt0314979", "Miniseries");

  /** {@link #TITLE_NOTE}'s word for the title (English: translate for display), or null. */
  static String titleNote(String imdbId) { return imdbId == null ? null : TITLE_NOTE.get(imdbId); }

  /** Corrected first years, by IMDb id (Cinemeta's). */
  private static final Map<String, Integer> YEAR_FIX = Map.of("tt0407362", 2004);

  /** Posters for titles Metahub has none for (the film's official artwork). */
  private static final Map<String, String> POSTER = Map.of(
      "tt34710219", "https://i.ytimg.com/vi/mgOZFny7F50/maxresdefault.jpg");

  /**
   * Documentaries about each franchise (its making, its cast, its fans), hand-checked against Cinemeta:
   * {imdb, title, year, "movie" | "series"}.
   */
  private static final Map<String, String[][]> DOCS = Map.ofEntries(
      Map.entry("startrek", new String[][]{{"tt0292568", "Journey's End: The Saga of Star Trek: The Next Generation", "1994", "movie"}, {"tt0120370", "Trekkies", "1997", "movie"}, {"tt0364079", "Trekkies 2", "2004", "movie"}, {"tt1946421", "The Captains", "2011", "movie"}, {"tt2016901", "William Shatner's Get a Life!", "2012", "movie"}, {"tt2880448", "Chaos on the Bridge", "2014", "movie"}, {"tt4572820", "For the Love of Spock", "2016", "movie"}, {"tt4512946", "Woman in Motion", "2021", "movie"}, {"tt6332276", "What We Left Behind: Looking Back at Star Trek: Deep Space Nine", "2019", "movie"}}),
      Map.entry("starwars", new String[][]{{"tt1325014", "The People vs. George Lucas", "2010", "movie"}, {"tt2949296", "I Am Your Father", "2015", "movie"}, {"tt4558042", "Elstree 1976", "2015", "movie"}, {"tt6289242", "Star Wars: Evolution of the Lightsaber Duel", "2015", "movie"}, {"tt12162902", "Disney Gallery: The Mandalorian", "2020", "series"}, {"tt19896784", "Light & Magic", "2022", "series"}, {"tt13021790", "A Disturbance in the Force", "2023", "movie"}}),
      Map.entry("mcu", new String[][]{{"tt3591568", "Marvel Studios: Assembling a Universe", "2014", "movie"}, {"tt14094206", "Marvel Studios: Assembled", "2021", "series"}}),
      Map.entry("dc", new String[][]{{"tt0499516", "Look, Up in the Sky! The Amazing Story of Superman", "2006", "movie"}, {"tt1265589", "Batman Unmasked", "2008", "movie"}, {"tt6067832", "Batman & Bill", "2017", "movie"}}),
      Map.entry("middleearth", new String[][]{{"tt0301246", "A Passage to Middle-earth: The Making of 'Lord of the Rings'", "2001", "movie"}, {"tt9810488", "The Lord of the Rings - The Appendices Part 1: From Book to Vision", "2002", "movie"}}),
      Map.entry("wizarding", new String[][]{{"tt16116174", "Harry Potter 20th Anniversary: Return to Hogwarts", "2022", "movie"}}),
      Map.entry("doctorwho", new String[][]{{"tt0453422", "Doctor Who Confidential", "2005", "series"}, {"tt12029866", "Doctor Who Am I", "2022", "movie"}, {"tt21339170", "Doctor Who: Unleashed", "2024", "series"}}),
      Map.entry("stargate", new String[][]{{"tt43190993", "Stargate: The Movie that Started a Universe", "2026", "movie"}}),
      Map.entry("bsg", new String[][]{{"tt1195467", "Battlestar Galactica: Revealed", "2008", "movie"}, {"tt1198334", "Battlestar Galactica: The Phenomenon", "2008", "movie"}, {"tt1401100", "Battlestar Galactica: The Last Frakkin' Special", "2009", "movie"}, {"tt1346953", "Battlestar Galactica: The Top 10 Things You Need to Know", "2009", "movie"}}),
      Map.entry("alien", new String[][]{{"tt8974964", "Memory: The Origins of Alien", "2019", "movie"}}),
      Map.entry("bond", new String[][]{{"tt2366308", "Everything or Nothing", "2012", "movie"}}),
      Map.entry("indiana", new String[][]{{"tt1024885", "The Adventures of Young Indiana Jones Documentaries", "2007", "series"}, {"tt30023697", "Timeless Heroes: Indiana Jones and Harrison Ford", "2023", "movie"}}),
      Map.entry("matrix", new String[][]{{"tt0295432", "The Matrix Revisited", "2001", "movie"}}),
      Map.entry("bttf", new String[][]{{"tt0818086", "Back to the Future Part II: Behind-the-Scenes Special Presentation", "1989", "movie"}, {"tt3118874", "Back in Time", "2015", "movie"}, {"tt4525694", "OUTATIME: Saving the DeLorean Time Machine", "2016", "movie"}, {"tt14251550", "Expedition: Back to the Future", "2021", "series"}}),
      Map.entry("ghostbusters", new String[][]{{"tt1446678", "Cleanin' Up the Town: Remembering Ghostbusters", "2019", "movie"}}),
      Map.entry("apes", new String[][]{{"tt0207332", "Behind the Planet of the Apes", "1998", "movie"}}),
      Map.entry("madmax", new String[][]{{"tt5855638", "Mad Max, univers brûlant", "2016", "series"}, {"tt37482696", "It's a Mad Max World", "2025", "movie"}, {"tt38237095", "Mad Max and the Genius of George Miller", "2025", "movie"}}),
      Map.entry("toystory", new String[][]{{"tt1059955", "The Pixar Story", "2007", "movie"}}));

  /** The poster to use instead of Metahub's, or null. */
  static String posterOverride(String imdbId) { return imdbId == null ? null : POSTER.get(imdbId); }

  /**
   * Full uploads a site search doesn't turn up, by IMDb id (a film), "id:season:episode" (an episode) or "id:*" (every
   * episode: one upload of the whole series): {site, page
   * URL, title, uploader, thumbnail, length in seconds}. Listed first among the video-site sources on its details page.
   */
  private static final Map<String, String[][]> UPLOADS = Map.of(
      "tt1570337", new String[][]{{"Odysee", "https://odysee.com/Great-Performances-%E2%80%94-Macbeth-(2010):0372c35eda4398572fb41e8680ff34474c6eb7ff", "Great Performances — Macbeth (2010)", "astro_baris", "https://thumbs.odycdn.com/473e68e1ea65de94a1a2af26a6ad8d30.webp", "9080"}},
      "tt0840800:*", new String[][]{{"Odysee", "https://odysee.com/Battlestar-Galactica---The-Resistance-Webisodes---Complete-1080p:2bc93f6e275fbadae9bbaa8009163cca5a0463c6", "Battlestar Galactica: The Resistance (all 10 webisodes)", "astro_baris", "https://thumbs.odycdn.com/3dfe07e2834e1748f37231e5334d6bb7.webp", "1554"}},
      "tt0206501:30:10", new String[][]{{"Odysee", "https://odysee.com/Infinite-Secrets---The-Genius-of-Archimedes-(2003,-PBS-Nova):549322cde2725b17e091981c57c09d19f2595115", "Infinite Secrets - The Genius of Archimedes (2003, PBS Nova)", "astro_baris", "https://thumbs.odycdn.com/c2fb0af705d9887f31605e92f7340adf.webp", "3176"}});

  /** The film's (season 0 = no episode) or the episode's known uploads (see {@link #UPLOADS}). */
  static List<WebVideos.Hit> knownUploads(String imdbId, int season, int episode) {
    List<WebVideos.Hit> out = new ArrayList<>();
    String key = imdbId == null ? null : season > 0 || episode > 0 ? imdbId + ":" + season + ":" + episode : imdbId;
    String[][] found = key == null ? null : UPLOADS.get(key);
    if (found == null && key != null && (season > 0 || episode > 0)) found = UPLOADS.get(imdbId + ":*");
    for (String[] u : found == null ? new String[0][] : found) {
      out.add(new WebVideos.Hit(u[0], u[1], u[2], u[3], u[4], YouTube.duration(Long.parseLong(u[5]))));
    }
    return out;
  }

  /** The title's known official upload, or null. */
  static WebVideos.Hit officialUpload(String title, int year) {
    String key = (title == null ? "" : title.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim()) + "|" + year;
    String[] o = OFFICIAL.get(key);
    if (o == null) return null;
    String yt = YouTube.videoIdOf(o[1]);
    return new WebVideos.Hit("YouTube", o[1], o[0], o[2], yt == null ? null : "https://i.ytimg.com/vi/" + yt + "/hqdefault.jpg",
        YouTube.duration(Long.parseLong(o[3])));
  }

  /** Well-known fan productions per franchise key: {imdb, title, year, "series" | "movie"}. */
  private static final Map<String, String[][]> FAN = Map.ofEntries(
      Map.entry("startrek", new String[][]{
          {"tt2732442", "Star Trek Continues", "2013", "series"},
          {"tt3302086", "Star Trek: Axanar", "2014", "movie"},
          {"tt0458122", "Star Trek Phase II", "2004", "series"},
          {"tt0467491", "Star Trek: Hidden Frontier", "2000", "series"},
          {"tt2621446", "Star Trek: Renegades", "2015", "series"},
          {"tt3854562", "Star Trek: Horizon", "2016", "movie"},
          {"tt2074442", "Star Trek: Odyssey", "2007", "series"},
          {"tt16125624", "Starship Exeter", "2002", "series"},
          {"tt4669408", "Star Trek: Captain Pike", "2016", "movie"},
          {"tt9753990", "Star Trek First Frontier", "2020", "movie"},
          {"tt0112959", "Endless Winter", "1995", "movie"},
          {"tt2777500", "Star Trek: The Helena Chronicles", "2008", "series"},
          {"tt3122952", "Star Trek: Origins", "2013", "series"},
          {"tt2700916", "Star Trek I: Specter of the Past", "2010", "movie"},
          {"tt7326872", "Star Trek II: Retribution", "2012", "movie"},
          {"tt7328912", "Star Trek III: Redemption", "2013", "movie"},
          {"tt1977921", "Star Trek: Federation One", "2008", "series"},
          {"tt9874290", "Star Trek: Incident at Beta 9", "2002", "movie"},
          {"tt1206087", "Star Trek: Operation Beta Shield", "2008", "movie"},
          {"tt9149834", "Star Trek: Secret Voyage", "2012", "series"},
          {"tt4664096", "Starship Farragut", "2007", "series"},
          {"tt3990908", "The Red Shirt Diaries", "2014", "series"},
          {"tt7243552", "USS Angeles: The Price of Duty", "1998", "movie"},
          {"tt10003818", "Star Trek: Aurora", "2012", "series"},
          {"tt9881570", "Star Trek: Eagle", "2009", "series"},
          {"tt7309462", "Star Trek: Reliant", "2012", "series"},
          {"tt2779140", "Star Trek: Intrepid", "2007", "series"},
          {"tt7354414", "Star Trek: The Romulan Wars", "2006", "series"},
          {"tt10102888", "Stone Trek", "2001", "series"},
          {"tt7245118", "Voyages of the USS Angeles", "1999", "series"},
          {"tt50901341", "Relentless Dawn: A Star Trek Fan Production", "2026", "series"}}),
      Map.entry("starwars", new String[][]{
          {"tt5508566", "The Dark Resurgence: A Star Wars Story", "2018", "movie"},
          {"tt5529680", "Darth Maul: Apprentice", "2016", "movie"},
          {"tt0457489", "Star Wars: Revelations", "2005", "movie"},
          {"tt7668272", "Star Wars: Origins", "2019", "movie"},
          {"tt10477482", "Last Trial: A Star Wars Collateral Story", "2020", "movie"},
          {"tt9475088", "Vader: A Star Wars Theory Fan Series", "2018", "series"},
          {"tt0340788", "The Jedi Hunter", "2002", "movie"},
          {"tt2199603", "Star Wars Uncut: Director's Cut", "2012", "movie"},
          {"tt38674466", "Vader Blackout: A Star Wars Fan Film", "2025", "movie"},
          {"tt4401260", "Forsaken: A Star Wars Fan Film", "2015", "movie"},
          {"tt15081196", "Revan: A Star Wars Fan Film", "0", "movie"},
          {"tt43650339", "Vader Whiteout: A Star Wars Fan Film", "0", "movie"},
          {"tt21625618", "star wars future forces fan film", "2016", "movie"},
          {"tt4600820", "The Betrayal: Epic Star Wars Fan Film", "2015", "series"},
          {"tt13259826", "Conflict: A Star Wars Fan Series", "2019", "series"}}),
      Map.entry("mcu", new String[][]{
          {"tt13904644", "Spider-Man: Lotus", "2023", "movie"},
          {"tt2416834", "Do Not Fall in New York City", "2012", "movie"},
          {"tt0360619", "Spiderman - The Green Goblin's Last Stand", "1992", "movie"},
          {"tt3658536", "Marvel Zombies vs. Army of Darkness", "2013", "movie"},
          {"tt6661466", "Hero or Menace: A Marvel Comic Fan Film", "2014", "movie"},
          {"tt26910893", "Spider-Man Dead No More (Fan Film)", "2023", "movie"},
          {"tt18295622", "Spider-Man 3: The Raimi Cut (Fan-Film)", "2022", "movie"},
          {"tt32765159", "One Reason (A Punisher Fan Film)", "0", "series"},
          {"tt43487478", "Spider-Man: Miles Beyond (Fan Series)", "2027", "series"}}),
      Map.entry("dc", new String[][]{
          {"tt0430154", "Grayson", "2004", "movie"},
          {"tt4113712", "Nightwing: The Series", "2014", "series"},
          {"tt7836426", "Batman Beyond Arkham Fan Film", "0", "movie"},
          {"tt21806092", "Batman now (Fan film)", "2017", "movie"},
          {"tt16914522", "Batman: The Fan Series", "2020", "series"},
          {"tt28087561", "The Dark Knight Returns: A Batman Fan Series", "0", "series"},
          {"tt5950026", "Quentin Tarantino's Suicide Squad", "2016", "movie"},
          {"tt4817430", "Ash Vs. Lobo and the DC Dead", "2016", "movie"},
          {"tt35004793", "Titans of Tomorrow: The Awakening (Part 1) | DC Comics Fan Film", "2026", "movie"},
          {"tt14222780", "Supergirl: Fan Film Series (DC Comics/Superheroine/Short movie/Fan Film)", "2020", "series"},
          {"tt15445672", "Wonder Woman: Fan Film Series - DC Comics/Superheroine/Short movie/Fan Film", "2021", "series"}}),
      Map.entry("xmen", new String[][]{
          {"tt33501913", "Rise of the Sentinels (X-Men Fan Film)", "0", "movie"}}),
      Map.entry("middleearth", new String[][]{
          {"tt1301303", "Born of Hope", "2009", "movie"},
          {"tt1323925", "The Hunt for Gollum", "2009", "movie"},
          {"tt13282980", "Fog on the Barrow-Downs", "2022", "movie"}}),
      Map.entry("wizarding", new String[][]{
          {"tt6977356", "Voldemort: Origins of the Heir", "2018", "movie"}}),
      Map.entry("doctorwho", new String[][]{
          {"tt5491802", "Doctor Who Fan Film Series", "2013", "series"},
          {"tt9387552", "Doctor Who: Fan Film", "0", "series"},
          {"tt7846090", "Ewan's Doctor Who (Fan-Film)", "2015", "series"},
          {"tt3721492", "T.R.A.C.E.: A Doctor Who Fan Film", "2014", "series"},
          {"tt6550870", "Doctor Who FanFilm Series: MB & Homeland", "2006", "series"},
          {"tt12935012", "Doctor Who FanFilm Series: DC63 Productions", "2013", "series"},
          {"tt5601464", "Doctor Who: Fan Series", "2013", "series"},
          {"tt5803446", "Doctor Who: Fan Series", "2010", "series"},
          {"tt4199818", "Doctor Who Fan Series", "2014", "series"},
          {"tt5426518", "Doctor Who Fan Series", "2007", "series"},
          {"tt8946308", "Doctor Who Fan Series", "0", "series"},
          {"tt11339966", "Doctor Who Fan Series 1", "2019", "series"},
          {"tt7008474", "Doctor Who (Fan Made Youtube Series)", "0", "series"}}),
      Map.entry("indiana", new String[][]{
          {"tt21198446", "Quest for Excalibur: An Indiana Jones Fan Film", "0", "movie"}}),
      Map.entry("pokemon", new String[][]{
          {"tt1831736", "Pokémon Apokélypse", "2010", "movie"},
          {"tt4260428", "Pokemon Adventure (Fan Film)", "0", "movie"}}),
      Map.entry("other", new String[][]{
          {"tt4475970", "Power/Rangers", "2015", "movie"},
          {"tt8307814", "Alzur's Legacy", "2019", "movie"},
          {"tt2034756", "Portal: No Escape", "2011", "movie"},
          {"tt1857695", "Escape from City-17: Part One", "2009", "movie"},
          {"tt2622500", "Sonic", "2013", "movie"}}));

  private static final Map<String, List<Entry>> CACHE = new ConcurrentHashMap<>();
  private static volatile List<String[]> fanFilms; // {imdb, label, year, franchise qid or "", based-on label or ""}
  private static final String UA = "CosmiStream/" + AutoUpdateClient.CURRENT_VERSION
      + " (https://codefloe.com/BarisBayraktar/CosmiStream)";
  private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8))
      .followRedirects(HttpClient.Redirect.NORMAL).build();

  private Franchises() {}

  private static Franchise f(String key, String name, String qid, String... keywords) {
    return new Franchise(key, name, qid, List.of(keywords));
  }

  static Franchise byKey(String key) {
    for (Franchise fr : ALL) if (fr.key().equals(key)) return fr;
    return ALL.get(0);
  }

  /**
   * The franchise's titles: series and films (by year), then fan productions; null when Wikidata didn't answer. A
   * title belongs to it directly (P8345) or through its series (P179): Peter Jackson's Lord of the Rings films are
   * only in "The Lord of the Rings" series, which is Middle-earth's.
   */
  static List<Entry> load(Franchise fr, String lang) {
    String l = MultiLangTitles.normalizeLang(lang);
    if (l.isEmpty()) l = "en";
    String key = fr.key() + "|" + l;
    List<Entry> hit = CACHE.get(key);
    if (hit != null) return hit;
    Map<String, Entry> out = new LinkedHashMap<>();
    if (fr.qid() != null) {
      List<Map<String, Object>> rows = rows("SELECT ?f ?fLabel ?imdb ?kind (MIN(?y) AS ?year) WHERE { "
          + "VALUES ?fr { wd:" + String.join(" wd:", fr.qids()) + " } ?f wdt:P8345|wdt:P179/wdt:P8345 ?fr . ?f wdt:P345 ?imdb . FILTER(STRSTARTS(?imdb, \"tt\")) ?f wdt:P31 ?t . "
          + "OPTIONAL { ?f wdt:P577|wdt:P580 ?d . BIND(YEAR(?d) AS ?y) } "
          + "BIND(IF(EXISTS { ?f wdt:P31|wdt:P136 wd:Q2301591 }, \"fan\", IF(EXISTS { ?t wdt:P279* wd:Q5398426 }, \"series\", "
          + "IF(EXISTS { ?t wdt:P279* wd:Q11424 }, \"movie\", \"other\"))) AS ?kind) FILTER(?kind != \"other\") "
          + "FILTER NOT EXISTS { ?f wdt:P31/wdt:P279* wd:Q21191270 } "
          + "SERVICE wikibase:label { bd:serviceParam wikibase:language \"" + (l.equals("en") ? "en" : l + ",en") + "\". } } "
          + "GROUP BY ?f ?fLabel ?imdb ?kind");
      if (rows == null) return null;
      for (Map<String, Object> r : rows) {
        String imdb = value(r, "imdb");
        String title = value(r, "fLabel");
        if (!imdb.matches("tt\\d+") || title.isEmpty() || title.matches("Q\\d+") || out.containsKey(imdb)) continue;
        String kind = value(r, "kind");
        out.put(imdb, new Entry(imdb, title, year(value(r, "year")), kind, kind.equals("series")));
      }
    }
    // Years Wikidata gets wrong (the 2004 series dated by the 2003 miniseries it followed).
    for (Map.Entry<String, Integer> y : YEAR_FIX.entrySet()) {
      Entry e = out.get(y.getKey());
      if (e != null) out.put(e.imdbId(), new Entry(e.imdbId(), e.title(), y.getValue(), e.kind(), e.series()));
    }
    // Documentaries: their own row, also when Wikidata filed one under the franchise's films.
    for (String[] e : DOCS.getOrDefault(fr.key(), new String[0][])) {
      out.put(e[0], new Entry(e[0], e[1], Integer.parseInt(e[2]), "doc", e[3].equals("series")));
    }
    // Fan productions: the hand-checked list first, then Wikidata's fan films that belong to or name the franchise.
    for (String[] e : EXTRA.getOrDefault(fr.key(), new String[0][])) {
      out.putIfAbsent(e[0], new Entry(e[0], e[1], Integer.parseInt(e[2]), e[3], e[3].equals("series")));
    }
    for (String[] e : FAN.getOrDefault(fr.key(), new String[0][])) {
      out.putIfAbsent(e[0], new Entry(e[0], e[1], Integer.parseInt(e[2]), "fan", e[3].equals("series")));
    }
    for (String[] ff : fanFilms()) {
      if (out.containsKey(ff[0])) continue;
      if (belongsTo(fr, ff)) out.put(ff[0], new Entry(ff[0], ff[1], year(ff[2]), "fan", false));
    }
    List<Entry> list = new ArrayList<>(out.values());
    list.sort((a, b) -> {
      int ka = rank(a.kind()), kb = rank(b.kind());
      if (ka != kb) return Integer.compare(ka, kb);
      if (a.kind().equals("fan")) return 0; // the hand-checked order (best known first)
      return Integer.compare(a.year() <= 0 ? 9999 : a.year(), b.year() <= 0 ? 9999 : b.year());
    });
    List<Entry> fin = List.copyOf(list);
    CACHE.put(key, fin);
    return fin;
  }

  private static volatile Map<String, int[]> counts;

  /**
   * How many series and films each franchise has on Wikidata ({qid: {series, films}}), in one query for all;
   * null when Wikidata didn't answer (asked again next time).
   */
  static Map<String, int[]> counts() {
    Map<String, int[]> c = counts;
    if (c != null) return c;
    StringBuilder values = new StringBuilder();
    for (Franchise fr : ALL) for (String q : fr.qids()) values.append("wd:").append(q).append(' ');
    List<Map<String, Object>> rows = rows("SELECT ?fr ?kind (COUNT(DISTINCT ?f) AS ?n) WHERE { VALUES ?fr { " + values
        + "} ?f wdt:P8345|wdt:P179/wdt:P8345 ?fr . ?f wdt:P345 ?imdb . FILTER(STRSTARTS(?imdb, \"tt\")) ?f wdt:P31 ?t . "
        + "BIND(IF(EXISTS { ?t wdt:P279* wd:Q5398426 }, \"series\", IF(EXISTS { ?t wdt:P279* wd:Q11424 }, \"movie\", \"other\")) AS ?kind) "
        + "FILTER(?kind != \"other\") FILTER NOT EXISTS { ?f wdt:P31/wdt:P279* wd:Q21191270 } "
        + "FILTER NOT EXISTS { ?f wdt:P31|wdt:P136 wd:Q2301591 } } GROUP BY ?fr ?kind");
    if (rows == null) return null;
    Map<String, int[]> out = new java.util.HashMap<>();
    for (Map<String, Object> r : rows) {
      String fr = value(r, "fr");
      String qid = fr.substring(fr.lastIndexOf('/') + 1);
      int n = year(value(r, "n"));
      out.computeIfAbsent(qid, k -> new int[2])[value(r, "kind").equals("series") ? 0 : 1] = n;
    }
    counts = Map.copyOf(out);
    return counts;
  }

  /** {series, films} of a franchise from {@link #counts} (summed over its Wikidata items), or null. */
  static int[] countsFor(Franchise fr, Map<String, int[]> counts) {
    if (counts == null || fr.qid() == null) return null;
    int[] sum = new int[2];
    for (String q : fr.qids()) {
      int[] c = counts.get(q);
      if (c != null) { sum[0] += c[0]; sum[1] += c[1]; }
    }
    for (String[] e : EXTRA.getOrDefault(fr.key(), new String[0][])) sum[e[3].equals("series") ? 0 : 1]++;
    return sum;
  }

  /** The franchise's fan productions in the hand-checked list (Wikidata's are added when the franchise opens). */
  static int knownFanCount(Franchise fr) { return FAN.getOrDefault(fr.key(), new String[0][]).length; }

  private static int rank(String kind) {
    return switch (kind) { case "series" -> 0; case "movie" -> 1; default -> 2; };
  }

  /** A Wikidata fan film is the franchise's when Wikidata says so, or when its name or source names the franchise. */
  private static boolean belongsTo(Franchise fr, String[] ff) {
    if (fr.qid() != null && fr.qids().contains(ff[3])) return true;
    String hay = (ff[1] + " " + ff[4]).toLowerCase(Locale.ROOT);
    if (fr.qid() == null) {
      // "Other fan films": the ones no listed franchise claims (by Wikidata, by name, or in its hand-checked list).
      for (Map.Entry<String, String[][]> e : FAN.entrySet()) {
        if (e.getKey().equals(fr.key())) continue;
        for (String[] x : e.getValue()) if (x[0].equals(ff[0])) return false;
      }
      for (Franchise o : ALL) if (o.qid() != null && belongsTo(o, ff)) return false;
      return true;
    }
    for (String k : fr.keywords()) if (hay.contains(k)) return true;
    return false;
  }

  /** All Wikidata fan films with an IMDb id (English labels: they are matched by name), fetched once. */
  private static List<String[]> fanFilms() {
    List<String[]> f = fanFilms;
    if (f != null) return f;
    List<Map<String, Object>> rows = rows("SELECT ?imdb ?fLabel (MIN(?y) AS ?year) (SAMPLE(?fr) AS ?franchise) "
        + "(SAMPLE(?bLabel) AS ?based) WHERE { { ?f wdt:P31 wd:Q2301591 } UNION { ?f wdt:P136 wd:Q2301591 } "
        + "?f wdt:P345 ?imdb . FILTER(STRSTARTS(?imdb, \"tt\")) FILTER NOT EXISTS { ?f wdt:P31/wdt:P279* wd:Q21191270 } "
        + "OPTIONAL { ?f wdt:P577 ?d . BIND(YEAR(?d) AS ?y) } OPTIONAL { ?f wdt:P8345 ?fr } "
        + "OPTIONAL { ?f wdt:P144 ?b . ?b rdfs:label ?bLabel . FILTER(LANG(?bLabel) = \"en\") } "
        + "SERVICE wikibase:label { bd:serviceParam wikibase:language \"en\". } } GROUP BY ?imdb ?fLabel");
    List<String[]> out = new ArrayList<>();
    if (rows == null) return out; // offline: try again next time
    for (Map<String, Object> r : rows) {
      String imdb = value(r, "imdb");
      String label = value(r, "fLabel");
      if (!imdb.matches("tt\\d+") || label.isEmpty() || label.matches("Q\\d+")) continue;
      String fr = value(r, "franchise");
      out.add(new String[]{imdb, label, value(r, "year"), fr.contains("/") ? fr.substring(fr.lastIndexOf('/') + 1) : "",
          value(r, "based")});
    }
    fanFilms = List.copyOf(out);
    return fanFilms;
  }

  private static int year(String s) {
    try {
      return s.isEmpty() ? 0 : Integer.parseInt(s);
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  private static String value(Map<String, Object> row, String name) {
    Map<String, Object> b = row == null ? null : Json.obj(row.get(name));
    String v = b == null ? null : Json.str(b, "value");
    return v == null ? "" : v.trim();
  }

  private static List<Map<String, Object>> rows(String sparql) {
    try {
      HttpResponse<byte[]> r = HTTP.send(HttpRequest.newBuilder(URI.create("https://query.wikidata.org/sparql?format=json&query="
              + URLEncoder.encode(sparql, StandardCharsets.UTF_8))).timeout(Duration.ofSeconds(40))
          .header("User-Agent", UA).header("Accept", "application/sparql-results+json").GET().build(),
          HttpResponse.BodyHandlers.ofByteArray());
      if (r.statusCode() != 200 || r.body().length > 8 * 1024 * 1024) return null;
      Map<String, Object> results = Json.obj(Json.obj(Json.parse(new String(r.body(), StandardCharsets.UTF_8))).get("results"));
      List<Object> bindings = results == null ? null : Json.arr(results.get("bindings"));
      List<Map<String, Object>> out = new ArrayList<>();
      if (bindings != null) for (Object o : bindings) if (Json.obj(o) != null) out.add(Json.obj(o));
      return out;
    } catch (java.io.IOException | Json.ParseException | RuntimeException e) {
      return null;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return null;
    }
  }
}
