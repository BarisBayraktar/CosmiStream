package app.cosmistream.android

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * The Franchises screen's data: for a franchise (Star Trek, Star Wars, …) its series and films from Wikidata
 * (P8345 media franchise, with an IMDb id; labels in the app language) and its fan productions: Wikidata's fan films
 * (Q2301591) of that franchise or naming it, plus a hand-checked list of well-known fan series and films. Keyless;
 * cached in memory and for a few days on disk ([dir]; Wikidata's queries take many seconds); blocking, never on the
 * main thread. The same as the desktop app's Franchises.java.
 */
internal object Franchises {
    data class Franchise(val key: String, val name: String, val qid: String?, val keywords: List<String>) {
        /** Its Wikidata items ("Q18281265|Q4869422": DC is the DC Extended Universe and Batman). */
        val qids: List<String> get() = qid?.split('|') ?: emptyList()
        /** The item its summary is read from (the first one). */
        val mainQid: String? get() = qids.firstOrNull()
    }

    /** A title of a franchise. [kind]: "series", "movie" or "fan"; [series] for fan series. */
    data class Entry(val imdbId: String, val title: String, val year: Int, val kind: String, val series: Boolean)

    val ALL = listOf(
        Franchise("startrek", "Star Trek", "Q1092", listOf("star trek", "starship", "axanar", "trek")),
        Franchise("starwars", "Star Wars", "Q462", listOf("star wars", "jedi", "sith", "vader", "darth", "mandalorian")),
        Franchise("mcu", "Marvel Cinematic Universe", "Q642878", listOf("marvel", "spider-man", "spiderman", "avengers", "punisher", "x-men")),
        Franchise("dc", "DC", "Q18281265|Q4869422", listOf("batman", "gotham", "nightwing", "joker", "grayson", "superman", "suicide squad", "lobo", "justice league", "wonder woman")),
        Franchise("xmen", "X-Men", "Q43230964", listOf("x-men", "wolverine", "deadpool")),
        Franchise("middleearth", "Middle-earth", "Q142330074", listOf("lord of the rings", "hobbit", "gollum", "middle-earth", "born of hope")),
        Franchise("wizarding", "Wizarding World", "Q30739117", listOf("harry potter", "voldemort", "hogwarts", "wizarding")),
        Franchise("doctorwho", "Doctor Who", "Q98137611", listOf("doctor who", "dalek", "tardis")),
        Franchise("stargate", "Stargate", "Q11927", listOf("stargate")),
        Franchise("bsg", "Battlestar Galactica", "Q836013", listOf("battlestar", "galactica", "cylon")),
        Franchise("alien", "Alien", "Q1990792", listOf("alien", "xenomorph")),
        Franchise("predator", "Predator", "Q2138108", listOf("predator")),
        Franchise("jurassic", "Jurassic Park", "Q2336369", listOf("jurassic")),
        Franchise("bond", "James Bond", "Q59130", listOf("james bond", "007")),
        Franchise("mission", "Mission: Impossible", "Q87816991", listOf("mission: impossible")),
        Franchise("indiana", "Indiana Jones", "Q2562640", listOf("indiana jones")),
        Franchise("matrix", "The Matrix", "Q13014087", listOf("matrix")),
        Franchise("bttf", "Back to the Future", "Q98112763", listOf("back to the future")),
        Franchise("ghostbusters", "Ghostbusters", "Q2365168", listOf("ghostbusters")),
        Franchise("apes", "Planet of the Apes", "Q731663", listOf("planet of the apes")),
        Franchise("transformers", "Transformers", "Q1323565", listOf("transformers", "autobot", "decepticon")),
        Franchise("godzilla", "MonsterVerse", "Q21527684|Q28859760", listOf("godzilla", "kaiju", "monsterverse", "kong", "monarch")),
        Franchise("pokemon", "Pokémon", "Q864", listOf("pokemon", "pokémon", "pikachu")),
        Franchise("fast", "Fast & Furious", "Q1576873", listOf("fast & furious", "fast and furious")),
        Franchise("pirates", "Pirates of the Caribbean", "Q384426", listOf("pirates of the caribbean")),
        Franchise("madmax", "Mad Max", "Q3275141", listOf("mad max")),
        Franchise("toystory", "Toy Story", "Q2316015", listOf("toy story")),
        Franchise("other", "Other fan films", null, listOf()),
    )

    /**
     * Each franchise's own logo: the file Wikidata names (P154) on Wikimedia Commons, as Commons' 500 px PNG
     * rendering (SVGs too). Franchises whose logo isn't free to use show their name instead.
     */
    private val LOGO = mapOf(
        "xmen" to "https://upload.wikimedia.org/wikipedia/commons/thumb/a/a2/Logo_X-Men_films.svg/500px-Logo_X-Men_films.svg.png", "middleearth" to "https://upload.wikimedia.org/wikipedia/commons/thumb/3/39/The_Lord_of_the_Rings_logo.svg/500px-The_Lord_of_the_Rings_logo.svg.png", "mission" to "https://upload.wikimedia.org/wikipedia/commons/thumb/2/26/Mission_Impossible_-_film_logo.svg/500px-Mission_Impossible_-_film_logo.svg.png", "bttf" to "https://upload.wikimedia.org/wikipedia/commons/thumb/2/23/Back-to-the-future-logo.svg/500px-Back-to-the-future-logo.svg.png", "doctorwho" to "https://upload.wikimedia.org/wikipedia/commons/thumb/7/75/Doctor_Who_Logo_Flux.png/500px-Doctor_Who_Logo_Flux.png", "bond" to "https://www.007.com/logo-1.png", 
        "startrek" to "https://upload.wikimedia.org/wikipedia/commons/thumb/4/46/Star_Trek_Logo_1.png/500px-Star_Trek_Logo_1.png",
        "starwars" to "https://upload.wikimedia.org/wikipedia/commons/thumb/6/6c/Star_Wars_Logo.svg/500px-Star_Wars_Logo.svg.png",
        "mcu" to "https://upload.wikimedia.org/wikipedia/commons/thumb/0/0c/Marvel_Cinematic_Universe_logo.png/500px-Marvel_Cinematic_Universe_logo.png",
        "dc" to "https://upload.wikimedia.org/wikipedia/commons/thumb/0/04/DC_Extended_Universe_DCEU.jpg/500px-DC_Extended_Universe_DCEU.jpg",
        "wizarding" to "https://upload.wikimedia.org/wikipedia/commons/thumb/e/e4/Wizarding_World_logo.svg/500px-Wizarding_World_logo.svg.png",
        "stargate" to "https://upload.wikimedia.org/wikipedia/commons/thumb/e/e6/StargateGlyph01.svg/500px-StargateGlyph01.svg.png",
        "bsg" to "https://upload.wikimedia.org/wikipedia/commons/thumb/8/8b/Battlestar_Galactica-logo-black.png/500px-Battlestar_Galactica-logo-black.png",
        "alien" to "https://upload.wikimedia.org/wikipedia/commons/thumb/d/d8/Alien_%28franchise%29_logo.png/500px-Alien_%28franchise%29_logo.png",
        "predator" to "https://upload.wikimedia.org/wikipedia/commons/thumb/c/c2/Predator_logo.jpg/500px-Predator_logo.jpg",
        "jurassic" to "https://upload.wikimedia.org/wikipedia/commons/thumb/2/2b/Jurassic_Park_wordmark.svg/500px-Jurassic_Park_wordmark.svg.png",
        "indiana" to "https://upload.wikimedia.org/wikipedia/commons/thumb/a/aa/Indiana_Jones_logo.svg/500px-Indiana_Jones_logo.svg.png",
        "ghostbusters" to "https://upload.wikimedia.org/wikipedia/commons/thumb/5/57/Ghostbusters_%28franchise_text_logo%29.svg/500px-Ghostbusters_%28franchise_text_logo%29.svg.png",
        "apes" to "https://upload.wikimedia.org/wikipedia/commons/thumb/7/75/Planet_of_the_Apes_%28logo%29.svg/500px-Planet_of_the_Apes_%28logo%29.svg.png",
        "transformers" to "https://upload.wikimedia.org/wikipedia/commons/thumb/e/e3/Transformers_2014_logo.png/500px-Transformers_2014_logo.png",
        "godzilla" to "https://upload.wikimedia.org/wikipedia/commons/thumb/7/7e/MonsterVerse_logo.svg/500px-MonsterVerse_logo.svg.png",
        "pokemon" to "https://upload.wikimedia.org/wikipedia/commons/thumb/9/98/International_Pok%C3%A9mon_logo.svg/500px-International_Pok%C3%A9mon_logo.svg.png",
        "fast" to "https://upload.wikimedia.org/wikipedia/commons/thumb/b/b8/Tfatf-logo.svg/500px-Tfatf-logo.svg.png",
        "pirates" to "https://upload.wikimedia.org/wikipedia/commons/thumb/a/a7/Pirates_of_the_Caribbean_logo.svg/500px-Pirates_of_the_Caribbean_logo.svg.png",
        "madmax" to "https://upload.wikimedia.org/wikipedia/commons/thumb/b/bc/Mad_Max_%28logo%29.png/500px-Mad_Max_%28logo%29.png",
        "toystory" to "https://upload.wikimedia.org/wikipedia/commons/thumb/0/0a/Toy_Story_logo.svg/500px-Toy_Story_logo.svg.png",
        "mcu" to "https://upload.wikimedia.org/wikipedia/commons/thumb/1/10/Marvel_Studios_2016_logo.svg/500px-Marvel_Studios_2016_logo.svg.png", "stargate" to "https://upload.wikimedia.org/wikipedia/commons/thumb/4/4a/Stargate-Logo.svg/500px-Stargate-Logo.svg.png", "doctorwho" to "https://images.metahub.space/logo/medium/tt0436992/img", "bsg" to "https://images.metahub.space/logo/medium/tt0407362/img")

    /**
     * Logos Wiki (logos.fandom.com) for franchises whose logo isn't on Commons. Fandom's image server only answers
     * browsers, so these are fetched with a browser User-Agent (see ImageLoader).
     */
    private val FANDOM_LOGO = mapOf(
        "doctorwho" to "https://static.wikia.nocookie.net/logopedia/images/8/87/DOCTOR_WHO_LOGO_2005.png/revision/latest/scale-to-width-down/500?cb=20130905165057",
        "matrix" to "https://static.wikia.nocookie.net/logopedia/images/0/0c/Logo-matrix.png/revision/latest?cb=20110923002625",
        "xmen" to "https://static.wikia.nocookie.net/logopedia/images/7/75/1992_X-Men_logo.png/revision/latest/scale-to-width-down/500?cb=20190813124311",
        "mission" to "https://static.wikia.nocookie.net/logopedia/images/d/d2/Mission_Impossible_1996.svg/revision/latest/scale-to-width-down/500?cb=20161208070818",
        "bttf" to "https://static.wikia.nocookie.net/logopedia/images/f/f0/Back_to_the_Future.svg/revision/latest/scale-to-width-down/500?cb=20200710074401",
        "bond" to "https://static.wikia.nocookie.net/logopedia/images/7/7f/007.svg/revision/latest/scale-to-width-down/500?cb=20170912112819",
        "middleearth" to "https://static.wikia.nocookie.net/logopedia/images/3/32/The_Lord_of_the_Rings.png/revision/latest/scale-to-width-down/500?cb=20220826013245")

    fun logo(fr: Franchise): String? = LOGO[fr.key] ?: FANDOM_LOGO[fr.key]

    /**
     * Official key art (the franchise sites' own sharing images: logo on a picture) where it is good: it fills the
     * tile on its own.
     */
    private val ART = mapOf(
        "startrek" to "https://images.prismic.io/star-trek-untold/01c9c8ae-e7f4-4ba0-857f-5618f3067212_SocialSharingImage.png?auto=compress,format",
        "starwars" to "https://lumiere-a.akamaihd.net/v1/images/og-generic_02031d2b.png?region=0%2C0%2C1200%2C1200",
        "dc" to "https://static.dc.com/2024-07/dc_logo_4x3_2024.png",
        "wizarding" to "https://www.harrypotter.com/images/og-image.jpg",
        "jurassic" to "https://dx35vtwkllhj9.cloudfront.net/universalstudios/jurassic-world-rebirth/images/regions/us/share.png",
        "ghostbusters" to "https://www.ghostbusters.com/images/share.jpg",
        "indiana" to "https://www.lucasfilm.com/app/uploads/Indiana-Jones-Teaser-OG-1024x535-1.jpg",
        "matrix" to "https://www.whatisthematrix.com/images/share.jpg",
        "pokemon" to "https://www.pokemon.com/static-assets/app/static3/img/og-default-image.jpeg")

    fun art(fr: Franchise): String? = ART[fr.key]

    /** A best-known title per franchise: its backdrop (dimmed) is the picture behind the franchise's logo. */
    private val SHOWCASE = mapOf("startrek" to "tt0060028", "starwars" to "tt0076759", "mcu" to "tt0848228", "dc" to "tt0468569", "xmen" to "tt0120903", "middleearth" to "tt0120737", "wizarding" to "tt0241527", "doctorwho" to "tt0436992", "stargate" to "tt0118480", "bsg" to "tt0407362", "alien" to "tt0078748", "predator" to "tt0093773", "jurassic" to "tt0107290", "bond" to "tt0381061", "mission" to "tt0117060", "indiana" to "tt0082971", "matrix" to "tt0133093", "bttf" to "tt0088763", "ghostbusters" to "tt0087332", "apes" to "tt1318514", "transformers" to "tt0418279", "godzilla" to "tt0047034", "pokemon" to "tt0168366", "fast" to "tt0232500", "pirates" to "tt0325980", "madmax" to "tt1392190", "toystory" to "tt0114709", "other" to "tt4475970")

    /** Official pictures without a logo, used as the backdrop instead of a title's (Marvel on Disney+, the BBC's Doctors). */
    private val BACKDROP = mapOf("mcu" to "https://disney.images.edge.bamgrid.com/ripcut-delivery/v2/variant/disney/248D35590124EC7192F5368DA6BC2DE97E29F608D44FF3E829EC0064BD8402C4/scale?format=jpeg&width=1280", "doctorwho" to "https://ichef.bbci.co.uk/images/ic/1200x675/p0gpxrx6.jpg")

    fun backdrop(fr: Franchise): String? =
        BACKDROP[fr.key] ?: SHOWCASE[fr.key]?.let { "https://images.metahub.space/background/medium/$it/img" }

    /** That title's own logo, used when the franchise's logo isn't available. */
    fun fallbackLogo(fr: Franchise): String? = if (fr.qid == null) null else SHOWCASE[fr.key]?.let { "https://images.metahub.space/logo/medium/$it/img" }

    /** Each franchise's fan wiki (Memory Alpha, Wookieepedia, …): key to (name, url). */
    private val WIKI = mapOf(
        "startrek" to ("Memory Alpha" to "https://memory-alpha.fandom.com/wiki/Star_Trek"),
        "starwars" to ("Wookieepedia" to "https://starwars.fandom.com/wiki/Star_Wars"),
        "mcu" to ("MCU Wiki" to "https://marvelcinematicuniverse.fandom.com/wiki/Marvel_Cinematic_Universe"),
        "dc" to ("DC Database" to "https://dc.fandom.com/wiki/DC_Comics_Database"),
        "xmen" to ("X-Men Movies Wiki" to "https://xmenmovies.fandom.com/wiki/X-Men_Movies_Wiki"),
        "middleearth" to ("The One Wiki to Rule Them All" to "https://lotr.fandom.com/wiki/Main_Page"),
        "wizarding" to ("Harry Potter Wiki" to "https://harrypotter.fandom.com/wiki/Wizarding_World"),
        "doctorwho" to ("Tardis Wiki" to "https://tardis.wiki/wiki/Doctor_Who"),
        "stargate" to ("Stargate Wiki" to "https://stargate.fandom.com/wiki/Stargate"),
        "bsg" to ("Battlestar Wiki" to "https://en.battlestarwiki.org/wiki/Main_Page"),
        "alien" to ("Xenopedia" to "https://avp.fandom.com/wiki/Alien_(franchise)"),
        "predator" to ("Xenopedia" to "https://avp.fandom.com/wiki/Predator_(franchise)"),
        "jurassic" to ("Jurassic Park Wiki" to "https://jurassicpark.fandom.com/wiki/Jurassic_Park_(franchise)"),
        "bond" to ("James Bond Wiki" to "https://jamesbond.fandom.com/wiki/James_Bond"),
        "mission" to ("Mission: Impossible Wiki" to "https://missionimpossible.fandom.com/wiki/Mission:_Impossible"),
        "indiana" to ("Indiana Jones Wiki" to "https://indianajones.fandom.com/wiki/Indiana_Jones"),
        "matrix" to ("Matrix Wiki" to "https://matrix.fandom.com/wiki/The_Matrix_(franchise)"),
        "bttf" to ("Futurepedia" to "https://backtothefuture.fandom.com/wiki/Back_to_the_Future_(franchise)"),
        "ghostbusters" to ("Ghostbusters Wiki" to "https://ghostbusters.fandom.com/wiki/Ghostbusters"),
        "apes" to ("Planet of the Apes Wiki" to "https://planetoftheapes.fandom.com/wiki/Planet_of_the_Apes"),
        "transformers" to ("TFWiki" to "https://tfwiki.net/wiki/Transformers"),
        "godzilla" to ("Wikizilla" to "https://wikizilla.org/wiki/Godzilla_(franchise)"),
        "pokemon" to ("Bulbapedia" to "https://bulbapedia.bulbagarden.net/wiki/Pok%C3%A9mon_franchise"),
        "fast" to ("Fast & Furious Wiki" to "https://fastandfurious.fandom.com/wiki/Fast_%26_Furious"),
        "pirates" to ("Pirates of the Caribbean Wiki" to "https://pirates.fandom.com/wiki/Pirates_of_the_Caribbean"),
        "madmax" to ("Mad Max Wiki" to "https://madmax.fandom.com/wiki/Mad_Max"),
        "toystory" to ("Toy Story Wiki" to "https://toystory.fandom.com/wiki/Toy_Story_(franchise)"),
        "other" to ("Fan film (Wikipedia)" to "https://en.wikipedia.org/wiki/Fan_film"))

    fun wiki(fr: Franchise): Pair<String, String>? = WIKI[fr.key]

    /**
     * A named row of directly playable videos: (title, year, URL, length in seconds or "", optional thumbnail URL), all
     * by [by]. YouTube, Odysee and Internet Archive pages play.
     */
    class WatchGroup(val name: String, val by: String, private val videos: List<Array<String>>) {
        /** Its videos as video-site hits (YouTube or the Internet Archive, by the URL). */
        fun hits(): List<WebVideos.Hit> = videos.map { v ->
            val yt = Regex("""[?&]v=([A-Za-z0-9_-]{11})""").find(v[2])?.groupValues?.get(1)
            val odysee = v[2].startsWith("https://odysee.com/")
            val thumb = v.getOrNull(4) ?: if (yt != null) "https://i.ytimg.com/vi/$yt/hqdefault.jpg" else "https://archive.org/services/img/" + v[2].substringAfterLast('/')
            WebVideos.Hit(if (yt != null) "YouTube" else if (odysee) "Odysee" else "Internet Archive", v[2], v[0], by, thumb, v[3].toLongOrNull()?.let { durationText(it) })
        }
    }

    /** "10:45" / "1:02:03" for a length in seconds. */
    private fun durationText(sec: Long): String =
        if (sec >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", sec / 3600, sec / 60 % 60, sec % 60) else String.format(Locale.ROOT, "%d:%02d", sec / 60, sec % 60)

    /**
     * Productions without an IMDb page, played straight from where their makers publish them: Axanar keeps its films
     * on the Internet Archive, the Roddenberry Archive (OTOY) on YouTube (765874: Unification is unlisted there, so no
     * search finds it).
     */
    private val WATCH = mapOf("startrek" to listOf(
        WatchGroup("Axanar", "Axanar Productions", listOf(
            arrayOf("Axanar: Prelude to Axanar", "2014", "https://archive.org/details/axanar-prelude-to-axanar-hd-ondemand", ""),
            arrayOf("Axanar: The Vulcan Scene", "2015", "https://archive.org/details/axanar-the-vulcan-scene-hd-ondemand", ""),
            arrayOf("Axanar: Interlude", "2024", "https://archive.org/details/axanar-interlude-1080p-ondemand", ""),
            arrayOf("Axanar: The Icarus Maneuver", "2024", "https://archive.org/details/axanar-the-icarus-maneuver-hd-ondemand", ""),
            arrayOf("Axanar: The Decommissioning", "2024", "https://archive.org/details/axanar-the-decommissioning-hd-ondemand", ""),
            arrayOf("Axanar: Daedalus: Ships of the Four Years War", "2025", "https://archive.org/details/axanar-daedalus-hd-ondemand", ""),
            arrayOf("Axanar: The Gathering Storm", "2026", "https://archive.org/details/axanar-the-gathering-storm-720p-ondemand", ""))),
        WatchGroup("Roddenberry Archive", "OTOY · The Roddenberry Archive", listOf(
            arrayOf("765874: Unification", "2024", "https://www.youtube.com/watch?v=mgOZFny7F50", "645"),
            arrayOf("765874: Regeneration", "2023", "https://www.youtube.com/watch?v=_KXU2Ob8gYY", "125"),
            arrayOf("765874: Memory Wall", "2022", "https://www.youtube.com/watch?v=fzeznWVQu5o", "74"),
            arrayOf("The Further Adventures of James T. Kirk", "2025", "https://www.youtube.com/watch?v=P3pKl6ujOfA", "942"),
            arrayOf("Lost Voyages: Phase II and the Rebirth of Star Trek", "2025", "https://www.youtube.com/watch?v=JDmspn9k6Zg", "1867"),
            arrayOf("Return to Tomorrow (with \"Q\")", "2024", "https://www.youtube.com/watch?v=j881NIrfASY", "594"),
            arrayOf("Deep Space Nine... The World According to Quark", "2024", "https://www.youtube.com/watch?v=u2s0yrRSouI", "776"),
            arrayOf("The Next Generation (Returns)", "2023", "https://www.youtube.com/watch?v=KIt4ZglkHRo", "1015"),
            arrayOf("All the Enterprises - A to Z", "2023", "https://www.youtube.com/watch?v=ETVSm2AmYjc", "508"),
            arrayOf("The Cage (2022)", "2022", "https://www.youtube.com/watch?v=65ZtLReySGo", "449"),
            arrayOf("Behind The Scenes", "2022", "https://www.youtube.com/watch?v=0bDuT-4cFyg", "371"),
            arrayOf("William Shatner: In Conversation", "2024", "https://www.youtube.com/watch?v=9XgDzLd7Qlc", "1194"),
            arrayOf("Walter Koenig: In Conversation", "2025", "https://www.youtube.com/watch?v=Z3vzNfxpgZ8", "2189"),
            arrayOf("Nicholas Meyer: In Conversation", "2025", "https://www.youtube.com/watch?v=8rQjlaEp2BQ", "1913"),
            arrayOf("David Gerrold (Part One)", "2023", "https://www.youtube.com/watch?v=Wbl3wiAPb5I", "1306"),
            arrayOf("David Gerrold (Part Two)", "2023", "https://www.youtube.com/watch?v=fetcWmpkz14", "1647"),
            arrayOf("George Takei: A Remembrance of Gene's Gift", "2024", "https://www.youtube.com/watch?v=Lhu0DWPMJlw", "833"),
            arrayOf("Robin Curtis: Becoming Saavik", "2024", "https://www.youtube.com/watch?v=2FQ-L31pleQ", "503"))),
        WatchGroup("Inside the Roddenberry Archive", "Roddenberry", listOf(
            arrayOf("The True Story Behind TV's \"First\" Interracial Kiss", "2025", "https://www.youtube.com/watch?v=AbwJfTG0cCU", "689"),
            arrayOf("Is That Really V'ger?", "2025", "https://www.youtube.com/watch?v=WMjuCh5WKNg", "588"),
            arrayOf("We Found This Lost Actor from Star Trek: The Original Series", "2025", "https://www.youtube.com/watch?v=Fx9cTSyD8T8", "443"),
            arrayOf("What the Enterprise Could Have Looked Like in the 70s", "2025", "https://www.youtube.com/watch?v=5Dh-7pVcMZE", "631"),
            arrayOf("How One Fan Influenced Star Trek", "2025", "https://www.youtube.com/watch?v=_dmubpupi0A", "503"),
            arrayOf("Does Gene Roddenberry's Computer Still Work?", "2025", "https://www.youtube.com/watch?v=A71TsQn1cl4", "619")))))

    /** The franchise's rows of directly playable videos (see [WATCH]). */
    fun watchGroups(fr: Franchise): List<WatchGroup> = WATCH[fr.key].orEmpty()

    /** Official uploads a video search can't find (unlisted), by folded title and year: offered on the details screen. */
    private val OFFICIAL = mapOf(
        "765874 unification|2024" to arrayOf("765874 - Unification (4K)", "https://www.youtube.com/watch?v=mgOZFny7F50", "OTOY", "645"))

    /**
     * Official titles of a franchise that Wikidata doesn't link to it (765874: Unification, the Roddenberry Archive's
     * licensed Star Trek short, has no Wikidata entry): (imdb, title, year, "movie" | "series").
     */
    private val EXTRA = mapOf("startrek" to listOf(arrayOf("tt34710219", "765874: Unification", "2024", "movie")),
        // The 2003 miniseries that started the new series, and the Sci Fi Channel's webisode series between its seasons.
        "bsg" to listOf(arrayOf("tt0314979", "Battlestar Galactica: The Miniseries", "2003", "series"),
            arrayOf("tt0840800", "Battlestar Galactica: The Resistance", "2006", "series"),
            arrayOf("tt1338724", "Battlestar Galactica: The Face of the Enemy", "2008", "series")),
        // The MonsterVerse films Wikidata files under the series rather than the franchise (Godzilla vs. Kong has no
        // English label there).
        "godzilla" to listOf(arrayOf("tt3731562", "Kong: Skull Island", "2017", "movie"), arrayOf("tt5034838", "Godzilla vs. Kong", "2021", "movie"), arrayOf("tt32561550", "Godzilla x Kong: Supernova", "2027", "movie"), arrayOf("tt13929756", "Skull Island", "2023", "series")))

    /**
     * A word under the title on a details screen, by IMDb id, where the title and logo alone are another production's
     * (the 2003 miniseries and the 2004 series are both "Battlestar Galactica").
     */
    private val TITLE_NOTE = mapOf("tt0314979" to "Miniseries")

    /** [TITLE_NOTE]'s word for the title (English: translate for display), or null. */
    fun titleNote(imdbId: String?): String? = imdbId?.let { TITLE_NOTE[it] }

    /** Corrected first years, by IMDb id (Cinemeta's). */
    private val YEAR_FIX = mapOf("tt0407362" to 2004)

    /** Posters for titles Metahub has none for (the film's official artwork). */
    private val POSTER = mapOf("tt34710219" to "https://i.ytimg.com/vi/mgOZFny7F50/maxresdefault.jpg")

    /**
     * Documentaries about each franchise (its making, its cast, its fans), hand-checked against Cinemeta:
     * (imdb, title, year, "movie" | "series").
     */
    private val DOCS = mapOf(
        "startrek" to listOf(arrayOf("tt0292568", "Journey's End: The Saga of Star Trek: The Next Generation", "1994", "movie"), arrayOf("tt0120370", "Trekkies", "1997", "movie"), arrayOf("tt0364079", "Trekkies 2", "2004", "movie"), arrayOf("tt1946421", "The Captains", "2011", "movie"), arrayOf("tt2016901", "William Shatner's Get a Life!", "2012", "movie"), arrayOf("tt2880448", "Chaos on the Bridge", "2014", "movie"), arrayOf("tt4572820", "For the Love of Spock", "2016", "movie"), arrayOf("tt4512946", "Woman in Motion", "2021", "movie"), arrayOf("tt6332276", "What We Left Behind: Looking Back at Star Trek: Deep Space Nine", "2019", "movie")),
        "starwars" to listOf(arrayOf("tt1325014", "The People vs. George Lucas", "2010", "movie"), arrayOf("tt2949296", "I Am Your Father", "2015", "movie"), arrayOf("tt4558042", "Elstree 1976", "2015", "movie"), arrayOf("tt6289242", "Star Wars: Evolution of the Lightsaber Duel", "2015", "movie"), arrayOf("tt12162902", "Disney Gallery: The Mandalorian", "2020", "series"), arrayOf("tt19896784", "Light & Magic", "2022", "series"), arrayOf("tt13021790", "A Disturbance in the Force", "2023", "movie")),
        "mcu" to listOf(arrayOf("tt3591568", "Marvel Studios: Assembling a Universe", "2014", "movie"), arrayOf("tt14094206", "Marvel Studios: Assembled", "2021", "series")),
        "dc" to listOf(arrayOf("tt0499516", "Look, Up in the Sky! The Amazing Story of Superman", "2006", "movie"), arrayOf("tt1265589", "Batman Unmasked", "2008", "movie"), arrayOf("tt6067832", "Batman & Bill", "2017", "movie")),
        "middleearth" to listOf(arrayOf("tt0301246", "A Passage to Middle-earth: The Making of 'Lord of the Rings'", "2001", "movie"), arrayOf("tt9810488", "The Lord of the Rings - The Appendices Part 1: From Book to Vision", "2002", "movie")),
        "wizarding" to listOf(arrayOf("tt16116174", "Harry Potter 20th Anniversary: Return to Hogwarts", "2022", "movie")),
        "doctorwho" to listOf(arrayOf("tt0453422", "Doctor Who Confidential", "2005", "series"), arrayOf("tt12029866", "Doctor Who Am I", "2022", "movie"), arrayOf("tt21339170", "Doctor Who: Unleashed", "2024", "series")),
        "stargate" to listOf(arrayOf("tt43190993", "Stargate: The Movie that Started a Universe", "2026", "movie")),
        "bsg" to listOf(arrayOf("tt1195467", "Battlestar Galactica: Revealed", "2008", "movie"), arrayOf("tt1198334", "Battlestar Galactica: The Phenomenon", "2008", "movie"), arrayOf("tt1401100", "Battlestar Galactica: The Last Frakkin' Special", "2009", "movie"), arrayOf("tt1346953", "Battlestar Galactica: The Top 10 Things You Need to Know", "2009", "movie")),
        "alien" to listOf(arrayOf("tt8974964", "Memory: The Origins of Alien", "2019", "movie")),
        "bond" to listOf(arrayOf("tt2366308", "Everything or Nothing", "2012", "movie")),
        "indiana" to listOf(arrayOf("tt1024885", "The Adventures of Young Indiana Jones Documentaries", "2007", "series"), arrayOf("tt30023697", "Timeless Heroes: Indiana Jones and Harrison Ford", "2023", "movie")),
        "matrix" to listOf(arrayOf("tt0295432", "The Matrix Revisited", "2001", "movie")),
        "bttf" to listOf(arrayOf("tt0818086", "Back to the Future Part II: Behind-the-Scenes Special Presentation", "1989", "movie"), arrayOf("tt3118874", "Back in Time", "2015", "movie"), arrayOf("tt4525694", "OUTATIME: Saving the DeLorean Time Machine", "2016", "movie"), arrayOf("tt14251550", "Expedition: Back to the Future", "2021", "series")),
        "ghostbusters" to listOf(arrayOf("tt1446678", "Cleanin' Up the Town: Remembering Ghostbusters", "2019", "movie")),
        "apes" to listOf(arrayOf("tt0207332", "Behind the Planet of the Apes", "1998", "movie")),
        "madmax" to listOf(arrayOf("tt5855638", "Mad Max, univers brûlant", "2016", "series"), arrayOf("tt37482696", "It's a Mad Max World", "2025", "movie"), arrayOf("tt38237095", "Mad Max and the Genius of George Miller", "2025", "movie")),
        "toystory" to listOf(arrayOf("tt1059955", "The Pixar Story", "2007", "movie")))

    /** The poster to use instead of Metahub's, or null. */
    fun posterOverride(imdbId: String?): String? = imdbId?.let { POSTER[it] }

    /**
     * Full uploads a site search doesn't turn up, by IMDb id (a film), "id:season:episode" (an episode) or "id:*" (every
     * episode: one upload of the whole series): (site, page
     * URL, title, uploader, thumbnail, length in seconds). Listed first among the video-site sources on its details screen.
     */
    private val UPLOADS = mapOf(
        "tt1570337" to listOf(arrayOf("Odysee", "https://odysee.com/Great-Performances-%E2%80%94-Macbeth-(2010):0372c35eda4398572fb41e8680ff34474c6eb7ff", "Great Performances — Macbeth (2010)", "astro_baris", "https://thumbs.odycdn.com/473e68e1ea65de94a1a2af26a6ad8d30.webp", "9080")),
        "tt0840800:*" to listOf(arrayOf("Odysee", "https://odysee.com/Battlestar-Galactica---The-Resistance-Webisodes---Complete-1080p:2bc93f6e275fbadae9bbaa8009163cca5a0463c6", "Battlestar Galactica: The Resistance (all 10 webisodes)", "astro_baris", "https://thumbs.odycdn.com/3dfe07e2834e1748f37231e5334d6bb7.webp", "1554")),
        "tt0206501:30:10" to listOf(arrayOf("Odysee", "https://odysee.com/Infinite-Secrets---The-Genius-of-Archimedes-(2003,-PBS-Nova):549322cde2725b17e091981c57c09d19f2595115", "Infinite Secrets - The Genius of Archimedes (2003, PBS Nova)", "astro_baris", "https://thumbs.odycdn.com/c2fb0af705d9887f31605e92f7340adf.webp", "3176")))

    /** The film's (season 0 = no episode) or the episode's known uploads (see [UPLOADS]). */
    fun knownUploads(imdbId: String?, season: Int = 0, episode: Int = 0): List<WebVideos.Hit> =
        if (imdbId == null) emptyList() else (UPLOADS[imdbId + if (season > 0 || episode > 0) ":$season:$episode" else ""]
            ?: if (season > 0 || episode > 0) UPLOADS["$imdbId:*"] else null).orEmpty().map { WebVideos.Hit(it[0], it[1], it[2], it[3], it[4], durationText(it[5].toLong())) }

    /** The title's known official upload, or null. */
    fun officialUpload(title: String?, year: Int): WebVideos.Hit? {
        val key = (title ?: "").lowercase(Locale.ROOT).replace(Regex("""[^\p{L}\p{N}]+"""), " ").trim() + "|" + year
        val o = OFFICIAL[key] ?: return null
        val yt = Regex("""[?&]v=([A-Za-z0-9_-]{11})""").find(o[1])?.groupValues?.get(1)
        return WebVideos.Hit("YouTube", o[1], o[0], o[2], yt?.let { "https://i.ytimg.com/vi/$it/hqdefault.jpg" }, durationText(o[3].toLong()))
    }

    /** Well-known fan productions per franchise key: (imdb, title, year, "series" | "movie"). */
    private val FAN: Map<String, List<Array<String>>> = mapOf(
        "startrek" to listOf(
            arrayOf("tt2732442", "Star Trek Continues", "2013", "series"),
            arrayOf("tt3302086", "Star Trek: Axanar", "2014", "movie"),
            arrayOf("tt0458122", "Star Trek Phase II", "2004", "series"),
            arrayOf("tt0467491", "Star Trek: Hidden Frontier", "2000", "series"),
            arrayOf("tt2621446", "Star Trek: Renegades", "2015", "series"),
            arrayOf("tt3854562", "Star Trek: Horizon", "2016", "movie"),
            arrayOf("tt2074442", "Star Trek: Odyssey", "2007", "series"),
            arrayOf("tt16125624", "Starship Exeter", "2002", "series"),
            arrayOf("tt4669408", "Star Trek: Captain Pike", "2016", "movie"),
            arrayOf("tt9753990", "Star Trek First Frontier", "2020", "movie"),
            arrayOf("tt0112959", "Endless Winter", "1995", "movie"),
            arrayOf("tt2777500", "Star Trek: The Helena Chronicles", "2008", "series"),
            arrayOf("tt3122952", "Star Trek: Origins", "2013", "series"),
            arrayOf("tt2700916", "Star Trek I: Specter of the Past", "2010", "movie"),
            arrayOf("tt7326872", "Star Trek II: Retribution", "2012", "movie"),
            arrayOf("tt7328912", "Star Trek III: Redemption", "2013", "movie"),
            arrayOf("tt1977921", "Star Trek: Federation One", "2008", "series"),
            arrayOf("tt9874290", "Star Trek: Incident at Beta 9", "2002", "movie"),
            arrayOf("tt1206087", "Star Trek: Operation Beta Shield", "2008", "movie"),
            arrayOf("tt9149834", "Star Trek: Secret Voyage", "2012", "series"),
            arrayOf("tt4664096", "Starship Farragut", "2007", "series"),
            arrayOf("tt3990908", "The Red Shirt Diaries", "2014", "series"),
            arrayOf("tt7243552", "USS Angeles: The Price of Duty", "1998", "movie"),
            arrayOf("tt10003818", "Star Trek: Aurora", "2012", "series"),
            arrayOf("tt9881570", "Star Trek: Eagle", "2009", "series"),
            arrayOf("tt7309462", "Star Trek: Reliant", "2012", "series"),
            arrayOf("tt2779140", "Star Trek: Intrepid", "2007", "series"),
            arrayOf("tt7354414", "Star Trek: The Romulan Wars", "2006", "series"),
            arrayOf("tt10102888", "Stone Trek", "2001", "series"),
            arrayOf("tt7245118", "Voyages of the USS Angeles", "1999", "series"),
            arrayOf("tt50901341", "Relentless Dawn: A Star Trek Fan Production", "2026", "series")),
        "starwars" to listOf(
            arrayOf("tt5508566", "The Dark Resurgence: A Star Wars Story", "2018", "movie"),
            arrayOf("tt5529680", "Darth Maul: Apprentice", "2016", "movie"),
            arrayOf("tt0457489", "Star Wars: Revelations", "2005", "movie"),
            arrayOf("tt7668272", "Star Wars: Origins", "2019", "movie"),
            arrayOf("tt10477482", "Last Trial: A Star Wars Collateral Story", "2020", "movie"),
            arrayOf("tt9475088", "Vader: A Star Wars Theory Fan Series", "2018", "series"),
            arrayOf("tt0340788", "The Jedi Hunter", "2002", "movie"),
            arrayOf("tt2199603", "Star Wars Uncut: Director's Cut", "2012", "movie"),
            arrayOf("tt38674466", "Vader Blackout: A Star Wars Fan Film", "2025", "movie"),
            arrayOf("tt4401260", "Forsaken: A Star Wars Fan Film", "2015", "movie"),
            arrayOf("tt15081196", "Revan: A Star Wars Fan Film", "0", "movie"),
            arrayOf("tt43650339", "Vader Whiteout: A Star Wars Fan Film", "0", "movie"),
            arrayOf("tt21625618", "star wars future forces fan film", "2016", "movie"),
            arrayOf("tt4600820", "The Betrayal: Epic Star Wars Fan Film", "2015", "series"),
            arrayOf("tt13259826", "Conflict: A Star Wars Fan Series", "2019", "series")),
        "mcu" to listOf(
            arrayOf("tt13904644", "Spider-Man: Lotus", "2023", "movie"),
            arrayOf("tt2416834", "Do Not Fall in New York City", "2012", "movie"),
            arrayOf("tt0360619", "Spiderman - The Green Goblin's Last Stand", "1992", "movie"),
            arrayOf("tt3658536", "Marvel Zombies vs. Army of Darkness", "2013", "movie"),
            arrayOf("tt6661466", "Hero or Menace: A Marvel Comic Fan Film", "2014", "movie"),
            arrayOf("tt26910893", "Spider-Man Dead No More (Fan Film)", "2023", "movie"),
            arrayOf("tt18295622", "Spider-Man 3: The Raimi Cut (Fan-Film)", "2022", "movie"),
            arrayOf("tt32765159", "One Reason (A Punisher Fan Film)", "0", "series"),
            arrayOf("tt43487478", "Spider-Man: Miles Beyond (Fan Series)", "2027", "series")),
        "dc" to listOf(
            arrayOf("tt0430154", "Grayson", "2004", "movie"),
            arrayOf("tt4113712", "Nightwing: The Series", "2014", "series"),
            arrayOf("tt7836426", "Batman Beyond Arkham Fan Film", "0", "movie"),
            arrayOf("tt21806092", "Batman now (Fan film)", "2017", "movie"),
            arrayOf("tt16914522", "Batman: The Fan Series", "2020", "series"),
            arrayOf("tt28087561", "The Dark Knight Returns: A Batman Fan Series", "0", "series"),
            arrayOf("tt5950026", "Quentin Tarantino's Suicide Squad", "2016", "movie"),
            arrayOf("tt4817430", "Ash Vs. Lobo and the DC Dead", "2016", "movie"),
            arrayOf("tt35004793", "Titans of Tomorrow: The Awakening (Part 1) | DC Comics Fan Film", "2026", "movie"),
            arrayOf("tt14222780", "Supergirl: Fan Film Series (DC Comics/Superheroine/Short movie/Fan Film)", "2020", "series"),
            arrayOf("tt15445672", "Wonder Woman: Fan Film Series - DC Comics/Superheroine/Short movie/Fan Film", "2021", "series")),
        "xmen" to listOf(
            arrayOf("tt33501913", "Rise of the Sentinels (X-Men Fan Film)", "0", "movie")),
        "middleearth" to listOf(
            arrayOf("tt1301303", "Born of Hope", "2009", "movie"),
            arrayOf("tt1323925", "The Hunt for Gollum", "2009", "movie"),
            arrayOf("tt13282980", "Fog on the Barrow-Downs", "2022", "movie")),
        "wizarding" to listOf(
            arrayOf("tt6977356", "Voldemort: Origins of the Heir", "2018", "movie")),
        "doctorwho" to listOf(
            arrayOf("tt5491802", "Doctor Who Fan Film Series", "2013", "series"),
            arrayOf("tt9387552", "Doctor Who: Fan Film", "0", "series"),
            arrayOf("tt7846090", "Ewan's Doctor Who (Fan-Film)", "2015", "series"),
            arrayOf("tt3721492", "T.R.A.C.E.: A Doctor Who Fan Film", "2014", "series"),
            arrayOf("tt6550870", "Doctor Who FanFilm Series: MB & Homeland", "2006", "series"),
            arrayOf("tt12935012", "Doctor Who FanFilm Series: DC63 Productions", "2013", "series"),
            arrayOf("tt5601464", "Doctor Who: Fan Series", "2013", "series"),
            arrayOf("tt5803446", "Doctor Who: Fan Series", "2010", "series"),
            arrayOf("tt4199818", "Doctor Who Fan Series", "2014", "series"),
            arrayOf("tt5426518", "Doctor Who Fan Series", "2007", "series"),
            arrayOf("tt8946308", "Doctor Who Fan Series", "0", "series"),
            arrayOf("tt11339966", "Doctor Who Fan Series 1", "2019", "series"),
            arrayOf("tt7008474", "Doctor Who (Fan Made Youtube Series)", "0", "series")),
        "indiana" to listOf(
            arrayOf("tt21198446", "Quest for Excalibur: An Indiana Jones Fan Film", "0", "movie")),
        "pokemon" to listOf(
            arrayOf("tt1831736", "Pokémon Apokélypse", "2010", "movie"),
            arrayOf("tt4260428", "Pokemon Adventure (Fan Film)", "0", "movie")),
        "other" to listOf(
            arrayOf("tt4475970", "Power/Rangers", "2015", "movie"),
            arrayOf("tt8307814", "Alzur's Legacy", "2019", "movie"),
            arrayOf("tt2034756", "Portal: No Escape", "2011", "movie"),
            arrayOf("tt1857695", "Escape from City-17: Part One", "2009", "movie"),
            arrayOf("tt2622500", "Sonic", "2013", "movie")),
    )

    private val cache = ConcurrentHashMap<String, List<Entry>>()
    @Volatile private var fanFilms: List<Array<String>>? = null // (imdb, label, year, franchise qid or "", based-on label or "")
    /** Set once at start-up (a folder in the app's cache); null keeps the answers in memory only. */
    @Volatile var dir: java.io.File? = null
    private const val KEEP_MS = 3L * 24 * 60 * 60 * 1000

    /** By version too: the hand-checked lists above are part of what is saved. */
    private fun file(name: String) = dir?.let { java.io.File(it, "$name-${BuildConfig.VERSION_CODE}.json") }

    /** The saved answer [name]; [old] also takes one past its time (Wikidata not answering). */
    private fun saved(name: String, old: Boolean = false): String? {
        val f = file(name) ?: return null
        val age = System.currentTimeMillis() - f.lastModified()
        if (!old && (age < 0 || age > KEEP_MS)) return null
        return runCatching { if (f.isFile) f.readText() else null }.getOrNull()
    }

    private fun save(name: String, text: String) {
        val f = file(name) ?: return
        runCatching {
            f.parentFile?.mkdirs()
            val tmp = java.io.File(f.parentFile, f.name + ".tmp")
            tmp.writeText(text)
            tmp.renameTo(f)
        }
    }

    fun encodeEntries(list: List<Entry>): String = org.json.JSONArray().apply {
        list.forEach { put(org.json.JSONArray().put(it.imdbId).put(it.title).put(it.year).put(it.kind).put(it.series)) }
    }.toString()

    fun decodeEntries(raw: String?): List<Entry>? = runCatching {
        val a = org.json.JSONArray(raw ?: return null)
        (0 until a.length()).map { a.getJSONArray(it).let { e -> Entry(e.getString(0), e.getString(1), e.getInt(2), e.getString(3), e.getBoolean(4)) } }
    }.getOrNull()

    private fun encodeCounts(c: Map<String, IntArray>): String = JSONObject().apply {
        c.forEach { (k, v) -> put(k, org.json.JSONArray().put(v[0]).put(v[1])) }
    }.toString()

    private fun decodeCounts(raw: String?): Map<String, IntArray>? = runCatching {
        val o = JSONObject(raw ?: return null)
        o.keys().asSequence().associateWith { k -> o.getJSONArray(k).let { intArrayOf(it.getInt(0), it.getInt(1)) } }
    }.getOrNull()

    private val UA = "CosmiStream/" + BuildConfig.VERSION_NAME + " (https://codefloe.com/BarisBayraktar/CosmiStream)"

    fun byKey(key: String): Franchise = ALL.firstOrNull { it.key == key } ?: ALL[0]

    /** The franchise's titles: series and films (by year), then fan productions; null when Wikidata didn't answer. */
    fun load(fr: Franchise, lang: String?): List<Entry>? {
        val l = MultiLangTitles.normalizeLang(lang).ifEmpty { "en" }
        val key = "${fr.key}|$l"
        cache[key]?.let { return it }
        val name = "${fr.key}-$l"
        decodeEntries(saved(name))?.let { cache[key] = it; return it }
        val out = LinkedHashMap<String, Entry>()
        if (fr.qid != null) {
            val rows = rows("SELECT ?f ?fLabel ?imdb ?kind (MIN(?y) AS ?year) WHERE { " +
                "VALUES ?fr { " + fr.qids.joinToString(" ") { "wd:$it" } + " } ?f wdt:P8345|wdt:P179/wdt:P8345 ?fr . ?f wdt:P345 ?imdb . FILTER(STRSTARTS(?imdb, \"tt\")) ?f wdt:P31 ?t . " +
                "OPTIONAL { ?f wdt:P577|wdt:P580 ?d . BIND(YEAR(?d) AS ?y) } " +
                "BIND(IF(EXISTS { ?f wdt:P31|wdt:P136 wd:Q2301591 }, \"fan\", IF(EXISTS { ?t wdt:P279* wd:Q5398426 }, \"series\", " +
                "IF(EXISTS { ?t wdt:P279* wd:Q11424 }, \"movie\", \"other\"))) AS ?kind) FILTER(?kind != \"other\") " +
                "FILTER NOT EXISTS { ?f wdt:P31/wdt:P279* wd:Q21191270 } " +
                "SERVICE wikibase:label { bd:serviceParam wikibase:language \"" + (if (l == "en") "en" else "$l,en") + "\". } } " +
                "GROUP BY ?f ?fLabel ?imdb ?kind") ?: return decodeEntries(saved(name, old = true))
            for (r in rows) {
                val imdb = value(r, "imdb")
                val title = value(r, "fLabel")
                if (!Regex("""tt\d+""").matches(imdb) || title.isEmpty() || Regex("""Q\d+""").matches(title) || imdb in out) continue
                val kind = value(r, "kind")
                out[imdb] = Entry(imdb, title, value(r, "year").toIntOrNull() ?: 0, kind, kind == "series")
            }
        }
        // Fan productions: the hand-checked list first, then Wikidata's fan films that belong to or name the franchise.
        // Years Wikidata gets wrong (the 2004 series dated by the 2003 miniseries it followed).
        for ((id, y) in YEAR_FIX) out[id]?.let { out[id] = it.copy(year = y) }
        // Documentaries: their own row, also when Wikidata filed one under the franchise's films.
        for (e in DOCS[fr.key].orEmpty()) out[e[0]] = Entry(e[0], e[1], e[2].toInt(), "doc", e[3] == "series")
        for (e in EXTRA[fr.key].orEmpty()) out.getOrPut(e[0]) { Entry(e[0], e[1], e[2].toInt(), e[3], e[3] == "series") }
        for (e in FAN[fr.key].orEmpty()) out.getOrPut(e[0]) { Entry(e[0], e[1], e[2].toInt(), "fan", e[3] == "series") }
        for (ff in fanFilms()) {
            if (ff[0] in out) continue
            if (belongsTo(fr, ff)) out[ff[0]] = Entry(ff[0], ff[1], ff[2].toIntOrNull() ?: 0, "fan", false)
        }
        fun rank(k: String) = when (k) { "series" -> 0; "movie" -> 1; else -> 2 }
        val list = out.values.sortedWith(Comparator { a, b ->
            val ka = rank(a.kind)
            val kb = rank(b.kind)
            when {
                ka != kb -> ka.compareTo(kb)
                a.kind == "fan" -> 0 // the hand-checked order (best known first)
                else -> (if (a.year <= 0) 9999 else a.year).compareTo(if (b.year <= 0) 9999 else b.year)
            }
        })
        cache[key] = list
        // Without Wikidata's fan films the list is short: asked again next start.
        if (fanFilms != null) save(name, encodeEntries(list))
        return list
    }

    @Volatile private var counts: Map<String, IntArray>? = null

    /**
     * How many series and films each franchise has on Wikidata (qid to [series, films]), in one query for all;
     * null when Wikidata didn't answer (asked again next time).
     */
    fun counts(): Map<String, IntArray>? {
        counts?.let { return it }
        decodeCounts(saved("counts"))?.let { counts = it; return it }
        val values = ALL.flatMap { it.qids }.joinToString(" ") { "wd:$it" }
        val rows = rows("SELECT ?fr ?kind (COUNT(DISTINCT ?f) AS ?n) WHERE { VALUES ?fr { $values } " +
            "?f wdt:P8345|wdt:P179/wdt:P8345 ?fr . ?f wdt:P345 ?imdb . FILTER(STRSTARTS(?imdb, \"tt\")) ?f wdt:P31 ?t . " +
            "BIND(IF(EXISTS { ?t wdt:P279* wd:Q5398426 }, \"series\", IF(EXISTS { ?t wdt:P279* wd:Q11424 }, \"movie\", \"other\")) AS ?kind) " +
            "FILTER(?kind != \"other\") FILTER NOT EXISTS { ?f wdt:P31/wdt:P279* wd:Q21191270 } " +
            "FILTER NOT EXISTS { ?f wdt:P31|wdt:P136 wd:Q2301591 } } GROUP BY ?fr ?kind") ?: return decodeCounts(saved("counts", old = true))
        val out = HashMap<String, IntArray>()
        for (r in rows) {
            val qid = value(r, "fr").substringAfterLast('/')
            out.getOrPut(qid) { IntArray(2) }[if (value(r, "kind") == "series") 0 else 1] = value(r, "n").toIntOrNull() ?: 0
        }
        counts = out
        save("counts", encodeCounts(out))
        return out
    }

    /** (series, films) of a franchise from [counts] (summed over its Wikidata items), or null. */
    fun countsFor(fr: Franchise, counts: Map<String, IntArray>?): IntArray? {
        if (counts == null || fr.qid == null) return null
        val sum = IntArray(2)
        for (q in fr.qids) counts[q]?.let { sum[0] += it[0]; sum[1] += it[1] }
        for (e in EXTRA[fr.key].orEmpty()) sum[if (e[3] == "series") 0 else 1]++
        return sum
    }

    /** The franchise's fan productions in the hand-checked list (Wikidata's are added when the franchise opens). */
    fun knownFanCount(fr: Franchise): Int = FAN[fr.key]?.size ?: 0

    /** A Wikidata fan film is the franchise's when Wikidata says so, or when its name or source names the franchise. */
    private fun belongsTo(fr: Franchise, ff: Array<String>): Boolean {
        if (fr.qid != null && ff[3] in fr.qids) return true
        val hay = (ff[1] + " " + ff[4]).lowercase(Locale.ROOT)
        if (fr.qid == null) {
            // "Other fan films": the ones no listed franchise claims (by Wikidata, by name, or in its hand-checked list).
            if (FAN.any { (k, v) -> k != fr.key && v.any { it[0] == ff[0] } }) return false
            return ALL.none { it.qid != null && belongsTo(it, ff) }
        }
        return fr.keywords.any { hay.contains(it) }
    }

    /** All Wikidata fan films with an IMDb id (English labels: they are matched by name), fetched once. */
    private fun fanFilms(): List<Array<String>> {
        fanFilms?.let { return it }
        val rows = rows("SELECT ?imdb ?fLabel (MIN(?y) AS ?year) (SAMPLE(?fr) AS ?franchise) " +
            "(SAMPLE(?bLabel) AS ?based) WHERE { { ?f wdt:P31 wd:Q2301591 } UNION { ?f wdt:P136 wd:Q2301591 } " +
            "?f wdt:P345 ?imdb . FILTER(STRSTARTS(?imdb, \"tt\")) FILTER NOT EXISTS { ?f wdt:P31/wdt:P279* wd:Q21191270 } " +
            "OPTIONAL { ?f wdt:P577 ?d . BIND(YEAR(?d) AS ?y) } OPTIONAL { ?f wdt:P8345 ?fr } " +
            "OPTIONAL { ?f wdt:P144 ?b . ?b rdfs:label ?bLabel . FILTER(LANG(?bLabel) = \"en\") } " +
            "SERVICE wikibase:label { bd:serviceParam wikibase:language \"en\". } } GROUP BY ?imdb ?fLabel") ?: return emptyList()
        val out = rows.mapNotNull { r ->
            val imdb = value(r, "imdb")
            val label = value(r, "fLabel")
            if (!Regex("""tt\d+""").matches(imdb) || label.isEmpty() || Regex("""Q\d+""").matches(label)) null
            else arrayOf(imdb, label, value(r, "year"), value(r, "franchise").substringAfterLast('/', ""), value(r, "based"))
        }
        fanFilms = out
        return out
    }

    private fun value(row: JSONObject, name: String): String = row.optJSONObject(name)?.optString("value")?.trim().orEmpty()

    private fun rows(sparql: String): List<JSONObject>? {
        val url = "https://query.wikidata.org/sparql?format=json&query=" + URLEncoder.encode(sparql, "UTF-8")
        val conn = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull() ?: return null
        return try {
            conn.connectTimeout = 8_000
            conn.readTimeout = 40_000
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", "application/sparql-results+json")
            if (conn.responseCode != 200) return null
            val body = conn.inputStream.use { input ->
                val buf = ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                var total = 0
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    total += n
                    if (total > 8 * 1024 * 1024) return null
                    buf.write(chunk, 0, n)
                }
                String(buf.toByteArray(), Charsets.UTF_8)
            }
            val arr = JSONObject(body).optJSONObject("results")?.optJSONArray("bindings") ?: return emptyList()
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }
}
