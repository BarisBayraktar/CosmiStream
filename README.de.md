<p align="center">
  <img src="docs/assets/cosmistream-logo-dark.png" alt="CosmiStream (Dunkel)" width="180" />
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="docs/assets/cosmistream-logo-light.png" alt="CosmiStream (Hell)" width="180" />
</p>

# CosmiStream

[![Bei Obtainium holen](docs/assets/badge_obtainium.svg)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%7D%22%7D) [![Im F-Droid-Repo von Barış holen](docs/assets/badge_fdroid.svg)](https://barisbayraktar.codefloe.page/fdroid-repo/)

[English](README.md) · [Türkçe](README.tr.md) · **Deutsch** · [Español](README.es.md) · [Français](README.fr.md) · [Italiano](README.it.md) · [Português](README.pt.md) · [Русский](README.ru.md) · [Nederlands](README.nl.md) · [Polski](README.pl.md) · [日本語](README.ja.md) · [한국어](README.ko.md) · [中文](README.zh.md) · [العربية](README.ar.md)

CosmiStream ist ein freies (GPLv3+), auf Privatsphäre ausgerichtetes Mediacenter für **GNU/Linux**, **Android** und
**Android TV**, mit experimentellen Builds für **Windows**, **macOS**, die **BSDs** (FreeBSD, OpenBSD, NetBSD,
DragonFly BSD), **GNU/Hurd** und **Samsung- (Tizen) / LG- (webOS) Smart-TVs**.
Es vereint die Streams deiner Add-ons, Torrents, deinen eigenen Jellyfin- / Emby- / Silo-Server, lokale Dateien,
Live-TV und offizielle YouTube-Inhalte in einem Player – mit Trakt, FOSS- & Cloud-Trackern für den Wiedergabeverlauf,
einem Veröffentlichungskalender, einer 10-Fuß-TV-Oberfläche auf Android TV und PC sowie „Zusammen schauen“, ohne
Werbung, Analysen, Konten oder Google-Dienste.

<a id="ai-disclosure"></a>

> [!IMPORTANT]
> **Prüfung durch Menschen ist willkommen.** Wer den Code liest, einen Build testet oder die Sicherheit prüft, ist eingeladen, auf [CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream) ein Issue oder einen Pull Request zu öffnen: Jeder Fund hilft.
>
> **KI-Offenlegung.** Ich studiere Astrophysik und hatte zuvor keine Erfahrung in der Entwicklung von Mediacenter-Apps, daher wurde
> CosmiStream mit erheblicher KI-Unterstützung entwickelt – unter meiner Leitung, mit meinen Tests, Reviews und
> Iterationen.
>
> Aus Gründen der Transparenz hoste ich meine KI-gestützten Softwareprojekte auf CodeFloe, gegebenenfalls mit einem
> GitHub-Spiegel, und nicht auf Codeberg. Mein Codeberg-Konto reserviere ich für Forschung und Software, die ohne oder
> nur mit geringer KI-Unterstützung entstanden ist.
>
> CosmiStream bleibt freie Software: Der Quellcode ist öffentlich, die Nutzung von KI-Unterstützung wird offen
> dargelegt, und Reviews und Beiträge aus der Community sind willkommen.

## Bildschirmfotos

### TV und Smartphone

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/home.jpg" alt="Startseite auf Android TV und auf einem Smartphone" />
      <h3>Start</h3>
      Ein Billboard mit beliebten Titeln, Top 10 heute und Reihen aus Cinemeta, deinen Add-ons, Jellyfin und Trakt.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/details.jpg" alt="Die Seite einer Serie auf Android TV und auf einem Smartphone" />
      <h3>Titelseiten</h3>
      Bewertungen, Besetzung, Staffeln und jeder Stream aus deinen Add-ons, Torrents, Plugins und Jellyfin in einer Liste.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/episodes.jpg" alt="Besetzung und Trailer eines Films auf Android TV" />
      <h3>Besetzung, Episoden und Trailer</h3>
      Staffeln und Episoden mit ihren Bildern, die Besetzung und Trailer, die in der App abgespielt werden.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/discover.jpg" alt="Cartoons auf Android TV und Entdecken auf einem Smartphone" />
      <h3>Entdecken, Dokumentationen und Cartoons</h3>
      Stöbern nach Art und Genre, dazu kostenlose Dokumentationen, Cartoons und Theater von ihren eigenen Websites.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/live-tv.jpg" alt="Eine Liste von Live-TV-Kanälen auf Android TV" />
      <h3>Live-TV</h3>
      Kostenlose Kanäle nach Land und Kategorie, Pluto TV, deine eigenen M3U-Playlists, Xtream-Codes- und Stalker-Portale,
      mit Programmführern und Catch-up.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/subtitles.jpg" alt="Einstellungen für das Untertitel-Aussehen mit Live-Vorschau auf Android TV" />
      <h3>Untertitel</h3>
      Online-Untertitel in deinen Sprachen sowie deren Größe, Farbe und Hintergrund mit Live-Vorschau.
    </td>
  </tr>
</table>

### Auf dem Desktop

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-home.jpg" alt="Startseite der Desktop-App unter GNU/Linux" />
      <h3>Start</h3>
      Dieselbe Mediathek unter GNU/Linux, Windows, macOS und den BSDs, in einem Fenster mit CosmiStreams eigener Titelleiste.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-details.jpg" alt="Die Seite einer Serie mit ihren Staffeln und Episoden in der Desktop-App" />
      <h3>Titelseiten</h3>
      Staffeln, Episoden, Bewertungen und jede Quelle, mit gemerkter Stelle zum Fortsetzen.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-player.jpg" alt="Der Desktop-Player mit seiner Steuerung" />
      <h3>Player</h3>
      mpv im Fenster (unter Wayland nativ), mit Untertiteln, Streams, Casting und „Zusammen schauen“.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-live-tv.jpg" alt="Live-TV-Kanäle mit ihrem Programmführer in der Desktop-App" />
      <h3>Live-TV</h3>
      Kanäle nach Land und Kategorie mit dem, was jetzt und danach läuft, dazu Xtream Codes, Stalker-Portale, deine
      eigenen Playlists, Catch-up und Aufnahme.
    </td>
  </tr>
</table>

### Einstellungen

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-interface.jpg" alt="Einstellungen der Oberfläche" />
      <b>Oberfläche</b><br />Zoom, Textgröße, Sprache, TV-Modus, Titelleiste und Navigationslayout.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-subtitles.jpg" alt="Einstellungen für das Untertitel-Aussehen mit Live-Vorschau" />
      <b>Audio &amp; Untertitel</b><br />Sprachen, Online-Untertitel und ihr Aussehen mit Live-Vorschau.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-player.jpg" alt="Player-Einstellungen" />
      <b>Player</b><br />Player-Engine, Dolby Vision, Hardware-Dekodierung, Raumklang und zu überspringende Abschnitte.
    </td>
  </tr>
</table>

## Inhalt

- [Bildschirmfotos](#bildschirmfotos)
- [Highlights](#highlights)
- [Änderungsprotokoll](#änderungsprotokoll)
- [Installation](#installation)
- [Erste Schritte](#erste-schritte)
- [Desktop-Anleitung](#desktop-anleitung)
  - [Start, Entdecken, Mediathek und Kalender](#start-entdecken-mediathek-und-kalender)
  - [Franchises](#franchises)
  - [Titelseiten und Streams](#titelseiten-und-streams)
  - [Der Player](#der-player)
  - [Live-TV und IPTV](#live-tv-und-iptv)
  - [YouTube](#youtube)
  - [Zusammen schauen](#zusammen-schauen)
  - [Downloads und lokale Dateien](#downloads-und-lokale-dateien)
  - [Add-ons, Marktplatz und Webquellen](#add-ons-marktplatz-und-webquellen)
  - [Jellyfin, Emby & Silo](#jellyfin-emby--silo)
  - [Trakt und Tracker](#trakt-und-tracker)
  - [Übersicht der Einstellungen](#übersicht-der-einstellungen)
- [Android und Android TV](#android-und-android-tv)
  - [CosmiStream TV (die Android-TV-App)](#cosmistream-tv-die-android-tv-app)
- [Dateien und Datenschutz](#dateien-und-datenschutz)
- [Sicherheit](#sicherheit)
- [Aus dem Quellcode bauen](#aus-dem-quellcode-bauen)
- [Selbst gehosteter Benachrichtigungsdienst](#selbst-gehosteter-benachrichtigungsdienst-neue-episoden--veröffentlichungen)
- [Automatisierte Builds und Releases](#automatisierte-builds-und-releases)
- [Teststatus](#teststatus)
- [Projektstruktur und weitere Dokumentation](#projektstruktur-und-weitere-dokumentation)
- [KI-Offenlegung](#ai-disclosure)
- [Lizenz](#lizenz)

## Highlights

- **Eine Mediathek für alles:** Stremio-kompatible Add-ons, **CloudStream-`.cs3`-Repositorys & -Plugins**
  (nativ unter Android und über eine dex2jar-Brücke unter GNU/Linux, mit direkten Streams unter „Quellen“),
  Kodi-Add-on- & Repository-ZIPs (mit einem Kodi-Browser & einer Python-Laufzeit in der Desktop-App), Torrents, die
  schon während des Downloads gestreamt werden, Jellyfin (Filme, Serien, Musik, Fotos, Bücher), lokale Dateien,
  Downloads, Live-TV / IPTV, Pluto TV und offizielle ganze Episoden von verifizierten YouTube-Kanälen.
- **Franchises:** Star Trek, Star Wars, das MCU, DC, das MonsterVerse, Mittelerde, Doctor Who und mehr, jeweils mit
  ihren Serien, Filmen, Dokumentationen, **Featurettes** und **Fanproduktionen** (Axanar, das Roddenberry Archive und
  andere Fanfilme, direkt von dort abgespielt, wo ihre Macher sie veröffentlichen), aus Wikidata, von Hand geprüften
  Listen und YouTube.
- **Ein richtiger Player mit GPU-Upscaling:** mpv eingebettet ins Fenster unter X11/XWayland oder nativ unter Wayland
  mit fraktionaler Skalierung, VRR und Wayland-HDR (VLC als Ausweichlösung oder jeder externe Player deiner Wahl), mit
  Spurauswahl, Online-Untertiteln passend zum abgespielten Release (die über die Steuerung angehoben werden, solange
  diese sichtbar ist), Intro / Rückblick / Abspann überspringen, „Als Nächstes“, SponsorBlock, HDR-Behandlung,
  Torrent-Peer-Zustand, **18 GLSL-Presets für Upscaling & Schärfung** (NVIDIA NIS, neuronales ArtCNN-Upscaling,
  Sony Reality Creation im XR-Stil, AMD CAS, Anime4K v4, FSRCNNX) auf Desktop und Android sowie einem optionalen
  **VapourSynth- / NVIDIA-RTX-VSR-Filter-Hook (`.vpy`)** unter GNU/Linux.
- **Sync & Tracker:** einheitliche **Einstellungen → Tracker**, die Trakt (Scrobbling, vollständiger
  Wiedergabeverlauf direkt in der Mediathek, beidseitige Merkliste und „Als Nächstes“) mit selbst gehosteten
  FOSS-Trackern (**MediaTracker**, **Ryot**, **Yamtrack**, **Watcharr**, eigene Jellyfin-/JSON-Webhooks) und
  Cloud-Trackern (**Letterboxd**, **Simkl**, **MDBList**) kombiniert, Fortschritt in **AniList- / MyAnimeList**-Animelisten;
  „Gesehen“-Markierungen pro Titel und ein Veröffentlichungskalender für gefolgte Serien.
- **10-Fuß-Kino-TV-Oberfläche (Android TV, Samsung / LG & PC):** Kinolayout mit einer linken Symbolleiste auf
  Android TV und einer oberen Leiste auf Samsung / LG (**Start**, **Entdecken**, **Dokumentationen**, **Theater**,
  **Cartoons**, **Franchises** auf Android TV, **Live-TV**, **Mediathek**, **Einstellungen**), ein dünner Fokusring
  in der Akzentfarbe des Designs, bei dem das fokussierte Poster hervortritt wie die Karten des Android-TV-Launchers,
  randloses Hero-Bild mit Live-Vorschau beim Fokussieren, nummerierte Reihe „Top 10 heute“, saubere zweizeilige
  Kartenbeschriftungen, animierte Torrent-Pufferung, **Android-TV-Startbildschirm-Kanäle & Play-Next-Sync** (ein
  Live-TV-Kanal mit deinen markierten Kanälen, der beim Fokussieren live abspielt), flüssige Navigation per
  Fernbedienung / Tastatur auf dem PC und ein sofortiger Wechsel in den TV-Modus auf dem Desktop-PC (`Ctrl+Shift+T`).
- **Zusammen schauen:** synchronisierte Wiedergabe mit Freunden über das Syncplay-Protokoll (Desktop, Android, TV).
- **Add-on-Marktplatz & Katalogreihen auf der Startseite:** über 700 Community-Add-ons von stremio-addons.net,
  aus Stremios offizieller Sammlung und aus Kodis offiziellem Repository durchsuchen und installieren (dazu
  Kodi-Add-on- & Repository-`.zip`-Archive hochladen und native `stremio://`-Links); installierte Katalog-Add-ons
  erscheinen automatisch als Reihen auf der Startseite.
- **Ganz deins:** automatische Erkennung der Gerätesprache in **14 Sprachen** (manuell änderbar unter Einstellungen →
  Oberfläche), lokale Profile mit integrierten Profilbildern oder deinem eigenen Foto, eine Auswahl gezeichneter
  Hintergründe für „Profil wählen“ (Astro & Kino, Sci-Fi, Comic), eingefärbt passend zu deinem Design, 10 Designs
  plus eigene JSON-Designs, die Dateidialoge des Systems auf dem Desktop (mit einer eigenen, zum Design passenden Dateiauswahl
  für den TV-Modus und für Android- / Android-TV-Geräte ohne System-Dateiauswahl), Oberflächen-Zoom und Textgröße,
  Sicherung und Wiederherstellung.
- **Zu Hause auf dem Desktop:** eine im Design der App gezeichnete Titelleiste (im Breeze-Stil: das App-Symbol,
  ∨ ∧ und ein Schließen-Kreis, abgerundete Ecken; Dialoge zeigen ihren Titel zentriert) unter Windows und optional
  unter GNU/Linux, BSD und GNU/Hurd; unter macOS eine gestaltete Titelleiste mit den nativen Ampel-Knöpfen. Menüs
  (**Datei**, **Gehe zu**, **Ansicht**, **Hilfe**) im globalen Menü des Desktops: in Plasmas Leiste unter X11 und
  Wayland, in Leisten im Unity-Stil und in der macOS-Menüleiste.
- **Privat und gehärtet:** keine Werbung, keine Analysen, keine Telemetrie, kein Konto. Alles wird auf deinem Gerät
  gespeichert. Am Desktop (GNU/Linux, Windows, macOS) laufen CloudStream- und Kodi-Add-ons in einer Sandbox ohne Zugriff auf deinen
  Home-Ordner, und Desktop-Updates werden nur installiert, wenn ihre Release-Signatur gültig ist (siehe
  [Sicherheit](#sicherheit)).

## Änderungsprotokoll

Die neuesten Versionen; [alle Veröffentlichungen](https://codefloe.com/BarisBayraktar/CosmiStream/releases)
enthalten die vollständigen Hinweise. Die Desktop-, Android- und Android-TV-Apps zeigen vor der Installation eines
Updates **Neuigkeiten** mit den Hinweisen aller Versionen seit deiner (höchstens der letzten 10).

**0.7.10**

- Bild-in-Bild für Desktop, Android und YouTube neu gestaltet (±10 s, Ecken-Einrasten, Live-TV-Kanalwechsel, echtes Seitenverhältnis)
- App-Hintergründe am PC (Einstellungen → Themes): Sternennacht, Kosmischer Nebel, Polarlicht, Sternbilder, Kino-Leuchten und eigenes Bild
- Echte Add-on-Logos und neu gestalteter „Add-on hinzufügen“-Dialog mit Live-Vorschau
- Hover-Trailer-Vorschau jetzt mit Ton, Ladeanzeige und auf „Weiterschauen“-Karten
- Neuer Schalter „Benachrichtigungen für neue Folgen erhalten“ auf Serienseiten in allen 13 Sprachen
- Kalender-Ruckeln behoben und Google Kalender / `.ics`-Exportmenü neu gestaltet

**0.7.9**

- Den Kalender gibt es jetzt auch auf Handys und Fernsehern: die Episoden deiner Serien, Monat für Monat
- Alle kommenden Episoden oder nur eine zum eigenen Kalender hinzufügen; ein Fernseher zeigt dafür einen QR-Code
  fürs Handy
- Hunderte Texte, die noch englisch waren, sind übersetzt, und viele kleinere Fehler sind behoben
- Die Suche in den Einstellungen findet auch die Optionen in den einzelnen Seiten
- Android TV: Die nächste Episode lässt sich am Ende mit der Fernbedienung starten, und keine Meldung verdeckt das
  Bild, wenn keine Untertitel gefunden werden
- Samsung, LG: Als Nächstes: Die nächste Episode startet von selbst oder fragt vorher (Einstellungen → Wiedergabe)

**0.7.8**

- Titelseiten zeigen mit den Logos der Streamingdienste, wo etwas zu sehen ist; Bühnenproduktionen verweisen auf
  National Theatre at Home, Marquee TV oder Globe Player, und die Theaterseite listet die Theaterdienste auf
- Jedes Profil hat ein eigenes Design und eine eigene Akzentfarbe
- In deiner Sprache gedrehte Serien erscheinen unter ihrem eigenen Titel („Çırak“); fehlende Episodenbeschreibungen
  werden ergänzt, möglichst in deiner Sprache
- Trakt-Anmeldung am TV oder auf einem anderen Gerät: QR-Code scannen und am Handy bestätigen, nichts zu tippen
- Quellen, die einen Titel nicht haben, melden nicht mehr „Suche fehlgeschlagen“
- Suchfelder und Listenmenüs sind übersetzt; bei Android TV schneidet die Seitenleiste keine Namen mehr ab
- Der erzwungene Dunkelmodus eines Handys dunkelt keine Schaltflächen mehr ab und lässt Titel nicht mehr leuchten
- Samsung, LG: „Wo zu sehen“, ein Design pro Profil sowie Titel und Episodenbeschreibungen in deiner Sprache gibt es
  auch hier; das Umbenennen des aktiven Profils wechselt nicht mehr zu einem anderen

**0.7.7**

- Titel erscheinen auf Postern, auf der Startseite, auf den Titelseiten und im Player in der Metadatensprache
  (sofern übersetzt)
- Folgen ohne eigenen Namen werden in der Sprache der App benannt
- Datumsangaben im Format der App-Sprache

**0.7.6**

- Android, Android TV: Beim Installieren oder Entfernen eines Plugins springt die Liste nicht mehr; Seiten bleiben
  beim Aktualisieren an ihrer Stelle
- Desktop: Braucht weniger Speicher; neu installierte CloudStream-Plugins sind in weniger als der halben Zeit bereit
- Desktop: Flüssigeres Scrollen auf der Startseite, in Entdecken und Live-TV
- Live-TV: Als nächste Sendung erscheint nicht mehr die gerade laufende
- Abzeichen „Im Kino“ und „Im Theater“ auf Postern
- Ab dem nächsten Update erscheinen die Neuigkeiten in der Sprache der App

**0.7.5**

- **Kleinere Android-Apps**: Die Handy-App ist etwa 37 MB kleiner, die Android-TV-App etwa 15 MB.
- **Fortsetzen von der Startseite**: Nach einer beendeten Folge startet die nächste von derselben Quelle.
- **Externer Player**: eine eigene Schaltfläche im Player, auf dem Desktop und unter Android. Auf Handys hat der
  Player weniger Schaltflächen und ein Fenster mit Tabs; Synchronisation, Bild und HDR stehen unter Mehr.
- **HDR-Kennzeichen**: Der Player zeigt HDR10, HDR10+, HLG oder Dolby Vision an.
- CloudStream-Repositorys der Community im Marketplace; Quellenlisten verlieren beim erneuten Öffnen eines Titels
  keine Einträge mehr.
- Neue Fenster für Updates, Neuerungen und Meldungen sowie viele Übersetzungen.

**0.7.4**

- **Add-ons bleiben von deinen Daten getrennt**: Auf Android laufen CloudStream-Plugins in einem isolierten Prozess,
  Kodi-Add-ons ebenso, wo das Gerät es unterstützt. Auch Windows und macOS führen Add-ons jetzt in einer Sandbox
  aus, und unter GNU/Linux laufen sie nicht mehr ohne Sandbox.
- **Fortsetzen mit derselben Quelle**: Abspielen, Weiterschauen und die nächste Folge starten die zuletzt verwendete
  Quelle, am Desktop, auf Android und Android TV.
- **Surround-Ton**: Für Samsung- / LG-TVs umgewandelter Ton behält 5.1, und Desktop und Android haben eine neue
  Einstellung für Audio-Passthrough.
- Der Marktplatz ist am Desktop und auf Android unter Add-ons zu finden, jetzt mit CloudStream-Plugins.
- Android / Android TV: Reihen der Startseite lassen sich ausblenden und umordnen, und Zurück führt an dieselbe
  Stelle. Die TV-App ist rund 40 MB kleiner und zeigt Add-on-Kataloge.
- Desktop: die Dateidialoge des Systems, eine HDR-Zeile im Stream-Panel des Players und ein `.exe`-Installer für
  Windows.
- Die Trakt-Synchronisierung kann keine Bibliothekseinträge mehr löschen, und Aufnahmen überstehen Netzausfälle.
- Android 8.0 ist jetzt die älteste unterstützte Version.

**0.7.3**

- Der TV-Modus am Desktop verhält sich wie die Android-TV-App: Die fokussierte Karte tritt hervor, statt einen
  weißen Rahmen zu bekommen, ihre Reihe gleitet darunter hindurch, die Seite folgt der fokussierten Reihe und das
  Banner blendet zum fokussierten Titel über.
- Neue Pakete für GNU/Linux auf ARM64 und Windows 11 auf ARM (Windows auf ARM kann keine Torrents streamen).
- **Neuigkeiten** im Update-Dialog: neu auf Android und Android TV, am Desktop nicht mehr übersprungen, und auf
  Samsung- / LG-TVs unter Einstellungen → Über.
- **Samsung- / LG-TVs und der PC sprechen verschlüsselt miteinander**: Die PIN dient einmal zum Koppeln und wird nie
  gesendet. Aktualisiere CosmiStream auf beiden und kopple sie dann neu.
- **Gespeicherte Anmeldungen und Add-on-Schlüssel sind verschlüsselt**: am Desktop über den Systemschlüsselbund, auf
  Handys und Android TV über den Android-Keystore. Backups können ein Passwort haben.
- Android: Geplante Aufnahmen starten auch bei geschlossener App und nach einem Neustart, und eine unterbrochene
  läuft weiter.
- Android: Updates prüfen die Signatur der Version auf jeder Android-Version, und die Handy-App fragt nicht mehr
  nach Zugriff auf alle Dateien.
- Android / Android TV: Die Startseite öffnet sofort mit den letzten Listen, und Poster bleiben auf dem Gerät, statt
  bei jedem Start und Scrollen neu geladen zu werden.
- Viele Sicherheits- und Stabilitätskorrekturen in allen Apps.

**0.7.2**

- Desktop: Im nativen Wayland-Modus unter KDE Plasma erscheint das Video wieder im Player.
- Desktop: Taskmanager führen den Prozess als CosmiStream statt als java.

**0.7.1**

- Franchises: Star Trek, Star Wars, das MCU, DC, Mittelerde, Doctor Who und mehr, jeweils mit Serien, Filmen,
  Dokumentationen, Fanproduktionen und Featurettes.
- Featurettes auf jeder Titelseite: Hinter den Kulissen, entfernte Szenen und Pannen.
- Untertitel rücken über die Steuerung des Players, passen zur laufenden Datei und merken sich ihre Verzögerung.
- Mehr Videoquellen: Internet Archive, PeerTube, BitChute und Odysee.

**0.7.0**

- Live-TV: Xtream Codes, Stalker- / Ministra-Portale, Catch-up und Aufnahme (Desktop, Smartphones und Tablets).
- AniList und MyAnimeList; mehr als ein Jellyfin- / Emby- / Silo-Server; die Apps in 14 Sprachen.
- Android TV: schwebende Navigation, Darstellungsprofile sowie Korrekturen gegen Hänger und hohen Speicherverbrauch
  auf langsamen Boxen.
- Desktop: eigene Titelleiste von CosmiStream und das globale Menü; Torrent-Streaming auf Intel-Macs.

## Installation

- **F-Droid-Repo von Barış (F-Droid / Droid-ify / Neo Store):** [Einrichtungsseite & QR-Code](https://barisbayraktar.codefloe.page/fdroid-repo/)
  - Repository-URL: `https://barisbayraktar.codefloe.page/fdroid-repo/repo`
  - Enthält sowohl **CosmiStream** (`app.cosmistream.android`, Smartphones und Tablets) als auch **CosmiStream TV**
    (`app.cosmistream.android.tv`, [die Android-TV-App](#cosmistream-tv-die-android-tv-app)).
  - SHA-256-Fingerabdruck des Repositorys: `C2:67:0C:2F:59:25:EA:99:7F:4C:24:81:1F:58:CD:C9:78:DE:7D:1E:4B:9E:23:10:40:08:4F:BC:64:91:FF:19`
- **Obtainium:** Tippe oben auf das Badge *Bei Obtainium holen*, um die CodeFloe-Releases direkt zu verfolgen. Für die
  TV-App nutze
  [CosmiStream TV bei Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android.tv%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%20TV%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%2C%5C%22apkFilterRegEx%5C%22%3A%5C%22%5ECosmiStream-TV-.%2A-arm64%5C%5C%5C%5C.apk%24%5C%22%7D%22%7D) (64-Bit-Boxen; auf einer 32-Bit-Box ändere den APK-Filter auf `-armv7`).
- **Direkter Download:** Jedes [CodeFloe-Release](https://codefloe.com/BarisBayraktar/CosmiStream/releases)
  (gespiegelt auf [GitHub](https://github.com/BarisBayraktar/CosmiStream/releases)) enthält:
  - Android-APKs pro ABI (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`) und ein universelles APK,
  - `CosmiStream-TV-<version>-arm64.apk`, `…-armv7.apk`, `…-x86_64.apk` und `…-x86.apk`,
    [CosmiStream TV](#cosmistream-tv-die-android-tv-app) für Android TV / Google TV,
  - `CosmiStream-x86_64.AppImage` für GNU/Linux,
  - `CosmiStream-x86_64.flatpak`, ein Flatpak-Bundle,
  - `CosmiStream-<version>-linux-arm64.tar.gz` für GNU/Linux auf ARM64 (Java enthalten),
  - `CosmiStream-<version>-windows-x86_64.msi` / `.exe` (Installationsprogramm) und `…-windows-x86_64.zip` (portabel) für Windows 10/11,
  - `CosmiStream-<version>-windows-arm64.msi` / `.exe` / `.zip` für Windows 11 auf ARM (ohne Torrent-Streaming),
  - `CosmiStream-<version>-macos-arm64.dmg` für macOS auf Apple Silicon und `…-macos-x86_64.dmg` für Intel-Macs
    (macOS 11 oder neuer),
  - `CosmiStream-<version>-unix-portable.tar.gz` für FreeBSD, OpenBSD, NetBSD, DragonFly BSD und GNU/Hurd,
  - `CosmiStream-Libre-<version>-portable.tar.gz`, die [freie FSDG-Edition](#cosmistream-libre-fsdg) für
    GNU/Linux-libre und GNU/Hurd,
  - `CosmiStream-<version>.wgt` (Samsung Tizen) und `app.cosmistream.tv_<version>_all.ipk` (LG webOS),
  - `cosmistream-notifier.jar`, den optionalen [selbst gehosteten Benachrichtigungsdienst](#selbst-gehosteter-benachrichtigungsdienst-neue-episoden--veröffentlichungen).

### Voraussetzungen unter GNU/Linux

- **Java 17 oder neuer** für das AppImage (das Flatpak bringt seine eigene Laufzeit mit).
- **mpv** für die Wiedergabe (`sudo pacman -S mpv`, `sudo apt install mpv`, `sudo dnf install mpv`). **VLC**
  funktioniert als automatische Ausweichlösung oder als gewählter Player.
- **bubblewrap** (`bwrap`; das AppImage braucht es für CloudStream- und Kodi-Add-ons, die nur in einer Sandbox laufen).
  Die meisten Distributionen liefern es bereits mit Flatpak aus; der Flatpak-Build nutzt stattdessen seine eigene
  Unter-Sandbox. Fehlt es oder kann es keine Sandbox anlegen (Ubuntu beschränkt unprivilegierte User-Namespaces mit
  AppArmor), laufen Add-ons nicht, und die App nennt den Grund.
- **Python 3** (`/usr/bin/python3`) für Kodi-Add-ons auf dem Desktop.
- Funktioniert sowohl unter **X11** als auch unter **Wayland** (natives Wayland und XWayland):
  - **In CosmiStream (X11 / XWayland):** bettet mpv direkt in das CosmiStream-Fenster ein.
  - **Natives Wayland-Fenster (Einstellungen → Player → Videofenster, oder automatische Ausweichlösung unter reinem Wayland ohne XWayland):**
    startet mpv nativ unter Wayland mit `--wayland-app-id`, fraktionaler Skalierung, VRR, Wayland-HDR
    (`--target-colorspace-hint=yes`) und voller Fernsteuerung durch CosmiStream & Vollbild-Synchronisierung über JSON-IPC.
    Unter **KDE Plasma**, **Hyprland** und **Sway** (und anderen Compositors mit Sways IPC) spielt es *im Player*:
    Wayland kann das Fenster einer App nicht in das einer anderen setzen, daher legt der Compositor mpvs randloses
    Fenster über den Videobereich des Players (KWin über ein kleines KWin-Skript, die anderen über `hyprctl` /
    `swaymsg`) und hält es dort, während das Fenster verschoben, in der Größe geändert oder in den Vollbildmodus
    geschaltet wird, mit der Steuerung von CosmiStream obenauf. Klicks, das Mausrad und die Tasten des Players auf dem
    Video gehen an CosmiStream. GNOME bietet keine Möglichkeit, das Fenster einer anderen App zu platzieren (das
    bräuchte eine Shell-Erweiterung), daher behält mpv dort und anderswo sein eigenes Fenster.

```sh
chmod +x CosmiStream-x86_64.AppImage && ./CosmiStream-x86_64.AppImage
# or
flatpak install --user CosmiStream-x86_64.flatpak && flatpak run app.cosmistream.CosmiStream
```

### Windows (experimentell)

Das Installationsprogramm und das portable ZIP enthalten ihre eigene Java-Laufzeit, **mpv** und **yt-dlp**; sonst
wird nichts benötigt. Nutze die `.msi`, um CosmiStream zu installieren (Eintrag im Startmenü, Updates über das
Installationsprogramm), oder entpacke das `.zip` an einen beliebigen Ort und starte `CosmiStream.exe` (Updates
ersetzen den entpackten Ordner). mpv spielt im CosmiStream-Fenster.
**ffmpeg** ist nicht enthalten: Ohne ffmpeg nutzen YouTube-Downloads Formate aus einer einzigen Datei (die Wiedergabe
ist nicht betroffen); lege `ffmpeg.exe` in den `PATH`, um die beste Qualität zu erhalten. Einstellungen → YouTube →
*Eigene Kopie installieren* lädt `yt-dlp.exe` herunter, falls du ein neueres yt-dlp als das mitgelieferte möchtest.
Die Einstellungen liegen in `%APPDATA%\CosmiStream`, Caches in
`%LOCALAPPDATA%\cosmistream`. Die VLC-Engine ist unter Windows nicht verfügbar (VLCs Fernsteuerung hat dort keinen
lokalen Socket), daher wird immer mpv verwendet. Add-ons laufen in einem
Windows-AppContainer (siehe [Sicherheit](#sicherheit)).

Beim Deinstallieren (`.msi` / `.exe`) werden die Link-Zuordnungen entfernt, die CosmiStream für dein Benutzerkonto
eingetragen hat. Bevor du einen entpackten portablen Ordner löschst, führe `CosmiStream.exe --unregister-links` aus.
Von Hand: Lösche unter `HKCU\Software\Classes` die Schlüssel `stremio`, `magnet`, `cosmistream`, `cloudstreamrepo`,
die noch auf `CosmiStream.exe` zeigen.

### macOS (experimentell)

Es gibt zwei `.dmg`s: `…-macos-arm64.dmg` für Apple Silicon und `…-macos-x86_64.dmg` für Intel-Macs, beide für
macOS 11 oder neuer, beide mit Java und yt-dlp und mit Torrent-Streaming (das upstream-libtorrent4j liefert nur
eine Bibliothek für Apple Silicon; die Intel-Version wird in der CI aus denselben Quellen gebaut). Installiere mpv
mit Homebrew (`brew install mpv`) oder MacPorts. mpv spielt in seinem eigenen Fenster, und die Steuerung von
CosmiStream funktioniert als Fernbedienung. Ziehe CosmiStream in *Programme*. Die App ist ad hoc signiert, nicht
notarisiert: Klicke sie beim ersten Mal im Finder mit der rechten Maustaste an und wähle *Öffnen*. Die Menüs von
CosmiStream befinden sich in der Menüleiste am oberen Bildschirmrand. Updates laden die `.dmg` für den Prozessor
deines Macs herunter. Die Einstellungen liegen in `~/Library/Application Support/CosmiStream`.

### BSD und GNU/Hurd (experimentell)

`CosmiStream-<version>-unix-portable.tar.gz` läuft mit dem Java 17+ und dem mpv des Systems:

| System | Voraussetzungen installieren |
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

Der entpackte Ordner aktualisiert sich selbst (er muss für deinen Benutzer beschreibbar bleiben; eine systemweite
Installation mit `PREFIX=/usr/local` wird stattdessen aktualisiert, indem du das `install.sh` des neuen Tarballs als
root ausführst; die App verlinkt dann auf das Release).

Das sind X11-Desktops, daher spielt mpv wie unter GNU/Linux im CosmiStream-Fenster. Torrent-Streaming unter FreeBSD
nutzt CosmiStreams eigenen libtorrent-Build (`.github/workflows/natives.yml`); das upstream-libtorrent4j hat keinen
Build dafür, ebenso wenig für OpenBSD, NetBSD oder DragonFly BSD, wo alles außer Torrent-Quellen funktioniert.

**GNU/Hurd** hat noch keine OpenJDK-Portierung (die letzte war ein experimentelles OpenJDK 7 für das 32-Bit-Hurd),
daher kann die Desktop-App dort nicht laufen. Stattdessen öffnet `./bin/cosmistream` die **CosmiStream-Web-App** (die
TV-App, die auch in Desktop-Browsern funktioniert) in Firefox (`apt install firefox-esr`). Sie durchsucht Kataloge und
spielt Add-on- und direkte Streams selbst ab; für Torrents und CloudStream- / Kodi-Plugins starte CosmiStream auf
einem anderen Computer, schalte dort **Einstellungen → Streaming → TV-App** ein und gib dessen Adresse und PIN in der
Web-App unter **Einstellungen → CosmiStream in deinem Netzwerk** ein. Jedes System kann die Web-App mit
`./bin/cosmistream --web` öffnen. Der libtorrent-Build für das Hurd (`natives.yml`, mit
`packaging/natives/hurd-libtorrent-routes.patch`) ist bereit für den Tag, an dem Java dort ankommt.

### CosmiStream Libre (FSDG)

CosmiStream ist überall freie Software (GPL-3.0-or-later). **CosmiStream Libre** folgt zusätzlich den GNU
[Free System Distribution Guidelines](https://www.gnu.org/distros/free-system-distribution-guidelines.html), für von
der FSF empfohlene Distributionen auf **GNU/Linux-libre** (GNU Guix, Trisquel, Parabola, PureOS…) und auf
**GNU/Hurd**: Es bietet niemals unfreie Software an, empfiehlt oder installiert sie nicht. Gegenüber dem regulären
Build fehlen:

- CloudStream-Plugin-Repositorys und Kodi-Add-on-Repositorys / -ZIPs (Code Dritter mit unbekannter oder unfreier
  Lizenz),
- UMedia (keine freie Software) und das NVIDIA-RTX-VSR-Preset (benötigt NVIDIAs unfreien Treiber); der
  VapourSynth-Hook bleibt,
- Chrome, Edge und Vivaldi für die Cloudflare-Prüfung (nur Chromium / ungoogled-chromium),
- der Selbstaktualisierer und der Download des yt-dlp-Binärprogramms: Deine Distribution baut und aktualisiert alles
  aus dem Quellcode.

Netzwerkdienste (Stremio-Add-ons, Trakt und andere Tracker, Jellyfin, OpenSubtitles) sind keine Software, die auf
deinem Computer läuft, und bleiben verfügbar. Torrent-Streaming nutzt libtorrent4j (MIT) mit libtorrent (BSD-3),
beide frei.

**GNU Guix** baut alles aus dem Quellcode, libtorrent und libtorrent4j eingeschlossen, mit [`guix.scm`](guix.scm):

```sh
guix build -f guix.scm                     # GNU/Linux-libre
guix shell -f guix.scm -- cosmistream      # run it
guix shell -D -f guix.scm                  # development environment
```

Unter GNU/Hurd, wo Guix kein OpenJDK hat, installiert `cosmistream-libre-web` (ebenfalls in `guix.scm`) die Web-App
mit einem Starter `cosmistream-web` für GNU IceCat oder Firefox.

Auf anderen freien Distributionen nutze `CosmiStream-Libre-<version>-portable.tar.gz` wie den portablen Tarball oben
(Trisquel / PureOS: `sudo apt install openjdk-17-jre mpv yt-dlp bubblewrap`; Parabola:
`sudo pacman -S jre17-openjdk mpv yt-dlp bubblewrap`). Jeder Build startet als Libre mit `-Dcosmistream.libre=true`
oder `COSMISTREAM_LIBRE=1`. Unter Guix laufen Add-ons in der bubblewrap-Sandbox mit Lesezugriff auf `/gnu/store`.

### Smart-TVs: Samsung Tizen und LG webOS (experimentell)

`tv-app/` ist eine eigene Web-App für Fernseher, die keine Android-Apps ausführen können, mit denselben Bereichen wie
die Android-TV-App in ihrer oberen Leiste: **Startseite**, **Suche**, **Dokumentationen**, **Cartoons**, **Theater**,
**Live-TV** (kostenlose Kanäle nach Land von iptv-org), **Mediathek** (Weiterschauen plus mit *Zur Mediathek
hinzufügen* gespeicherte Titel) und **Einstellungen** (Seiten für Oberfläche, Designs, Wiedergabe, Streaming, Add-ons
und Über). Profile verwenden dieselben integrierten Bilder wie die anderen Apps. Für sich allein durchsucht sie
Kataloge, Stremio-Add-ons, direkte / Debrid-Streams und Live-TV. Um auch Torrents, CloudStream- und Kodi-Quellen,
**Theater** und die kostenlosen Dokumentations- und Cartoon-Websites abzuspielen, koppelst du sie mit CosmiStream auf
einem Computer im selben Netzwerk, so wie Stremios TV-Apps einen Streaming-Server nutzen:

1. Schalte auf dem Computer **Einstellungen → Streaming → TV-App (Samsung / LG)** ein. Dort werden die einzugebende
   Adresse (zum Beispiel `192.168.1.20:11475`) und eine 6-stellige Kopplungs-PIN angezeigt, jeweils mit einem
   *Kopieren*-Knopf.
2. Öffne auf dem Fernseher **Einstellungen → Streaming** und gib diese Adresse und PIN ein.

Der Fernseher merkt sich beides und verbindet sich beim Start erneut. Der Computer dann:

- spielt die Torrent- oder Plugin-Quelle ab und streamt sie zum Fernseher; während ein Torrent startet, zeigt der
  Player seinen Fortschritt an (*Torrent-Infos werden von 12 Peers abgerufen...*);
- wenn der Ton der Datei es erfordert (ein Format, das der Fernseher nicht dekodieren kann, etwa DTS oder TrueHD, oder
  deine Audiosprache ist nicht die erste Spur), wird eine andere Spur abgespielt oder mit FFmpeg umgewandelt (Surround
  bleibt 5.1) und das Video unverändert durchgereicht; das gilt für Torrents und direkte Videolinks, Playlist-Streams
  (HLS / DASH) werden unverändert weitergegeben;
- findet Theaterproduktionen und die kostenlosen Dokumentations- (ihavenotv) und Cartoon-Websites (SuperCartoons),
  die der Browser des Fernsehers nicht selbst lesen kann, und übergibt dem Fernseher einen Stream, den er abspielen kann;
- leitet Live-Kanäle weiter, die Browser blockieren, wenn die App in einem Browser ohne eingebautes HLS läuft (Tests
  auf einem PC).

**Bild und HDR:** Videos laufen im eigenen Player des Fernsehers, sodass dessen Bildprozessor (Samsungs Neural-Quantum-
/ Crystal-Prozessoren, LGs α-Serie) Upscaling, Bewegung, Bildrate und HDR übernimmt, und HDR10 / HLG / Dolby Vision
werden in HDR angezeigt. Ein HLS-Stream mit HDR- und SDR-Versionen spielt auf einem HDR-Fernseher die HDR-Version und
sonst die SDR-Version. Quellen tragen HDR- / HDR10+- / DV-Badges. Samsung-Fernseher können kein Dolby Vision anzeigen,
daher weichen sie dort auf HDR10 aus: Dolby-Vision-Dateien mit HDR10-Basis (Profile 7 / 8, „DV HDR10“) laufen als
HDR10 und sind entsprechend gekennzeichnet, HLS-Streams nehmen ihre HDR10-Variante, und die Wahl einer reinen
Dolby-Vision-Quelle (Profil 5, das kein HDR10-Bild enthält und mit lila / grünen Farben laufen würde) spielt
stattdessen die beste HDR10-Kopie des Titels; solche Quellen stehen am Ende der Liste.
**Einstellungen → Bild** zeigt, was der Fernseher meldet.

**Installieren und aktualisieren:**

- **Samsung:** Füge in [TizenBrew](https://github.com/reisxd/TizenBrew) das npm-Modul **`cosmistream-tv`** hinzu. Es
  aktualisiert sich selbst: TizenBrew lädt bei jedem Start von CosmiStream das neueste Release.
- **LG (gerootet, Homebrew Channel):** Füge unter *Settings → Extra repositories*
  `https://github.com/BarisBayraktar/CosmiStream/releases/latest/download/webos-repo.json` hinzu und installiere dann
  CosmiStream aus der App-Liste. Neue Releases erscheinen dort als Updates.
- **Per Sideload installierte** `.wgt`- / `.ipk`-Dateien (Tizen CLI, webOS-Entwicklermodus) aktualisieren sich nicht
  selbst; die App zeigt einen Hinweis, wenn eine neue Version erschienen ist.

Siehe [`tv-app/README.md`](tv-app/README.md) für die Schritt-für-Schritt-Anleitung.

### Updates

Die Desktop-App prüft beim Start auf CodeFloe, ob es Updates gibt (Einstellungen → Über), und installiert sie mit
**Installieren & neu starten**:

| Build | Wie es aktualisiert wird |
| --- | --- |
| AppImage | wird an Ort und Stelle ersetzt |
| Flatpak | lädt das neue Bundle herunter und installiert es |
| Windows `.msi` | führt das neue Installationsprogramm aus, nachdem CosmiStream geschlossen wurde, und startet es dann neu |
| Windows `.zip` | ersetzt den entpackten Ordner, nachdem CosmiStream geschlossen wurde, und startet es dann neu |
| macOS `.dmg` | ersetzt `CosmiStream.app`, nachdem es geschlossen wurde, und öffnet es dann erneut |
| Portabler Tarball (BSD, GNU/Hurd, GNU/Linux) | ersetzt den entpackten Ordner, nachdem CosmiStream geschlossen wurde |
| Libre-Edition, Distributionspakete, Guix | kein Selbstaktualisierer: Aktualisierung über deinen Paketmanager |

Windows- und macOS-Installationen **älter als 0.6.5** können sich noch nicht selbst aktualisieren: Installiere 0.6.5
einmal von Hand. Ein Update wird erst installiert, wenn sowohl die Ed25519-Signatur seiner `SHA256SUMS`-Datei als
auch die SHA-256-Prüfsumme des Downloads gültig sind.
Android-Updates (Smartphone und CosmiStream TV) kommen aus dem F-Droid-Repository, von Obtainium oder vom
App-internen Updater, der das APK für die App und den Prozessor wählt, auf dem sie läuft; Updates für Samsung- /
LG-Fernseher sind [oben](#smart-tvs-samsung-tizen-und-lg-webos-experimentell) beschrieben.

## Erste Schritte

1. **Wähle oder erstelle ein Profil.** Jedes Profil hat seine eigene Mediathek, seinen eigenen Wiedergabeverlauf,
   eigene Fortsetzungspunkte und Einstellungen.
2. **Füge Quellen hinzu** unter **Add-ons**: Installiere Stream-Add-ons über **Einstellungen → Marktplatz**, füge mit
   **Add-on hinzufügen** die Manifest-URL eines Add-ons ein oder verbinde einen Jellyfin-Server. CosmiStream bringt
   keine eigenen Stream-Quellen mit.
3. **Stöbere** auf Start und Entdecken, öffne einen Titel, wähle einen Stream und spiele ihn ab.
4. Öffne optional **Einstellungen → Tracker**, um dich bei **Trakt** anzumelden oder selbst gehostete FOSS-Tracker
   (MediaTracker, Ryot, Yamtrack, Watcharr, Webhooks), Letterboxd, Simkl oder MDBList zu verbinden.

## Desktop-Anleitung

### Start, Entdecken, Mediathek und Kalender

- **Start:** ein Hero-Karussell, *Weiterschauen*, Trakts *Als Nächstes*, Jellyfin-Reihen (*Weiterschauen*,
  *Als Nächstes*, *Neu in …*), deine *Lokalen Dateien*, **Katalogreihen aus deinen installierten Stremio-Add-ons**
  und Trend-Kataloge. *Nicht mehr schauen* (× beim Darüberfahren oder Rechtsklick) entfernt einen Titel aus
  Weiterschauen / Als Nächstes.
  Wechsle über die obere Leiste, Einstellungen → Oberfläche oder **Ctrl+Shift+T** zur **TV-Oberfläche (10-Fuß)**,
  einem eigenen Kinolayout im Stil von Netflix/Prime mit ausklappbarer linker Symbolleiste, nummerierter Reihe
  „Top 10 heute“ und Live-Hero-Vorschau beim Darüberfahren/Fokussieren.
- **Entdecken:** Filtern nach Alle / Filme / Serien und Genre, Sortieren nach Zuletzt / Titel / Bewertung / Jahr
  und Ausblenden gesehener Titel. Auch Jellyfin-Suchergebnisse erscheinen hier.
- **Mediathek:** deine gespeicherten Titel **und** dein vollständiger Wiedergabeverlauf aus Trakt, alternativen
  Trackern und lokaler Wiedergabe (getrennt von deiner Merkliste, damit der beidseitige Merklisten-Sync nie den
  Verlauf in deine Merkliste kippt). Enthält ein Auswahlmenü **Typ** (Alle, Filme, Serien, Heruntergeladen) und einen
  Statusfilter:
  - **Alle:** gespeicherte Titel der Mediathek plus der gesamte synchronisierte Wiedergabeverlauf,
  - **Verlauf:** jeder gesehene Film und jede gesehene Serie aus Trakt, verbundenen Trackern und dem lokalen
    Verlauf, zuletzt Gesehenes zuerst,
  - **Gesehen:** als gesehen markiert oder jede Episode einer Serie gesehen,
  - **Nicht gesehen:** ungesehene Titel in deiner gespeicherten Mediathek,
  - **Neuerscheinungen:** Serien mit einer ungesehenen Episode aus den letzten 30 Tagen und ungesehene Filme aus
    diesem oder dem letzten Jahr.
- **Kalender:** ein Monatsraster mit Veröffentlichungspostern an den Ausstrahlungsterminen und den Episoden des
  ausgewählten Tages rechts. Es folgt den Serien in deiner Mediathek, deinen Weiterschauen-Titeln und jeder Serie, von
  der du eine Episode gesehen hast (zum Beispiel über den Trakt-Verlauf).

### Franchises

**Franchises** in der Seitenleiste zeigt eine Karte pro Franchise (mit Logo und Bild sowie der Zahl ihrer Serien und
Filme). Eine Franchise-Seite enthält ihre Zusammenfassung, einen Link zu ihrem Fan-Wiki (Memory Alpha, Wookieepedia, …)
und Reihen mit ihren **Serien**, **Filmen**, **Dokumentationen**, **Fanproduktionen** und **Featurettes**, jeweils mit
*Alle anzeigen*; Zurück von einem Titel führt wieder zur Franchise-Seite oder zum Raster, von dem du gekommen bist.
Die Titel stammen aus Wikidata sowie aus von Hand geprüften Listen (Fanfilme, Dokumentationen, die MonsterVerse-Filme,
die Wikidata unter ihrer Serie einordnet, die Battlestar-Galactica-Miniserie und Webisodes). Produktionen ohne
IMDb-Seite erhalten eigene Reihen und werden dort abgespielt, wo ihre Macher sie veröffentlichen: **Axanar** (Internet
Archive), das **Roddenberry Archive** und *Inside the Roddenberry Archive* (YouTube).

### Titelseiten und Streams

Eine Titelseite zeigt Logo, Jahr, Laufzeit, Altersfreigabe, IMDb-Bewertung, Genres, Inhaltsangabe und Besetzung, bei
Serien außerdem Staffeln und Episoden (mit „Gesehen“- und Fortschrittsmarkierungen). Das Stream-Panel listet, was
deine Add-ons, Torrents und Jellyfin für den Titel oder die Episode liefern; drücke **D** auf einem fokussierten Stream
(oder den Download-Knopf), um ihn herunterzuladen.
Die Streams eines Titels werden eine halbe Stunde lang aufbewahrt, auch auf der Festplatte, und Ergebnisse von
CloudStream-Plugins 15 Minuten lang, sodass ein erneut geöffneter Titel (oder die Rückkehr aus dem Player) sie sofort
anzeigt, statt erneut jede Quelle abzufragen.
Add-on-Einträge, die Listen von Titeln sind (etwa *Books* oder *Comics* von Based On), öffnen sich als Posterraster
dieser Titel, von denen jeder seine eigene Seite öffnet.
Wenn du Kodi-Add-on- oder Repository-ZIPs hochgeladen hast, erscheinen sie oben im Quellen-Panel unter
**Kodi-Add-ons** und öffnen sich direkt in CosmiStream (Repositorys durchsuchen, Plugins & Python-Abhängigkeiten
installieren, durch Ordner navigieren und aufgelöste Streams direkt im integrierten mpv-Player von CosmiStream abspielen).
**Als gesehen markieren**, das ⋯-Menü und der Rechtsklick bieten gesehen / ungesehen, Mediathek und
Metadaten-Überschreibungen pro Titel.

Unter den Trailern sammelt **Featurettes** die Blicke hinter die Kulissen, entfernten Szenen und Outtakes eines Titels
in einer Reihe: die von TMDB, eine YouTube-Suche, die Extras-Dateien, die deine Stream-Add-ons liefern, und, wenn die
Torrent-Index-Suche eingeschaltet ist, die Extras-Releases der Torrent-Indizes (zuerst in der Reihe, auf dem
Hintergrundbild des Titels). Der Abgleich ist streng: Der Name des Titels muss für sich allein im Namen des Videos
stehen („Star Trek: The Next Generation“ ist nicht „Star Trek“), die Extras eines Films müssen sein Jahr nennen, und
Musik-Loops, Werbung, Trivia-Listen, Clickbait, Comics und Releases unter 10 MB werden ausgelassen. Quellen von
Videoseiten werden mit derselben Sorgfalt behandelt: Wenn andere Filme denselben Titel tragen (*Macbeth*, *Dune*),
muss ein Upload das Jahr nennen, um zu zählen.

### Der Player

mpv wird unter X11/XWayland in das CosmiStream-Fenster eingebettet oder läuft als natives Wayland-Fenster (mit
fraktionaler Skalierung, VRR und Wayland-HDR) – in beiden Modi steuert CosmiStream die Wiedergabe über JSON-IPC. Die
schwebende Steuerung zeigt oben den Titel und in der unteren Leiste die Suchleiste, die Transportknöpfe,
Geschwindigkeit, Lautstärke, **Stream** (Stream-Details und Torrent-Peers), **Zusammen schauen**, **Kanäle**
(Live-TV), Untertitel- / Audiospuren, Bildschirmfoto und Vollbild. Die Steuerung blendet sich nach drei Sekunden ohne
Mausbewegung aus und kommt zurück, sobald du die Maus bewegst.
Standardmäßig besteht sie aus deckenden Karten. **Einstellungen → Player → Steuerungsstil → Durchscheinend** macht sie
durchsichtig: Unter Windows und macOS wird jede Karte durchscheinend gezeichnet; unter GNU/Linux und den BSDs (X11 und
Wayland) sind sie Milchglas wie die Leiste von KDE Plasma, das ganze Steuerungsfenster leicht durchsichtig und das,
was hinter den Karten liegt, von KWin weichgezeichnet (andere Compositors ohne Weichzeichnung). Ein pixelweise
durchsichtiges Fenster, wie es unter Windows üblich ist, zeigt KWin nicht über dem Video an, deshalb macht Linux es
anders.

| Taste | Aktion | Taste | Aktion |
| --- | --- | --- | --- |
| Space / K | Abspielen / Pause | F | Vollbild |
| ← / → | −10 s / +10 s | Shift+← / → | −60 s / +60 s |
| ↑ / ↓ | Lautstärke | M | Stumm |
| C / A | Untertitel / Audio durchschalten | Z / X | Untertitelverzögerung −/+ 0,1 s |
| [ / ] | Langsamer / schneller | S | Bildschirmfoto |
| I | Intro überspringen | T | Spuren-Panel |
| PgUp / PgDn | Nächstes / vorheriges Kapitel (Live-TV: Kanal) | N / P | Nächster / vorheriger Kanal |
| G | Programmführer (Live-TV) | L | Zu live springen (Timeshift) |
| Esc, Backspace, Alt+← | Zurück | | |

- **Spuren:** Untertitel (einschließlich Aus), Audio- und Videospuren mit Sprache, Codec, Kanälen und Auflösung;
  Untertitel- und Audioverzögerung; Geschwindigkeit.
- **Online-Untertitel:** von OpenSubtitles v3 und installierten Untertitel-Add-ons, in deinen bevorzugten Sprachen
  (Einstellungen → Untertitel), automatisch geladen, wenn der Stream keine in deiner Sprache hat. Der Suche wird
  mitgeteilt, welche Datei läuft (Dateiname und Größe eines Torrents oder der Dateiname in einer Stream-URL), und die
  für dieses Release erstellten Untertitel (Quelle, Auflösung, Codec und Gruppe) kommen zuerst; eine heruntergeladene
  Datei wird außerdem über ihren Hash abgeglichen.
  Die eigene Untertitelspur der Datei in einer bevorzugten Sprache wird automatisch gewählt.
- **Untertitel über der Steuerung:** Solange die Steuerung des Players den unteren Bildrand verdeckt, rücken die
  Untertitel nach oben über sie und wieder nach unten, wenn sich die Steuerung ausblendet (Desktop und Android mit mpv
  oder ExoPlayer sowie die TV-App).
- **Untertitelverzögerung** (Z / X) wird für jeden Titel und jede Datei gemerkt und beim nächsten Abspielen wieder
  gesetzt.
- **Intro / Rückblick / Abspann überspringen:** Community-Zeitstempel von IntroDB, AniSkip (Anime) und TheIntroDB, mit
  eingebetteten Kapiteln als Ausweichlösung; jeder Abschnittstyp kann nachfragen, automatisch überspringen oder aus
  sein (Einstellungen → Player).
- **Als Nächstes:** eine Countdown-Karte für die nächste Episode mit *Jetzt abspielen* / *Abbrechen*.
- **Torrents:** animierte Pufferungsanzeige im Stremio-Stil (konzentrische Pulsringe, kreisender Fortschrittsbogen,
  „atmender“ Titel und live Peers / Seeds / Geschwindigkeit / %) plus live Peer-Zustand im Player (Signal, Peers /
  Seeds, Schwarm, ↓ / ↑ Geschwindigkeit, Fortschritt, Verfügbarkeit).
- **HDR & GPU-Upscaling:** natives Durchreichen von HDR10 / HLG / Dolby Vision, HDR10-Ausweichlösung oder
  SDR-Tone-Mapping (Einstellungen → Player → HDR-Aushandlungsrichtlinie), dazu **GLSL-Upscaling-Shader** mit einem
  Klick (NVIDIA NIS, ArtCNN HQ / Denoise+Sharpen / Fast, Sony Reality Creation Balanced / Cinema HQ, AMD CAS,
  Anime4K v4, FSRCNNX) und ein optionaler Hook **Eigenes VapourSynth / NVIDIA RTX VSR (`.vpy`)** unter GNU/Linux.
- **Streaming- & Torrent-Feinabstimmung:** Einstellungen → Streaming legt das Budget für den Festplatten- &
  mpv-Read-ahead-Cache, das libtorrent-Peer-Profil (`Default`, `Soft`, `Fast`, `Ultra Fast`, `Custom`), die
  Portweiterleitung am Router und das Dekodier- / Transcoding-Profil fest und zeigt den Online-/Offline-Status der
  Stremio-Streaming-Server.
- **Welcher Player:** Einstellungen → Player → *Videoplayer* wählt **Integriert (mpv)** (Standard, VLC als
  Ausweichlösung), **Integriert (VLC)** oder einen **Externen Player** (mpv, [UMedia](https://umediaplayer.com/), VLC,
  Celluloid, Haruna oder ein eigener Befehl mit `{url}` und `{title}`). Die integrierten Player behalten die Steuerung,
  das Trakt-Scrobbling, das Fortsetzen und „Als Nächstes“; externe Player bekommen nur den Stream (mpv erhält außerdem
  den Titel, die Fortsetzungsposition, Untertitel, dein Untertitel-Aussehen und deine Sprachen sowie
  Authentifizierungs-Header; VLC deine Untertitelsprachen). Im Flatpak läuft der externe Player auf dem Host.

### Live-TV und IPTV

**Live-TV** listet kostenlose Kanäle nach **Ländern** und **Kategorien** (Listen von iptv-org), deine **Favoriten**,
**Pluto TV** und **Meine Playlist** für deine eigenen M3U- / M3U8-Playlist-URLs, **hochgeladene lokale `.m3u`- /
`.m3u8`-Dateien** (*M3U hochladen*) und XMLTV-EPG (unkomprimiert oder gzip-komprimiert, beim Parsen gestreamt, sodass
auch große mehrtägige Programmführer von mehreren hundert MB funktionieren). *Stream-URL hinzufügen* spielt jeden
Live-Stream ab. Geogesperrte und zeitweise sendende Kanäle lassen sich ausblenden. Im Player unterstützen Live-Streams
Timeshift (*LIVE GEHEN* / **L**), Zappen (**N / P**, **PgUp / PgDn**) und den Programmführer (**G**). CosmiStream
liefert keine Kanallisten oder Anbieter-Zugangsdaten mit.

- **Xtream Codes:** Melde dich mit Server, Benutzername und Passwort deines Anbieters an. Die Live-Kanäle und der
  eigene Programmführer des Anbieters werden über dessen API geladen.
- **Stalker- / Ministra-Portale** (Middleware für MAG-Set-Top-Boxen): Melde dich mit der Portaladresse und der
  MAC-Adresse an, die dein Anbieter registriert hat. Die Kanäle kommen mit ihren Genres, Programmführer-IDs und Logos.
- **Catch-up:** Wenn der Anbieter ein Archiv vorhält, listet der Sendeplan eines Kanals die bereits ausgestrahlten
  Sendungen mit **Ansehen** und die laufende mit **Von Anfang an**. Das funktioniert für M3U-Playlists mit den
  Attributen `catchup` / `catchup-source` / `catchup-days` (Modi default, append, shift und Flussonic) und für
  Xtream-Codes-Kanäle, die der Anbieter archiviert.
- **Aufnahme** (Desktop und Android-Smartphones / -Tablets):
  - **Aufnehmen** im Desktop-Live-Player und im Sendeplan jedes Kanals (**Aufnehmen…** auf Smartphones) bietet: die
    laufende Sendung (bis zu ihrem Ende), die nächste, 30 Minuten, 1 oder 2 Stunden, bis du sie stoppst (höchstens
    6 Stunden), oder **Planen…** mit eigener Startzeit und Dauer. Geplante Aufnahmen starten und stoppen von selbst,
    solange die App läuft.
  - **Speichern** lädt eine Catch-up-Sendung aus dem Archiv herunter.
  - **Aufnahmen** (im Live-TV-Kopfbereich auf dem Desktop, eine Kachel unter den Quellen auf Smartphones) listet die
    laufenden, die geplanten und die gespeicherten, auch aus früheren Sitzungen, mit Stopp, Abspielen und (Desktop)
    Löschen. Während etwas aufgenommen wird, zeigt der Desktop-Knopf einen roten **● REC**-Zähler.
  - Einfache Streams werden so kopiert, wie sie ankommen; HLS wird in der besten Qualität verfolgt, AES-128 wird
    entschlüsselt.
  - Dateien landen auf dem Desktop in `Videos/CosmiStream/Recordings` und unter Android 10+ in `Movies/CosmiStream`.
  - Die Android-TV-App hat keine Aufnahmefunktion: Bei Tests auf einer Box der H618-Klasse ließ sie das Scrollen
    ruckeln. Auf dem TV bleibt das Catch-up-Schauen erhalten.

### YouTube

Eine YouTube-Seite im Stil von LibreTube ohne Google-Konto: **Abos** (der öffentliche RSS-Feed jedes Kanals, lokal
gespeichert), **Beliebt**, **Später ansehen**, **Verlauf** und **Kanäle**, wo du Abos aus NewPipe, LibreTube oder
Google Takeout importieren kannst. Videos laufen im integrierten Player über yt-dlp, mit SponsorBlock-Überspringen von
Abschnitten, Zählern von Return YouTube Dislike und einer bevorzugten Qualität (Einstellungen → YouTube).

### Zusammen schauen

Schaue Filme, Serien und Live-TV synchron mit Freunden unter GNU/Linux, Android und Android TV über das
**Syncplay**-Protokoll. Lege auf der Seite **Zusammen schauen** einen Server (den öffentlichen `syncplay.pl:8999` oder
deinen eigenen), einen Raumnamen (*Zufällig* erstellt einen, *Kopieren* teilt ihn), einen Anzeigenamen und ein
optionales Passwort fest oder tritt über den Knopf *Zusammen schauen* im Player bei. *Beim Abspielen automatisch
beitreten* verbindet sich mit dem Raum, sobald du ein Video startest.
Die Verbindung wird auf TLS umgestellt, wenn der Server das unterstützt (`syncplay.pl` tut es), und **Verbergen, was
ich schaue** sendet einen allgemeinen Titel statt des echten. Geteilt wird nur der Dateiname, nie eine vollständige
URL oder ein Pfad.

### Downloads und lokale Dateien

- **Downloads:** direkte HTTP(S)-Streams und Torrents von Titelseiten sowie Jellyfin-Filme / -Episoden. Die Seite
  Downloads zeigt Fortschritt, Größe, Geschwindigkeit, Restzeit und Peers, mit Pause / Fortsetzen, Abbrechen, Datei
  löschen, Ordner öffnen, Abspielen und *Während des Downloads abspielen* für Torrents. HTTP-Downloads laufen zu zweit
  gleichzeitig, werden nach einem Neustart fortgesetzt und vorher auf freien Speicherplatz geprüft. *Nach dem Download
  seeden* (Einstellungen → Downloads, standardmäßig aus) seedet fertige Torrents, bis CosmiStream beendet wird.
  Dateien landen in `$XDG_VIDEOS_DIR/CosmiStream` (oder `~/Videos/CosmiStream`).
- **Lokale Dateien:** Spiele MKV / MP4 / WebM / AVI / MOV / TS / FLAC und mehr über *Datei öffnen…* (**Ctrl+O**), per Drag &
  Drop (ein Ordner wird als Playlist abgespielt), durch Einfügen eines Pfads oder einer `file://`-URL in *Suchen oder
  Link einfügen* oder mit `cosmistream /path/movie.mkv`. Untertitel neben dem Video mit demselben Basisnamen werden
  automatisch geladen. Die Reihe *Lokale Dateien* auf der Startseite behält die 12 zuletzt geöffneten Dateien mit ihren
  Fortsetzungspositionen.

### Add-ons, Marktplatz und Webquellen

- **Add-ons** listet installierte Stremio-Add-ons, hochgeladene Kodi-ZIP-Add-ons (aktivieren / deaktivieren /
  **In Kodi installieren** nach `~/.kodi/addons/` / entfernen) und integrierte Anbindungen. **Add-on hinzufügen**
  installiert jedes Stremio-kompatible Add-on über seine Manifest-URL, und **Kodi-ZIP hochladen** importiert lokale
  `.zip`-Dateien von Kodi-Add-ons oder Kodi-Repositorys.
  CosmiStream unterstützt außerdem native `stremio://`-Links (mit Registrierung als Standard-Handler per Klick unter
  Einstellungen → Quellen & Add-ons unter GNU/Linux), sodass *Install*-Knöpfe auf Add-on-Websites direkt in
  CosmiStream öffnen.
  Durchsuchbare Kataloge aus aktivierten Stremio-Add-ons erscheinen automatisch als Reihen auf der Startseite.
- **Einstellungen → Marktplatz** durchsucht Community-Add-ons von [stremio-addons.net](https://stremio-addons.net/),
  Stremios offizieller Sammlung, **Kodis offiziellem Omega-Repository** und allen **hochgeladenen
  Kodi-Repository-ZIPs**: Suche, ein Typfilter (Alle, Kodi, Streams, Kataloge, Untertitel, Filme, Serien, TV, Anime),
  Raster- oder Listenansicht, **Kodi-ZIP hochladen**, **Installieren / Deinstallieren**, **Konfigurieren** (Stremio)
  und **Auf Kodi.tv öffnen / ZIP herunterladen** (Kodi). Der Katalog wird 12 Stunden lang zwischengespeichert
  (*Aktualisieren* lädt ihn neu).
- **Webquellen** (Add-ons → Webquellen) ist eine vom Benutzer anpassbare Liste von Websites mit kostenlosen Medien:
  integrierte Einträge für [IHavenoTV](https://ihavenotv.com/) (Dokumentationen), [Famelack](https://famelack.com/)
  (Live-TV, Radio, Webcams), [uflix.cc](https://uflix.cc/), [dizilla.so](https://dizilla.so/) und
  [supercartoons.net](https://supercartoons.net/), dazu deine eigenen HTTPS-Quellen (*Webquelle hinzufügen*).
- Die optionale öffentliche Torrent-Index-Suche (Bitsearch, BT4G; Einstellungen → Streaming, Desktop) ist hinter
  einem eigenen Anbieter isoliert; Fehler dort beeinträchtigen nie die übrige Wiedergabe. Die Ergebnisse erscheinen als
  eigene Quellen in der Quellenauswahl.

### Jellyfin, Emby & Silo

Dieselbe Anbindung funktioniert mit **Jellyfin**-, **Emby**- und **Silo**-Servern (sie teilen sich Jellyfins API; der
Servertyp wird über `/System/Info/Public` erkannt, und Embys Basispfad `/emby` wird berücksichtigt). Melde dich auf dem
Desktop unter **Einstellungen → Integrationen → Jellyfin-/Emby-/Silo-Server** oder unter Android unter
**Einstellungen → Jellyfin / Emby / Silo** an (LAN-Adressen wie `192.168.1.10:8096` funktionieren; eine eingefügte
`/web/…`-URL wird gekürzt). Die Startseite zeigt die Reihen *Weiterschauen*, *Als Nächstes* und *Neueste* des
Servers; die Mediathek listet seine Bibliotheken.
Die Wiedergabe nutzt Direct Play (Authentifizierungs-Header gehen über IPC an mpv, nie über seine Befehlszeile), weicht
auf das HLS-Transcoding des Servers aus und bietet ein Qualitätsmenü (Original, 20 … 1 Mbit/s), das Position und
Spurauswahl beibehält, dazu externe Untertitel, Fortsetzen, Fortschrittsmeldung und „Als Nächstes“. Musik wird als
Audio-Warteschlange abgespielt, Fotos öffnen sich in einem Vollbild-Betrachter, und Bücher werden heruntergeladen und
in deiner Standard-App geöffnet. Gespeichert wird nur das Zugriffstoken (`jellyfin.properties`, Modus 600); dein
Passwort wird nie gespeichert.

### Trakt und Tracker

Alle Tracker für den Wiedergabeverlauf sind gemeinsam unter **Einstellungen → Tracker** zu finden, mit einer
einheitlichen Übersicht **Jetzt alle synchronisieren**. Der synchronisierte Verlauf fließt direkt in die Mediathek, und
die Wiedergabe wird an jeden verbundenen Tracker gescrobbelt:

- **Trakt:** Die Anmeldung öffnet trakt.tv in deinem Browser (PKCE, kein Secret nötig; QR- / Code-Verfahren auf
  Android TV); bestätige CosmiStream dort und komm zurück. Jeder Teil lässt sich einzeln ein- oder ausschalten:
  **Scrobbling** (Abspielen / Pause / Stopp bei Add-on-Streams, Downloads und Jellyfin), **Wiedergabeverlauf**
  (beidseitig, mit allen gesehenen Titeln in der Mediathek sichtbar), **Merkliste & Mediathek** (beidseitig) und
  **Als Nächstes auf der Startseite**. Du kannst auch deine eigene Trakt-API-App registrieren. CosmiStream nutzt Trakt,
  wird aber nicht von Trakt unterstützt oder zertifiziert.
- **FOSS- & selbst gehostete Tracker:** **MediaTracker** (MIT – vollständiger Verlauf, Merkliste & Übertragung
  gesehener Titel), **Ryot** (GPL-3.0 – Scrobbling über Jellyfin-Sink-Webhook + optionaler Abruf des Verlaufs per
  GraphQL), **Yamtrack** (AGPL-3.0 – Scrobbling über Jellyfin-Webhook), **Watcharr** (MIT – JWT-Authentifizierung +
  Abruf von gesehenen/geplanten Titeln) und **Eigener Scrobble-Webhook** (Jellyfin-Webhook oder CosmiStream-JSON für
  Home Assistant, n8n oder einen beliebigen selbst gehosteten Empfänger).
- **Cloud-Tracker:** **Letterboxd** (Sync des öffentlichen Tagebuch-RSS per Benutzername + CSV-Import für
  `watched.csv`, `diary.csv` und `watchlist.csv` auf dem Desktop), **Simkl** (PIN-OAuth / Token, Verlauf für Filme,
  TV & Anime, Merkliste & Scrobbling) und **MDBList** (persönlicher API-Schlüssel, Sync von Wiedergabeverlauf &
  Merkliste).
- **Anime: AniList und MyAnimeList:** Melde dich unter **Einstellungen → Tracker → Anime** an. Der Browser kehrt zu
  CosmiStream zurück, oder du fügst die Adresse ein, die er anzeigt. Wenn du 80 % einer Anime-Episode oder eines
  Anime-Films gesehen hast, steigt dessen Fortschritt in deiner Liste (nie nach unten), und die letzte Episode markiert
  ihn als abgeschlossen. CosmiStream findet den richtigen Eintrag, indem es die IMDb-ID des Titels im offenen
  [ARM](https://arm.haglund.dev)-Mapping nachschlägt.
  Titel, die kein Anime sind, haben dort keinen Eintrag, daher wird für sie nichts gesendet.

Zugangsdaten werden privat gespeichert (`trakt.properties` / `trackers.properties` / `anime-tracking.properties`,
Modus 600 auf dem Desktop; von Android-Sicherungen ausgeschlossen).

### Übersicht der Einstellungen

Die Einstellungen haben einen Profilkopf, ein Feld **Einstellungen durchsuchen** (Enter öffnet den ersten Treffer) und
diese Bereiche:

| Gruppe | Bereich | Was er enthält |
| --- | --- | --- |
| Einstellungen | **Oberfläche** | App-Sprache (automatisch vom Gerät erkannt, 14 Sprachen), UI-Modus (Desktop / TV 10-Fuß), Oberflächen-Zoom, Textgröße, Navigationslayout (Seitenleiste / obere Leiste), CosmiStream-Titelleiste (GNU/Linux, BSD, GNU/Hurd; nach einem Neustart), Datenschutz |
| | **Player** | Wahl des Videoplayers und des Fensters (eingebettet unter X11/XWayland, natives Wayland mit HDR/VRR oder separates Fenster), Wiedergabe-Schalter (Raumklang, Hardware-Dekodierung, Pause beim Minimieren), Optionen der Desktop-App, zu überspringende Abschnitte (Intro/Rückblick/Abspann), Countdown für „Als Nächstes“, HDR-Richtlinie, Steuerungsstil, GLSL-Upscaling-Shader und VapourSynth (`.vpy`) |
| | **Streaming** | Cache-Größe, libtorrent-Peer-Profil (Standard / Weich / Schnell / Ultraschnell / Benutzerdefiniert), Portweiterleitung am Router, Transcoding-Profil und eine Statusprüfung der Stremio-Streaming-Server |
| | **Untertitel** | Bevorzugte Sprachen, automatisches Laden, Untertitelquellen |
| | **Metadaten** | Quellen (Cinemeta; TMDB mit Schlüssel), Sprache (standardmäßig die Gerätesprache), API-Schlüssel |
| | **Sync & Bewertungen** | Bewertungsquellen (MDBList, Episodenbewertungen), Verknüpfung zu den Trackern |
| Integrationen | **Quellen & Add-ons** | Übersicht der verbundenen Anbieter, Registrierung als Standard-Handler für `stremio://`, Add-on-Verwaltung |
| | **Jellyfin** · **Tracker** · **YouTube** | Anmeldung und Optionen für Jellyfin, Trakt + FOSS-/Cloud-Tracker und YouTube |
| Dieses Gerät | **Downloads** | Download-Ordner, Seeding, Verlauf lokaler Dateien |
| | **Über** | Version, Update-Prüfung, automatische Sicherung, Export / Wiederherstellung, Quellcode und Feedback |
| Konto | **Profile verwalten** | Profilkacheln (wechseln / bearbeiten), Profil hinzufügen, Name und Bild, Profilauswahl |
| CosmiStream | **Designs** | 10 integrierte Designs, eigene Designs, JSON-Import / -Export |
| | **Marktplatz** | Community-Katalog für Add-ons |

**Oberflächen-Zoom und Textgröße.** Java unter X11 kann ganze Fenster nur um ganzzahlige Faktoren skalieren, daher
skaliert sich CosmiStream selbst. **Oberflächen-Zoom** (80–200 %) skaliert Text, Symbole und Abstände; **Automatisch**
folgt der Skalierung deines Desktops (zum Beispiel ergibt KDE Plasma mit 150 % einen Wert von 135 %) oder der
Bildschirmauflösung. **Textgröße** (100–175 %) vergrößert Text zusätzlich zum Zoom. Beides wird nach einem Neustart
wirksam.

**Profile und Bilder.** Jedes Profil kann ein integriertes Bild, dein eigenes Foto (quadratisch zugeschnitten) oder
seinen Anfangsbuchstaben auf einer Farbe verwenden. Profile existieren nur auf diesem Gerät.

**Designs.** Event Horizon (Standard), Cosmic Epoch, Cosmic Gold, Cosmic Latte, Midnight Violet, Deep Indigo,
Emerald Cinema, Crimson Theater, OLED Obsidian und Cosmic Light, dazu deine eigenen Designs (JSON-Paletten erstellen,
importieren oder exportieren).

**Metadaten.** Titel, Inhaltsangaben und Bilder stammen von Cinemeta (mit Postern und Hintergrundbildern von
metahub). Mit einem TMDB-Schlüssel ergänzt TMDB die vollständige Besetzung mit Fotos, Trailer und Biografien in deiner
Metadatensprache; MDBList (mit Schlüssel) und Rotten Tomatoes ergänzen Bewertungen von IMDb / RT / Metacritic.

**Sicherung und Wiederherstellung & Dateiauswahl.** Einstellungen → Über exportiert Profile, Mediathek,
„Gesehen“-Status, Designs, Add-ons und Einstellungen in eine portable JSON-Datei, stellt auf dem Desktop oder unter
Android erstellte Sicherungen wieder her und behält bis zu fünf automatische lokale Schnappschüsse (täglich, wöchentlich
oder bei jedem Start). Seit 0.3.7 enthalten Sicherungen auch deine **CloudStream-Repositorys und -Plugins** und
**Kodi-Add-ons** (ZIPs bis 16 MB werden eingebettet; größere, über Repositorys installierte werden erneut
heruntergeladen).
Weil Add-ons Code ausführen, listet die Wiederherstellung jedes Plugin und Add-on mit seinem Download-Host auf und
installiert nur die, die du angehakt lässt; Einstellungen, die Befehle oder Skripte ausführen (eigener Player-Befehl,
VapourSynth-Skript), werden nie wiederhergestellt. Sicherungen enthalten deine Add-on-URLs (die oft Debrid-Schlüssel
enthalten) und IPTV-Zugangsdaten, also halte sie privat. Die Dialoge zum Öffnen / Speichern / Hochladen von Dateien
auf dem Desktop sind die des Systems (XDG-Desktop-Portal unter Linux, BSD und im Flatpak; die nativen unter Windows und
macOS); im TV-Modus und ohne Portal kommt die eigene, zum Design passende Dateiauswahl (Orte-Seitenleiste, Live-Filtersuche,
Drag & Drop) zum Einsatz; unter Android nutzt CosmiStream die System-Dateiauswahl, wenn sie verfügbar ist, und weicht auf
Android-TV-Boxen und minimalen Geräten ohne lokale Auswahl automatisch auf seine eigene integrierte Dateiauswahl (mit
Orten, USB-/SD-Speicher und MediaStore-Zugriff) aus.

## Android und Android TV

Erfordert **Android 8.0 (API 26) oder neuer** (nutzt eingebettetes libmpv mit automatischer Ausweichlösung auf libVLC).
Einstellungen → Wiedergabe →
*Player-Engine* kann außerdem jedes Video an [Just Player](https://github.com/moneytoo/Player) übergeben, eine gute
Wahl für Dolby Vision auf kompatiblen Geräten (Dateien mit Profil 7 laufen als Profil 8.1 ohne die
Enhancement-Layer; die Ergebnisse hängen von der Hardware des Geräts ab).
CosmiStream übergibt Titel, Startposition und Stream (über ein lokales Relay, wenn Request-Header nötig sind) und
liest die Stoppposition zurück, sodass Fortsetzen, „Gesehen“-Markierungen und Weiterschauen weiter funktionieren. Es
ist außerdem im Menü *Teilen & Streamen* des Players als *In Just Player öffnen* zu finden.

**Dolby Vision & HDR10+, in der App.** DV- / HDR10+-Streams laufen im eigenen Player von CosmiStream (dieselbe
Steuerung, Spuren, Fortsetzen, Intro überspringen und „Als Nächstes“). Auf dem Desktop ist die Engine mpv mit
libplacebo (`gpu-next`): Sie wendet die Dolby-Vision-RPU (IPT-Reshaping bei Profil 5, Profil 7 mit vollständiger
Enhancement-Layer, Profil 8) und HDR10+-Metadaten an, mit dynamischem Tone-Mapping pro Bild. Dolby Vision wird am
Stream-Namen und an der Datei selbst erkannt (mpv meldet das DoVi-Profil, das im Stream-Panel des Players angezeigt
wird). Einstellungen → Player → *Dolby-Vision- & HDR10+-Modus* schaltet es aus.
Das Flatpak bringt mpv 0.42 mit FFmpeg 9.1 und libplacebo mit; das AppImage nutzt das mpv des Systems (0.36+ für
Dolby Vision nötig). Unter Android nutzt eine App-interne ExoPlayer-Engine (Media3) den Hardware-Dolby-Vision-Decoder
des Geräts, oder Just Player kann als externe App verwendet werden.

Die Android-App deckt dasselbe ab: Start (einschließlich **Katalogreihen installierter Add-ons**), Entdecken,
Mediathek (mit den Filtern `All | History | Watchlist`, die den vollständigen Wiedergabeverlauf von Trakt & Trackern
zeigen), Kalender, Titelseiten mit Streams, den mpv/libVLC-Player (Spuren, Online-Untertitel, Intro / Rückblick /
Abspann überspringen, Countdown für „Als Nächstes“, SponsorBlock, HDR-Richtlinie, **alle 18 GLSL-Upscaling-Shader** –
NVIDIA NIS, ArtCNN, Sony Reality Creation, AMD CAS, Anime4K, FSRCNNX – und animierte Torrent-Pufferung im
Stremio-Stil), Stremio-kompatible Add-ons (mit nativer Verarbeitung von `stremio://`-Links), **CloudStream-Repositorys
& `.cs3`-Plugins** (nativ über DexClassLoader ausgeführt, mit Cloudflare-Lösung per WebView und SNI-Umgehung),
**Community- & Kodi-Marktplatz** plus **Kodi-ZIP hochladen**, Torrents (mit Serverstatus, Cache-Größe,
Torrent-Profilen und Transcoding-Optionen unter **Einstellungen → Streaming**), Jellyfin, Live-TV (mit **Upload
lokaler M3U/M3U8- & XMLTV-EPG-Dateien**) und Pluto TV, offizielle YouTube-Episoden (über NewPipeExtractor) und eine
YouTube-Seite, einheitliche **Einstellungen → Tracker** (Trakt, MediaTracker, Ryot, Yamtrack, Watcharr, eigener
Webhook, Letterboxd, Simkl, MDBList), „Zusammen schauen“, automatische Erkennung der Gerätesprache in 14 Sprachen,
eine integrierte Android-Dateiauswahl als Ausweichlösung auf Geräten ohne lokale System-Dateiauswahl, Profile mit
integrierten Bildern, Sicherungen und **Quellen** (Webquellen). Die Einstellungen entsprechen denen des Desktops, mit
Suche, gruppierten Karten und einer zweispaltigen Ansicht auf Tablets und TV. Android TV nutzt eine eigene
**Kino-TV-Oberfläche** (linke Leiste mit Symbolen und Beschriftungen für **Start**, **Entdecken**,
**Dokumentationen**, **Theater**, **Cartoons**, **Franchises**, **Live-TV**, **Mediathek** und **Einstellungen**,
Fokusringe mit doppeltem Kontrast im Stremio-Stil, randloses Hero-Bild mit Live-Vorschau beim Fokussieren, Reihe
„Top 10 heute“, 16:9-Karten für Weiterschauen mit sauberen zweizeiligen Beschriftungen), veröffentlicht einen
**CosmiStream-Kanal auf dem Startbildschirm** und **Play-Next**-Einträge („Sıradakine geç“) für Weiterschauen direkt im
Android-TV-Launcher und registriert sich sauber bei **UnifiedPush**-Distributoren (**Sunup**, ntfy, NextPush) für
Release-Benachrichtigungen von deinem
[selbst gehosteten Benachrichtigungsdienst](#selbst-gehosteter-benachrichtigungsdienst-neue-episoden--veröffentlichungen).
Google-Dienste werden nicht benötigt.

### CosmiStream TV (die Android-TV-App)

**CosmiStream TV** ist ein separates APK derselben App, gebaut für Android-TV- / Google-TV-Boxen und Smart-TVs
(`app.cosmistream.android.tv`, sodass es sich neben der Smartphone-App installieren lässt und eigene Einstellungen
behält). Du bekommst es aus dem [F-Droid-Repo von Barış](#installation), über [Obtainium](#installation) oder von der
Release-Seite (`CosmiStream-TV-<version>-arm64.apk` für 64-Bit-Boxen, `…-armv7.apk` für ältere 32-Bit-Boxen,
`…-x86_64.apk` / `…-x86.apk` für Intel-Boxen). Sein App-interner Updater installiert immer nur das TV-APK für den
Prozessor der Box. Was es anders macht als die Smartphone-App:

- **Immer das 10-Fuß-TV-Layout**, auf jedem Gerät, mit der oben beschriebenen D-Pad-Leiste.
- **Bildqualität nach Art des Fernsehers.** *Einstellungen → Video- & HDR-Pipeline → TV-Bildverarbeitung*
  (standardmäßig an) spielt jedes Video über den eigenen Hardware-Decoder des Fernsehers direkt auf dessen Videoebene,
  sodass der Bildprozessor des Geräts voll daran arbeiten kann: **Sony Cognitive Processor XR / X1** (XR-Upscaling,
  XR Contrast, XR Motion Clarity), LG α, Samsung, Philips, TCL und andere. GLSL-Shader werden dann nicht verwendet.
  Wenn eine Datei so nicht abgespielt werden kann, weicht der Player von selbst auf mpv / libVLC aus. Live-TV-Kanäle
  bleiben bei mpv (IPTV-Formate, schnelles Zappen).
- **Natives HDR.** HDR10, HLG, Dolby Vision und HDR10+ schalten den Fernseher mit den eigenen Metadaten des Streams in
  den HDR-Modus. Das gilt auch für YouTube-HDR-Videos (VP9.2 / 10-Bit-AV1), die nur gewählt werden, wenn der
  Bildschirm HDR meldet. Auf einem SDR-Bildschirm oder mit *HDR-Aushandlungsrichtlinie* auf TONE_MAP / FORCE_SDR wird
  HDR von mpv per Tone-Mapping umgesetzt. (Die Smartphone-App tut das nur, wenn die Richtlinie auf PASSTHROUGH steht;
  bei AUTO behält sie mpv und seine Shader.)
- **Bildrate anpassen** (standardmäßig an): Der Bildschirm wechselt auf die Bildrate des Videos (23,976 / 24 / 25 /
  50 / 59,94 / 60 Hz), sodass Filme ohne 3:2-Ruckeln laufen. Er kehrt in den normalen Modus zurück, wenn sich der
  Player schließt.
- **Schnellere Torrents:** standardmäßig das Peer-Profil *Schnell*, und WLAN bleibt im Hochleistungs- /
  Niedriglatenzmodus, während ein Torrent streamt (TV-Boxen sparen beim WLAN aggressiv Strom). Am meisten helfen
  eine kabelgebundene Verbindung und, falls dein Router es erlaubt, *Einstellungen → Streaming → Router-Ports öffnen*.
- **Eigene Launcher-Integration:** Die Startbildschirm-Kanäle, Play Next und Live-Kanal-Kacheln öffnen immer
  CosmiStream TV, auch wenn die Smartphone-App auf demselben Gerät installiert ist.
- **Fernbedienungsfreundliche Dateiauswahl:** Beim Öffnen von M3U- / XMLTV-Dateien, Add-on-ZIPs, Sicherungen und
  Bildern wird immer die D-Pad-Auswahl von CosmiStream (USB-Laufwerke, Download, Movies…) statt der auf Touch
  ausgelegten System-Auswahl verwendet.
- **Leicht für schwache Boxen:** eine Leanback-Startseite, deren Reihen nur die Karten auf dem Bildschirm aufbauen,
  16-Bit-Bilder, keine Banner-Animationen oder zeitgesteuerten Hintergrundwechsel, an den RAM der Box angepasste
  Wiedergabepuffer, mpv wird erst gestartet, wenn ein Video es braucht, und abseits des UI-Threads beendet (kein
  Einfrieren beim Verlassen eines Videos oder der App), und YouTube-Formate beschränkt auf das, was die Box in
  Hardware dekodiert (H.264 auf Boxen ohne VP9 / AV1). Die TV-App hat keine Downloads und keine Live-TV-Aufnahme
  (beides sind Funktionen für Smartphones / Tablets); Catch-up-Schauen funktioniert.
- **YouTube im Haupt-Player:** YouTube-Videos, Trailer und YouTube-Live-Kanäle öffnen sich im eigenen Player von
  CosmiStream, mit Fortsetzen und SponsorBlock.
- **Launcher-Kanäle, die Schritt halten:** Kanäle für Beliebt / Demnächst / Mediathek und ein **Live-TV**-Kanal mit
  deinen markierten Kanälen (iptv-org, Famelack, Pluto TV…) samt ihrer Logos, der den Kanal live auf der Kachel
  abspielt, wenn sie fokussiert ist. Die Kanäle verwenden das App-Symbol, das du unter *Einstellungen → Designs →
  App-Symbol* gewählt hast.

## Dateien und Datenschutz

CosmiStream hat kein Konto, keine Werbung, keine Analysen und keine Telemetrie. Unter GNU/Linux liegt alles in
`${XDG_CONFIG_HOME:-~/.config}/cosmistream/` (das Flatpak nutzt sein eigenes Konfigurationsverzeichnis in der Sandbox):

| Datei / Ordner | Inhalt |
| --- | --- |
| `profiles.txt`, `avatars/` | Profilnamen und Profilbilder |
| `playback.properties` | Einstellungen von App und Player (`ui.zoom`, `player.engine`, `skip.intro`, …) |
| `library.txt`, `watched.txt` | Mediathek und „Gesehen“-Markierungen |
| `addons.txt`, `addons/` | Installierte Stremio-Add-ons und ihre zwischengespeicherten Manifeste |
| `kodi-addons.json`, `kodi-addons/` | Hochgeladene ZIP-Archive von Kodi-Add-ons & -Repositorys |
| `trakt.properties`, `trakt_state.json` | Trakt-Tokens (Modus 600) und Sync- / Verlaufsstatus |
| `trackers.properties`, `trackers_state.json` | Tokens / Schlüssel alternativer Tracker (Modus 600) und zwischengespeicherter Verlauf |
| `jellyfin.properties` | Jellyfin-Server und Zugriffstoken (Modus 600) |
| `youtube.json` | YouTube-Abos, Später ansehen, Verlauf |
| `livetv_favourites.tsv`, `live_uploaded.m3u` | Live-TV-Favoriten und hochgeladene M3U-Playlist |
| `web_sources.txt` | Deine Webquellen |
| `downloads.json`, `local_media.json` | Download-Liste und Verlauf lokaler Dateien |
| `themes/` | Eigene Designs |
| `backups/` | Automatische Sicherungen |
| `marketplace-*.json`, `marketplace-kodi.xml` | Katalog-Cache des Marktplatzes (Stremio & Kodi) |

Auf dem Desktop ist der Konfigurationsordner nur für deinen Benutzer zugänglich (Modus 700), und Dateien mit
Schlüsseln oder Tokens haben Modus 600. Unter Android werden Add-on-URLs, IPTV-Zugangsdaten und das Passwort für
„Zusammen schauen“ von Androids Cloud-Sicherung und Geräteübertragung ausgeschlossen, und Tokens werden aus
Log-Meldungen entfernt.

Genutzte Netzwerkdienste: Cinemeta / metahub (Titel und Bilder), die Add-ons, die du installierst, die
Marktplatz-Kataloge (stremio-addons.net, api.strem.io, mirrors.kodi.tv und alle hochgeladenen Kodi-Repositorys), wenn
du den Marktplatz öffnest, TMDB / MDBList, wenn du deren Schlüssel hinzufügst, Wikidata und Wikipedia (Franchises,
Zusammenfassungen, Titel), Wikimedia Commons (Franchise-Logos), das Internet Archive, Odysee, PeerTube, BitChute und andere
Videoseiten für Videoseiten-Quellen und Fanproduktionen, TVmaze für Staffelposter ohne TMDB-Schlüssel (Einstellungen →
Metadaten → *Staffelposter*), IntroDB / AniSkip / ani.zip / TheIntroDB für Zeitstempel zum Überspringen, Bitsearch /
BT4G, wenn die Torrent-Index-Suche eingeschaltet ist, Trakt (Bewertungen, Kommentare und verwandte Titel; dein Konto
nur, wenn du dich anmeldest), alle alternativen Tracker, die du verbindest (MediaTracker, Ryot, Yamtrack, Watcharr,
Letterboxd-RSS, Simkl, MDBList oder eigene Webhooks), YouTube (über yt-dlp / NewPipeExtractor), SponsorBlock,
Untertitel-Add-ons, iptv-org und Pluto TV für Live-TV, CodeFloe für Update-Prüfungen, der Syncplay-Server, den du für
„Zusammen schauen“ wählst, und BitTorrent-Peers, wenn du einen Torrent streamst. Torrent-Peers sehen deine IP-Adresse
(ein VPN wird empfohlen), und die Portweiterleitung per UPnP / NAT-PMP am Router ist aus, solange du sie nicht
einschaltest (Einstellungen → Streaming → Router-Ports öffnen).

Titelseiten fragen außerdem TVmaze nach dem eigenen Titel einer Serie, ihrem Streamingdienst und
Episodenbeschreibungen, tabii nach Beschreibungen seiner Serien und die Kataloge von National Theatre at Home, Marquee
TV und Globe Player nach Bühnenproduktionen. Logos der Streamingdienste kommen von deren eigenen Seiten oder von TMDB.

## Sicherheit

- **Add-on-Sandbox:** Am Desktop laufen CloudStream-`.cs3`-Plugins außerhalb der App, in einem Worker-Prozess pro
  Repository (höchstens vier gleichzeitig), und Kodi-Add-ons jeweils in einem eigenen Python-Prozess. Sie behalten den
  Internetzugang; alles, was sie zurückgeben (Stream-URLs, Header, Untertitel), wird validiert. Ohne funktionierende
  Sandbox laufen sie nicht. Einstellungen → Add-ons → **Plugin-Sandbox** zeigt den aktiven Modus.
  - **GNU/Linux:** **bubblewrap** verbirgt deinen Home-Ordner, die Tokens von CosmiStream, D-Bus und das Display; auf
    x86_64 und ARM64 sperrt zusätzlich ein seccomp-Filter Unix-Sockets. Umgewandelten Plugin-Code können die Plugins nur
    lesen.
  - **Flatpak:** eine `flatpak-spawn --sandbox`-Unter-Sandbox mit demselben seccomp-Filter.
  - **Windows:** ein AppContainer (nur Internet, kein Zugriff auf deine Dateien) und ein Job-Objekt, das Prozesse und
    Speicher begrenzt.
  - **macOS:** ein `sandbox-exec`-Profil ohne Zugriff auf deine Dateien, den Schlüsselbund oder die Tokens von
    CosmiStream.
  - Die CI führt den Sandbox-Selbsttest der App unter Windows und macOS aus; darüber hinaus wurden diese beiden
    Sandboxes wenig benutzt.
  - **BSD und GNU/Hurd:** Es gibt keine Sandbox, daher laufen Add-ons nicht.
- **Add-ons unter Android:** CloudStream-Plugins laufen in einem isolierten Prozess ohne Berechtigungen und ohne
  Netzwerk (die App verbindet für sie). Kodi-Add-ons sind gehärtet, aber geh davon aus, dass sie alles erreichen können,
  was CosmiStream erreicht, deine Konten eingeschlossen: Installiere nur, was du für vertrauenswürdig hältst.
- **Vertrauen in Add-ons:** Das Hinzufügen eines CloudStream-Repositorys oder die Installation eines Kodi-ZIPs fragt
  einmal nach Bestätigung, Plugins werden nur über HTTPS heruntergeladen, und jedes installierte `.cs3` wird per
  SHA-256 festgeschrieben und vor dem Laden geprüft. Abhängigkeiten von Kodi-Add-ons werden vor ihrer Installation zur
  Freigabe aufgelistet.
- **Signierte Updates:** Jedes Release enthält `SHA256SUMS` und `SHA256SUMS.sig` (Ed25519). Der Desktop-Updater prüft
  beide gegen den in die App eingebauten öffentlichen Schlüssel; Android-Updates sind durch den APK-Signaturschlüssel
  geschützt.
- **Netzwerk:** Add-ons können Anfragen nicht in dein lokales Netzwerk umleiten, Jellyfin- und Kodi-Zugangsdaten
  folgen nie Weiterleitungen, Magnet-Links und Links aus anderen Apps fragen vor dem Abspielen nach, und mpv prüft
  TLS-Zertifikate immer.
- **Melden:** Bitte melde Sicherheitsprobleme vertraulich über das CodeFloe- oder GitHub-Repository.

## Aus dem Quellcode bauen

### Desktop (GNU/Linux; dasselbe JAR läuft auf jedem Desktop-System)

Benötigt **JDK 17+** und **Gradle** (für das gemeinsame Modul `:core`):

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

Für die anderen Systeme kopiere das JAR nach `dist/desktop-jars/` und führe `packaging/build-jpackage.sh windows` (unter
Windows, mit JDK 17+ und 7-Zip) oder `packaging/build-jpackage.sh macos` (unter macOS) aus, oder
`packaging/build-portable.sh` für den BSD- / GNU/Hurd-Tarball. `packaging/natives/README.md` erklärt die
libtorrent-Builds für FreeBSD und GNU/Hurd.

`desktop/cloudstream-bridge/build.sh` baut das kleine Adapter-JAR, mit dem die Desktop-App CloudStream-`.cs3`-Plugins
ausführen kann (ihre eigene Suche, Episodenabfrage, `loadLinks` und Extraktoren), sodass ihre Streams direkt im
Quellen-Panel abgespielt werden. Die dafür genutzte Plugin-Laufzeit (CloudStreams JVM-Bibliothek, Kotlin, OkHttp,
Jsoup und dex2jar, ~24 MB, per SHA-256 festgeschrieben in `desktop/src/main/resources/cloudstream/runtime.lock`) lädt
die App herunter, wenn zum ersten Mal ein CloudStream-Plugin verwendet wird. Ohne den Adapter weicht die App auf einen
einfachen Seiten-Scraper aus. CloudStream-Anfragen teilen das TLS-ClientHello auf, damit die Hostnamen-Filterung (SNI)
von Internetanbietern sie nicht zurücksetzt; setze `COSMISTREAM_SNI_BYPASS=0`, um das abzuschalten. Magnet- /
`.torrent`-Links aus Plugins werden wie die von Torrentio gestreamt und heruntergeladen. Websites hinter einer
Cloudflare-Prüfung werden in einem installierten Browser der Chromium-Familie (Chromium, Chrome, Brave, Edge, Vivaldi
oder `COSMISTREAM_BROWSER`) mit einem eigenen CosmiStream-Profil geöffnet; das Fenster erscheint nur auf dem
Bildschirm, wenn die Prüfung einen Klick braucht, und das resultierende Clearance-Cookie wird für diese Website
wiederverwendet.

Unter Android fügt Einstellungen → Quellen & Add-ons → CloudStream-Plugins Repositorys hinzu und installiert
`.cs3`-Plugins, die nativ (DexClassLoader) gegen die mitgelieferte CloudStream-Bibliothek laufen; Cloudflare-Prüfungen
nutzen eine WebView.

Der Starter übergibt `--add-exports=java.desktop/sun.awt` und `--add-opens=java.desktop/sun.awt.X11`, damit mpv unter
X11/XWayland in das Fenster eingebettet werden kann (über seine X11-Fenster-ID). Der native Wayland-Modus
(Einstellungen → Player → Videofenster, oder automatische Ausweichlösung in reinen Wayland-Sitzungen) führt mpv direkt
unter Wayland über JSON-IPC aus, ohne eine X11-Fenster-ID zu benötigen.

- **AppImage:** `packaging/build-appimage.sh` (nutzt `appimagetool` von AppImageKit; das AppDir wird unter
  `dist/CosmiStream.AppDir` erzeugt).
- **Flatpak:** `packaging/build-flatpak.sh` (Freedesktop-26.08-Laufzeit mit der OpenJDK-17-Erweiterung; Manifest in
  `packaging/flatpak/`).

### Android

```sh
gradle :core:jvmTest :android-app:assembleRelease
```

Die Release-Signierung liest `COSMISTREAM_KEYSTORE` (Pfad), `COSMISTREAM_KEYSTORE_PASSWORD`, `COSMISTREAM_KEY_ALIAS`
und `COSMISTREAM_KEY_PASSWORD` aus der Umgebung; ohne sie werden Release-APKs mit dem Debug-Schlüssel signiert. Die
R8-Keep-Regeln stehen in `android-app/proguard-rules.pro`.

## Selbst gehosteter Benachrichtigungsdienst (neue Episoden & Veröffentlichungen)

`notifier/` ist ein optionaler, selbst gehosteter Dienst (Java 17, keine Abhängigkeiten von Dritten, GPLv3), der
**UnifiedPush**-Benachrichtigungen an die Android-App sendet – für neue Episoden gefolgter Serien sowie für
anstehende und erschienene gefolgte Filme, auf Basis der Veröffentlichungsdaten von Cinemeta. Die Nachrichten sind
Standard-WebPush (verschlüsselt nach RFC 8291, VAPID-signiert), sodass sie mit jedem UnifiedPush-Distributor wie ntfy
funktionieren.

```sh
docker build -t cosmistream-notifier notifier
docker run -d -e NOTIFIER_TOKEN="$(openssl rand -hex 32)" -v cosmistream-notifier-data:/data \
  -p 127.0.0.1:8080:8080 cosmistream-notifier
```

Stelle ihn hinter einen TLS-Reverse-Proxy und gib seine URL und sein Token in der App ein. Jedes Gerät registriert
außerdem seinen eigenen Zufallsschlüssel, sodass andere Token-Inhaber sein Abonnement nicht ändern oder entfernen
können; Push-Endpunkte müssen öffentliche HTTPS-Hosts sein, und `/test` ist ratenbegrenzt. Siehe
[`notifier/README.md`](notifier/README.md) für die Konfiguration, die HTTP-API und das Payload-Format.

## Automatisierte Builds und Releases

`.github/workflows/build.yml` baut bei Pushes und Pull-Requests mit R8 minimierte Android-Release-APKs (eines pro ABI
plus ein universelles APK), ein GNU/Linux-AppImage, ein Flatpak-Bundle, das Windows-Installationsprogramm und -ZIP, das
macOS-Disk-Image, den portablen BSD- / GNU/Hurd-Tarball, die Tizen- und webOS-TV-Pakete und das Notifier-JAR (plus
einen Smoke-Build des Container-Images). Setze in der CI die Repository-Secrets `COSMISTREAM_KEYSTORE_B64`
(base64-kodierter Keystore) und die drei oben genannten Signatur-Secrets; die R8-Mapping-Datei wird als Artefakt
hochgeladen, um Absturz-Stacktraces zu entschleiern. Alle Actions sind auf Commit-SHAs festgeschrieben, und
appimagetool sowie die AppImage-Laufzeit sind festgeschrieben und per Prüfsumme verifiziert.

Tags, die auf `v*` passen, signieren eine `SHA256SUMS`-Datei mit dem Secret `COSMISTREAM_UPDATE_SIGNING_KEY` (Ed25519,
PKCS#8-PEM; ohne es schlägt das Release fehl) und veröffentlichen sie, ihre `SHA256SUMS.sig` und die Artefakte im
GitHub-Release, und derselbe Job spiegelt sie in das passende
[CodeFloe-Release](https://codefloe.com/BarisBayraktar/CosmiStream/releases) (die Quelle für Obtainium und das
F-Droid-Repo von Barış) über `packaging/forgejo-release.sh` und legt das Release bei Bedarf an. Um deutlich innerhalb
des Anhangskontingents von CodeFloe zu bleiben, werden die primären Assets (ARM-APKs, AppImage, Flatpak und
Notifier-JAR) für die letzten 3 Releases direkt auf CodeFloe hochgeladen, während die größeren universellen und
x86/x86_64-APKs – sowie Anhänge älterer oder ersetzter Releases – als externe Forgejo-Release-Assets verlinkt werden,
die auf das GitHub-Release zeigen.
Tags mit einem `-suffix` (zum Beispiel `v0.2.0-beta.1`) werden zu Vorabversionen. Alles wird ausschließlich auf
GitHub-Runnern gebaut, und die Jobs überspringen sich selbst, falls die Actions von CodeFloe den Workflow aufgreifen.
Der Spiegelungsschritt braucht ein Secret `CODEFLOE_TOKEN` (CodeFloe-Zugriffstoken mit Schreibrecht auf das
Repository) und verweigert die Veröffentlichung, wenn die Secrets für die Release-Signierung fehlen, sodass
debug-signierte APKs nie auf CodeFloe landen.

## Teststatus

Was geprüft wird und wie, Stand 0.7. „Experimentell“ unter
[Installation](#installation) bedeutet, dass eine Plattform von der CI gebaut und geprüft wird, aber auf echten
Geräten bisher wenig genutzt wurde.

**Bei jedem Push von der CI geprüft** (GitHub Actions, [`build.yml`](.github/workflows/build.yml)):

| Paket | Automatische Prüfungen |
|---|---|
| Android- und Android-TV-APKs | Core-Unit-Tests (`:core:jvmTest`), Release-Build mit R8 |
| GNU/Linux-AppImage und Flatpak | Core-Unit-Tests, Build |
| Windows `.msi` und `.zip` | nur Build (noch keine Startprüfung); Selbsttest der Plugin-Sandbox |
| macOS `.dmg`, Apple Silicon und Intel | die App aus der `.dmg` startet und läuft 45 s lang ohne Absturzbericht, mit einem Bildschirmfoto (das von Apple Silicon zeigt den Profilbildschirm, die Menüs in der macOS-Menüleiste und die gestaltete Titelleiste); die mitgelieferte libtorrent4j-Bibliothek lädt, und eine Torrent-Sitzung läuft 15 s lang; Starter und Java-Laufzeit werden darauf geprüft, dass sie zum Prozessor der `.dmg` passen; Selbsttest der Plugin-Sandbox |
| libtorrent4j-Bibliothek für Intel-macOS | gebaut aus den Quellen von libtorrent4j v2.1.0-35; exportierte JNI-Funktionen mit denen von upstream verglichen, native und Java-Smoke-Tests, nur gegen Systembibliotheken gelinkt |
| Samsung-Tizen- / LG-webOS-App | JavaScript-Prüfung |
| Selbst gehosteter Benachrichtigungsdienst | Unit-Tests |
| Torrent-Bibliotheken für FreeBSD / GNU/Hurd (Release-Tags) | in VMs gebaut; nativer Smoke-Test, Java-Smoke-Test unter FreeBSD |
| Releases | `SHA256SUMS` signiert und die Signatur gegen den Update-Schlüssel der Apps verifiziert |

**Von Hand ausprobiert:**

- GNU/Linux (KDE Plasma unter X11 und Wayland): das AppImage und das Flatpak, einschließlich der eigenen Titelleiste
  der App und des globalen Menüs in Plasmas Leiste.
- Android: die APKs auf einem Smartphone, einem Tablet, einer Android-TV-Box (Allwinner H618: funktioniert gut,
  manchmal etwas langsam) und in einer virtuellen Maschine.
- Windows: das `.msi`-Installationsprogramm in einer virtuellen Maschine (das portable `.zip` noch nicht),
  einschließlich der eigenen Titelleiste der App.
- Samsung-Tizen- / LG-webOS-App: als Webseite in einem Desktop-Browser.

**Noch nicht getestet. Tester willkommen:** Der Maintainer kann diese nicht testen. Wenn du kannst, probiere bitte das
neueste Release aus und [eröffne ein Issue](https://codefloe.com/BarisBayraktar/CosmiStream/issues) mit dem, was
funktioniert hat und was nicht (Einstellungen → Über → Problem melden füllt deine Systemdetails aus).

- Die Samsung-`.wgt` und das LG-`.ipk` auf einem echten Fernseher (bisher wurde nur die Browser-Version ausprobiert).
- macOS von Hand: die Apple-Silicon-`.dmg` und die Intel-`.dmg` über die Startprüfung der CI hinaus (die unten
  beschriebene macOS-VM kam nie durch die Installation von Ventura, daher ist sie vorerst zurückgestellt).
- Windows: das portable `.zip` (die CI baut es nur; es gibt noch keine Startprüfung).
- CosmiStream TV auf weiteren Boxen und Fernsehern, etwa einem Sony Android TV (schicke die `CosmiFrames`-Zeilen aus
  Einstellungen → Über → App-Protokoll; sie sagen, welches Rendering-Profil das Gerät bekommen hat).

**CosmiStream TV wie auf einer leistungsschwachen TV-Box testen.** `packaging/android-tv-emulator.sh [app.apk]`
erstellt und startet einen Android-TV-12-Emulator, der einer Allwinner-H618-Box nachempfunden ist (4 Kerne, 4 GB RAM,
ein Java-Heap von 384 MB, ein reines 32-Bit-Userland), und installiert das angegebene APK. Verwende das `x86`-APK: Es
läuft in einem 32-Bit-Prozess wie `armeabi-v7a` auf solchen Boxen. `SLOW_CORES=1` führt es auf den E-Kernen einer
hybriden Intel-CPU aus, `HEAP_MB` / `RAM_MB` / `CORES` ändern den Rest. Es benötigt KVM und eine Anzeige; Abstürze
zeigen sich mit `adb logcat -b crash -d` und im eigenen Bericht der App beim nächsten Start.

**Die Intel-macOS-App ohne Mac testen.** `packaging/macos-vm-qemu.sh` führt macOS Ventura in QEMU/KVM mit OpenCore aus
(das Setup von [OSX-KVM](https://github.com/kholia/OSX-KVM), festgeschrieben): Es lädt Venturas Recovery-Image von
Apple herunter, erstellt die Festplatte und bootet das Installationsprogramm (danach `--no-installer`, `--delete`, um
die VM zu entfernen; die Downloads bleiben in `~/.cache/cosmistream-macos-vm`, bis du diesen Ordner löschst). Es
benötigt eine Intel-CPU mit VT-x, KVM mit `ignore_msrs=1` (das Skript gibt den Befehl aus) und, für ein Fenster, das
GTK- oder SDL-Backend von QEMU (unter Arch `qemu-ui-gtk`; ohne eines ist der Bildschirm per VNC unter
`localhost:5900` erreichbar).
`packaging/macos-vm.sh` macht dasselbe in VirtualBox, aber Venturas Recovery erkennt die Tastatur von VirtualBox nicht
auf jedem Host. Apples Lizenz erlaubt macOS-VMs nur auf Apple-Hardware. Status: Auf dem einzigen bisher getesteten PC
kam die Installation von Ventura nicht durch (Kernel-Panics); die Skripte bleiben für alle, die das weiterverfolgen
möchten.

## Projektstruktur und weitere Dokumentation

| Pfad | Was es ist |
| --- | --- |
| `core/` | Gemeinsame Logik in Kotlin Multiplatform: Anbieter, Metadaten, Überspringen / Als Nächstes, Wiedergabemodelle, Updater |
| `desktop/` | Desktop-App für GNU/Linux, Windows, macOS, die BSDs und GNU/Hurd (Java Swing, eingebettetes mpv oder mpv im nativen Fenster über JSON-IPC, libtorrent4j) |
| `tv-app/` | TV-Web-App für Samsung Tizen / LG webOS |
| `android-app/` | App für Android und Android TV |
| `notifier/` | Optionaler selbst gehosteter UnifiedPush-Benachrichtigungsdienst |
| `packaging/` | AppImage, Flatpak, Windows / macOS (jpackage), portable BSD- / GNU/Hurd- und Libre-Tarballs, native libtorrent-Bibliotheken, AppStream-Metadaten, Release-Skripte |
| `guix.scm` | GNU-Guix-Pakete: CosmiStream Libre (aus dem Quellcode gebaut, GNU/Linux-libre) und seine Web-App (GNU/Hurd) |
| `fastlane/` | Metadaten und Changelogs für F-Droid / Stores |

- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md): Überblick über die Architektur
- [`docs/INTEGRATIONS.md`](docs/INTEGRATIONS.md): Stremio-Add-on-Protokoll, Trakt, Jellyfin, Kodi und Torrent-Grenzen
- [`docs/PLAYBACK.md`](docs/PLAYBACK.md): Wiedergabe-Pipeline, zu überspringende Abschnitte, „Als Nächstes“ und HDR
- [`docs/ROADMAP.md`](docs/ROADMAP.md): Pläne

## Lizenz

CosmiStream ist freie Software: Du kannst sie unter den Bedingungen der
[GNU General Public License](LICENSE), wie von der Free Software Foundation veröffentlicht, weitergeben und/oder
verändern, entweder gemäß Version 3 der Lizenz oder (nach deiner Wahl) jeder späteren Version.

Was sonst in den Paketen steckt: [Hinweise zu Drittsoftware](THIRD-PARTY-NOTICES.md) (auf Englisch).
