<p align="center">
  <img src="docs/assets/cosmistream-logo-dark.png" alt="CosmiStream (donker)" width="180" />
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="docs/assets/cosmistream-logo-light.png" alt="CosmiStream (licht)" width="180" />
</p>

# CosmiStream

[![Get it on Obtainium](docs/assets/badge_obtainium.svg)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%7D%22%7D) [![Get it on Barış' F-Droid Repo](docs/assets/badge_fdroid.svg)](https://barisbayraktar.codefloe.page/fdroid-repo/)

[English](README.md) · [Türkçe](README.tr.md) · [Deutsch](README.de.md) · [Español](README.es.md) · [Français](README.fr.md) · [Italiano](README.it.md) · [Português](README.pt.md) · [Русский](README.ru.md) · **Nederlands** · [Polski](README.pl.md) · [日本語](README.ja.md) · [한국어](README.ko.md) · [中文](README.zh.md) · [العربية](README.ar.md)

CosmiStream is een vrij (GPLv3+) mediacenter met privacy voorop voor **GNU/Linux**, **Android** en **Android TV**, met
experimentele builds voor **Windows**, **macOS**, de **BSD's** (FreeBSD, OpenBSD, NetBSD, DragonFly BSD),
**GNU/Hurd** en **smart-tv's van Samsung (Tizen) / LG (webOS)**.
Het brengt je add-on-streams, torrents, je eigen Jellyfin- / Emby- / Silo-server, lokale bestanden, Live TV en officiële
YouTube-content samen in één speler — met Trakt, FOSS- en cloudkijktrackers, een releasekalender, een 10-foot tv-interface
op zowel Android TV als pc, en Samen kijken, zonder advertenties, analytics, accounts of Google-diensten.

<a id="ai-disclosure"></a>

> [!IMPORTANT]
> **Menselijke review is welkom.** Lees je de code, test je een build of controleer je de beveiliging, open dan een issue of pull request op [CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream): elke bevinding helpt.
>
> **AI-verantwoording.** Ik ben student astrofysica zonder eerdere ervaring met het ontwikkelen van mediacenter-apps, dus CosmiStream is ontwikkeld
> met substantiële hulp van AI, onder mijn regie en met mijn tests, review en iteratie.
>
> Voor de transparantie host ik mijn met AI ondersteunde softwareprojecten op CodeFloe, waar van toepassing met een spiegel op
> GitHub, en niet op Codeberg. Mijn Codeberg-account reserveer ik voor onderzoek en software die niet of slechts licht met
> AI-hulp is gemaakt.
>
> CosmiStream blijft vrije software: de broncode is openbaar, het gebruik van AI-hulp wordt openlijk vermeld, en review en
> bijdragen van de community zijn welkom.

## Schermafbeeldingen

### Tv en telefoon

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/home.jpg" alt="Start op Android TV en op een telefoon" />
      <h3>Start</h3>
      Een billboard met wat populair is, Top 10 vandaag, en rijen uit Cinemeta, je add-ons, Jellyfin en Trakt.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/details.jpg" alt="De pagina van een serie op Android TV en op een telefoon" />
      <h3>Titelpagina's</h3>
      Beoordelingen, cast, seizoenen en elke stream uit je add-ons, torrents, plugins en Jellyfin in één lijst.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/episodes.jpg" alt="De cast en trailers van een film op Android TV" />
      <h3>Cast, afleveringen en trailers</h3>
      Seizoenen en afleveringen met hun artwork, de cast, en trailers die in de app afspelen.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/discover.jpg" alt="Tekenfilms op Android TV en Ontdekken op een telefoon" />
      <h3>Ontdekken, documentaires en tekenfilms</h3>
      Bladeren op type en genre, plus gratis documentaires, tekenfilms en theater van hun eigen sites.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/live-tv.jpg" alt="Een lijst met Live TV-kanalen op Android TV" />
      <h3>Live TV</h3>
      Gratis kanalen per land en categorie, Pluto TV, je eigen M3U-afspeellijsten, Xtream Codes- en Stalker-portals, met
      tv-gidsen en terugkijken.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/subtitles.jpg" alt="Instellingen voor de weergave van ondertitels met een live voorbeeld op Android TV" />
      <h3>Ondertiteling</h3>
      Online ondertitels in jouw talen, en hun grootte, kleur en achtergrond met een live voorbeeld.
    </td>
  </tr>
</table>

### Op de desktop

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-home.jpg" alt="Start in de desktop-app op GNU/Linux" />
      <h3>Start</h3>
      Dezelfde bibliotheek op GNU/Linux, Windows, macOS en de BSD's, in een venster met de eigen titelbalk van CosmiStream.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-details.jpg" alt="De pagina van een serie met haar seizoenen en afleveringen in de desktop-app" />
      <h3>Titelpagina's</h3>
      Seizoenen, afleveringen, beoordelingen en elke bron, met een onthouden plek om verder te kijken.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-player.jpg" alt="De desktopspeler met zijn bediening" />
      <h3>Speler</h3>
      mpv binnen het venster (native op Wayland), met ondertitels, streams, casten en Samen kijken.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-live-tv.jpg" alt="Live TV-kanalen met hun programmagids in de desktop-app" />
      <h3>Live TV</h3>
      Kanalen per land en categorie met wat er nu en straks op is, plus Xtream Codes, Stalker-portals, je eigen
      afspeellijsten, terugkijken en opnemen.
    </td>
  </tr>
</table>

### Instellingen

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-interface.jpg" alt="Interface-instellingen" />
      <b>Interface</b><br />Zoom, tekstgrootte, taal, tv-modus, titelbalk en navigatie-indeling.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-subtitles.jpg" alt="Instellingen voor de weergave van ondertitels met een live voorbeeld" />
      <b>Audio &amp; ondertitels</b><br />Talen, online ondertitels, en hun uiterlijk met een live voorbeeld.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-player.jpg" alt="Spelerinstellingen" />
      <b>Speler</b><br />Spelerengine, Dolby Vision, hardwaredecodering, surroundgeluid en segmenten overslaan.
    </td>
  </tr>
</table>

## Inhoud

- [Schermafbeeldingen](#schermafbeeldingen)
- [Hoogtepunten](#hoogtepunten)
- [Wijzigingen](#wijzigingen)
- [Installatie](#installatie)
- [Aan de slag](#aan-de-slag)
- [Desktophandleiding](#desktophandleiding)
  - [Start, Ontdekken, Bibliotheek en Kalender](#start-ontdekken-bibliotheek-en-kalender)
  - [Franchises](#franchises)
  - [Titelpagina's en streams](#titelpaginas-en-streams)
  - [De speler](#de-speler)
  - [Live TV en IPTV](#live-tv-en-iptv)
  - [YouTube](#youtube)
  - [Samen kijken](#samen-kijken)
  - [Downloads en lokale bestanden](#downloads-en-lokale-bestanden)
  - [Add-ons, Marktplaats en Webbronnen](#add-ons-marktplaats-en-webbronnen)
  - [Jellyfin, Emby & Silo](#jellyfin-emby--silo)
  - [Trakt en kijktrackers](#trakt-en-kijktrackers)
  - [Overzicht van de instellingen](#overzicht-van-de-instellingen)
- [Android en Android TV](#android-en-android-tv)
  - [CosmiStream TV (de Android TV-app)](#cosmistream-tv-de-android-tv-app)
- [Bestanden en privacy](#bestanden-en-privacy)
- [Beveiliging](#beveiliging)
- [Bouwen vanaf de broncode](#bouwen-vanaf-de-broncode)
- [Zelf gehoste notifier](#zelf-gehoste-notifier-nieuwe-afleveringen--releases)
- [Automatische builds en releases](#automatische-builds-en-releases)
- [Teststatus](#teststatus)
- [Projectstructuur en verdere documentatie](#projectstructuur-en-verdere-documentatie)
- [AI-verantwoording](#ai-disclosure)
- [Licentie](#licentie)

## Hoogtepunten

- **Eén bibliotheek voor alles:** Stremio-compatibele add-ons, **CloudStream `.cs3`-repository's & -plugins**
  (native op Android en via een dex2jar-brug op GNU/Linux, met directe streams in Bronnen), ZIP's van Kodi-add-ons
  & -repository's (met een ingebouwde Kodi-browser & Python-runtime op de desktop), torrents die al streamen terwijl ze
  downloaden, Jellyfin (films, series, muziek, foto's, boeken), lokale bestanden, downloads, Live TV / IPTV, Pluto TV en
  officiële volledige afleveringen van geverifieerde YouTube-kanalen.
- **Franchises:** Star Trek, Star Wars, het MCU, DC, het MonsterVerse, Midden-aarde, Doctor Who en
  meer, elk met hun series, films, documentaires, **featurettes** en **fanproducties** (Axanar, het
  Roddenberry Archive en andere fanfilms, rechtstreeks afgespeeld vanaf waar hun makers ze publiceren), uit Wikidata,
  met de hand gecontroleerde lijsten en YouTube.
- **Een echte speler met GPU-upscaling:** mpv ingebed in het venster op X11/XWayland of native op Wayland
  met fractionele schaling, VRR en Wayland-HDR (VLC als terugvaloptie, of elke externe speler die je kiest), met
  spoorselectie, online ondertitels die bij de afgespeelde release passen (en boven de bediening worden getild zolang die
  zichtbaar is), intro / samenvatting / aftiteling overslaan, Hierna, SponsorBlock, HDR-afhandeling, peergezondheid van
  torrents, **18 GLSL-presets voor upscaling & verscherping** (NVIDIA NIS, ArtCNN neurale upscaling, in de stijl van Sony
  Reality Creation XR, AMD CAS, Anime4K v4, FSRCNNX) op zowel desktop als Android, en een optionele
  **VapourSynth / NVIDIA RTX VSR (`.vpy`)**-filterhook op GNU/Linux.
- **Synchronisatie & trackers:** één geïntegreerde **Instellingen → Trackers** die Trakt (scrobbling, volledige
  kijkgeschiedenis direct in de Bibliotheek, kijklijst in twee richtingen en Hierna) combineert met zelf gehoste
  FOSS-trackers (**MediaTracker**, **Ryot**, **Yamtrack**, **Watcharr**, eigen Jellyfin-/JSON-webhooks) en cloudtrackers
  (**Letterboxd**, **Simkl**, **MDBList**), voortgang van animelijsten via **AniList / MyAnimeList**; bekeken-badges per
  titel en een releasekalender voor gevolgde series.
- **10-foot Cinema-tv-interface (Android TV, Samsung / LG & pc):** bioscoopindeling met een pictogrammenbalk links op
  Android TV en een bovenbalk op Samsung / LG (**Home**, **Ontdekken**, **Documentaires**, **Theater**, **Tekenfilms**,
  **Franchises** op Android TV, **Live TV**, **Bibliotheek**, **Instellingen**), een dunne focusring in de accentkleur
  van het thema waarbij de gefocuste poster naar voren springt zoals de kaarten van de Android TV-launcher, een
  paginabrede hero met live focusvoorbeeld, een genummerde rij Top 10 vandaag, nette kaartbijschriften van 2 regels,
  geanimeerd torrentbufferen, **synchronisatie met Android TV-startschermkanalen & Play Next** (een Live TV-kanaal
  met je kanalen met ster dat live afspeelt zodra het focus krijgt), soepele navigatie met afstandsbediening /
  toetsenbord op pc, en een directe schakelaar voor de tv-modus op de desktop-pc (`Ctrl+Shift+T`).
- **Samen kijken:** gesynchroniseerd afspelen met vrienden via het Syncplay-protocol (desktop, Android, tv).
- **Add-on-Marktplaats & catalogi op Start:** blader door en installeer 700+ community-add-ons van stremio-addons.net,
  de officiële collectie van Stremio en de officiële repository van Kodi (plus het uploaden van `.zip`-archieven met
  Kodi-add-ons & -repository's en native `stremio://`-links); geïnstalleerde catalogus-add-ons verschijnen automatisch
  als rijen op Start.
- **Van jou:** automatische detectie van de apparaattaal in **14 talen** (handmatig aan te passen in Instellingen →
  Interface), lokale profielen met ingebouwde profielfoto's of je eigen foto, een keuze uit getekende achtergronden voor
  "Kies een profiel" (astro & bioscoop, sciencefiction, strip) in de tint van je thema, 10 thema's plus eigen
  JSON-thema's, de bestandsvensters van het systeem op de desktop (met een eigen bestandskiezer die het thema volgt voor de tv-modus en voor
  Android- / Android TV-apparaten zonder systeembestandskiezer), interfacezoom en tekstgrootte, back-up en herstel.
- **Thuis op de desktop:** een titelbalk getekend in het thema van de app (in Breeze-stijl: het app-pictogram, ∨ ∧ en een
  rondje om te sluiten, afgeronde hoeken; dialogen tonen hun titel gecentreerd) op Windows, en optioneel op GNU/Linux,
  BSD en GNU/Hurd; op macOS een titelbalk in thema met de native verkeerslichten. Menu's (**Bestand**, **Ga naar**,
  **Weergave**, **Help**) in het globale menu van de desktop: het paneel van Plasma op X11 en Wayland, panelen in
  Unity-stijl, en de menubalk van macOS.
- **Privé en gehard:** geen advertenties, geen analytics, geen telemetrie, geen account. Alles wordt op je apparaat
  opgeslagen. Op de desktop (GNU/Linux, Windows, macOS) draaien CloudStream- en Kodi-add-ons in een sandbox zonder toegang tot je thuismap, en
  desktopupdates worden alleen geïnstalleerd als hun releasehandtekening klopt (zie [Beveiliging](#beveiliging)).

## Wijzigingen

De nieuwste versies; [alle uitgaven](https://codefloe.com/BarisBayraktar/CosmiStream/releases) hebben de volledige
notities. De desktop-, Android- en Android TV-apps tonen **Nieuw in deze versie** voordat ze een update
installeren, met de notities van elke versie sinds de jouwe (hooguit de laatste 10).

**0.7.10**

- Picture-in-Picture op PC, Android en YouTube vernieuwd (±10 s, hoek-snapping, zenderwissel en echte beeldverhouding)
- PC-achtergronden (Instellingen → Thema’s): Sterrennacht, Kosmische nevel, Noorderlicht, Sterrenbeelden, Bioscoopgloed en eigen afbeelding
- Echte add-on-logo’s en vernieuwd „Add-on toevoegen“-venster met live voorbeeld
- Hover-trailers nu met geluid, laadindicator en ook op „Verder kijken“-kaarten
- Schakelaar „Meldingen ontvangen voor nieuwe afleveringen“ op seriepagina’s in alle 13 talen
- Trillen in de Kalender verholpen en Google Agenda / `.ics`-exportmenu vernieuwd

**0.7.9**

- De Kalender staat nu ook op telefoons en tv’s: de afleveringen van de series die je volgt, maand voor maand
- Zet alle komende afleveringen, of één, in je eigen agenda; een tv toont een QR-code voor je telefoon
- Honderden teksten die nog Engels waren zijn vertaald, en veel kleinere fouten zijn opgelost
- Zoeken in Instellingen vindt ook de opties binnen elke pagina
- Android TV: aan het einde van een aflevering start je de volgende met de afstandsbediening, en geen melding bedekt
  het beeld als er geen ondertitels zijn
- Samsung, LG: Hierna: de volgende aflevering start vanzelf of vraagt het eerst (Instellingen → Afspelen)

**0.7.8**

- Titelpagina's tonen waar je kunt kijken, met de logo's van de diensten; toneelproducties verwijzen naar National
  Theatre at Home, Marquee TV of Globe Player, en de pagina Theater toont de theaterdiensten
- Elk profiel heeft een eigen thema en accentkleur
- Series die in jouw taal zijn gemaakt tonen hun eigen titel ("Çırak"), en ontbrekende afleveringsbeschrijvingen
  worden aangevuld, in jouw taal als die er is
- Inloggen bij Trakt op een tv of ander apparaat: scan een QR-code en keur goed op je telefoon, niets te typen
- Bronnen die een titel niet hebben, melden niet meer "zoeken mislukt"
- Zoekvelden en lijstmenu's zijn vertaald; op Android TV kapt de zijbalk geen namen meer af
- De geforceerde donkere modus van een telefoon maakt knoppen niet meer donkerder en geeft titels geen gloed meer
- Samsung, LG: Waar te kijken, een thema per profiel en titels en afleveringsbeschrijvingen in jouw taal zijn er hier
  ook; het hernoemen van het actieve profiel schakelt niet meer over naar een ander

**0.7.7**

- Titels staan op posters, op Home, op titelpagina's en in de speler in de metadatataal (als er een vertaling is)
- Afleveringen zonder eigen naam krijgen een naam in de taal van de app
- Datums volgen de notatie van de app-taal

**0.7.6**

- Android, Android TV: Een plug-in installeren of verwijderen laat de lijst niet meer verspringen, en pagina's
  houden hun plek bij het vernieuwen
- Desktop: Gebruikt minder geheugen, en pas geïnstalleerde CloudStream-plug-ins zijn in minder dan de helft van de
  tijd klaar
- Desktop: Vloeiender scrollen in Home, Ontdekken en Live-tv
- Live-tv: het volgende programma is niet langer het programma dat al bezig is
- Badges 'In de bioscoop' en 'In het theater' op posters
- Vanaf de volgende update verschijnt Nieuw in deze versie in de taal van de app

**0.7.5**

- **Kleinere Android-apps**: de telefoonapp is ongeveer 37 MB kleiner, de Android TV-app ongeveer 15 MB.
- **Verdergaan vanaf Home**: na een voltooide aflevering start de volgende vanaf dezelfde bron.
- **Externe speler**: een eigen knop in de speler, op de desktop en Android. Op telefoons heeft de speler minder
  knoppen en een paneel met tabbladen; synchronisatie, beeld en HDR staan onder Meer.
- **HDR-label**: de speler toont HDR10, HDR10+, HLG of Dolby Vision.
- CloudStream-repository's van de community in de Marketplace; bronnenlijsten raken geen items meer kwijt als je een
  titel opnieuw opent.
- Nieuwe vensters voor updates, nieuwigheden en meldingen, en veel vertalingen.

**0.7.4**

- **Add-ons blijven weg van je gegevens**: op Android draaien CloudStream-plug-ins in een geïsoleerd proces, en
  Kodi-add-ons ook waar het apparaat dat ondersteunt. Ook Windows en macOS draaien add-ons nu in een sandbox, en op
  GNU/Linux draaien ze niet meer zonder.
- **Hervatten met dezelfde bron**: Afspelen, Verder kijken en de volgende aflevering starten de laatst gebruikte
  bron, op de desktop, Android en Android TV.
- **Surroundgeluid**: audio die voor Samsung- / LG-tv's wordt omgezet behoudt 5.1, en de desktop en Android hebben
  een nieuwe instelling voor audio-passthrough.
- De Marktplaats staat op de desktop en Android bij Add-ons, nu met CloudStream-plug-ins.
- Android / Android TV: rijen op Home kunnen worden verborgen en herschikt, en Terug keert terug naar dezelfde plek.
  De tv-app is ongeveer 40 MB kleiner en toont catalogi van add-ons.
- Desktop: de bestandsvensters van het systeem, een HDR-regel in het streampaneel van de speler en een
  `.exe`-installatieprogramma voor Windows.
- Trakt-synchronisatie kan geen items meer uit de Bibliotheek verwijderen, en opnamen overleven
  netwerkonderbrekingen.
- Android 8.0 is nu de oudste ondersteunde versie.

**0.7.3**

- De tv-modus op de desktop werkt als de Android TV-app: de geselecteerde kaart springt naar voren in plaats van
  een wit kader te krijgen, de rij schuift eronderdoor, de pagina volgt de geselecteerde rij en de banner vloeit
  over naar de geselecteerde titel.
- Nieuwe pakketten voor GNU/Linux op ARM64 en Windows 11 op ARM (Windows op ARM kan geen torrents streamen).
- **Nieuw in deze versie** in het updatevenster: nieuw op Android en Android TV, niet langer overgeslagen op de
  desktop, en onder Instellingen → Over op Samsung- / LG-tv's.
- **Samsung- / LG-tv's en de pc praten versleuteld met elkaar**: de pincode wordt één keer gebruikt om te koppelen
  en nooit verstuurd. Werk CosmiStream op beide bij en koppel ze opnieuw.
- **Opgeslagen aanmeldingen en add-onsleutels zijn versleuteld**: met de sleutelhanger van het systeem op de
  desktop, met Android Keystore op telefoons en Android TV. Back-ups kunnen een wachtwoord krijgen.
- Android: geplande opnamen starten ook als de app gesloten is en na een herstart, en een afgebroken opname gaat
  verder.
- Android: updates controleren de handtekening van de versie op elke Android-versie, en de telefoon-app vraagt geen
  toegang meer tot alle bestanden.
- Android / Android TV: Home opent meteen met de laatste lijsten, en posters blijven op het apparaat in plaats van
  bij elke start en elk scrollen opnieuw te worden gedownload.
- Veel beveiligings- en stabiliteitsverbeteringen in alle apps.

**0.7.2**

- Desktop: de video verschijnt weer in de speler in de native Wayland-modus op KDE Plasma.
- Desktop: taakbeheerders tonen het proces als CosmiStream in plaats van java.

**0.7.1**

- Franchises: Star Trek, Star Wars, het MCU, DC, Midden-aarde, Doctor Who en meer, elk met series, films,
  documentaires, fanproducties en featurettes.
- Featurettes op elke titelpagina: achter de schermen, verwijderde scènes en bloopers.
- Ondertitels schuiven boven de bediening van de speler, passen bij het afgespeelde bestand en onthouden hun
  vertraging.
- Meer videobronnen: Internet Archive, PeerTube, BitChute en Odysee.

**0.7.0**

- Live-tv: Xtream Codes, Stalker- / Ministra-portals, terugkijken en opnemen (desktop, telefoons en tablets).
- AniList en MyAnimeList; meer dan één Jellyfin- / Emby- / Silo-server; de apps in 14 talen.
- Android TV: zwevende navigatie, weergaveprofielen en oplossingen voor vastlopers en geheugengebruik op trage
  kastjes.
- Desktop: eigen titelbalk van CosmiStream en het globale menu; torrents streamen op Intel-Macs.

## Installatie

- **Barış' F-Droid Repo (F-Droid / Droid-ify / Neo Store):** [instelpagina & QR-code](https://barisbayraktar.codefloe.page/fdroid-repo/)
  - Repository-URL: `https://barisbayraktar.codefloe.page/fdroid-repo/repo`
  - Bevat zowel **CosmiStream** (`app.cosmistream.android`, telefoons en tablets) als **CosmiStream TV**
    (`app.cosmistream.android.tv`, [de Android TV-app](#cosmistream-tv-de-android-tv-app)).
  - SHA-256-vingerafdruk van de repository: `C2:67:0C:2F:59:25:EA:99:7F:4C:24:81:1F:58:CD:C9:78:DE:7D:1E:4B:9E:23:10:40:08:4F:BC:64:91:FF:19`
- **Obtainium:** tik op de badge *Get it on Obtainium* hierboven om CodeFloe-releases direct te volgen. Gebruik voor de
  tv-app [CosmiStream TV op Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android.tv%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%20TV%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%2C%5C%22apkFilterRegEx%5C%22%3A%5C%22%5ECosmiStream-TV-.%2A-arm64%5C%5C%5C%5C.apk%24%5C%22%7D%22%7D) (64-bit-boxen; verander op een 32-bit-box het APK-filter in `-armv7`).
- **Directe download:** elke [CodeFloe-release](https://codefloe.com/BarisBayraktar/CosmiStream/releases)
  (gespiegeld op [GitHub](https://github.com/BarisBayraktar/CosmiStream/releases)) bevat:
  - Android-APK's per ABI (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`) en een universele APK,
  - `CosmiStream-TV-<version>-arm64.apk`, `…-armv7.apk`, `…-x86_64.apk` en `…-x86.apk`,
    [CosmiStream TV](#cosmistream-tv-de-android-tv-app) voor Android TV / Google TV,
  - `CosmiStream-x86_64.AppImage` voor GNU/Linux,
  - `CosmiStream-x86_64.flatpak`, een Flatpak-bundel,
  - `CosmiStream-<version>-linux-arm64.tar.gz` voor GNU/Linux op ARM64 (Java inbegrepen),
  - `CosmiStream-<version>-windows-x86_64.msi` / `.exe` (installatieprogramma) en `…-windows-x86_64.zip` (portable) voor Windows 10/11,
  - `CosmiStream-<version>-windows-arm64.msi` / `.exe` / `.zip` voor Windows 11 op ARM (zonder torrents streamen),
  - `CosmiStream-<version>-macos-arm64.dmg` voor macOS op Apple Silicon en `…-macos-x86_64.dmg` voor Intel-Macs
    (macOS 11 of nieuwer),
  - `CosmiStream-<version>-unix-portable.tar.gz` voor FreeBSD, OpenBSD, NetBSD, DragonFly BSD en GNU/Hurd,
  - `CosmiStream-Libre-<version>-portable.tar.gz`, de [vrije FSDG-editie](#cosmistream-libre-fsdg) voor
    GNU/Linux-libre en GNU/Hurd,
  - `CosmiStream-<version>.wgt` (Samsung Tizen) en `app.cosmistream.tv_<version>_all.ipk` (LG webOS),
  - `cosmistream-notifier.jar`, de optionele [zelf gehoste notifier](#zelf-gehoste-notifier-nieuwe-afleveringen--releases).

### Vereisten voor GNU/Linux

- **Java 17 of nieuwer** voor de AppImage (de Flatpak bevat zijn eigen runtime).
- **mpv** voor het afspelen (`sudo pacman -S mpv`, `sudo apt install mpv`, `sudo dnf install mpv`). **VLC** werkt als
  automatische terugvaloptie of als gekozen speler.
- **bubblewrap** (`bwrap`; de AppImage heeft het nodig voor CloudStream- en Kodi-add-ons, die alleen in een sandbox
  draaien). De meeste distributies leveren het al mee met Flatpak; de Flatpak-build gebruikt in plaats daarvan zijn eigen
  sub-sandbox. Ontbreekt het of kan het geen sandbox maken (Ubuntu beperkt met AppArmor de gebruikersnaamruimten zonder
  rechten), dan draaien add-ons niet en vertelt de app waarom.
- **Python 3** (`/usr/bin/python3`) voor Kodi-add-ons op de desktop.
- Werkt op zowel **X11** als **Wayland** (native Wayland en XWayland):
  - **Binnen CosmiStream (X11 / XWayland):** mpv wordt direct in het CosmiStream-venster ingebed.
  - **Native Wayland-venster (Instellingen → Speler → Videovenster, of automatische terugval op puur Wayland zonder XWayland):**
    start mpv native op Wayland met `--wayland-app-id`, fractionele schaling, VRR, Wayland-HDR
    (`--target-colorspace-hint=yes`), en volledige CosmiStream-afstandsbediening & synchronisatie van volledig scherm via
    JSON IPC. Op **KDE Plasma**, **Hyprland** en **Sway** (en andere compositors met de IPC van Sway) speelt het af
    *binnen de speler*: Wayland kan het venster van de ene app niet in dat van een andere plaatsen, dus legt de compositor
    het randloze venster van mpv over het videogebied van de speler (KWin via een klein KWin-script, de andere via
    `hyprctl` / `swaymsg`) en houdt het daar terwijl het venster verplaatst, van grootte verandert of naar volledig scherm
    gaat, met de bediening van CosmiStream erbovenop. Klikken, het scrollwiel en de toetsen van de speler op de video gaan
    naar CosmiStream. GNOME biedt geen manier om het venster van een andere app te plaatsen (daarvoor zou een
    Shell-extensie nodig zijn), dus daar en elders houdt mpv zijn eigen venster.

```sh
chmod +x CosmiStream-x86_64.AppImage && ./CosmiStream-x86_64.AppImage
# or
flatpak install --user CosmiStream-x86_64.flatpak && flatpak run app.cosmistream.CosmiStream
```

### Windows (experimenteel)

Het installatieprogramma en de portable zip bevatten hun eigen Java-runtime, **mpv** en **yt-dlp**; meer is niet nodig.
Gebruik de `.msi` om CosmiStream te installeren (item in het Startmenu, updates via het installatieprogramma), of pak de
`.zip` ergens uit en start `CosmiStream.exe` (updates vervangen de uitgepakte map). mpv speelt af binnen het
CosmiStream-venster. **ffmpeg** wordt niet meegeleverd: zonder ffmpeg gebruiken YouTube-downloads formaten in één bestand
(afspelen merkt daar niets van); zet `ffmpeg.exe` in `PATH` voor de beste kwaliteit. Instellingen → YouTube → *Eigen kopie
installeren* haalt `yt-dlp.exe` op als je een nieuwere yt-dlp wilt dan de meegeleverde. Instellingen staan in
`%APPDATA%\CosmiStream`, caches in `%LOCALAPPDATA%\cosmistream`. De VLC-engine is niet beschikbaar op Windows (de
afstandsbediening van VLC heeft daar geen lokale socket), dus wordt altijd mpv gebruikt. Add-ons draaien in een Windows
AppContainer (zie [Beveiliging](#beveiliging)).

Bij het verwijderen (`.msi` / `.exe`) verdwijnen ook de koppelingen voor links die CosmiStream voor jouw gebruiker
heeft geregistreerd. Voer `CosmiStream.exe --unregister-links` uit voordat je een uitgepakte draagbare map wist.
Met de hand: verwijder onder `HKCU\Software\Classes` de sleutels `stremio`, `magnet`, `cosmistream`, `cloudstreamrepo`
die nog naar `CosmiStream.exe` verwijzen.

### macOS (experimenteel)

Er zijn twee `.dmg`'s: `…-macos-arm64.dmg` voor Apple Silicon en `…-macos-x86_64.dmg` voor Intel-Macs, beide voor
macOS 11 of nieuwer, beide met Java en yt-dlp inbegrepen en met torrentstreaming (upstream libtorrent4j levert alleen een
bibliotheek voor Apple Silicon; die voor Intel wordt in CI uit dezelfde broncode gebouwd). Installeer mpv met Homebrew
(`brew install mpv`) of MacPorts. mpv speelt af in zijn eigen venster, waarbij de bediening van CosmiStream als
afstandsbediening werkt. Sleep CosmiStream naar *Apps*. De app is ad-hoc ondertekend, niet genotariseerd: klik de eerste
keer met de rechtermuisknop op de app in Finder en kies *Open*. De menu's van CosmiStream staan in de menubalk bovenaan
het scherm. Updates downloaden de `.dmg` voor de processor van je Mac. Instellingen staan in
`~/Library/Application Support/CosmiStream`.

### BSD en GNU/Hurd (experimenteel)

`CosmiStream-<version>-unix-portable.tar.gz` draait op de Java 17+ en mpv van het systeem:

| Systeem | De vereisten installeren |
| --- | --- |
| FreeBSD / DragonFly BSD | `pkg install openjdk17 mpv yt-dlp` |
| OpenBSD | `pkg_add jdk mpv yt-dlp` |
| NetBSD | `pkgin install openjdk17 mpv yt-dlp` |
| GNU/Hurd (Debian) | `apt install openjdk-17-jre mpv yt-dlp` |

```sh
tar -xzf CosmiStream-<version>-unix-portable.tar.gz && cd CosmiStream-<version>
./bin/cosmistream            # run in place
./install.sh                 # or install into ~/.local (PREFIX=/usr/local ./install.sh as root)
```

De uitgepakte map werkt zichzelf bij (houd hem schrijfbaar voor je gebruiker; een systeembrede installatie met
`PREFIX=/usr/local` wordt in plaats daarvan bijgewerkt door `install.sh` uit de nieuwe tarball als root uit te voeren; de
app linkt dan naar de release).

Dit zijn X11-desktops, dus mpv speelt af binnen het CosmiStream-venster, net als op GNU/Linux. Torrentstreaming op
FreeBSD gebruikt een eigen libtorrent-build van CosmiStream (`.github/workflows/natives.yml`); upstream libtorrent4j heeft
er geen build voor, en ook niet voor OpenBSD, NetBSD of DragonFly BSD, waar alles behalve torrentbronnen werkt.

**GNU/Hurd** heeft nog geen OpenJDK-port (de laatste was een experimentele OpenJDK 7 voor 32-bit Hurd), dus de
desktop-app kan daar niet draaien. In plaats daarvan opent `./bin/cosmistream` de **CosmiStream-webapp** (de tv-app, die
ook in desktopbrowsers werkt) in Firefox (`apt install firefox-esr`). Die bladert zelfstandig door catalogi en speelt
add-on- en directe streams af; voor torrents en CloudStream- / Kodi-plugins start je CosmiStream op een andere computer,
zet je daar **Instellingen → Streaming → Tv-app** aan, en voer je het adres en de pincode ervan in bij
**Instellingen → CosmiStream in je netwerk** van de webapp. Elk systeem kan de webapp openen met
`./bin/cosmistream --web`. De libtorrent-build voor de Hurd (`natives.yml`, met
`packaging/natives/hurd-libtorrent-routes.patch`) ligt klaar voor wanneer Java er komt.

### CosmiStream Libre (FSDG)

CosmiStream is overal vrije software (GPL-3.0-or-later). **CosmiStream Libre** volgt daarnaast de
[Free System Distribution Guidelines](https://www.gnu.org/distros/free-system-distribution-guidelines.html) van GNU,
voor door de FSF goedgekeurde distributies op **GNU/Linux-libre** (GNU Guix, Trisquel, Parabola, PureOS…) en op
**GNU/Hurd**: het biedt nooit onvrije software aan, raadt die nooit aan en installeert die nooit. Vergeleken met de gewone
build laat het het volgende weg:

- CloudStream-pluginrepository's en Kodi-add-onrepository's / -zips (code van derden met een onbekende of onvrije
  licentie),
- UMedia (geen vrije software) en de preset NVIDIA RTX VSR (vereist het onvrije stuurprogramma van NVIDIA); de
  VapourSynth-hook blijft,
- Chrome, Edge en Vivaldi voor de Cloudflare-controle (alleen Chromium / ungoogled-chromium),
- de zelfupdater en de download van het yt-dlp-binaire bestand: je distributie bouwt en werkt alles bij vanuit de broncode.

Netwerkdiensten (Stremio-add-ons, Trakt en andere trackers, Jellyfin, OpenSubtitles) zijn geen software die op je
computer draait en blijven beschikbaar. Torrentstreaming gebruikt libtorrent4j (MIT) met libtorrent (BSD-3), beide vrij.

**GNU Guix** bouwt alles vanuit de broncode, inclusief libtorrent en libtorrent4j, met [`guix.scm`](guix.scm):

```sh
guix build -f guix.scm                     # GNU/Linux-libre
guix shell -f guix.scm -- cosmistream      # run it
guix shell -D -f guix.scm                  # development environment
```

Op GNU/Hurd, waar Guix geen OpenJDK heeft, installeert `cosmistream-libre-web` (ook in `guix.scm`) de webapp met een
starter `cosmistream-web` voor GNU IceCat of Firefox.

Gebruik op andere vrije distributies `CosmiStream-Libre-<version>-portable.tar.gz` zoals de portable tarball hierboven
(Trisquel / PureOS: `sudo apt install openjdk-17-jre mpv yt-dlp bubblewrap`; Parabola:
`sudo pacman -S jre17-openjdk mpv yt-dlp bubblewrap`). Elke build start als Libre met `-Dcosmistream.libre=true` of
`COSMISTREAM_LIBRE=1`. Op Guix draaien add-ons in de bubblewrap-sandbox met alleen-lezentoegang tot `/gnu/store`.

### Smart-tv's: Samsung Tizen en LG webOS (experimenteel)

`tv-app/` is een aparte webapp voor tv's die geen Android-apps kunnen draaien, met dezelfde secties als de Android TV-app
in de bovenbalk: **Home**, **Zoeken**, **Documentaires**, **Tekenfilms**, **Theater**, **Live TV** (gratis kanalen per
land van iptv-org), **Bibliotheek** (Verder kijken plus titels die met *Toevoegen aan bibliotheek* zijn opgeslagen) en
**Instellingen** (pagina's voor Interface, Thema's, Afspelen, Streaming, Add-ons en Over). Profielen gebruiken dezelfde
ingebouwde afbeeldingen als de andere apps. Op zichzelf bladert de app door catalogi, Stremio-add-ons, directe /
debrid-streams en Live TV. Om ook torrents, CloudStream- en Kodi-bronnen, **Theater** en de gratis documentaire- en
tekenfilmsites af te spelen, koppel je hem aan CosmiStream op een computer in hetzelfde netwerk, zoals de tv-apps van
Stremio een streamingserver gebruiken:

1. Zet op de computer **Instellingen → Streaming → Tv-app (Samsung / LG)** aan. Die toont het adres dat je moet invoeren
   (bijvoorbeeld `192.168.1.20:11475`) en een koppelingspincode van 6 cijfers, elk met een knop *Kopiëren*.
2. Open op de tv **Instellingen → Streaming** en voer dat adres en die pincode in.

De tv onthoudt beide en maakt bij het starten opnieuw verbinding. De computer doet daarna het volgende:

- hij speelt de torrent- of pluginbron af en streamt die naar de tv; terwijl een torrent start, toont de speler de
  voortgang (*Torrentinfo ophalen van 12 peers…*);
- als de audio van het bestand dat vraagt (een formaat dat de tv niet kan decoderen, zoals DTS of TrueHD, of jouw
  audiotaal is niet het eerste spoor), speelt hij een ander spoor af of zet hij het om met FFmpeg (surround blijft 5.1)
  en geeft hij de video ongewijzigd door; dit geldt voor torrents en directe videolinks, afspeellijststreams
  (HLS / DASH) worden ongewijzigd doorgegeven;
- hij zoekt Theater-producties en de gratis documentaire- (ihavenotv) en tekenfilmsites (SuperCartoons) op, die de
  browser van de tv zelf niet kan lezen, en geeft de tv een stream die hij kan afspelen;
- hij stuurt livekanalen die browsers blokkeren door, wanneer de app draait in een browser zonder ingebouwde HLS
  (testen op een pc).

**Beeld en HDR:** video's spelen af in de eigen speler van de tv, zodat de beeldprocessor ervan (de Neural Quantum- /
Crystal-processors van Samsung, de α-serie van LG) upscaling, beweging, framerate en HDR afhandelt, en HDR10 / HLG /
Dolby Vision in HDR worden getoond. Een HLS-stream met HDR- en SDR-versies speelt op een HDR-tv de HDR-versie af en
anders de SDR-versie. Bronnen hebben HDR- / HDR10+- / DV-badges. Samsung-tv's kunnen geen Dolby Vision tonen, dus vallen
ze daar terug op HDR10: Dolby Vision-bestanden met een HDR10-basis (profielen 7 / 8, "DV HDR10") spelen af als HDR10 en
worden zo gelabeld, HLS-streams nemen hun HDR10-variant, en wie een bron kiest die alleen Dolby Vision heeft (profiel 5,
dat geen HDR10-beeld bevat en met paarse / groene kleuren zou afspelen), krijgt in plaats daarvan de beste HDR10-kopie van
de titel; zulke bronnen staan onderaan de lijst. **Instellingen → Beeld** toont wat de tv rapporteert.

**Installeren en bijwerken:**

- **Samsung:** voeg in [TizenBrew](https://github.com/reisxd/TizenBrew) de npm-module **`cosmistream-tv`** toe. Die
  werkt zichzelf bij: TizenBrew laadt elke keer dat je CosmiStream start de nieuwste release.
- **LG (geroot, Homebrew Channel):** voeg bij *Settings → Extra repositories*
  `https://github.com/BarisBayraktar/CosmiStream/releases/latest/download/webos-repo.json` toe en installeer daarna
  CosmiStream uit de lijst met apps. Nieuwe releases verschijnen daar als updates.
- **Gesideloade** `.wgt`- / `.ipk`-bestanden (Tizen CLI, webOS Developer Mode) werken zichzelf niet bij; de app toont een
  melding wanneer er een nieuwe versie is.

Zie [`tv-app/README.md`](tv-app/README.md) voor de stapsgewijze instructies.

### Updates

De desktop-app controleert bij het starten op CodeFloe op updates (Instellingen → Over) en installeert ze met
**Installeren & herstarten**:

| Build | Hoe hij wordt bijgewerkt |
| --- | --- |
| AppImage | ter plekke vervangen |
| Flatpak | downloadt en installeert de nieuwe bundel |
| Windows `.msi` | voert het nieuwe installatieprogramma uit nadat CosmiStream is gesloten en start het daarna opnieuw |
| Windows `.zip` | vervangt de uitgepakte map nadat CosmiStream is gesloten en start het daarna opnieuw |
| macOS `.dmg` | vervangt `CosmiStream.app` nadat het is gesloten en opent het daarna opnieuw |
| Portable tarball (BSD, GNU/Hurd, GNU/Linux) | vervangt de uitgepakte map nadat CosmiStream is gesloten |
| Libre-editie, distributiepakketten, Guix | geen zelfupdater: bijwerken via je pakketbeheerder |

Kopieën voor Windows en macOS **ouder dan 0.6.5** kunnen zichzelf nog niet bijwerken: installeer 0.6.5 eenmalig met de
hand. Een update wordt pas geïnstalleerd nadat zowel de Ed25519-handtekening van het bijbehorende `SHA256SUMS`-bestand als
de SHA-256 van de download zijn geverifieerd. Android-updates (telefoon en CosmiStream TV) komen uit de F-Droid-repository,
Obtainium of de ingebouwde updater, die de APK kiest voor de app en de processor waarop hij draait; updates voor Samsung- /
LG-tv's staan [hierboven](#smart-tvs-samsung-tizen-en-lg-webos-experimenteel) beschreven.

## Aan de slag

1. **Kies of maak een profiel.** Elk profiel heeft zijn eigen bibliotheek, kijkgeschiedenis, hervatpunten en instellingen.
2. **Voeg bronnen toe** in **Add-ons**: installeer stream-add-ons via **Instellingen → Marktplaats**, plak de manifest-URL
   van een add-on met **Add-on toevoegen**, of verbind een Jellyfin-server. CosmiStream levert zelf geen streambronnen mee.
3. **Blader** door Start en Ontdekken, open een titel, kies een stream en speel af.
4. Open eventueel **Instellingen → Trackers** om je aan te melden bij **Trakt** of zelf gehoste FOSS-trackers
   (MediaTracker, Ryot, Yamtrack, Watcharr, webhooks), Letterboxd, Simkl of MDBList te verbinden.

## Desktophandleiding

### Start, Ontdekken, Bibliotheek en Kalender

- **Start:** een hero-carrousel, *Verder kijken*, Trakt *Hierna*, Jellyfin-rijen (*Verder kijken*,
  *Hierna*, *Nieuwste in …*), je *Lokale bestanden*, **catalogusrijen van je geïnstalleerde Stremio-add-ons**, en
  trending catalogi. *Stoppen met kijken* (× bij aanwijzen of rechtsklikken) haalt een titel weg uit Verder kijken /
  Hierna. Schakel over naar de **tv-interface (10-foot)** via de bovenbalk, Instellingen → Interface of **Ctrl+Shift+T**
  voor een speciale bioscoopindeling in de stijl van Netflix/Prime, met een uitklapbare pictogrammenbalk links, een
  genummerde rij Top 10 vandaag en een live hero-voorbeeld bij aanwijzen/focus.
- **Ontdekken:** filter op Alles / Films / Series en genre, sorteer op Recent / Titel / Beoordeling / Jaar en verberg
  bekeken titels. Zoekresultaten uit Jellyfin verschijnen hier ook.
- **Bibliotheek:** je opgeslagen titels **en** je volledige kijkgeschiedenis uit Trakt, alternatieve trackers en lokaal
  afspelen (gescheiden gehouden van je Kijklijst, zodat synchronisatie van de kijklijst in twee richtingen nooit
  geschiedenis in je kijklijst dumpt). Bevat een keuzelijst **Type** (Alles, Films, Series, Gedownload) en een statusfilter:
  - **Alles:** opgeslagen titels in de Bibliotheek plus alle gesynchroniseerde kijkgeschiedenis,
  - **Geschiedenis:** elke bekeken film en serie uit Trakt, verbonden trackers en de lokale geschiedenis, met de meest
    recent bekeken bovenaan,
  - **Bekeken:** als bekeken gemarkeerd, of elke aflevering van een serie bekeken,
  - **Niet bekeken:** onbekeken titels in je opgeslagen Bibliotheek,
  - **Nieuwe releases:** series met een onbekeken aflevering uit de laatste 30 dagen, en onbekeken films van dit of
    vorig jaar.
- **Kalender:** een maandraster met releaseposters op de uitzenddata en de afleveringen van de gekozen dag rechts.
  De kalender volgt de series in je Bibliotheek, je titels in Verder kijken en elke serie waarvan je een aflevering hebt
  bekeken (bijvoorbeeld via de Trakt-geschiedenis).

### Franchises

**Franchises** in de zijbalk toont een kaart per franchise (met logo en artwork, en het aantal series en films).
Een franchisepagina heeft een samenvatting, een link naar de fanwiki (Memory Alpha, Wookieepedia, …) en rijen met
**Series**, **Films**, **Documentaires**, **Fanproducties** en **Featurettes**, elk met *Alles bekijken*; Terug vanaf een
titel brengt je terug naar de franchisepagina of het raster waar je vandaan kwam. Titels komen uit Wikidata plus met de
hand gecontroleerde lijsten (fanfilms, documentaires, de MonsterVerse-films die Wikidata onder hun serie onderbrengt, de
miniserie en webisodes van Battlestar Galactica). Producties zonder IMDb-pagina krijgen eigen rijen en spelen af vanaf
waar hun makers ze publiceren: **Axanar** (Internet Archive), het **Roddenberry Archive** en *Inside the Roddenberry
Archive* (YouTube).

### Titelpagina's en streams

Een titelpagina toont het logo, jaar, speelduur, leeftijdsclassificatie, IMDb-beoordeling, genres, synopsis en cast, plus
seizoenen en afleveringen voor series (met badges voor bekeken en voortgang). Het streampaneel toont wat je add-ons,
torrents en Jellyfin teruggeven voor de titel of aflevering; druk op **D** bij een gefocuste stream (of op de
downloadknop) om hem te downloaden. De streams van een titel worden een half uur bewaard, ook op schijf, en resultaten
van CloudStream-plugins 15 minuten, zodat een titel opnieuw openen (of terugkomen uit de speler) ze meteen toont in plaats
van elke bron opnieuw te bevragen. Add-on-items die lijsten met titels zijn (zoals *Books* of *Comics* van Based On)
openen als een posterraster van die titels, die elk hun eigen pagina openen.
Als je ZIP's van Kodi-add-ons of -repository's hebt geüpload, verschijnen die bovenaan het paneel Bronnen onder
**Kodi-add-ons** en openen ze direct binnen CosmiStream (door repository's bladeren, plugins & Python-afhankelijkheden
installeren, door mappen navigeren, en opgeloste streams direct afspelen in de ingebouwde mpv-speler van CosmiStream).
**Markeren als bekeken**, het ⋯-menu en rechtsklikken bieden bekeken / niet bekeken, bibliotheek en per-titel
overschrijvingen van metadata.

Onder de trailers verzamelt **Featurettes** de achter-de-schermenstukken, verwijderde scènes en bloopers van de titel in
één rij: die van TMDB, een YouTube-zoekopdracht, de extra's-bestanden die je stream-add-ons teruggeven en, met zoeken in
torrentindexen aan, de extra's-releases van de torrentindexen (vooraan in de rij, op de achtergrondafbeelding van de
titel). De matching is streng: de naam van de titel moet op zichzelf staan in de naam van de video ("Star Trek: The Next
Generation" is niet "Star Trek"), de extra's van een film moeten het jaar noemen, en muziekloops, advertenties,
trivialijsten, clickbait, strips en releases onder 10 MB worden weggelaten. Bronnen van videosites krijgen dezelfde zorg:
als andere films dezelfde titel hebben (*Macbeth*, *Dune*), moet een upload het jaar noemen om mee te tellen.

### De speler

mpv wordt ingebed in het CosmiStream-venster op X11/XWayland of draait als native Wayland-venster (met fractionele
schaling, VRR en Wayland-HDR) — in beide modi bestuurt CosmiStream het afspelen via JSON IPC. De zwevende bediening toont
de titel bovenaan, en in de onderbalk de zoekbalk, transportknoppen, snelheid, volume, **Stream** (streamdetails en
torrentpeers), **Samen kijken**, **Kanalen** (Live TV), ondertitel- / audiosporen, schermafbeelding en volledig scherm. De
bediening verdwijnt na drie seconden zonder muisbeweging en komt terug als je de muis beweegt. Standaard zijn het
dichte kaarten. **Instellingen → Speler → Stijl bediening → Doorschijnend** maakt ze doorzichtig: op Windows en macOS
wordt elke kaart doorzichtig getekend; op GNU/Linux en de BSD's (X11 en Wayland) zijn ze van matglas zoals het paneel van
KDE Plasma, het hele bedieningsvenster een beetje doorzichtig en wat achter de kaarten ligt vervaagd door KWin (andere
compositors zonder de vervaging). Een doorzichtig venster per pixel, zoals Windows het doet, wordt door KWin niet boven
de video getoond; daarom doet Linux het anders.

| Toets | Actie | Toets | Actie |
| --- | --- | --- | --- |
| Space / K | Afspelen / pauzeren | F | Volledig scherm |
| ← / → | −10 s / +10 s | Shift+← / → | −60 s / +60 s |
| ↑ / ↓ | Volume | M | Dempen |
| C / A | Ondertitels / audio doorlopen | Z / X | Ondertitelvertraging −/+ 0.1 s |
| [ / ] | Langzamer / sneller | S | Schermafbeelding |
| I | Intro overslaan | T | Sporenpaneel |
| PgUp / PgDn | Volgend / vorig hoofdstuk (Live TV: kanaal) | N / P | Volgend / vorig kanaal |
| G | Kanaalgids (Live TV) | L | Naar live springen (timeshift) |
| Esc, Backspace, Alt+← | Terug | | |

- **Sporen:** ondertitels (inclusief Uit), audio- en videosporen met taal, codec, kanalen en resolutie;
  ondertitel- en audiovertraging; snelheid.
- **Online ondertitels:** van OpenSubtitles v3 en geïnstalleerde ondertitel-add-ons, in je voorkeurstalen
  (Instellingen → Ondertiteling), automatisch geladen als de stream er geen in jouw taal heeft. De zoekopdracht krijgt te
  horen welk bestand er afspeelt (de bestandsnaam en grootte van een torrent, of de bestandsnaam in een stream-URL) en de
  ondertitels die voor die release zijn gemaakt (bron, resolutie, codec en groep) komen eerst; een gedownload bestand
  wordt ook op zijn hash gematcht. Het eigen ondertitelspoor van het bestand in een voorkeurstaal wordt vanzelf gekozen.
- **Ondertitels boven de bediening:** zolang de bediening van de speler de onderkant van het beeld bedekt, schuiven de
  ondertitels erboven, en weer omlaag als de bediening verdwijnt (desktop en Android met mpv of ExoPlayer, en de tv-app).
- **Ondertitelvertraging** (Z / X) wordt per titel en bestand onthouden en de volgende keer dat het afspeelt opnieuw
  ingesteld.
- **Intro / samenvatting / aftiteling overslaan:** tijdstempels van de community uit IntroDB, AniSkip (anime) en
  TheIntroDB, met ingebedde hoofdstukken als terugvaloptie; elk segmenttype kan een melding geven, automatisch overslaan
  of uit staan (Instellingen → Speler).
- **Hierna:** een aftelkaart voor de volgende aflevering met *Nu afspelen* / *Annuleren*.
- **Torrents:** geanimeerde bufferoverlay in Stremio-stijl (concentrische pulserende ringen, een cirkelvormige
  voortgangsboog, een ademende titel en live peers / seeds / snelheid / %) plus live peergezondheid in de speler (signaal,
  peers / seeds, swarm, ↓ / ↑ snelheid, voortgang, beschikbaarheid).
- **HDR & GPU-upscaling:** native HDR10- / HLG- / Dolby Vision-passthrough, HDR10 als terugvaloptie of SDR-tonemapping
  (Instellingen → Speler → HDR-onderhandelingsbeleid), plus met één klik **GLSL-upscalingshaders** (NVIDIA NIS, ArtCNN HQ /
  Denoise+Sharpen / Fast, Sony Reality Creation Balanced / Cinema HQ, AMD CAS, Anime4K v4, FSRCNNX) en een optionele
  **eigen VapourSynth / NVIDIA RTX VSR (`.vpy`)**-hook op GNU/Linux.
- **Streaming- & torrentafstemming:** Instellingen → Streaming regelt het cachebudget voor schijf & mpv-read-ahead, het
  libtorrent-peerprofiel (`Default`, `Soft`, `Fast`, `Ultra Fast`, `Custom`), poorttoewijzing op de router en het
  decodeer- / transcodeerprofiel, en toont de online-/offlinestatus van Stremio-streamingservers.
- **Welke speler:** Instellingen → Speler → *Videospeler* kiest **Ingebouwd (mpv)** (standaard, met VLC als
  terugvaloptie), **Ingebouwd (VLC)** of een **Externe speler** (mpv, [UMedia](https://umediaplayer.com/), VLC,
  Celluloid, Haruna of een eigen commando met `{url}` en `{title}`). De ingebouwde spelers behouden de bediening,
  Trakt-scrobbling, hervatten en Hierna; externe spelers krijgen alleen de stream (mpv krijgt ook de titel, de
  hervatpositie, ondertitels, je ondertitelopmaak en -talen, en auth-headers; VLC je ondertiteltalen). In de Flatpak
  draait de externe speler op de host.

### Live TV en IPTV

**Live TV** toont gratis kanalen per **Landen** en **Categorieën** (lijsten van iptv-org), je **Favorieten**,
**Pluto TV**, en **Mijn afspeellijst** voor je eigen URL's van M3U- / M3U8-afspeellijsten, **geüploade lokale `.m3u`- /
`.m3u8`-bestanden** (*M3U uploaden*), en XMLTV-EPG (gewoon of gzipped, gestreamd tijdens het parsen, zodat grote gidsen
voor meerdere dagen van enkele honderden MB werken). *Stream-URL toevoegen* speelt elke livestream af. Geoblokkeerde
kanalen en kanalen die maar een deel van de tijd uitzenden kunnen worden verborgen. In de speler ondersteunen
livestreams timeshift (*NAAR LIVE* / **L**), zappen (**N / P**, **PgUp / PgDn**) en de kanaalgids (**G**). CosmiStream
levert geen kanaallijsten of inloggegevens van providers mee.

- **Xtream Codes:** meld je aan met de server, gebruikersnaam en wachtwoord van je provider. De livekanalen en de eigen
  tv-gids van de provider worden via de API geladen.
- **Stalker- / Ministra-portals** (middleware voor MAG-settopboxen): meld je aan met het portaladres en het MAC-adres
  dat je provider heeft geregistreerd. Kanalen komen met hun genres, gids-id's en logo's.
- **Terugkijken:** als de provider een archief bijhoudt, toont het schema van een kanaal de programma's die al zijn
  uitgezonden met **Kijken**, en het programma dat nu loopt met **Vanaf het begin**. Dit werkt voor M3U-afspeellijsten
  met de attributen `catchup` / `catchup-source` / `catchup-days` (de modi default, append, shift en Flussonic) en voor
  Xtream Codes-kanalen die de provider archiveert.
- **Opnemen** (desktop en Android-telefoons / -tablets):
  - **Opnemen** in de livespeler op de desktop en in het schema van elk kanaal (**Opnemen…** op telefoons) biedt: het
    programma dat nu loopt (tot het afloopt), het volgende, 30 minuten, 1 of 2 uur, tot je het stopt (maximaal 6 uur),
    of **Plannen…** met een eigen begintijd en duur. Geplande opnamen starten en stoppen vanzelf zolang de app draait.
  - **Opslaan** downloadt een terugkijkprogramma uit het archief.
  - **Opnamen** (in de kop van Live TV op de desktop, een tegel tussen de bronnen op telefoons) toont de lopende, de
    geplande en de opgeslagen opnamen, ook uit eerdere sessies, met Stoppen, Afspelen en (desktop) Verwijderen. Zolang er
    iets wordt opgenomen, toont de knop op de desktop een rode teller **● REC**.
  - Gewone streams worden gekopieerd zoals ze binnenkomen; HLS wordt gevolgd vanaf de beste kwaliteit, met ontsleuteling
    van AES-128.
  - Bestanden gaan naar `Videos/CosmiStream/Recordings` op de desktop en `Movies/CosmiStream` op Android 10+.
  - De Android TV-app kan niet opnemen: bij tests op een box van de H618-klasse liet het scrollen haperen. Op tv blijft
    terugkijken beschikbaar.

### YouTube

Een YouTube-pagina in LibreTube-stijl zonder Google-account: **Abonnementen** (de openbare RSS-feed van elk kanaal, lokaal
opgeslagen), **Populair**, **Later kijken**, **Geschiedenis** en **Kanalen**, waar je abonnementen kunt importeren uit
NewPipe, LibreTube of Google Takeout. Video's spelen af in de ingebouwde speler via yt-dlp, met het overslaan van
SponsorBlock-segmenten, Return YouTube Dislike-tellingen en een voorkeurskwaliteit (Instellingen → YouTube).

### Samen kijken

Kijk films, series en Live TV synchroon met vrienden op GNU/Linux, Android en Android TV via het
**Syncplay**-protocol. Stel op de pagina **Samen kijken** een server in (de openbare `syncplay.pl:8999` of je eigen),
een kamernaam (*Willekeurig* maakt er een aan, *Kopiëren* deelt hem), een weergavenaam en een optioneel wachtwoord, of
neem deel via de knop *Samen kijken* in de speler. *Automatisch deelnemen bij afspelen* verbindt met de kamer zodra je een
video start. De verbinding wordt naar TLS geüpgraded als de server dat ondersteunt (`syncplay.pl` doet dat), en
**Verbergen wat ik kijk** stuurt een algemene titel in plaats van de echte. Alleen de bestandsnaam wordt gedeeld, nooit
een volledige URL of een pad.

### Downloads en lokale bestanden

- **Downloads:** directe HTTP(S)-streams en torrents vanaf titelpagina's, en films / afleveringen uit Jellyfin. De pagina
  Downloads toont voortgang, grootte, snelheid, resterende tijd en peers, met Pauzeren / Hervatten, Annuleren, Bestand
  verwijderen, Map openen, Afspelen en *Afspelen tijdens downloaden* voor torrents. HTTP-downloads lopen met twee
  tegelijk, worden na een herstart hervat en controleren eerst of er genoeg vrije ruimte is. *Seeden na download*
  (Instellingen → Downloads, standaard uit) seedt voltooide torrents tot CosmiStream wordt afgesloten. Bestanden gaan
  naar `$XDG_VIDEOS_DIR/CosmiStream` (of `~/Videos/CosmiStream`).
- **Lokale bestanden:** speel MKV / MP4 / WebM / AVI / MOV / TS / FLAC en meer af via *Bestand openen…* (**Ctrl+O**), slepen &
  neerzetten (een map speelt af als afspeellijst), een pad of `file://`-URL plakken in *Zoeken of link plakken*, of
  `cosmistream /path/movie.mkv`. Ondertitels naast de video met dezelfde basisnaam worden automatisch geladen. De rij
  *Lokale bestanden* op Start bewaart de 12 meest recente bestanden met hun hervatposities.

### Add-ons, Marktplaats en Webbronnen

- **Add-ons** toont geïnstalleerde Stremio-add-ons, geüploade Kodi-ZIP-add-ons (inschakelen / uitschakelen /
  **Installeren in Kodi** naar `~/.kodi/addons/` / verwijderen) en ingebouwde integraties. **Add-on toevoegen**
  installeert elke Stremio-compatibele add-on vanaf de manifest-URL, en **Kodi-ZIP uploaden** importeert lokale
  `.zip`-bestanden met een Kodi-add-on of Kodi-repository. CosmiStream ondersteunt ook native `stremio://`-links (met
  registratie als standaardhandler met één klik onder Instellingen → Bronnen en add-ons op GNU/Linux), zodat
  *Install*-knoppen op websites van add-ons direct in CosmiStream openen. Doorbladerbare catalogi van ingeschakelde
  Stremio-add-ons verschijnen automatisch als rijen op Start.
- **Instellingen → Marktplaats** bladert door community-add-ons van [stremio-addons.net](https://stremio-addons.net/),
  de officiële collectie van Stremio, **de officiële Omega-repository van Kodi**, en alle **geüploade ZIP's van
  Kodi-repository's**: zoeken, een typefilter (Alles, Kodi, Streams, Catalogi, Ondertitels, Films, Series, TV, Anime),
  raster- of lijstweergave, **Kodi-ZIP uploaden**, **Installeren / Verwijderen**, **Configureren** (Stremio) en
  **Openen op Kodi.tv / ZIP downloaden** (Kodi). De catalogus wordt 12 uur gecachet (*Vernieuwen* laadt hem opnieuw).
- **Webbronnen** (Add-ons → Webbronnen) is een door de gebruiker in te stellen lijst met websites met gratis media:
  ingebouwde items voor [IHavenoTV](https://ihavenotv.com/) (documentaires), [Famelack](https://famelack.com/) (live tv,
  radio, webcams), [uflix.cc](https://uflix.cc/), [dizilla.so](https://dizilla.so/) en
  [supercartoons.net](https://supercartoons.net/), plus je eigen HTTPS-bronnen (*Webbron toevoegen*).
- Optioneel zoeken in openbare torrentindexen (Bitsearch, BT4G; Instellingen → Streaming, desktop) is afgeschermd achter
  een eigen provider; fouten daar hebben nooit invloed op ander afspelen. Resultaten verschijnen als eigen bronnen in de
  bronkiezer.

### Jellyfin, Emby & Silo

Dezelfde integratie werkt met servers van **Jellyfin**, **Emby** en **Silo** (ze delen de API van Jellyfin; het
servertype wordt herkend via `/System/Info/Public`, en het basispad `/emby` van Emby wordt afgehandeld). Meld je aan onder
**Instellingen → Integraties → Jellyfin- / Emby- / Silo-server** op de desktop of **Instellingen → Jellyfin / Emby /
Silo** op Android (LAN-adressen zoals `192.168.1.10:8096` werken; een geplakte `/web/…`-URL wordt ingekort). Start toont
de rijen *Verder kijken*, *Hierna* en *Nieuwste* van de server; Bibliotheek toont de bibliotheken ervan.
Afspelen gebruikt direct play (auth-headers gaan via IPC naar mpv, nooit op de opdrachtregel), valt terug op de
HLS-transcode van de server, en biedt een menu Kwaliteit (Origineel, 20 … 1 Mbps) dat de positie en de gekozen sporen
behoudt, plus externe ondertitels, hervatten, voortgangsrapportage en Hierna. Muziek speelt af als audiowachtrij,
foto's openen in een schermvullende viewer, en boeken worden gedownload en geopend in je standaardapp. Alleen het
toegangstoken wordt opgeslagen (`jellyfin.properties`, modus 600); je wachtwoord wordt nooit bewaard.

### Trakt en kijktrackers

Alle kijktrackers staan samen in **Instellingen → Trackers**, met één overzicht **Alles nu synchroniseren**.
Gesynchroniseerde geschiedenis wordt direct in de Bibliotheek samengevoegd en afspelen wordt naar elke verbonden tracker
gescrobbeld:

- **Trakt:** Aanmelden opent trakt.tv in je browser (PKCE, geen geheim nodig; QR- / codestroom op Android TV);
  keur CosmiStream daar goed en kom terug. Elk onderdeel kan aan of uit: **Scrobbling** (afspelen / pauzeren /
  stoppen vanuit add-on-streams, downloads en Jellyfin), **Kijkgeschiedenis** (in twee richtingen, met alle bekeken
  titels zichtbaar in de Bibliotheek), **Kijklijst en bibliotheek** (in twee richtingen) en **Hierna op Start**. Je kunt
  ook je eigen Trakt-API-app registreren. CosmiStream gebruikt Trakt, maar wordt niet door Trakt onderschreven of
  gecertificeerd.
- **FOSS- & zelf gehoste trackers:** **MediaTracker** (MIT — volledige geschiedenis, kijklijst & gezien-push), **Ryot**
  (GPL-3.0 — scrobbling via Jellyfin-sink-webhook + optioneel ophalen van geschiedenis via GraphQL), **Yamtrack**
  (AGPL-3.0 — scrobbling via Jellyfin-webhook), **Watcharr** (MIT — JWT-authenticatie + ophalen van bekeken/gepland) en
  **Eigen scrobble-webhook** (Jellyfin Webhook of CosmiStream-JSON voor Home Assistant, n8n of elke zelf gehoste
  ontvanger).
- **Cloudtrackers:** **Letterboxd** (synchronisatie van de openbare dagboek-RSS op gebruikersnaam + CSV-import voor
  `watched.csv`, `diary.csv` en `watchlist.csv` op de desktop), **Simkl** (PIN-OAuth / token, geschiedenis van films, tv
  & anime, kijklijst & scrobbling) en **MDBList** (persoonlijke API-sleutel, synchronisatie van kijkgeschiedenis &
  kijklijst).
- **Anime: AniList en MyAnimeList:** meld je aan via **Instellingen → Trackers → Anime**. De browser
  keert terug naar CosmiStream, of je plakt het adres dat hij toont. Als je 80 % van een anime-aflevering of -film hebt
  bekeken, gaat de voortgang op je lijst omhoog (nooit omlaag), en de laatste aflevering markeert hem als voltooid.
  CosmiStream vindt het juiste item door het IMDb-id van de titel op te zoeken in de open
  [ARM](https://arm.haglund.dev)-koppeling. Titels die geen anime zijn, hebben daar geen item, dus wordt er voor hen niets
  verstuurd.

Inloggegevens worden privé opgeslagen (`trakt.properties` / `trackers.properties` / `anime-tracking.properties`, modus 600
op de desktop; uitgesloten van Android-back-ups).

### Overzicht van de instellingen

Instellingen heeft een profielkop, een vak **Instellingen zoeken** (Enter opent de eerste overeenkomst) en deze secties:

| Groep | Sectie | Wat erin staat |
| --- | --- | --- |
| Voorkeuren | **Interface** | App-taal (automatisch herkend van het apparaat in 14 talen), UI-modus (Desktop / Tv 10-foot), interfacezoom, tekstgrootte, navigatie-indeling (zijbalk / bovenbalk), CosmiStream-titelbalk (GNU/Linux, BSD, GNU/Hurd; na een herstart), privacy |
| | **Speler** | Keuze en venster van de videospeler (ingebed in X11/XWayland, native Wayland met HDR/VRR, of apart venster), schakelaars voor Afspelen (surroundgeluid, hardwaredecodering, pauzeren bij minimaliseren), opties voor de desktop-app, segmenten overslaan (intro/samenvatting/aftiteling), aftellen voor Hierna, HDR-beleid, stijl van de bediening, GLSL-upscalingshaders en VapourSynth (`.vpy`) |
| | **Streaming** | Cachegrootte, libtorrent-peerprofiel (Default / Soft / Fast / Ultra Fast / Custom), poorttoewijzing op de router, transcodeerprofiel en een statuscontrole voor Stremio-streamingservers |
| | **Ondertiteling** | Voorkeurstalen, automatisch laden, ondertitelbronnen |
| | **Metadata** | Bronnen (Cinemeta; TMDB met een sleutel), taal (standaard de landinstelling van het apparaat), API-sleutels |
| | **Synchronisatie en beoordelingen** | Beoordelingsbronnen (MDBList, beoordelingen van afleveringen), snelkoppeling naar Trackers |
| Integraties | **Bronnen en add-ons** | Overzicht van verbonden providers, registratie als standaardhandler voor `stremio://`, add-onbeheer |
| | **Jellyfin** · **Trackers** · **YouTube** | Aanmelden en opties voor Jellyfin, Trakt + FOSS-/cloudtrackers, en YouTube |
| Dit apparaat | **Downloads** | Downloadmap, seeden, geschiedenis van lokale bestanden |
| | **Over** | Versie, updatecontrole, automatische back-up, exporteren / herstellen, broncode en feedback |
| Account | **Profielen beheren** | Profieltegels (wisselen / bewerken), profiel toevoegen, naam en afbeelding, profielkiezer |
| CosmiStream | **Thema's** | 10 ingebouwde thema's, eigen thema's, JSON-import / -export |
| | **Marktplaats** | Catalogus met community-add-ons |

**Interfacezoom en tekstgrootte.** Java op X11 kan alleen hele vensters met hele getallen schalen, dus schaalt
CosmiStream zichzelf. **Interfacezoom** (80–200 %) schaalt tekst, pictogrammen en afstanden; **Auto** volgt de schaal van
je desktop (KDE Plasma op 150 % geeft bijvoorbeeld 135 %) of de schermresolutie. **Tekstgrootte** (100–175 %) maakt tekst
groter bovenop de zoom. Beide gelden na een herstart.

**Profielen en afbeeldingen.** Elk profiel kan een ingebouwde afbeelding gebruiken, je eigen foto (vierkant bijgesneden)
of de beginletter op een kleur. Profielen bestaan alleen op dit apparaat.

**Thema's.** Event Horizon (standaard), Cosmic Epoch, Cosmic Gold, Cosmic Latte, Midnight Violet, Deep Indigo,
Emerald Cinema, Crimson Theater, OLED Obsidian en Cosmic Light, plus je eigen thema's (JSON-paletten maken, importeren of
exporteren).

**Metadata.** Titels, synopses en artwork komen van Cinemeta (met posters en achtergronden van metahub). Met een
TMDB-sleutel voegt TMDB de volledige cast met foto's, trailers en biografieën toe in je metadatataal; MDBList (met een
sleutel) en Rotten Tomatoes voegen beoordelingen van IMDb / RT / Metacritic toe.

**Back-up en herstel & bestandskiezer.** Instellingen → Over exporteert profielen, bibliotheek, bekeken-status, thema's,
add-ons en instellingen naar een draagbaar JSON-bestand, herstelt back-ups die op de desktop of op Android zijn gemaakt,
en bewaart tot vijf automatische lokale snapshots (dagelijks, wekelijks of bij elke start). Sinds 0.3.7 bevatten
back-ups ook je **CloudStream-repository's en -plugins** en **Kodi-add-ons** (ZIP's tot 16 MB worden ingesloten; grotere
die via een repository zijn geïnstalleerd, worden opnieuw gedownload). Omdat add-ons code uitvoeren, toont het herstellen
elke plugin en add-on met de host waarvan hij wordt gedownload en installeert het alleen de items die je aangevinkt
laat; instellingen die commando's of scripts uitvoeren (eigen spelercommando, VapourSynth-script) worden nooit hersteld.
Back-ups bevatten je add-on-URL's (waar vaak debrid-sleutels in staan) en IPTV-logins, dus houd ze privé. De
dialoogvensters voor openen / opslaan / uploaden op de desktop zijn die van het systeem (het XDG-desktopportaal op Linux, BSD
en in de Flatpak; de eigen vensters van Windows en macOS); in de tv-modus, of zonder portaal, wordt de bestandskiezer van
CosmiStream gebruikt (zijbalk Locaties, live filterzoeken, slepen-en-neerzetten); op Android gebruikt CosmiStream de systeembestandskiezer
als die beschikbaar is en valt het automatisch terug op zijn eigen ingebouwde bestandskiezer (met Locaties, USB-/SD-opslag
en toegang tot MediaStore) op Android TV-boxen en minimale apparaten zonder lokale kiezer.

## Android en Android TV

Vereist **Android 8.0 (API 26) of nieuwer** (gebruikt ingebedde libmpv met automatische terugval op libVLC).
Instellingen → Afspelen → *Spelerengine* kan ook elke
video doorgeven aan [Just Player](https://github.com/moneytoo/Player), een goede keuze voor Dolby Vision op compatibele
apparaten (bestanden met Profile 7 spelen af als Profile 8.1 zonder de enhancement layer; het resultaat hangt af van de
hardware van het apparaat). CosmiStream geeft de titel, de startpositie en de stream door (via een lokale relay als er
request-headers nodig zijn) en leest de stoppositie terug, zodat hervatten, bekeken-markeringen en Verder kijken blijven
werken. Het staat ook in het paneel *Delen en casten* van de speler als *Openen in Just Player*.

**Dolby Vision & HDR10+, in de app.** DV- / HDR10+-streams spelen af in de eigen speler van CosmiStream (dezelfde
bediening, sporen, hervatten, intro overslaan en Hierna). Op de desktop is de engine mpv met libplacebo (`gpu-next`): die
past de Dolby Vision-RPU toe (IPT-reshaping voor profiel 5, profiel 7 met zijn volledige enhancement layer, profiel 8) en
HDR10+-metadata, met dynamische tonemapping per frame. Dolby Vision wordt herkend aan de naam van de stream en aan het
bestand zelf (mpv rapporteert het DoVi-profiel, dat in het paneel Stream van de speler wordt getoond). Instellingen →
Speler → *Dolby Vision- & HDR10+-modus* zet het uit. De Flatpak bevat mpv 0.42 met FFmpeg 9.1 en libplacebo; de AppImage
gebruikt de mpv van het systeem (0.36+ nodig voor Dolby Vision). Op Android gebruikt een ingebouwde ExoPlayer-engine
(Media3) de hardwarematige Dolby Vision-decoder van het apparaat, of kan Just Player als externe app worden gebruikt.

De Android-app biedt hetzelfde: Start (inclusief **catalogusrijen van geïnstalleerde add-ons**), Ontdekken, Bibliotheek
(met de filters `All | History | Watchlist` die de volledige kijkgeschiedenis van Trakt & trackers tonen), Kalender,
titelpagina's met streams, de mpv-/libVLC-speler (sporen, online ondertitels, intro / samenvatting / aftiteling
overslaan, aftellen voor Hierna, SponsorBlock, HDR-beleid, **alle 18 GLSL-upscalingshaders** — NVIDIA NIS, ArtCNN, Sony
Reality Creation, AMD CAS, Anime4K, FSRCNNX — en geanimeerd torrentbufferen in Stremio-stijl), Stremio-compatibele
add-ons (met native afhandeling van `stremio://`-links), **CloudStream-repository's & `.cs3`-plugins** (native via
DexClassLoader, met het oplossen van Cloudflare via WebView en SNI-omzeiling), **Community- & Kodi-Marktplaats** plus
**Kodi-ZIP uploaden**, torrents (met serverstatus in **Instellingen → Streaming**, cachegrootte, torrentprofielen en
transcodeeropties), Jellyfin, Live TV (met **upload van lokale M3U/M3U8 & XMLTV-EPG**) en Pluto TV, officiële
YouTube-afleveringen (via NewPipeExtractor) en een YouTube-pagina, één geïntegreerde **Instellingen → Trackers** (Trakt,
MediaTracker, Ryot, Yamtrack, Watcharr, Custom Webhook, Letterboxd, Simkl, MDBList), Samen kijken, automatische detectie
van de apparaattaal in 14 talen, een ingebouwde Android-bestandskiezer als terugvaloptie op apparaten zonder lokale
systeemkiezer, profielen met ingebouwde afbeeldingen, back-ups en **Bronnen** (Webbronnen). Instellingen komt overeen met
de desktop, met zoeken, gegroepeerde kaarten en een indeling in twee panelen op tablets en tv. Android TV gebruikt een
speciale **bioscoop-tv-interface** (een balk links met pictogrammen en labels voor **Home**, **Ontdekken**,
**Documentaires**, **Theater**, **Tekenfilms**, **Franchises**, **Live TV**, **Bibliotheek** en **Instellingen**,
focusringen met dubbel contrast in Stremio-stijl, een paginabrede hero met live focusvoorbeeld, een rij Top 10 vandaag,
16:9-kaarten voor Verder kijken met nette bijschriften van 2 regels), publiceert een **CosmiStream-kanaal op het
startscherm** en Verder kijken-items voor **Play Next** ("Sıradakine geç") direct naar de Android TV-launcher, en
registreert zich netjes bij **UnifiedPush**-distributors (**Sunup**, ntfy, NextPush) voor releasemeldingen van je
[zelf gehoste notifier](#zelf-gehoste-notifier-nieuwe-afleveringen--releases). Er zijn geen Google-diensten nodig.

### CosmiStream TV (de Android TV-app)

**CosmiStream TV** is een aparte APK van dezelfde app, gebouwd voor Android TV- / Google TV-boxen en smart-tv's
(`app.cosmistream.android.tv`, zodat hij naast de telefoonapp wordt geïnstalleerd en zijn eigen instellingen houdt). Haal
hem uit [Barış' F-Droid Repo](#installatie), [Obtainium](#installatie) of de releasepagina
(`CosmiStream-TV-<version>-arm64.apk` voor 64-bit-boxen, `…-armv7.apk` voor oudere 32-bit-boxen, `…-x86_64.apk` /
`…-x86.apk` voor Intel-boxen). De ingebouwde updater installeert alleen ooit de tv-APK voor de eigen processor van de box.
Wat hij anders doet dan de telefoonapp:

- **Altijd de 10-foot tv-indeling**, op elk apparaat, met de D-pad-balk van hierboven.
- **Beeldkwaliteit, op de manier van de tv.** *Instellingen → Video- en HDR-pipeline → Beeldverwerking tv* (standaard
  aan) speelt elke video via de eigen hardwaredecoder van de tv direct af op het videovlak, zodat de beeldprocessor van
  het toestel er ten volle aan kan werken: **Sony Cognitive Processor XR / X1** (XR-upscaling, XR Contrast, XR Motion
  Clarity), LG α, Samsung, Philips, TCL en andere. GLSL-shaders worden dan niet gebruikt. Als een bestand niet op die
  manier kan afspelen, valt de speler vanzelf terug op mpv / libVLC. Live TV-kanalen blijven op mpv (IPTV-formaten, snel
  zappen).
- **Native HDR.** HDR10, HLG, Dolby Vision en HDR10+ zetten de tv in HDR-modus met de eigen metadata van de stream.
  Dit geldt ook voor HDR-video's op YouTube (VP9.2 / 10-bit AV1), die alleen worden gekozen als het scherm HDR meldt. Op
  een SDR-scherm, of met *HDR-onderhandelingsbeleid* op TONE_MAP / FORCE_SDR, wordt HDR door mpv getonemapt. (De
  telefoonapp doet dit alleen met het beleid op PASSTHROUGH; op AUTO houdt hij mpv en zijn shaders.)
- **Framerate afstemmen** (standaard aan): het scherm schakelt naar de framerate van de video (23.976 / 24 / 25 / 50 /
  59.94 / 60 Hz), zodat films zonder 3:2-judder afspelen. Het gaat terug naar de normale modus als de speler sluit.
- **Snellere torrents:** standaard het peerprofiel *Fast*, en wifi blijft in de modus voor hoge prestaties / lage latentie
  zolang een torrent streamt (tv-boxen besparen agressief stroom op wifi). Een bekabelde verbinding en, als je router het
  toestaat, *Instellingen → Streaming → Routerpoorten openen* helpen het meest.
- **Een eigen launcherintegratie:** de startschermkanalen, Play Next en de tegels van livekanalen openen altijd
  CosmiStream TV, ook als de telefoonapp op hetzelfde apparaat is geïnstalleerd.
- **Bestandskiezer voor de afstandsbediening:** het openen van M3U- / XMLTV-bestanden, add-on-ZIP's, back-ups en
  afbeeldingen gebruikt altijd de D-pad-kiezer van CosmiStream (USB-sticks, Download, Movies…) in plaats van de op
  aanraking gerichte kiezer van het systeem.
- **Licht op zwakke boxen:** een leanback-Start waarvan de rijen alleen de kaarten op het scherm opbouwen, 16-bit-artwork,
  geen banneranimaties of getimede wissels van achtergronden, afspeelbuffers afgestemd op het RAM van de box, mpv alleen
  gestart als een video het nodig heeft en buiten de UI-thread afgesloten (geen bevriezing bij het verlaten van een video
  of de app), en YouTube-formaten beperkt tot wat de box in hardware decodeert (H.264 op boxen zonder VP9 / AV1). De
  tv-app heeft geen downloads en geen opnamen van Live TV (beide zijn functies voor telefoon / tablet); terugkijken werkt.
- **YouTube in de hoofdspeler:** YouTube-video's, trailers en YouTube-livekanalen openen in de eigen speler van
  CosmiStream, met hervatten en SponsorBlock.
- **Launcherkanalen die bijblijven:** kanalen Populair / Binnenkort / Bibliotheek, en een **Live TV**-kanaal met je
  kanalen met ster (iptv-org, Famelack, Pluto TV…) met hun logo's, dat het kanaal live op de tegel afspeelt als die focus
  krijgt. De kanalen gebruiken het app-pictogram dat je hebt gekozen in *Instellingen → Thema's → App-pictogram*.

## Bestanden en privacy

CosmiStream heeft geen account, advertenties, analytics of telemetrie. Op GNU/Linux staat alles in
`${XDG_CONFIG_HOME:-~/.config}/cosmistream/` (de Flatpak gebruikt zijn eigen configuratiemap in de sandbox):

| Bestand / map | Inhoud |
| --- | --- |
| `profiles.txt`, `avatars/` | Profielnamen en profielfoto's |
| `playback.properties` | Instellingen van app en speler (`ui.zoom`, `player.engine`, `skip.intro`, …) |
| `library.txt`, `watched.txt` | Bibliotheek en bekeken-markeringen |
| `addons.txt`, `addons/` | Geïnstalleerde Stremio-add-ons en hun gecachete manifesten |
| `kodi-addons.json`, `kodi-addons/` | Geüploade ZIP-archieven van Kodi-add-ons & -repository's |
| `trakt.properties`, `trakt_state.json` | Trakt-tokens (modus 600) en synchronisatie- / geschiedenisstatus |
| `trackers.properties`, `trackers_state.json` | Tokens / sleutels van alternatieve trackers (modus 600) en gecachete geschiedenis |
| `jellyfin.properties` | Jellyfin-server en toegangstoken (modus 600) |
| `youtube.json` | YouTube-abonnementen, Later kijken, geschiedenis |
| `livetv_favourites.tsv`, `live_uploaded.m3u` | Live TV-favorieten en geüploade M3U-afspeellijst |
| `web_sources.txt` | Je Webbronnen |
| `downloads.json`, `local_media.json` | Downloadlijst en geschiedenis van lokale bestanden |
| `themes/` | Eigen thema's |
| `backups/` | Automatische back-ups |
| `marketplace-*.json`, `marketplace-kodi.xml` | Cache van de Marktplaats-catalogus (Stremio & Kodi) |

Op de desktop is de configuratiemap alleen toegankelijk voor je gebruiker (modus 700) en hebben bestanden met sleutels of
tokens modus 600. Op Android worden add-on-URL's, IPTV-logins en het wachtwoord van Samen kijken buiten de cloudback-up en
de apparaatoverdracht van Android gehouden, en worden tokens uit logberichten verwijderd.

Gebruikte netwerkdiensten: Cinemeta / metahub (titels en artwork), de add-ons die je installeert, de catalogi van de
Marktplaats (stremio-addons.net, api.strem.io, mirrors.kodi.tv en eventuele geüploade Kodi-repository's) wanneer je de
Marktplaats opent, TMDB / MDBList wanneer je hun sleutels toevoegt, Wikidata en Wikipedia (franchises, samenvattingen, titels),
Wikimedia Commons (franchiselogo's), het Internet Archive, Odysee, PeerTube, BitChute en andere videosites voor bronnen
van videosites en fanproducties, TVmaze voor seizoensposters zonder TMDB-sleutel (Instellingen → Metadata →
*Seizoensposters*), IntroDB / AniSkip / ani.zip / TheIntroDB voor tijdstempels om over te slaan, Bitsearch / BT4G
wanneer zoeken in torrentindexen aan staat, Trakt (beoordelingen, reacties en gerelateerde titels; je account alleen als
je je aanmeldt), eventuele alternatieve kijktrackers die je verbindt (MediaTracker, Ryot, Yamtrack, Watcharr,
Letterboxd-RSS, Simkl, MDBList of eigen webhooks), YouTube (via yt-dlp / NewPipeExtractor), SponsorBlock,
ondertitel-add-ons, iptv-org en Pluto TV voor Live TV, CodeFloe voor updatecontroles, de Syncplay-server die je kiest voor
Samen kijken, en BitTorrent-peers wanneer je een torrent streamt. Torrentpeers zien je IP-adres (een VPN wordt
aanbevolen), en poorttoewijzing op de router via UPnP / NAT-PMP staat uit tenzij je het inschakelt (Instellingen →
Streaming → Routerpoorten openen).

Titelpagina's vragen ook TVmaze om de eigen titel van een serie, de streamingdienst en afleveringsbeschrijvingen,
tabii om beschrijvingen van zijn series, en de catalogi van National Theatre at Home, Marquee TV en Globe Player om
toneelproducties. Logo's van streamingdiensten komen van hun eigen sites of van TMDB.

## Beveiliging

- **Add-on-sandbox:** op de desktop draaien CloudStream-`.cs3`-plugins buiten de app, in één werkproces per repository
  (hoogstens vier tegelijk), en elke Kodi-add-on in een eigen Python-proces. Ze houden internettoegang; alles wat ze
  teruggeven (stream-URL's, headers, ondertitels) wordt gevalideerd. Zonder werkende sandbox draaien ze niet.
  Instellingen → Add-ons → **Pluginsandbox** toont de actieve modus.
  - **GNU/Linux:** **bubblewrap** verbergt je thuismap, de tokens van CosmiStream, D-Bus en het beeldscherm; op x86_64 en
    ARM64 blokkeert een seccomp-filter ook Unix-sockets. Omgezette plugincode kunnen de plugins alleen lezen.
  - **Flatpak:** een `flatpak-spawn --sandbox`-sub-sandbox met hetzelfde seccomp-filter.
  - **Windows:** een AppContainer (alleen internet, geen toegang tot je bestanden) en een job object dat processen en
    geheugen beperkt.
  - **macOS:** een `sandbox-exec`-profiel zonder toegang tot je bestanden, de sleutelhanger of de tokens van CosmiStream.
  - CI draait de sandbox-zelftest van de app op Windows en macOS; verder zijn die twee sandboxen weinig gebruikt.
  - **BSD en GNU/Hurd:** er is geen sandbox, dus add-ons draaien niet.
- **Add-ons op Android:** CloudStream-plugins draaien in een geïsoleerd proces zonder machtigingen en zonder netwerk (de
  app maakt de verbindingen voor ze). Kodi-add-ons zijn gehard, maar ga ervan uit dat ze bij alles kunnen waar CosmiStream
  bij kan, je accounts inbegrepen: installeer alleen wat je vertrouwt.
- **Vertrouwen in add-ons:** het toevoegen van een CloudStream-repository of het installeren van een Kodi-ZIP vraagt één
  keer om bevestiging, plugins worden alleen via HTTPS gedownload, en elke geïnstalleerde `.cs3` wordt vastgepind op
  SHA-256 en gecontroleerd voordat hij laadt. Afhankelijkheden van Kodi-add-ons worden ter goedkeuring getoond voordat ze
  worden geïnstalleerd.
- **Ondertekende updates:** elke release bevat `SHA256SUMS` en `SHA256SUMS.sig` (Ed25519). De desktopupdater controleert
  beide tegen de publieke sleutel die in de app is ingebouwd; Android-updates worden beschermd door de
  APK-ondertekeningssleutel.
- **Netwerk:** add-ons kunnen verzoeken niet omleiden naar je lokale netwerk, inloggegevens voor Jellyfin en Kodi volgen
  nooit omleidingen, magnetlinks en links uit andere apps vragen eerst om bevestiging voordat ze afspelen, en mpv
  verifieert altijd TLS-certificaten.
- **Melden:** meld beveiligingsproblemen alsjeblieft privé via de repository op CodeFloe of GitHub.

## Bouwen vanaf de broncode

### Desktop (GNU/Linux; dezelfde jar draait op elk desktopsysteem)

Vereist **JDK 17+** en **Gradle** (voor de gedeelde module `:core`):

```sh
gradle :core:jvmJar
mkdir -p build/desktop-classes dist/CosmiStream.AppDir/usr/lib
desktop/cloudstream-bridge/build.sh   # optional: CloudStream (.cs3) plugin support
javac --release 17 -cp 'desktop/lib/*:core/build/libs/*' -d build/desktop-classes desktop/src/main/java/app/cosmistream/*.java
cp -r desktop/src/main/resources/* build/desktop-classes/
jar --create --main-class app.cosmistream.CosmiStream --file dist/CosmiStream.AppDir/usr/lib/cosmistream-desktop.jar -C build/desktop-classes .
packaging/prepare-appdir.sh
dist/CosmiStream.AppDir/AppRun
```

Kopieer voor de andere systemen de jar naar `dist/desktop-jars/` en voer `packaging/build-jpackage.sh windows` uit (op
Windows, met JDK 17+ en 7-Zip) of `packaging/build-jpackage.sh macos` (op macOS), of `packaging/build-portable.sh`
voor de tarball voor BSD / GNU/Hurd. `packaging/natives/README.md` legt de libtorrent-builds voor FreeBSD en GNU/Hurd uit.

`desktop/cloudstream-bridge/build.sh` bouwt de kleine adapter-jar waarmee de desktop-app CloudStream-`.cs3`-plugins kan
draaien (hun eigen zoekfunctie, het opzoeken van afleveringen, `loadLinks` en extractors), zodat hun streams direct in het
paneel Bronnen afspelen. De pluginruntime die hij gebruikt (de JVM-bibliotheek van CloudStream, Kotlin, OkHttp, Jsoup en
dex2jar, ~24 MB, vastgepind op SHA-256 in `desktop/src/main/resources/cloudstream/runtime.lock`) wordt door de app
gedownload zodra er voor het eerst een CloudStream-plugin wordt gebruikt. Zonder de adapter valt de app terug op een
eenvoudige pagina-scraper. Verzoeken van CloudStream splitsen de TLS ClientHello, zodat hostnaamfilters (SNI) van
providers ze niet resetten; zet `COSMISTREAM_SNI_BYPASS=0` om dat uit te zetten. Magnet- / `.torrent`-links van plugins
streamen en downloaden net als die van Torrentio. Sites achter een Cloudflare-challenge worden geopend in een
geïnstalleerde browser uit de Chromium-familie (Chromium, Chrome, Brave, Edge, Vivaldi, of `COSMISTREAM_BROWSER`) met een
eigen CosmiStream-profiel; het venster verschijnt alleen op het scherm als de controle een klik nodig heeft, en de
verkregen clearance-cookie wordt voor die site hergebruikt.

Op Android voegt Instellingen → Bronnen en add-ons → CloudStream-plugins repository's toe en installeert het
`.cs3`-plugins, die native (DexClassLoader) draaien tegen de meegeleverde CloudStream-bibliotheek; Cloudflare-controles
gebruiken een WebView.

De starter geeft `--add-exports=java.desktop/sun.awt` en `--add-opens=java.desktop/sun.awt.X11` mee, zodat mpv in het
venster kan worden ingebed op X11/XWayland (via zijn X11-venster-id). De native Wayland-modus (Instellingen → Speler →
Videovenster, of automatische terugval op pure Wayland-sessies) draait mpv direct op Wayland via JSON IPC, zonder een
X11-venster-id nodig te hebben.

- **AppImage:** `packaging/build-appimage.sh` (gebruikt `appimagetool` van AppImageKit; de AppDir wordt aangemaakt onder
  `dist/CosmiStream.AppDir`).
- **Flatpak:** `packaging/build-flatpak.sh` (Freedesktop 26.08-runtime met de OpenJDK 17-extensie; manifest
  in `packaging/flatpak/`).

### Android

```sh
gradle :core:jvmTest :android-app:assembleRelease
```

Release-ondertekening leest `COSMISTREAM_KEYSTORE` (pad), `COSMISTREAM_KEYSTORE_PASSWORD`, `COSMISTREAM_KEY_ALIAS` en
`COSMISTREAM_KEY_PASSWORD` uit de omgeving; zonder deze variabelen worden release-APK's met de debugsleutel ondertekend.
De R8-keep-regels staan in `android-app/proguard-rules.pro`.

## Zelf gehoste notifier (nieuwe afleveringen & releases)

`notifier/` is een optionele, zelf gehoste dienst (Java 17, geen afhankelijkheden van derden, GPLv3) die
**UnifiedPush**-meldingen naar de Android-app stuurt voor nieuwe afleveringen van gevolgde series en voor aankomende en
uitgebrachte gevolgde films, op basis van releasegegevens van Cinemeta. Berichten zijn standaard WebPush (versleuteld
volgens RFC 8291, ondertekend met VAPID), dus ze werken met elke UnifiedPush-distributor, zoals ntfy.

```sh
docker build -t cosmistream-notifier notifier
docker run -d -e NOTIFIER_TOKEN="$(openssl rand -hex 32)" -v cosmistream-notifier-data:/data \
  -p 127.0.0.1:8080:8080 cosmistream-notifier
```

Zet hem achter een TLS-reverse-proxy en voer de URL en het token ervan in de app in. Elk apparaat registreert daarnaast
zijn eigen willekeurige sleutel, zodat andere tokenhouders zijn abonnement niet kunnen wijzigen of verwijderen;
push-endpoints moeten openbare HTTPS-hosts zijn, en `/test` heeft een rate limit. Zie
[`notifier/README.md`](notifier/README.md) voor de configuratie, de HTTP-API en het payloadformaat.

## Automatische builds en releases

`.github/workflows/build.yml` bouwt met R8 geminificeerde Android-release-APK's (één per ABI plus een universele APK), een
AppImage voor GNU/Linux, een Flatpak-bundel, het Windows-installatieprogramma en de zip, de macOS-schijfkopie, de portable
tarball voor BSD / GNU/Hurd, de tv-pakketten voor Tizen en webOS en de notifier-jar (plus een smoke-build van een
container-image) bij pushes en pull requests. Stel in CI de repository-secrets `COSMISTREAM_KEYSTORE_B64`
(base64-keystore) en de drie ondertekeningssecrets hierboven in; het R8-mappingbestand wordt geüpload als artifact om
crashtraces te deobfusceren. Alle actions zijn vastgepind op commit-SHA's, en appimagetool en de AppImage-runtime zijn
vastgepind en hun checksums gecontroleerd.

Tags die overeenkomen met `v*` ondertekenen een `SHA256SUMS`-bestand met het secret `COSMISTREAM_UPDATE_SIGNING_KEY`
(Ed25519, PKCS#8 PEM; zonder dit secret mislukt de release) en publiceren het, samen met `SHA256SUMS.sig` en de
artifacts, naar de GitHub Release, en dezelfde job spiegelt ze naar de bijbehorende
[CodeFloe-release](https://codefloe.com/BarisBayraktar/CosmiStream/releases) (de bron voor Obtainium en
Barış' F-Droid Repo) via `packaging/forgejo-release.sh`, waarbij de release zo nodig wordt aangemaakt. Om ruim binnen
het bijlagenquotum van CodeFloe te blijven, worden de primaire assets (ARM-APK's, AppImage, Flatpak en notifier-jar) voor
de laatste 3 releases direct naar CodeFloe geüpload, terwijl de grotere universele en x86/x86_64-APK's — en bijlagen van
oudere of vervangen releases — worden gelinkt als externe release-assets van Forgejo die naar de GitHub Release wijzen.
Tags met een `-suffix` (bijvoorbeeld `v0.2.0-beta.1`) worden pre-releases. Alles wordt uitsluitend op runners van GitHub
gebouwd, en de jobs slaan zichzelf over als de Actions van CodeFloe de workflow oppakken. De spiegelstap heeft een secret
`CODEFLOE_TOKEN` nodig (een CodeFloe-toegangstoken met schrijfrechten op de repository) en weigert te publiceren als de
secrets voor release-ondertekening ontbreken, zodat met de debugsleutel ondertekende APK's CodeFloe nooit bereiken.

## Teststatus

Wat er wordt gecontroleerd, en hoe, per 0.7. "Experimenteel" bij
[Installatie](#installatie) betekent dat een platform door CI wordt gebouwd en gecontroleerd, maar weinig is gebruikt op
echte apparaten.

**Bij elke push door CI gecontroleerd** (GitHub Actions, [`build.yml`](.github/workflows/build.yml)):

| Pakket | Automatische controles |
|---|---|
| Android- en Android TV-APK's | unittests van core (`:core:jvmTest`), release-build met R8 |
| AppImage en Flatpak voor GNU/Linux | unittests van core, build |
| Windows `.msi` en `.zip` | alleen build (nog geen opstartcontrole); zelftest van de pluginsandbox |
| macOS `.dmg`, Apple Silicon en Intel | de app uit de `.dmg` start en blijft 45 s draaien zonder crashrapport, met een schermafbeelding (die van Apple Silicon toont het profielscherm, de menu's in de menubalk van macOS en de titelbalk in thema); de meegeleverde libtorrent4j-bibliotheek laadt en een torrentsessie draait 15 s; van de starter en de Java-runtime wordt gecontroleerd dat ze bij de processor van de `.dmg` horen; zelftest van de pluginsandbox |
| libtorrent4j-bibliotheek voor Intel-macOS | gebouwd uit de broncode van libtorrent4j v2.1.0-35; geëxporteerde JNI-functies vergeleken met die van upstream, native en Java-smoketests, alleen gelinkt tegen systeembibliotheken |
| App voor Samsung Tizen / LG webOS | JavaScript-controle |
| Zelf gehoste notifier | unittests |
| Torrentbibliotheken voor FreeBSD / GNU/Hurd (releasetags) | gebouwd in VM's; native smoketest, Java-smoketest op FreeBSD |
| Releases | `SHA256SUMS` ondertekend en de handtekening geverifieerd tegen de updatesleutel van de apps |

**Met de hand uitgeprobeerd:**

- GNU/Linux (KDE Plasma op X11 en Wayland): de AppImage en de Flatpak, inclusief de eigen titelbalk van de app en
  het globale menu in het paneel van Plasma.
- Android: de APK's op een telefoon, een tablet, een Android TV-box (Allwinner H618: werkt goed, soms wat traag) en
  in een virtuele machine.
- Windows: het `.msi`-installatieprogramma in een virtuele machine (de portable `.zip` nog niet), inclusief de eigen
  titelbalk van de app.
- App voor Samsung Tizen / LG webOS: als webpagina in een desktopbrowser.

**Nog niet getest. Testers welkom:** de maintainer kan deze niet testen. Als jij het kunt, probeer dan de nieuwste
release en [open een issue](https://codefloe.com/BarisBayraktar/CosmiStream/issues) met wat werkte en wat niet
(Instellingen → Over → Een probleem melden vult je systeemgegevens in).

- De Samsung-`.wgt` en LG-`.ipk` op een echte tv (alleen de browserversie is uitgeprobeerd).
- macOS met de hand: de `.dmg` voor Apple Silicon en de `.dmg` voor Intel verder dan de opstartcontrole van CI (de
  macOS-VM hieronder kwam nooit door de installatie van Ventura heen, dus die ligt voorlopig stil).
- Windows: de portable `.zip` (CI bouwt hem alleen; er is nog geen opstartcontrole).
- CosmiStream TV op meer boxen en tv's, zoals een Sony Android TV (stuur de regels `CosmiFrames` uit Instellingen →
  Over → App-log; die vertellen welk renderprofiel het apparaat heeft gekregen).

**CosmiStream TV testen als op een low-end tv-box.** `packaging/android-tv-emulator.sh [app.apk]` maakt en start een
Android TV 12-emulator die is ingericht als een Allwinner H618-box (4 kernen, 4 GB RAM, een Java-heap van 384 MB, een
userland met alleen 32-bit) en installeert de opgegeven APK. Gebruik de `x86`-APK: die draait in een 32-bit-proces, net
als `armeabi-v7a` op zulke boxen. `SLOW_CORES=1` draait hem op de E-cores van een hybride Intel-processor, `HEAP_MB` /
`RAM_MB` / `CORES` veranderen de rest. Het vereist KVM en een display; crashes zie je met `adb logcat -b crash -d` en in
het eigen rapport van de app bij de volgende start.

**De Intel-macOS-app testen zonder Mac.** `packaging/macos-vm-qemu.sh` draait macOS Ventura in QEMU/KVM met
OpenCore (de [OSX-KVM](https://github.com/kholia/OSX-KVM)-opzet, vastgepind): het downloadt de herstelimage van Ventura
van Apple, maakt de schijf aan en start het installatieprogramma op (daarna `--no-installer`, `--delete` om de VM te
verwijderen; de downloads blijven in `~/.cache/cosmistream-macos-vm` staan tot je die map verwijdert). Het
vereist een Intel-processor met VT-x, KVM met `ignore_msrs=1` (het script toont het commando) en, voor een venster, de
GTK- of SDL-backend van QEMU (op Arch `qemu-ui-gtk`; zonder backend staat het scherm op VNC op `localhost:5900`).
`packaging/macos-vm.sh` doet hetzelfde in VirtualBox, maar de herstelomgeving van Ventura ziet het toetsenbord van
VirtualBox niet op elke host. De licentie van Apple staat macOS-VM's alleen toe op Apple-hardware. Status: op de enige pc
die tot nu toe is geprobeerd, kwam de installatie van Ventura er niet doorheen (kernel panics); de scripts blijven staan
voor wie het verder wil brengen.

## Projectstructuur en verdere documentatie

| Pad | Wat het is |
| --- | --- |
| `core/` | Gedeelde logica in Kotlin Multiplatform: providers, metadata, overslaan / Hierna, afspeelmodellen, updater |
| `desktop/` | Desktop-app voor GNU/Linux, Windows, macOS, de BSD's en GNU/Hurd (Java Swing, ingebedde mpv of mpv in een native venster via JSON IPC, libtorrent4j) |
| `tv-app/` | Tv-webapp voor Samsung Tizen / LG webOS |
| `android-app/` | App voor Android en Android TV |
| `notifier/` | Optionele zelf gehoste UnifiedPush-notifier |
| `packaging/` | AppImage, Flatpak, Windows / macOS (jpackage), portable tarballs voor BSD / GNU/Hurd en Libre, libtorrent-natives, AppStream-metadata, releasescripts |
| `guix.scm` | GNU Guix-pakketten: CosmiStream Libre (gebouwd vanuit de broncode, GNU/Linux-libre) en de webapp ervan (GNU/Hurd) |
| `fastlane/` | Metadata en changelogs voor F-Droid / stores |

- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md): overzicht van de architectuur
- [`docs/INTEGRATIONS.md`](docs/INTEGRATIONS.md): Stremio-add-onprotocol, Trakt, Jellyfin, Kodi en de grenzen van torrents
- [`docs/PLAYBACK.md`](docs/PLAYBACK.md): afspeelpipeline, segmenten overslaan, Hierna en HDR
- [`docs/ROADMAP.md`](docs/ROADMAP.md): plannen

## Licentie

CosmiStream is vrije software: je mag het herdistribueren en/of aanpassen onder de voorwaarden van de
[GNU General Public License](LICENSE) zoals gepubliceerd door de Free Software Foundation, ofwel versie 3 van de
licentie, of (naar keuze) een latere versie.

Wat er verder in elk pakket zit: [meldingen over software van derden](THIRD-PARTY-NOTICES.md) (in het Engels).
