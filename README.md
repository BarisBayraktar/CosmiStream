<p align="center">
  <img src="docs/assets/cosmistream-logo-dark.png" alt="CosmiStream (Dark)" width="180" />
  &nbsp;&nbsp;&nbsp;&nbsp;
  <img src="docs/assets/cosmistream-logo-light.png" alt="CosmiStream (Light)" width="180" />
</p>

# CosmiStream

[![Get it on Obtainium](docs/assets/badge_obtainium.svg)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%7D%22%7D) [![Get it on Barış' F-Droid Repo](docs/assets/badge_fdroid.svg)](https://barisbayraktar.codefloe.page/fdroid-repo/)

**English** · [Türkçe](README.tr.md) · [Deutsch](README.de.md) · [Español](README.es.md) · [Français](README.fr.md) · [Italiano](README.it.md) · [Português](README.pt.md) · [Русский](README.ru.md) · [Nederlands](README.nl.md) · [Polski](README.pl.md) · [日本語](README.ja.md) · [한국어](README.ko.md) · [中文](README.zh.md) · [العربية](README.ar.md)

CosmiStream is a libre (GPLv3+), privacy-first media center for **GNU/Linux**, **Android** and **Android TV**, with
experimental builds for **Windows**, **macOS**, the **BSDs** (FreeBSD, OpenBSD, NetBSD, DragonFly BSD),
**GNU/Hurd** and **Samsung (Tizen) / LG (webOS) smart TVs**.
It brings your add-on streams, torrents, your own Jellyfin / Emby / Silo server, local files, Live TV and official YouTube
content together in one player — with Trakt, FOSS & cloud watch trackers, a release calendar, 10-foot TV UI on
both Android TV and PC, and Watch Together, without ads, analytics, accounts or Google services.

<a id="ai-disclosure"></a>

> [!IMPORTANT]
> **Human review is welcome.** If you read the code, test a build or check the security, please open an issue or a pull request on [CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream): every finding helps.
>
> **AI Disclosure.** I am an astrophysics student with no prior media-center app development experience, so CosmiStream was developed
> with substantial AI assistance under my direction, testing, review, and iteration.
>
> For transparency, I host my AI-assisted software projects on CodeFloe, with a GitHub mirror where applicable,
> rather than on Codeberg. I reserve my Codeberg account for research and software that is non-AI-assisted or only
> lightly AI-assisted.
>
> CosmiStream remains free/libre software: its source code is public, its use of AI assistance is openly disclosed,
> and community review and contributions are welcome.

## Screenshots

### TV and phone

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/home.jpg" alt="Home on Android TV and on a phone" />
      <h3>Home</h3>
      A billboard of what's popular, Top 10 Today, and rows from Cinemeta, your add-ons, Jellyfin and Trakt.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/details.jpg" alt="The page of a series on Android TV and on a phone" />
      <h3>Title pages</h3>
      Ratings, cast, seasons and every stream from your add-ons, torrents, plugins and Jellyfin in one list.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/episodes.jpg" alt="The cast and trailers of a film on Android TV" />
      <h3>Cast, episodes and trailers</h3>
      Seasons and episodes with their artwork, the cast, and trailers that play in the app.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/discover.jpg" alt="Cartoons on Android TV and Discover on a phone" />
      <h3>Discover, documentaries and cartoons</h3>
      Browse by type and genre, plus free documentaries, cartoons and theater from their own sites.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/live-tv.jpg" alt="A list of Live TV channels on Android TV" />
      <h3>Live TV</h3>
      Free channels by country and category, Pluto TV, your own M3U playlists, Xtream Codes and Stalker portals, with
      TV guides and catch-up.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/subtitles.jpg" alt="Subtitle appearance settings with a live preview on Android TV" />
      <h3>Subtitles</h3>
      Online subtitles in your languages, and their size, colour and background with a live preview.
    </td>
  </tr>
</table>

### On the desktop

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-home.jpg" alt="Home in the desktop app on GNU/Linux" />
      <h3>Home</h3>
      The same library on GNU/Linux, Windows, macOS and the BSDs, in a window with CosmiStream's own title bar.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-details.jpg" alt="The page of a series with its seasons and episodes in the desktop app" />
      <h3>Title pages</h3>
      Seasons, episodes, ratings and every source, with a remembered place to resume from.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-player.jpg" alt="The desktop player with its controls" />
      <h3>Player</h3>
      mpv inside the window (natively on Wayland), with subtitles, streams, casting and Watch Together.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/desktop-live-tv.jpg" alt="Live TV channels with their programme guide in the desktop app" />
      <h3>Live TV</h3>
      Channels by country and category with what's on now and next, plus Xtream Codes, Stalker portals, your own
      playlists, catch-up and recording.
    </td>
  </tr>
</table>

### Settings

<table>
  <tr>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-interface.jpg" alt="Interface settings" />
      <b>Interface</b><br />Zoom, text size, language, TV mode, title bar and navigation layout.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-subtitles.jpg" alt="Subtitle appearance settings with a live preview" />
      <b>Audio &amp; Subtitles</b><br />Languages, online subtitles, and their look with a live preview.
    </td>
    <td width="33%" valign="top">
      <img src="docs/screenshots/desktop-settings-player.jpg" alt="Player settings" />
      <b>Player</b><br />Player engine, Dolby Vision, hardware decoding, surround sound and skip segments.
    </td>
  </tr>
</table>

## Contents

- [Screenshots](#screenshots)
- [Highlights](#highlights)
- [Changelog](#changelog)
- [Installation](#installation)
- [Getting started](#getting-started)
- [Desktop guide](#desktop-guide)
  - [Home, Discover, Library and Calendar](#home-discover-library-and-calendar)
  - [Franchises](#franchises)
  - [Title pages and streams](#title-pages-and-streams)
  - [The player](#the-player)
  - [Live TV and IPTV](#live-tv-and-iptv)
  - [YouTube](#youtube)
  - [Watch Together](#watch-together)
  - [Downloads and local files](#downloads-and-local-files)
  - [Add-ons, Marketplace and Web Sources](#add-ons-marketplace-and-web-sources)
  - [Jellyfin, Emby & Silo](#jellyfin-emby--silo)
  - [Trakt and Watch Trackers](#trakt-and-watch-trackers)
  - [Settings reference](#settings-reference)
- [Android and Android TV](#android-and-android-tv)
  - [CosmiStream TV (the Android TV app)](#cosmistream-tv-the-android-tv-app)
- [Files and privacy](#files-and-privacy)
- [Security](#security)
- [Building from source](#building-from-source)
- [Self-hosted notifier](#self-hosted-notifier-new-episodes--releases)
- [Automated builds and releases](#automated-builds-and-releases)
- [Testing status](#testing-status)
- [Project layout and further docs](#project-layout-and-further-docs)
- [AI Disclosure](#ai-disclosure)
- [License](#license)

## Highlights

- **One library for everything:** Stremio-compatible add-ons, **CloudStream `.cs3` repositories & plugins**
  (running natively on Android and via a dex2jar bridge on GNU/Linux with direct streams in Sources), Kodi add-on
  & repository ZIPs (with an in-app Kodi browser & Python runtime on desktop), torrents streamed while they
  download, Jellyfin (movies, series, music, photos, books), local files, downloads, Live TV / IPTV, Pluto TV and
  official full episodes from verified YouTube channels.
- **Franchises:** Star Trek, Star Wars, the MCU, DC, the MonsterVerse, Middle-earth, Doctor Who and
  more, each with its series, films, documentaries, **featurettes** and **fan productions** (Axanar, the
  Roddenberry Archive and other fan films played straight from where their makers publish them), from Wikidata,
  hand-checked lists and YouTube.
- **A real player with GPU upscaling:** mpv embedded in the window on X11/XWayland or running natively on Wayland
  with fractional scaling, VRR and Wayland HDR (VLC as fallback, or any external player you choose), with track
  selection, online subtitles matched to the playing release (and lifted above the controls while they show),
  skip intro / recap / credits, Up Next, SponsorBlock, HDR handling, torrent peer
  health, **18 GLSL upscaling & sharpening presets** (NVIDIA NIS, ArtCNN neural upscaling, Sony Reality Creation
  XR-style, AMD CAS, Anime4K v4, FSRCNNX) on both Desktop and Android, and an optional **VapourSynth / NVIDIA
  RTX VSR (`.vpy`)** filter hook on GNU/Linux.
- **Sync & Trackers:** unified **Settings → Trackers** combining Trakt (scrobbling, full watch history right
  in Library, two-way watchlist and Up next) with FOSS self-hosted trackers (**MediaTracker**, **Ryot**,
  **Yamtrack**, **Watcharr**, custom Jellyfin/JSON webhooks) and cloud trackers (**Letterboxd**, **Simkl**,
  **MDBList**), **AniList / MyAnimeList** anime list progress; per-title watched badges and a release
  Calendar for followed series.
- **10-foot Cinema TV UI (Android TV, Samsung / LG & PC):** cinema layout with a left icon rail on Android TV and
  a top bar on Samsung / LG (**Home**, **Discover**, **Documentaries**, **Theater**, **Cartoons**, **Franchises**
  on Android TV, **Live TV**, **Library**, **Settings**), a thin focus ring in the theme's accent colour with the focused poster popping like
  the Android TV launcher's cards, full-bleed hero with live focus preview, Top 10 Today numbered row, clean 2-line
  card captions, animated torrent buffering, **Android TV Home Screen channels & Play Next sync** (a Live TV channel
  of your starred channels that plays live when focused), smooth remote / keyboard navigation on PC, and an instant
  TV mode toggle on Desktop PC (`Ctrl+Shift+T`).
- **Watch Together:** synchronized playback with friends over the Syncplay protocol (desktop, Android, TV).
- **Add-on Marketplace & Home catalogs:** browse and install 700+ community add-ons from stremio-addons.net,
  Stremio's official collection and Kodi's official repository (plus upload Kodi add-on & repository `.zip`
  archives and native `stremio://` links); installed catalog add-ons automatically appear as rows on Home.
- **Yours:** automatic device language detection across **14 languages** (with manual override in Settings →
  Interface), local profiles with built-in profile pictures or your own photo, a choice of drawn "Choose a profile"
  backgrounds (astro & cinema, sci-fi, comic) tinted to your theme, 10 themes plus custom JSON themes,
  the system's file dialogs on desktop (with a theme-aware picker of its own for TV mode, and for Android / Android TV
  devices without a system file picker), interface zoom and text size, backup and restore.
- **At home on the desktop:** a title bar drawn in the app's theme (Breeze-style: the app icon, ∨ ∧ and a close
  circle, rounded corners; dialogs show their title centred) on Windows, and optionally on GNU/Linux, BSD and GNU/Hurd; on macOS a themed title bar
  with the native traffic lights. Menus (**File**, **Go**, **View**, **Help**) in the desktop's global menu: Plasma's
  panel on X11 and Wayland, Unity-style panels, and the macOS menu bar.
- **Private and hardened:** no ads, no analytics, no telemetry, no account. Everything is stored on your device.
  On desktop (GNU/Linux, Windows, macOS), CloudStream and Kodi add-ons run in a sandbox without access to your home folder, and desktop
  updates are only installed when their release signature verifies (see [Security](#security)).

## Changelog

The newest versions; [all releases](https://codefloe.com/BarisBayraktar/CosmiStream/releases) have their full notes.
The desktop, Android and Android TV apps show **What's new** before they install an update, with the notes of every
version since yours (up to the last 10 releases).

**0.7.10**

- Redesigned Picture-in-Picture on Desktop (compact mini-HUD, ±10 s, corner snapping, S/M/L sizes) and Android / YouTube (top-bar PiP button, ±10 s, Live TV channel switching, aspect-ratio matching)
- Desktop app backgrounds in Settings → Themes: Starry Night, Cosmic Nebula, Aurora Borealis, Constellations, Cinema Glow, and Custom Image with dimming slider
- Real add-on logos in Add-ons and redesigned "Add addon" by link dialog with live manifest preview
- Hover trailer previews now play with sound, a loading indicator, and also work on Continue Watching cards
- "Receive notifications for new episodes" toggle on Series details across all 13 languages
- Calendar jitter fixed, faster parallel loading, and redesigned Google Calendar / `.ics` export menu

**0.7.9**

- The Calendar is now on phones and TVs too: the episodes of the series you follow, month by month
- Add every upcoming episode, or just one, to your own calendar; a TV shows a QR code for your phone
- Hundreds of texts that were still in English are translated, and many smaller bugs are fixed
- Search in Settings also finds the options inside each page
- Android TV: Play next works with the remote when an episode ends, and no message covers the picture when no
  subtitles are found
- Samsung, LG: Up next: the next episode starts by itself, or asks you first (Settings → Playback)

**0.7.8**

- Title pages show where to watch, with the streaming services' logos; stage productions link to National Theatre at
  Home, Marquee TV or Globe Player, and the Theater page lists the theater services
- Each profile has its own theme and accent colour
- Series show their own title when they were made in your language (“Çırak”), and missing episode synopses are filled
  in, in your language where there is one
- Trakt sign-in on a TV or another device: scan a QR code and approve on your phone, nothing to type
- Sources that don't have a title no longer say “search failed”
- Search fields and list menus are translated; on Android TV the side rail no longer cuts off names
- A phone's forced dark mode no longer dims buttons or puts a glow behind titles
- Samsung, LG: Where to watch, a theme for each profile, and titles and episode synopses in your language are here
  too; renaming the profile in use no longer switches to another one

**0.7.7**

- Titles are shown in the metadata language on posters, Home, title pages and in the player, where a translation
  exists
- Episodes without a name of their own are labelled in the app's language
- Dates follow the format of the app's language

**0.7.6**

- Android, Android TV: Installing or removing a plugin no longer makes the list jump, and pages keep their place
  when they refresh
- Desktop: Uses less memory, and newly installed CloudStream plugins are ready in less than half the time
- Desktop: Smoother scrolling on Home, Discover and Live TV
- Live TV: the next programme is no longer the one already on
- "In cinema" and "In theater" badges on posters
- From the next update on, What's new is shown in the app's language

**0.7.5**

- **Smaller Android apps**: the phone app is about 37 MB smaller, the Android TV app about 15 MB.
- **Resume from Home**: after a finished episode, the next one starts from the same source.
- **External player**: a button of its own in the player, on the desktop and Android. On phones the player has fewer
  buttons and a panel with tabs, with sync, picture and HDR under More.
- **HDR badge**: the player shows HDR10, HDR10+, HLG or Dolby Vision.
- Community CloudStream repositories in the Marketplace, and source lists no longer lose entries when a title is
  opened again.
- New update, What's new and message windows, and many translations.

**0.7.4**

- **Add-ons are kept away from your data**: on Android, CloudStream plugins run in an isolated process, and so do
  Kodi add-ons where the device supports it. Windows and macOS now sandbox add-ons too, and on GNU/Linux they no
  longer run without a sandbox.
- **Resuming uses the same source**: Play, Continue Watching and the next episode start the source used last time,
  on the desktop, Android and Android TV.
- **Surround sound**: audio converted for Samsung / LG TVs keeps 5.1, and the desktop and Android have a new audio
  passthrough setting.
- The Marketplace is in Add-ons on the desktop and Android, now with CloudStream plugins.
- Android / Android TV: Home rows can be hidden and reordered, and Back returns to the same place. The TV app is
  about 40 MB smaller and shows add-on catalogs.
- Desktop: the system's file dialogs, an HDR row in the player's stream panel, and an `.exe` installer for Windows.
- Trakt sync can no longer delete Library items, and recordings survive network drops.
- Android 8.0 is now the oldest supported version.

**0.7.3**

- Desktop TV mode works like the Android TV app: the focused card pops instead of getting a white frame, its row slides
  under it, the page follows the focused row, and the banner fades to the focused title.
- New packages for GNU/Linux on ARM64 and Windows 11 on ARM (Windows on ARM can't stream torrents).
- **What's new** in the update dialog: new on Android and Android TV, no longer skipped on the desktop, and in
  Settings → About on Samsung / LG TVs.
- **Samsung / LG TVs and the PC talk encrypted**: the PIN is used once to pair and is never sent. Update CosmiStream
  on both, then pair again.
- **Saved sign-ins and add-on keys are encrypted**: with the system keychain on the desktop, with Android's Keystore
  on phones and Android TV. Backups can have a password.
- Android: scheduled recordings start with the app closed and after a restart, and one that was cut off goes on.
- Android: updates check the release signature on every Android version, and the phone app no longer asks for access
  to all files.
- Android / Android TV: Home opens with its last lists right away, and posters are kept on the device instead of
  being downloaded again on every start and scroll.
- Many security and stability fixes in all apps.

**0.7.2**

- Desktop: the video shows inside the player again in the native Wayland mode on KDE Plasma.
- Desktop: task managers list the process as CosmiStream instead of java.

**0.7.1**

- Franchises: Star Trek, Star Wars, the MCU, DC, Middle-earth, Doctor Who and more, each with its series, films,
  documentaries, fan productions and featurettes.
- Featurettes on every title page: behind the scenes, deleted scenes and bloopers.
- Subtitles move above the player's controls, match the playing file, and remember their delay.
- More video sources: Internet Archive, PeerTube, BitChute and Odysee.

**0.7.0**

- Live TV: Xtream Codes, Stalker / Ministra portals, catch-up, and recording (desktop, phones and tablets).
- AniList and MyAnimeList; more than one Jellyfin / Emby / Silo server; the apps in 14 languages.
- Android TV: floating navigation, rendering profiles, and fixes for freezes and memory use on slow boxes.
- Desktop: CosmiStream's own title bar and the global menu; torrent streaming on Intel Macs.

## Installation

- **Barış' F-Droid Repo (F-Droid / Droid-ify / Neo Store):** [setup page & QR code](https://barisbayraktar.codefloe.page/fdroid-repo/)
  - Repository URL: `https://barisbayraktar.codefloe.page/fdroid-repo/repo`
  - Carries both **CosmiStream** (`app.cosmistream.android`, phones and tablets) and **CosmiStream TV**
    (`app.cosmistream.android.tv`, [the Android TV app](#cosmistream-tv-the-android-tv-app)).
  - Repository SHA-256 fingerprint: `C2:67:0C:2F:59:25:EA:99:7F:4C:24:81:1F:58:CD:C9:78:DE:7D:1E:4B:9E:23:10:40:08:4F:BC:64:91:FF:19`
- **Obtainium:** tap the *Get it on Obtainium* badge above to track CodeFloe releases directly. For the TV app use
  [CosmiStream TV on Obtainium](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android.tv%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%20TV%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%2C%5C%22apkFilterRegEx%5C%22%3A%5C%22%5ECosmiStream-TV-.%2A-arm64%5C%5C%5C%5C.apk%24%5C%22%7D%22%7D) (64-bit boxes; on a 32-bit box change the APK filter to `-armv7`).
- **Direct download:** every [CodeFloe release](https://codefloe.com/BarisBayraktar/CosmiStream/releases)
  (mirrored on [GitHub](https://github.com/BarisBayraktar/CosmiStream/releases)) has:
  - Android APKs per ABI (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`) and a universal APK,
  - `CosmiStream-TV-<version>-arm64.apk`, `…-armv7.apk`, `…-x86_64.apk` and `…-x86.apk`,
    [CosmiStream TV](#cosmistream-tv-the-android-tv-app) for Android TV / Google TV,
  - `CosmiStream-x86_64.AppImage` for GNU/Linux,
  - `CosmiStream-x86_64.flatpak`, a Flatpak bundle,
  - `CosmiStream-<version>-linux-arm64.tar.gz` for GNU/Linux on ARM64 (Raspberry Pi 4 / 5, Asahi, ARM laptops),
  - `CosmiStream-<version>-windows-x86_64.msi` / `.exe` (installer) and `…-windows-x86_64.zip` (portable) for Windows 10/11,
    `…-windows-arm64.msi` / `.exe` / `.zip` for Windows 11 on ARM (without torrent streaming, see [Windows](#windows-experimental)),
  - `CosmiStream-<version>-macos-arm64.dmg` for macOS on Apple Silicon and `…-macos-x86_64.dmg` for Intel Macs
    (macOS 11 or later),
  - `CosmiStream-<version>-unix-portable.tar.gz` for FreeBSD, OpenBSD, NetBSD, DragonFly BSD and GNU/Hurd,
  - `CosmiStream-Libre-<version>-portable.tar.gz`, the [FSDG libre edition](#cosmistream-libre-fsdg) for
    GNU/Linux-libre and GNU/Hurd,
  - `CosmiStream-<version>.wgt` (Samsung Tizen) and `app.cosmistream.tv_<version>_all.ipk` (LG webOS),
  - `cosmistream-notifier.jar`, the optional [self-hosted notifier](#self-hosted-notifier-new-episodes--releases).

### GNU/Linux requirements

- **Java 17 or newer** for the AppImage (the Flatpak bundles its own runtime).
- **mpv** for playback (`sudo pacman -S mpv`, `sudo apt install mpv`, `sudo dnf install mpv`). **VLC** works as
  an automatic fallback or as the chosen player.
- **bubblewrap** (`bwrap`, needed by the AppImage for CloudStream and Kodi add-ons, which only run sandboxed). Most
  distributions already ship it with Flatpak; the Flatpak build uses its own sub-sandbox instead. If it is missing, or
  can't create a sandbox (Ubuntu restricts unprivileged user namespaces with AppArmor), add-ons don't run and the app
  tells you why.
- **Python 3** (`/usr/bin/python3`) for Kodi add-ons on desktop.
- Works on both **X11** and **Wayland** (native Wayland and XWayland):
  - **Inside CosmiStream (X11 / XWayland):** embeds mpv directly inside the CosmiStream window.
  - **Native Wayland window (Settings → Player → Video Window, or automatic fallback on pure Wayland without XWayland):**
    launches mpv natively on Wayland with `--wayland-app-id`, fractional scaling, VRR, Wayland HDR
    (`--target-colorspace-hint=yes`), and full CosmiStream remote controls & fullscreen sync over JSON IPC.
    On **KDE Plasma**, **Hyprland** and **Sway** (and other compositors with Sway's IPC) it plays *inside the player*:
    Wayland can't put one app's window inside another's, so the compositor places mpv's borderless window over the
    player's video area (KWin through a small KWin script, the others through `hyprctl` / `swaymsg`) and keeps it
    there as the window moves, resizes or goes fullscreen, with CosmiStream's controls on top. Clicks, the wheel
    and the player's keys on the video go to CosmiStream. GNOME offers no way to place another app's window (it
    would take a Shell extension), so there and elsewhere mpv keeps its own window.

```sh
chmod +x CosmiStream-x86_64.AppImage && ./CosmiStream-x86_64.AppImage
# or
flatpak install --user CosmiStream-x86_64.flatpak && flatpak run app.cosmistream.CosmiStream
```

**ARM64:** unpack `CosmiStream-<version>-linux-arm64.tar.gz` and run `./install.sh` (into `~/.local`), or start
`./bin/cosmistream` in place. Java is included, mpv comes from your distribution; it needs glibc 2.35 or newer
(Ubuntu 22.04, Debian 12, Fedora 36).

### Windows (experimental)

The installer and the portable zip include their own Java runtime, **mpv** and **yt-dlp**; nothing else is needed.
Use the `.msi` to install CosmiStream (Start menu entry, updates through the installer), or unpack the `.zip`
anywhere and run `CosmiStream.exe` (updates replace the unpacked folder). mpv plays inside the CosmiStream window.
**ffmpeg** isn't bundled: without it, YouTube downloads use single-file formats (playback is unaffected); put
`ffmpeg.exe` on `PATH` for the best quality. Settings → YouTube → *Install own copy* fetches `yt-dlp.exe` if you
want a newer yt-dlp than the bundled one. Settings live in `%APPDATA%\CosmiStream`, caches in
`%LOCALAPPDATA%\cosmistream`. The VLC engine isn't available on Windows (VLC's remote control there has no local
socket), so mpv is always used. Add-ons run in a Windows
AppContainer (see [Security](#security)).

Uninstalling removes the link handlers CosmiStream registered for your user (`.msi` / `.exe` installs). Before you
delete an unpacked portable folder, run `CosmiStream.exe --unregister-links`. By hand: delete whichever of the keys
`stremio`, `magnet`, `cosmistream`, `cloudstreamrepo` under `HKCU\Software\Classes` still point to `CosmiStream.exe`.

**Windows on ARM:** the `windows-arm64` build runs natively, but can't stream torrents: libtorrent4j has no Windows
ARM64 library. For torrents use the `windows-x86_64` build, which Windows 11 on ARM runs through its emulation.

### macOS (experimental)

There are two `.dmg`s: `…-macos-arm64.dmg` for Apple Silicon and `…-macos-x86_64.dmg` for Intel Macs, both for
macOS 11 or later, both with Java and yt-dlp included and with torrent streaming (upstream libtorrent4j ships an
Apple Silicon library only; the Intel one is built from the same source in CI). Install mpv with Homebrew
(`brew install mpv`) or MacPorts. mpv plays in its own window, with the CosmiStream controls working as a remote.
Drag CosmiStream into *Applications*. The app is ad-hoc signed, not notarized: the first time, right-click it in
Finder and choose *Open*. CosmiStream's menus are in the menu bar at the top of the screen. Updates download the
`.dmg` for your Mac's CPU. Settings live in `~/Library/Application Support/CosmiStream`.

### BSD and GNU/Hurd (experimental)

`CosmiStream-<version>-unix-portable.tar.gz` runs on the system's Java 17+ and mpv:

| System | Install the requirements |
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

The unpacked folder updates itself (keep it writable by your user; a system-wide `PREFIX=/usr/local` install is
updated by running the new tarball's `install.sh` as root instead; the app then links to the release).

These are X11 desktops, so mpv plays inside the CosmiStream window, as on GNU/Linux. Torrent streaming on FreeBSD
uses CosmiStream's own libtorrent build (`.github/workflows/natives.yml`); upstream libtorrent4j has no build for
it, nor for OpenBSD, NetBSD or DragonFly BSD, where everything except torrent sources works.

**GNU/Hurd** has no OpenJDK port yet (the last one was an experimental OpenJDK 7 for 32-bit Hurd), so the desktop
app can't run there. Instead, `./bin/cosmistream` opens the **CosmiStream web app** (the TV app, which works in
desktop browsers too) in Firefox (`apt install firefox-esr`). It browses catalogs and plays add-on and direct
streams by itself; for torrents and CloudStream / Kodi plugins, run CosmiStream on another computer, turn on
**Settings → Streaming → TV app** there, and enter its address and PIN in the web app's **Settings → CosmiStream
on your network**. Any system can open the web app with `./bin/cosmistream --web`. The libtorrent build for the Hurd
(`natives.yml`, with `packaging/natives/hurd-libtorrent-routes.patch`) is ready for when Java arrives.

### CosmiStream Libre (FSDG)

CosmiStream is free software (GPL-3.0-or-later) everywhere. **CosmiStream Libre** additionally follows the GNU
[Free System Distribution Guidelines](https://www.gnu.org/distros/free-system-distribution-guidelines.html), for
FSF-endorsed distributions on **GNU/Linux-libre** (GNU Guix, Trisquel, Parabola, PureOS…) and on **GNU/Hurd**: it
never offers, recommends or installs nonfree software. Compared with the regular build it leaves out:

- CloudStream plugin repositories and Kodi add-on repositories / zips (third-party code of unknown or nonfree
  licence),
- UMedia (not free software) and the NVIDIA RTX VSR preset (needs NVIDIA's nonfree driver); the VapourSynth hook
  stays,
- Chrome, Edge and Vivaldi for the Cloudflare check (only Chromium / ungoogled-chromium),
- the self-updater and the yt-dlp binary download: your distribution builds and updates everything from source.

Network services (Stremio add-ons, Trakt and other trackers, Jellyfin, OpenSubtitles) are not software running on
your computer and stay available. Torrent streaming uses libtorrent4j (MIT) with libtorrent (BSD-3), both free.

**GNU Guix** builds all of it from source, libtorrent and libtorrent4j included, with [`guix.scm`](guix.scm):

```sh
guix build -f guix.scm                     # GNU/Linux-libre
guix shell -f guix.scm -- cosmistream      # run it
guix shell -D -f guix.scm                  # development environment
```

On GNU/Hurd, where Guix has no OpenJDK, `cosmistream-libre-web` (also in `guix.scm`) installs the web app with a
`cosmistream-web` launcher for GNU IceCat or Firefox.

On other free distributions, use `CosmiStream-Libre-<version>-portable.tar.gz` like the portable tarball above
(Trisquel / PureOS: `sudo apt install openjdk-17-jre mpv yt-dlp bubblewrap`; Parabola:
`sudo pacman -S jre17-openjdk mpv yt-dlp bubblewrap`). Any build starts as Libre with `-Dcosmistream.libre=true` or
`COSMISTREAM_LIBRE=1`. On Guix, add-ons run in the bubblewrap sandbox with read-only access to `/gnu/store`.

### Smart TVs: Samsung Tizen and LG webOS (experimental)

`tv-app/` is a separate web app for TVs that can't run Android apps, with the same sections as the Android TV app in
its top bar: **Home**, **Search**, **Documentaries**, **Cartoons**, **Theater**, **Live TV** (free channels by country
from iptv-org), **Library** (Continue watching plus titles saved with *Add to Library*) and **Settings** (pages for
Interface, Themes, Playback, Streaming, Add-ons and About). Profiles use the same built-in pictures as the other
apps. On its own it browses catalogs, Stremio add-ons, direct / debrid streams and Live TV. To also play torrents,
CloudStream and Kodi sources, **Theater** and the free documentary and cartoon sites, pair it with CosmiStream on a
computer on the same network, the way Stremio's TV apps use a streaming server:

1. On the computer, turn on **Settings → Streaming → TV app (Samsung / LG)**. It shows the address to enter
   (for example `192.168.1.20:11475`) and a 6-digit pairing PIN, each with a *Copy* button.
2. On the TV, open **Settings → Streaming** and enter that address and PIN.

The TV remembers both and reconnects on start. The computer then:

- plays the torrent or plugin source and streams it to the TV; while a torrent starts, the player shows its
  progress (*Fetching torrent info from 12 peers…*);
- when the file's audio needs it (a format the TV can't decode, such as DTS or TrueHD, or your audio language isn't
  the first track), plays another track or converts it with FFmpeg (surround stays 5.1) and passes the video through
  untouched; this covers torrents and direct video links, while playlist (HLS / DASH) streams are passed on as they are;
- finds Theater productions and the free documentary (ihavenotv) and cartoon (SuperCartoons) sites, which the TV's
  browser can't read itself, and hands the TV a stream it can play;
- relays live channels that block browsers, when the app runs in a browser without built-in HLS (testing on a PC).

**Picture and HDR:** videos play in the TV's own player, so its picture processor (Samsung's Neural Quantum / Crystal
processors, LG's α series) handles upscaling, motion, frame rate and HDR, and HDR10 / HLG / Dolby Vision show in HDR.
An HLS stream with HDR and SDR versions plays the HDR one on an HDR TV and the SDR one otherwise. Sources carry
HDR / HDR10+ / DV badges. Samsung TVs can't show Dolby Vision, so there they fall back to HDR10: Dolby Vision files
with an HDR10 base (profiles 7 / 8, "DV HDR10") play as HDR10 and are labelled so, HLS streams take their HDR10
variant, and picking a Dolby Vision-only source (profile 5, which has no HDR10 picture inside and would play with
purple / green colours) plays the title's best HDR10 copy instead; those sources are listed last.
**Settings → Picture** shows what the TV reports.

**Installing and updating:**

- **Samsung:** in [TizenBrew](https://github.com/reisxd/TizenBrew), add the npm module **`cosmistream-tv`**. It
  updates by itself: TizenBrew loads the newest release every time you start CosmiStream.
- **LG (rooted, Homebrew Channel):** in *Settings → Extra repositories*, add
  `https://github.com/BarisBayraktar/CosmiStream/releases/latest/download/webos-repo.json`, then install
  CosmiStream from the app list. New releases show up there as updates.
- **Sideloaded** `.wgt` / `.ipk` files (Tizen CLI, webOS Developer Mode) don't update by themselves; the app shows
  a notice when a new version is out.

See [`tv-app/README.md`](tv-app/README.md) for the step-by-step instructions.

### Updates

The desktop app checks CodeFloe for updates on start (Settings → About). **Install Update** opens a dialog with
**What's new** since your version; **Update & Restart** there downloads and installs it:

| Build | How it updates |
| --- | --- |
| AppImage | replaced in place |
| Flatpak | downloads and installs the new bundle |
| Windows `.msi` | runs the new installer after CosmiStream closes, then starts it again |
| Windows `.zip` | replaces the unpacked folder after CosmiStream closes, then starts it again |
| macOS `.dmg` | replaces `CosmiStream.app` after it closes, then opens it again |
| Portable tarball (BSD, GNU/Hurd, GNU/Linux) | replaces the unpacked folder after CosmiStream closes |
| Libre edition, distribution packages, Guix | no self-updater: update through your package manager |

Windows and macOS copies **older than 0.6.5** can't update themselves yet: install 0.6.5 by hand once. An update
is only installed after its `SHA256SUMS` file's Ed25519 signature and the download's SHA-256 both verify.
Android updates (phone and CosmiStream TV) come from the F-Droid repository, Obtainium or the in-app updater,
which picks the APK of the app and processor it runs on; Samsung / LG TV updates are described
[above](#smart-tvs-samsung-tizen-and-lg-webos-experimental).

## Getting started

1. **Pick or create a profile.** Each profile has its own library, watched history, resume points and settings.
2. **Add sources** in **Add-ons**: install stream add-ons from **Settings → Marketplace**, paste an add-on
   manifest URL with **Add addon**, or connect a Jellyfin server. CosmiStream ships no stream sources of its own.
3. **Browse** Home and Discover, open a title, pick a stream and play.
4. Optionally open **Settings → Trackers** to sign in to **Trakt** or connect FOSS self-hosted trackers
   (MediaTracker, Ryot, Yamtrack, Watcharr, webhooks), Letterboxd, Simkl or MDBList.

## Desktop guide

### Home, Discover, Library and Calendar

- **Home:** a hero carousel, *Continue watching*, Trakt *Up next*, Jellyfin rows (*Continue watching*,
  *Next up*, *Latest in …*), your *Local files*, **catalog rows from your installed Stremio add-ons**, and
  trending catalogs. *Stop watching* (hover × or right-click) removes a title from Continue watching / Up next.
  Switch to **TV UI (10-foot)** from the top bar, Settings → Interface, or **Ctrl+Shift+T** for a dedicated
  Netflix/Prime-style cinema layout with an expandable left icon rail, Top 10 Today numbered row and live
  hover/focus hero preview.
- **Discover:** filter by All / Movies / Series and genre, sort by Recent / Title / Rating / Year and hide
  watched titles. Jellyfin search results show up here too.
- **Library:** your saved titles **and** your full watch history from Trakt, alternative trackers and local
  playback (kept separate from your Watchlist so two-way watchlist sync never dumps history into your watchlist).
  Includes a **Type** dropdown (All, Movies, Series, Downloaded) and a status filter:
  - **All:** saved Library titles plus all synced watch history,
  - **History:** every watched movie and series from Trakt, connected trackers and local history, ordered most
    recently watched first,
  - **Watched:** marked watched, or every episode of a series watched,
  - **Not watched:** unwatched titles in your saved Library,
  - **New releases:** series with an unwatched episode from the last 30 days, and unwatched movies from this or
    last year.
- **Calendar:** a monthly grid with release posters on air dates and the selected day's episodes on the right.
  It follows the series in your Library, your Continue watching titles and every series you have watched an
  episode of (for example through Trakt history).

### Franchises

**Franchises** in the side bar shows a card per franchise (its logo and art, with its counts of series and films).
A franchise page has its summary, a link to its fan wiki (Memory Alpha, Wookieepedia, …) and rows of its
**Series**, **Movies**, **Documentaries**, **Fan productions** and **Featurettes**, each with *See All*; Back
from a title returns to the franchise page or the grid you came from. Titles come from Wikidata plus hand-checked
lists (fan films, documentaries, the MonsterVerse films Wikidata files under their series, the Battlestar
Galactica miniseries and webisodes). Productions without an IMDb page get rows of their own and play from where
their makers publish them: **Axanar** (Internet Archive), the **Roddenberry Archive** and *Inside the Roddenberry
Archive* (YouTube).

### Title pages and streams

A title page shows the logo, year, runtime, age rating, IMDb rating, genres, synopsis and cast, plus seasons and
episodes for series (with watched and progress badges). The stream panel lists what your add-ons, torrents and
Jellyfin return for the title or episode; press **D** on a focused stream (or the download button) to download it.
A title's streams are kept for half an hour, also on disk, and CloudStream plugin results for 15 minutes, so
reopening a title (or coming back from the player) shows them at once instead of asking every source again.
Add-on entries that are lists of titles (such as Based On's *Books* or *Comics*) open as a poster grid of those
titles, each opening its own page.
If you have uploaded Kodi add-on or repository ZIPs, they appear at the top of the Sources panel under
**Kodi Add-ons** and open right inside CosmiStream (browse repositories, install plugins & Python dependencies,
navigate folders, and play resolved streams directly in CosmiStream's built-in mpv player).
**Mark watched**, the ⋯ menu and right-click give watched / unwatched, library and per-title metadata overrides.

Below the trailers, **Featurettes** collects the title's behind-the-scenes pieces,
deleted scenes and bloopers in one row: TMDB's, a YouTube search, the extras files your stream add-ons return and,
with torrent-index search on, the torrent indexes' extras releases (first in the row, on the title's backdrop). The
matching is strict: the title's name must stand on its own in the video's name ("Star Trek: The Next Generation"
is not "Star Trek"), a film's extras must name its year, and music loops, ads, trivia lists, clickbait, comics
and releases under 10 MB are left out. Video-site sources follow the same care: when other films share a title
(*Macbeth*, *Dune*), an upload has to name the year to count.

### The player

mpv embeds inside the CosmiStream window on X11/XWayland or runs as a native Wayland window (with fractional
scaling, VRR and Wayland HDR) — in both modes CosmiStream controls playback over JSON IPC. The floating controls
show the title on top, and in the bottom bar the seek bar, transport, speed, volume, **Stream** (stream details
and torrent peers), **Watch Together**, **Channels** (Live TV), subtitles / audio tracks, screenshot and
fullscreen. The controls hide after three seconds without mouse movement and come back when you move the mouse.
They are solid cards by default. **Settings → Player → Controls Style → Translucent** makes them see-through: on
Windows and macOS each card is drawn see-through; on GNU/Linux and the BSDs (X11 and Wayland) they are frosted glass
like KDE Plasma's panel, the whole controls window a little see-through and what is behind the cards blurred by
KWin (other compositors without the blur). A per-pixel see-through window, the Windows way, isn't shown over the
video by KWin, which is why Linux does it differently.

| Key | Action | Key | Action |
| --- | --- | --- | --- |
| Space / K | Play / pause | F | Fullscreen |
| ← / → | −10 s / +10 s | Shift+← / → | −60 s / +60 s |
| ↑ / ↓ | Volume | M | Mute |
| C / A | Cycle subtitles / audio | Z / X | Subtitle delay −/+ 0.1 s |
| [ / ] | Slower / faster | S | Screenshot |
| I | Skip intro | T | Tracks panel |
| PgUp / PgDn | Next / previous chapter (Live TV: channel) | N / P | Next / previous channel |
| G | Channel guide (Live TV) | L | Jump to live (timeshift) |
| Esc, Backspace, Alt+← | Back | | |

- **Tracks:** subtitles (including Off), audio and video tracks with language, codec, channels and resolution;
  subtitle and audio delay; speed.
- **Online subtitles:** from OpenSubtitles v3 and installed subtitle add-ons, in your preferred languages
  (Settings → Subtitles), loaded automatically when the stream has none in your language. The search is told
  which file plays (a torrent's file name and size, or the file name in a stream URL) and the subtitles made for
  that release (its source, resolution, codec and group) come first; a downloaded file is also matched by its hash.
  The file's own subtitle track in a preferred language is picked by itself.
- **Subtitles above the controls:** while the player's controls cover the bottom of the picture, subtitles move up
  above them, and back down when the controls hide (desktop and Android with mpv or ExoPlayer, and the TV app).
- **Subtitle delay** (Z / X) is remembered for each title and file, and set again the next time it plays.
- **Skip intro / recap / credits:** community timestamps from IntroDB, AniSkip (anime) and TheIntroDB, with an
  embedded-chapter fallback; each segment type can prompt, auto-skip or be off (Settings → Player).
- **Up Next:** a countdown card for the next episode with *Play now* / *Cancel*.
- **Torrents:** Stremio-style animated buffering overlay (concentric pulse rings, orbital progress arc,
  breathing title and live peers / seeds / speed / %) plus live peer health in the player (signal, peers / seeds,
  swarm, ↓ / ↑ speed, progress, availability).
- **HDR & GPU Upscaling:** native HDR10 / HLG / Dolby Vision passthrough, HDR10 fallback or SDR tone mapping
  (Settings → Player → HDR Negotiation Policy), plus one-click **GLSL Upscaling Shaders** (NVIDIA NIS, ArtCNN HQ /
  Denoise+Sharpen / Fast, Sony Reality Creation Balanced / Cinema HQ, AMD CAS, Anime4K v4, FSRCNNX) and an
  optional **Custom VapourSynth / NVIDIA RTX VSR (`.vpy`)** hook on GNU/Linux.
- **Streaming & Torrent tuning:** Settings → Streaming configures disk & mpv read-ahead cache budget, libtorrent
  peer profile (`Default`, `Soft`, `Fast`, `Ultra Fast`, `Custom`), router port mapping and decode / transcode
  profile, and shows the Online/Offline status of Stremio streaming servers.
- **Which player:** Settings → Player → *Video player* chooses **Built-in (mpv)** (default, VLC fallback),
  **Built-in (VLC)** or an **External player** (mpv, [UMedia](https://umediaplayer.com/), VLC, Celluloid, Haruna or a custom command with `{url}` and
  `{title}`). The built-in players keep the controls, Trakt scrobbling, resume and Up Next; external players only
  get the stream (mpv also receives the title, resume position, subtitles, your subtitle look and languages, and
  auth headers; VLC your subtitle languages). In the Flatpak the
  external player runs on the host.

### Live TV and IPTV

**Live TV** lists free channels by **Countries** and **Categories** (lists by iptv-org), your **Favourites**,
**Pluto TV**, and **My playlist** for your own M3U / M3U8 playlist URLs, **uploaded local `.m3u` / `.m3u8`
files** (*Upload M3U*), and XMLTV EPG (plain or gzipped, streamed while parsing, so large multi-day guides of
several hundred MB work). *Add stream URL* plays any live stream. Geo-blocked and part-time channels
can be hidden. In the player, live streams support timeshift (*GO LIVE* / **L**), channel surfing (**N / P**,
**PgUp / PgDn**) and the channel guide (**G**). CosmiStream does not bundle channel lists or provider credentials.

- **Xtream Codes:** sign in with your provider's server, username and password. The live channels and the
  provider's own TV guide load from its API.
- **Stalker / Ministra portals** (MAG set-top box middleware): sign in with the portal address and the MAC address
  your provider registered. Channels come with their genres, guide ids and logos.
- **Catch-up:** when the provider keeps an archive, a channel's schedule lists the programmes that already aired
  with **Watch**, and the one on now with **From the start**. This works for M3U playlists with the `catchup` /
  `catchup-source` / `catchup-days` attributes (default, append, shift and Flussonic modes) and for Xtream Codes
  channels the provider archives.
- **Recording** (desktop and Android phones / tablets):
  - **Record** in the desktop live player and in each channel's schedule (**Record…** on phones) offers: the
    programme on now (until it ends), the next one, 30 minutes, 1 or 2 hours, until you stop it (at most 6 hours),
    or **Schedule…** a start time and length of your own. Scheduled recordings start and stop by themselves while the
    app runs.
  - **Save** downloads a catch-up programme from the archive.
  - **Recordings** (in the Live TV header on desktop, a tile among the sources on phones) lists the running, the
    scheduled and the saved ones, also from earlier sessions, with Stop, Play and (desktop) Delete. While something
    records, the desktop button shows a red **● REC** count.
  - Plain streams are copied as they come; HLS is followed from its best quality, with AES-128 decrypted.
  - Files go to `Videos/CosmiStream/Recordings` on desktop and `Movies/CosmiStream` on Android 10+.
  - The Android TV app has no recording: in testing on an H618-class box it made scrolling stutter. TV keeps
    catch-up watching.

### YouTube

A LibreTube-style YouTube page without a Google account: **Subscriptions** (each channel's public RSS feed, stored
locally), **Popular**, **Watch later**, **History** and **Channels**, where you can import subscriptions from
NewPipe, LibreTube or Google Takeout. Videos play in the built-in player via yt-dlp, with SponsorBlock segment
skipping, Return YouTube Dislike counts and a preferred quality (Settings → YouTube).

### Watch Together

Watch movies, series and Live TV in sync with friends on GNU/Linux, Android and Android TV over the
**Syncplay** protocol. Set a server (the public `syncplay.pl:8999` or your own), a room name (*Random* creates one,
*Copy* shares it), a display name and an optional password on the **Watch Together** page, or join from the
player's *Watch Together* button. *Auto-Join on Play* connects to the room whenever you start a video.
The connection is upgraded to TLS when the server supports it (`syncplay.pl` does), and **Hide what I'm
watching** sends a generic title instead of the real one. Only the file name, never a full URL or path, is shared.

### Downloads and local files

- **Downloads:** direct HTTP(S) streams and torrents from title pages, and Jellyfin movies / episodes. The
  Downloads page shows progress, size, speed, ETA and peers, with Pause / Resume, Cancel, Delete file, Open folder,
  Play and *Play while downloading* for torrents. HTTP downloads run two at a time, resume after a restart and are
  checked for free space first. *Seed after download* (Settings → Downloads, off by default) seeds finished
  torrents until CosmiStream quits. Files go to `$XDG_VIDEOS_DIR/CosmiStream` (or `~/Videos/CosmiStream`).
- **Local files:** play MKV / MP4 / WebM / AVI / MOV / TS / FLAC and more via *Open file…* (**Ctrl+O**), drag & drop (a
  folder plays as a playlist), pasting a path or `file://` URL into *Search or paste link*, or
  `cosmistream /path/movie.mkv`. Subtitles next to the video with the same base name load automatically. Home's
  *Local files* row keeps the 12 most recent files with their resume positions.

### Add-ons, Marketplace and Web Sources

- **Add-ons** lists installed Stremio add-ons, uploaded Kodi ZIP add-ons (enable / disable / **Install to Kodi**
  into `~/.kodi/addons/` / remove) and built-in integrations. **Add addon** installs any Stremio-compatible add-on
  from its manifest URL, and **Upload Kodi ZIP** imports local Kodi add-on or Kodi repository `.zip` files.
  CosmiStream also supports native `stremio://` links (with one-click default handler registration under
  Settings → Sources & Add-ons on GNU/Linux) so *Install* buttons on add-on websites open straight in CosmiStream.
  Browsable catalogs from enabled Stremio add-ons appear automatically as rows on Home.
- **Settings → Marketplace** browses community add-ons from [stremio-addons.net](https://stremio-addons.net/),
  Stremio's official collection, **Kodi's official Omega repository**, and any **uploaded Kodi repository ZIPs**:
  search, a type filter (All, Kodi, Streams, Catalogs, Subtitles, Movies, Series, TV, Anime), grid or list view,
  **Upload Kodi ZIP**, **Install / Uninstall**, **Configure** (Stremio) and **Open on Kodi.tv / Download ZIP**
  (Kodi). The catalog is cached for 12 hours (*Refresh* reloads it).
- **Web Sources** (Add-ons → Web Sources) is a user-configurable list of websites with free media: built-in
  entries for [IHavenoTV](https://ihavenotv.com/) (documentaries), [Famelack](https://famelack.com/) (live TV,
  radio, webcams), [uflix.cc](https://uflix.cc/), [dizilla.so](https://dizilla.so/) and
  [supercartoons.net](https://supercartoons.net/), plus your own HTTPS sources (*Add web source*).
- Optional public torrent-index search (Bitsearch, BT4G; Settings → Streaming, desktop) is isolated behind its own
  provider; failures there never affect other playback. Results appear as their own sources in the source picker.

### Jellyfin, Emby & Silo

The same integration works with **Jellyfin**, **Emby** and **Silo** servers (they share Jellyfin's API; the server
type is detected from `/System/Info/Public`, and Emby's `/emby` base path is handled). Sign in under **Settings →
Integrations → Jellyfin / Emby / Silo Server** on desktop or **Settings → Jellyfin / Emby / Silo** on Android (LAN
addresses such as `192.168.1.10:8096` work; a pasted `/web/…` URL is trimmed). Home shows the server's *Continue watching*, *Next up* and *Latest* rows; Library lists its libraries.
Playback uses direct play (auth headers go to mpv over IPC, never on its command line), falls back to the server's
HLS transcode, and offers a Quality menu (Original, 20 … 1 Mbps) that keeps position and track choices, plus
external subtitles, resume, progress reporting and Up Next. Music plays as an audio queue, photos open in a
full-screen viewer, and books are downloaded and opened in your default app. Only the access token is stored
(`jellyfin.properties`, mode 600); your password is never saved.

### Trakt and Watch Trackers

All watch trackers live together in **Settings → Trackers**, with a unified **Sync all now** overview. Synced
history merges straight into Library and playback scrobbles to every connected tracker:

- **Trakt:** Sign in opens trakt.tv in your browser (PKCE, no secret needed; QR / code flow on Android TV);
  approve CosmiStream there and come back. Each part can be switched on or off: **Scrobbling** (play / pause /
  stop from add-on streams, downloads and Jellyfin), **Watched history** (two-way, with all watched titles
  visible in Library), **Watchlist & Library** (two-way) and **Up next on Home**. You can also register your own
  Trakt API app. CosmiStream uses Trakt but is not endorsed or certified by Trakt.
- **FOSS & Self-Hosted Trackers:** **MediaTracker** (MIT — full history, watchlist & seen push), **Ryot**
  (GPL-3.0 — Jellyfin sink webhook scrobbling + optional GraphQL history pull), **Yamtrack** (AGPL-3.0 — Jellyfin
  webhook scrobbling), **Watcharr** (MIT — JWT auth + watched/planned pull) and **Custom Scrobble Webhook**
  (Jellyfin Webhook or CosmiStream JSON for Home Assistant, n8n or any self-hosted receiver).
- **Cloud Trackers:** **Letterboxd** (public diary RSS sync by username + CSV import for `watched.csv`,
  `diary.csv` and `watchlist.csv` on desktop), **Simkl** (PIN OAuth / token, movies, TV & anime history,
  watchlist & scrobbling) and **MDBList** (personal API key, watched history & watchlist sync).
- **Anime: AniList and MyAnimeList:** sign in from **Settings → Trackers → Anime**. The browser
  comes back to CosmiStream, or you paste the address it shows. When you've watched 80 % of an anime episode
  or film, its progress on your list goes up (never down), and the last episode marks it completed. CosmiStream
  finds the right entry by looking up the title's IMDb id in the open [ARM](https://arm.haglund.dev) mapping.
  Titles that aren't anime have no entry there, so nothing is sent for them.

Credentials are stored privately (`trakt.properties` / `trackers.properties` / `anime-tracking.properties`, mode 600
on desktop; excluded from Android backups).

### Settings reference

Settings has a profile header, a **Search settings** box (Enter opens the first match) and these sections:

| Group | Section | What it holds |
| --- | --- | --- |
| Preferences | **Interface** | App language (auto-detected from device across 14 languages), UI Mode (Desktop / TV 10-foot), interface zoom, text size, navigation layout (side rail / top bar), CosmiStream title bar (GNU/Linux, BSD, GNU/Hurd; after a restart), privacy |
| | **Player** | Video player choice and window (X11/XWayland embedded, Native Wayland HDR/VRR, or separate window), Playback toggles (surround sound, hardware decoding, pause on minimize), Desktop app options, skip segments (intro/recap/credits), Up Next countdown, HDR policy, controls style, GLSL upscaling shaders and VapourSynth (`.vpy`) |
| | **Streaming** | Cache size, libtorrent peer profile (Default / Soft / Fast / Ultra Fast / Custom), router port mapping, transcode profile and a status check for Stremio streaming servers |
| | **Subtitles** | Preferred languages, auto-load, subtitle sources |
| | **Metadata** | Sources (Cinemeta; TMDB with a key), language (defaults to device locale), API keys |
| | **Sync & Ratings** | Rating sources (MDBList, episode ratings), Trackers shortcut |
| Integrations | **Sources & Add-ons** | Overview of connected providers, `stremio://` default handler registration, add-on manager |
| | **Jellyfin** · **Trackers** · **YouTube** | Sign-in and options for Jellyfin, Trakt + FOSS/cloud trackers, and YouTube |
| This device | **Downloads** | Download folder, seeding, local-file history |
| | **About** | Version, update check, auto-backup, export / restore, source code and feedback |
| Account | **Manage Profiles** | Profile tiles (switch / edit), add profile, name and picture, profile picker |
| CosmiStream | **Themes** | 10 built-in themes, custom themes, JSON import / export |
| | **Marketplace** | Community add-on catalog |

**Interface zoom and text size.** Java on X11 can only scale whole windows by whole numbers, so CosmiStream scales
itself. **Interface Zoom** (80–200 %) scales text, icons and spacing; **Auto** follows your desktop scale (for
example, KDE Plasma at 150 % gives 135 %) or the screen resolution. **Text Size** (100–175 %) makes text bigger on
top of the zoom. Both apply after a restart.

**Profiles and pictures.** Each profile can use a built-in picture, your own photo (square crop) or its initial on
a colour. Profiles live only on this device.

**Themes.** Event Horizon (default), Cosmic Epoch, Cosmic Gold, Cosmic Latte, Midnight Violet, Deep Indigo,
Emerald Cinema, Crimson Theater, OLED Obsidian and Cosmic Light, plus your own themes (create, import or export JSON palettes).

**Metadata.** Titles, synopses and artwork come from Cinemeta (with metahub posters and backdrops). With a TMDB
key, TMDB adds full cast with photos, trailers and biographies in your metadata language; MDBList (with a key) and
Rotten Tomatoes add IMDb / RT / Metacritic ratings.

**Backup and restore & file picker.** Settings → About exports profiles, library, watched status, themes, add-ons
and settings to a portable JSON file, restores backups made on desktop or Android, and keeps up to five automatic
local snapshots (daily, weekly or on every start). Since 0.3.7 backups also contain your **CloudStream repositories
and plugins** and **Kodi add-ons** (ZIPs up to 16 MB are embedded; larger repo-installed ones are downloaded again).
Because add-ons run code, restoring lists every plugin and add-on with its download host and only installs the
ones you keep ticked; settings that run commands or scripts (custom player command, VapourSynth script) are never
restored. Backups contain your add-on URLs (which often include debrid keys) and IPTV logins, so keep them private. Desktop file open / save / upload dialogs are the system's
own (the XDG desktop portal on Linux, BSD and in the Flatpak; the native ones on Windows and macOS); in TV mode, and where
there is no portal, CosmiStream's theme-aware picker (Places sidebar, live filter search, drag-and-drop) is used; on Android, CosmiStream uses the system file picker when available and
automatically falls back to its own built-in file picker (with Places, USB/SD storage and MediaStore access) on
Android TV boxes and minimal devices that lack a local picker.

## Android and Android TV

Requires **Android 8.0 (API 26) or newer** (uses embedded libmpv with automatic libVLC fallback).
Settings → Playback → *Player engine* can also hand every
video to [Just Player](https://github.com/moneytoo/Player), a good choice for Dolby Vision on compatible devices
(Profile 7 files play as Profile 8.1 without the enhancement layer; results depend on the device's hardware).
CosmiStream passes the title, start position and stream (through a local relay when it needs request headers) and
reads the stop position back, so resume, watched marks and Continue watching keep working. It is also in the
player's *Share & Cast* sheet as *Open in Just Player*.

**Dolby Vision & HDR10+, in the app.** DV / HDR10+ streams play in CosmiStream's own player (same controls, tracks,
resume, skip intro and Up Next). On desktop the engine is mpv with libplacebo (`gpu-next`): it applies the Dolby
Vision RPU (profile 5 IPT reshaping, profile 7 with its full enhancement layer, profile 8) and HDR10+ metadata, with
dynamic per-frame tone mapping. Dolby Vision is recognised from the stream name and from the file itself (mpv reports
the DoVi profile, shown in the player's Stream panel). Settings → Player → *Dolby Vision & HDR10+ mode* turns it off.
The Flatpak bundles mpv 0.42 with FFmpeg 9.1 and libplacebo; the AppImage uses the system's mpv (0.36+ needed for
Dolby Vision). On Android, an in-app ExoPlayer (Media3) engine uses the device's hardware Dolby Vision decoder, or
Just Player can be used as an external app.

The Android app covers the same ground: Home (including **installed add-on catalog rows**), Discover, Library
(with `All | History | Watchlist` filters showing full Trakt & tracker watch history), Calendar, title pages with
streams, the mpv/libVLC player (tracks, online subtitles, skip intro / recap / credits, Up Next countdown,
SponsorBlock, HDR policy, **all 18 GLSL upscaling shaders** — NVIDIA NIS, ArtCNN, Sony Reality Creation, AMD CAS,
Anime4K, FSRCNNX — and Stremio-style animated torrent buffering), Stremio-compatible add-ons (with native
`stremio://` link handling), **CloudStream repositories & `.cs3` plugins** (running natively via DexClassLoader
with WebView Cloudflare solving and SNI bypass), **Community & Kodi Marketplace** plus **Upload Kodi ZIP**,
torrents (with **Settings → Streaming** server status, cache size, torrent profiles and transcode options),
Jellyfin, Live TV (with **local M3U/M3U8 & XMLTV EPG upload**) and Pluto TV, official YouTube episodes (via
NewPipeExtractor) and a YouTube page, unified **Settings → Trackers** (Trakt, MediaTracker, Ryot, Yamtrack,
Watcharr, Custom Webhook, Letterboxd, Simkl, MDBList), Watch Together, automatic device language detection across
14 languages, a built-in Android file picker fallback on devices without a local system picker, profiles with
built-in pictures, backups and **Sources** (Web Sources). Settings matches Desktop with search, grouped cards and
a two-pane split on tablets and TV. Android TV uses a dedicated **cinema TV UI** (left rail with icons and labels for
**Home**, **Discover**, **Documentaries**, **Theater**, **Cartoons**, **Franchises**, **Live TV**, **Library** and **Settings**,
Stremio-style double-contrast focus rings,
full-bleed hero with live focus preview, Top 10 Today row, 16:9 Continue Watching cards with clean 2-line
captions), publishes a **CosmiStream Home Screen channel** and **Play Next** ("Sıradakine geç") Continue Watching
entries directly to the Android TV launcher, and registers cleanly with **UnifiedPush** distributors (**Sunup**,
ntfy, NextPush) for release notifications from your
[self-hosted notifier](#self-hosted-notifier-new-episodes--releases). No Google services are required.

### CosmiStream TV (the Android TV app)

**CosmiStream TV** is a separate APK of the same app, built for Android TV / Google TV boxes and smart TVs
(`app.cosmistream.android.tv`, so it installs next to the phone app and keeps its own settings). Get it from
[Barış' F-Droid Repo](#installation), [Obtainium](#installation) or the release page (`CosmiStream-TV-<version>-arm64.apk`
for 64-bit boxes, `…-armv7.apk` for older 32-bit ones, `…-x86_64.apk` / `…-x86.apk` for Intel boxes). Its in-app
updater only ever installs the TV APK for the box's own processor. What it does differently from the phone app:

- **Always the 10-foot TV layout**, on any device, with the D-pad rail above.
- **Picture quality, the TV's way.** *Settings → Video & HDR Pipeline → TV picture processing* (on by default) plays
  every video through the TV's own hardware decoder straight to its video plane, so the set's picture processor
  works on it at its fullest: **Sony Cognitive Processor XR / X1** (XR upscaling, XR Contrast, XR Motion Clarity),
  LG α, Samsung, Philips, TCL and others. GLSL shaders are not used then. If a file can't play that way, the
  player falls back to mpv / libVLC by itself. Live TV channels stay on mpv (IPTV formats, fast zapping).
- **Native HDR.** HDR10, HLG, Dolby Vision and HDR10+ switch the TV into HDR mode with the stream's own metadata.
  This includes YouTube HDR videos (VP9.2 / 10-bit AV1), which are picked only when the screen reports HDR. On an
  SDR screen, or with *HDR Negotiation Policy* set to TONE_MAP / FORCE_SDR, HDR is tone-mapped by mpv. (The phone
  app does this only with the policy set to PASSTHROUGH; on AUTO it keeps mpv and its shaders.)
- **Match frame rate** (on by default): the screen switches to the video's frame rate (23.976 / 24 / 25 / 50 /
  59.94 / 60 Hz), so films play without 3:2 judder. It goes back to the normal mode when the player closes.
- **Faster torrents:** the *Fast* peer profile by default, and Wi-Fi kept in its high-performance / low-latency
  mode while a torrent streams (TV boxes save power on Wi-Fi aggressively). A wired connection and, if your router
  allows it, *Settings → Streaming → Open router ports* help the most.
- **Launcher integration of its own:** the Home Screen channels, Play Next and live-channel tiles always open
  CosmiStream TV, even with the phone app installed on the same device.
- **Remote-friendly file picker:** opening M3U / XMLTV files, add-on ZIPs, backups and pictures always uses
  CosmiStream's D-pad picker (USB drives, Download, Movies…) instead of the touch-oriented system one.
- **Light on weak boxes:** a leanback Home whose rows build only the cards on screen, 16-bit artwork, no banner
  animations or timed backdrop swaps, playback buffers sized to the box's RAM, mpv started only when a video needs it
  and shut down off the UI thread (no freeze when leaving a video or the app), and YouTube formats limited to what
  the box decodes in hardware (H.264 on boxes without VP9 / AV1). The TV app has no downloads and no Live TV
  recording (both are phone / tablet features); catch-up watching works.
- **YouTube in the main player:** YouTube videos, trailers and YouTube live channels open in CosmiStream's own
  player, with resume and SponsorBlock.
- **Launcher channels that keep up:** Popular / Upcoming / Library channels, and a **Live TV** channel of your starred
  channels (iptv-org, Famelack, Pluto TV…) with their logos that plays the channel live on the tile when it is
  focused. The channels use the app icon you picked in *Settings → Themes → App icon*.

## Files and privacy

CosmiStream has no account, ads, analytics or telemetry. On GNU/Linux everything lives in
`${XDG_CONFIG_HOME:-~/.config}/cosmistream/` (the Flatpak uses its own sandboxed config directory):

| File / folder | Contents |
| --- | --- |
| `profiles.txt`, `avatars/` | Profile names and profile pictures |
| `playback.properties` | App and player settings (`ui.zoom`, `player.engine`, `skip.intro`, …) |
| `library.txt`, `watched.txt` | Library and watched marks |
| `addons.txt`, `addons/` | Installed Stremio add-ons and their cached manifests |
| `kodi-addons.json`, `kodi-addons/` | Uploaded Kodi add-on & repository ZIP archives |
| `trakt.properties`, `trakt_state.json` | Trakt tokens (mode 600) and sync / history state |
| `trackers.properties`, `trackers_state.json` | Alternative tracker tokens / keys (mode 600) and cached history |
| `jellyfin.properties` | Jellyfin server and access token (mode 600) |
| `youtube.json` | YouTube subscriptions, Watch later, history |
| `livetv_favourites.tsv`, `live_uploaded.m3u` | Live TV favourites and uploaded M3U playlist |
| `web_sources.txt` | Your Web Sources |
| `downloads.json`, `local_media.json` | Download list and local-file history |
| `themes/` | Custom themes |
| `backups/` | Automatic backups |
| `marketplace-*.json`, `marketplace-kodi.xml` | Marketplace catalog cache (Stremio & Kodi) |

On desktop the config folder is private to your user (mode 700) and files holding keys or tokens are mode 600.
On Android, add-on URLs, IPTV logins and the Watch Together password are kept out of Android's cloud backup and
device transfer, and tokens are stripped from log messages.

Network services used: Cinemeta / metahub (titles and artwork), the add-ons you install, the Marketplace catalogs
(stremio-addons.net, api.strem.io, mirrors.kodi.tv and any uploaded Kodi repositories) when you open Marketplace,
TMDB / MDBList when you add their keys, Wikidata and Wikipedia (franchises, summaries, titles), Wikimedia Commons (franchise
logos), the Internet Archive, Odysee, PeerTube, BitChute and other video sites for video-site sources and fan
productions, TVmaze for season posters without a TMDB key (Settings → Metadata →
*Season Posters*), IntroDB / AniSkip / ani.zip / TheIntroDB for skip timestamps, Bitsearch / BT4G
when torrent-index search is on, Trakt (ratings, comments and related titles; your account only
if you sign in), any alternative watch trackers you connect (MediaTracker, Ryot, Yamtrack, Watcharr, Letterboxd
RSS, Simkl, MDBList or custom webhooks), YouTube (via yt-dlp / NewPipeExtractor), SponsorBlock, subtitle add-ons,
iptv-org and Pluto TV for Live TV, CodeFloe for update checks, the Syncplay server you choose for Watch Together,
and BitTorrent peers when you stream a torrent. Torrent peers see your IP address (a VPN is recommended), and
UPnP / NAT-PMP router port mapping is off unless you enable it (Settings → Streaming → Open router ports).

Title pages also ask TVmaze for a series' own title, its streaming service and episode synopses, tabii for synopses of
its series, and the catalogs of National Theatre at Home, Marquee TV and Globe Player for stage productions. Logos of
streaming services are loaded from their own sites, or from TMDB.

## Security

- **Add-on sandbox:** on desktop, CloudStream `.cs3` plugins run outside the app, in one worker process per repository
  (at most four at once), and Kodi add-ons in a separate Python process each. They keep internet access; everything they
  return (stream URLs, headers, subtitles) is validated. Without a working sandbox they don't run. Settings → Add-ons →
  **Plugin sandbox** shows the active mode.
  - **GNU/Linux:** **bubblewrap** hides your home folder, CosmiStream's tokens, D-Bus and the display, and on x86_64 and
    ARM64 a seccomp filter blocks Unix sockets. Converted plugin code is read-only to the plugins.
  - **Flatpak:** a `flatpak-spawn --sandbox` sub-sandbox with the same seccomp filter.
  - **Windows:** an AppContainer (internet only, no access to your files), with a job object that limits processes and
    memory.
  - **macOS:** a `sandbox-exec` profile without access to your files, the keychain or CosmiStream's tokens.
  - CI runs the app's sandbox self-test on Windows and macOS; those two sandboxes have had little use beyond that.
  - **BSD and GNU/Hurd:** there is no sandbox, so add-ons don't run.
- **Add-ons on Android:** CloudStream plugins run in an isolated process with no permissions and no network (the app
  connects for them). Kodi add-ons are hardened, but treat them as able to reach what CosmiStream can, your accounts
  included: only install ones you trust.
- **Add-on trust:** adding a CloudStream repository or installing a Kodi ZIP asks for confirmation once, plugins
  are only downloaded over HTTPS, and each installed `.cs3` is pinned by SHA-256 and checked before it loads. Kodi
  add-on dependencies are listed for approval before they are installed.
- **Signed updates:** every release ships `SHA256SUMS` and `SHA256SUMS.sig` (Ed25519). The desktop updater checks
  both against the public key built into the app, and that they were made for the version being installed. The
  Android apps do the same on every Android version, and Android itself checks the APK signing key.
- **Saved sign-ins:** tracker tokens, server sign-ins and add-on addresses (which often hold API keys) are encrypted
  on disk with AES-256-GCM. The key is kept in KWallet / GNOME Keyring, Windows' data protection or the macOS
  keychain; on Android in the Keystore. Without a keychain, the desktop files are only readable by your user.
  An older CosmiStream can't read encrypted sign-ins.
- **Backups:** Settings → **Backup Password** encrypts exported and automatic backups. A forgotten password can't be
  recovered. Without a password, a backup file holds your add-on addresses in readable form.
- **TV app and PC:** the PIN pairs a Samsung / LG TV with the PC once (CPace) and never crosses the network. All
  requests after that are encrypted and authenticated (ChaCha20-Poly1305); the video itself is plain HTTP at an
  address only the paired TV gets.
- **Network:** add-ons can't redirect requests into your local network, Jellyfin and Kodi credentials never follow
  redirects, magnet links and links from other apps ask before playing, and mpv always verifies TLS certificates.
- **Reporting:** please report security issues privately via the CodeFloe or GitHub repository.

## Building from source

### Desktop (GNU/Linux; the same jar runs on every desktop system)

Needs **JDK 17+** and **Gradle** 8.11 (for the shared `:core` module); without one installed, use `./gradlew` in place
of `gradle`: it fetches the pinned version and checks its SHA-256.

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

For the other systems, copy the jar into `dist/desktop-jars/` and run `packaging/build-jpackage.sh windows` (on
Windows, with JDK 17+ and 7-Zip) or `packaging/build-jpackage.sh macos` (on macOS), or `packaging/build-portable.sh`
for the BSD / GNU/Hurd tarball. `packaging/natives/README.md` explains the FreeBSD and GNU/Hurd libtorrent builds.

`desktop/cloudstream-bridge/build.sh` builds the small adapter jar that lets the desktop app run CloudStream `.cs3`
plugins (their own search, episode lookup, `loadLinks` and extractors), so their streams play directly in the
Sources panel. The plugin runtime it uses (CloudStream's JVM library, Kotlin, OkHttp, Jsoup and dex2jar, ~24 MB,
pinned by SHA-256 in `desktop/src/main/resources/cloudstream/runtime.lock`) is downloaded by the app the first time
a CloudStream plugin is used. Without the adapter, the app falls back to a simple page scraper. CloudStream
requests split the TLS ClientHello so ISP hostname (SNI) filtering does not reset them; set
`COSMISTREAM_SNI_BYPASS=0` to turn that off. Magnet / `.torrent` links from plugins stream and download like
Torrentio's. Sites behind a Cloudflare challenge are opened in an installed Chromium-family browser (Chromium,
Chrome, Brave, Edge, Vivaldi, or `COSMISTREAM_BROWSER`) with its own CosmiStream profile; the window only comes on
screen when the check needs a click, and the resulting clearance cookie is reused for that site.

On Android, Settings → Sources & add-ons → CloudStream plugins adds repositories and installs `.cs3` plugins,
which run natively (DexClassLoader) against the bundled CloudStream library; Cloudflare checks use a WebView.

The launcher passes `--add-exports=java.desktop/sun.awt` and `--add-opens=java.desktop/sun.awt.X11` so mpv can be
embedded inside the window on X11/XWayland (via its X11 window id). Native Wayland mode (Settings → Player → Video
Window, or automatic fallback on pure Wayland sessions) runs mpv directly on Wayland over JSON IPC without needing
an X11 window id.

- **AppImage:** `packaging/build-appimage.sh` (uses AppImageKit `appimagetool`; the AppDir is generated under
  `dist/CosmiStream.AppDir`).
- **Flatpak:** `packaging/build-flatpak.sh` (Freedesktop 26.08 runtime with the OpenJDK 17 extension; manifest
  in `packaging/flatpak/`).

### Android

```sh
gradle :core:jvmTest :android-app:assembleRelease
```

Release signing reads `COSMISTREAM_KEYSTORE` (path), `COSMISTREAM_KEYSTORE_PASSWORD`, `COSMISTREAM_KEY_ALIAS` and
`COSMISTREAM_KEY_PASSWORD` from the environment; without them release APKs are signed with the debug key. R8 keep
rules are in `android-app/proguard-rules.pro`.

## Self-hosted notifier (new episodes & releases)

`notifier/` is an optional, self-hosted service (Java 17, no third-party dependencies, GPLv3) that sends
**UnifiedPush** notifications to the Android app for new episodes of followed series and for upcoming and
released followed movies, using Cinemeta release data. Messages are standard WebPush (RFC 8291 encrypted,
VAPID-signed), so they work with any UnifiedPush distributor such as ntfy.

```sh
docker build -t cosmistream-notifier notifier
docker run -d -e NOTIFIER_TOKEN="$(openssl rand -hex 32)" -v cosmistream-notifier-data:/data \
  -p 127.0.0.1:8080:8080 cosmistream-notifier
```

Put it behind a TLS reverse proxy and enter its URL and token in the app. Each device also registers its own
random key, so other token holders can't change or remove its subscription; push endpoints must be public HTTPS
hosts, and `/test` is rate-limited. See
[`notifier/README.md`](notifier/README.md) for configuration, the HTTP API and the payload format.

## Automated builds and releases

`.github/workflows/build.yml` builds R8-minified Android release APKs (one per ABI plus a universal APK), a
GNU/Linux AppImage, a Flatpak bundle, the Windows installer and zip, the macOS disk image, the BSD / GNU/Hurd
portable tarball, the Tizen and webOS TV packages and the notifier jar (plus a container-image smoke build) on pushes and pull
requests. In CI, set the repository secrets `COSMISTREAM_KEYSTORE_B64` (base64 keystore) and the three signing
secrets above; the R8 mapping file is uploaded as an artifact for deobfuscating crash traces. All actions are pinned
to commit SHAs, and appimagetool and the AppImage runtime are pinned and checksum-verified.

Tags matching `v*` sign a `SHA256SUMS` file with the `COSMISTREAM_UPDATE_SIGNING_KEY` secret (Ed25519, PKCS#8 PEM;
the release fails without it) and publish it, its `SHA256SUMS.sig` and the artifacts to the GitHub Release, and
the same job mirrors them to the matching [CodeFloe release](https://codefloe.com/BarisBayraktar/CosmiStream/releases) (the source for Obtainium and
Barış' F-Droid Repo) via `packaging/forgejo-release.sh`, creating the release if needed. To stay well within
CodeFloe's attachment quota, the primary assets (ARM APKs, AppImage, Flatpak and notifier jar) are uploaded
directly to CodeFloe for the latest 3 releases, while the larger universal and x86/x86_64 APKs—and attachments
from older or superseded releases—are linked as Forgejo external release assets pointing to the GitHub Release.
Tags with a `-suffix` (for example `v0.2.0-beta.1`) become pre-releases. Everything is built on GitHub runners
only, and the jobs skip themselves if CodeFloe's Actions pick up the workflow. The mirror step needs a
`CODEFLOE_TOKEN` secret (CodeFloe access token with repository write scope) and refuses to publish when the
release-signing secrets are missing, so debug-signed APKs never reach CodeFloe.

## Testing status

What is checked, and how, as of 0.7. "Experimental" in
[Installation](#installation) means a platform is built and checked by CI but has had little use on real devices.

**Checked by CI on every push** (GitHub Actions, [`build.yml`](.github/workflows/build.yml)):

| Package | Automatic checks |
|---|---|
| Android and Android TV APKs | core unit tests (`:core:jvmTest`), release build with R8 |
| GNU/Linux AppImage and Flatpak | core unit tests, build |
| GNU/Linux ARM64 tarball | libtorrent4j built from source with native and Java smoke tests; the app starts and keeps running, its torrent library loads |
| Windows `.msi` and `.zip` | x86_64: build only (no start-up check yet); ARM64: mpv and yt-dlp run, the app keeps running for 30 s, the `.msi` installs; plugin sandbox self-test |
| macOS `.dmg`, Apple Silicon and Intel | the app from the `.dmg` starts and keeps running for 45 s without a crash report, with a screenshot (the Apple Silicon one shows the profile screen, the menus in the macOS menu bar and the themed title bar); the bundled libtorrent4j library loads and a torrent session runs for 15 s; the launcher and Java runtime are checked to be the `.dmg`'s CPU; plugin sandbox self-test |
| Intel macOS libtorrent4j library | built from libtorrent4j's v2.1.0-35 source; exported JNI functions compared with upstream's, native and Java smoke tests, linked against system libraries only |
| Samsung Tizen / LG webOS app | JavaScript check |
| Self-hosted notifier | unit tests |
| FreeBSD / GNU/Hurd torrent libraries (release tags) | built in VMs; native smoke test, Java smoke test on FreeBSD |
| Releases | `SHA256SUMS` signed and the signature verified against the apps' update key |

**Tried by hand:**

- GNU/Linux (KDE Plasma on X11 and Wayland): the AppImage and the Flatpak, including the app's own title bar and
  the global menu in Plasma's panel.
- Android: the APKs on a phone, a tablet, an Android TV box (Allwinner H618: works well, at times a little slow) and
  in a virtual machine.
- Windows: the `.msi` installer in a virtual machine (the portable `.zip` not yet), including the app's own title
  bar.
- Samsung Tizen / LG webOS app: as a web page in a desktop browser.

**Not tested yet. Testers welcome:** the maintainer can't test these. If you can, please try the latest release
and [open an issue](https://codefloe.com/BarisBayraktar/CosmiStream/issues) with what worked and what didn't
(Settings → About → Report an Issue fills in your system details).

- The Samsung `.wgt` and LG `.ipk` on a real TV (only the browser version has been tried).
- macOS by hand: the Apple Silicon `.dmg` and the Intel `.dmg` beyond CI's start-up check (the macOS VM below
  never got through Ventura's install, so it is set aside for now).
- Windows: the portable `.zip` (CI only builds it; there is no start-up check yet).
- CosmiStream TV on more boxes and TVs, such as a Sony Android TV (send the `CosmiFrames` lines from Settings →
  About → App log; they say which rendering profile the device got).

**Testing CosmiStream TV like a low-end TV box.** `packaging/android-tv-emulator.sh [app.apk]` creates and starts an
Android TV 12 emulator shaped like an Allwinner H618 box (4 cores, 4 GB RAM, a 384 MB Java heap, a 32-bit-only
userland) and installs the APK given. Use the `x86` APK: it runs in a 32-bit process like `armeabi-v7a` on such
boxes. `SLOW_CORES=1` runs it on a hybrid Intel CPU's E-cores, `HEAP_MB` / `RAM_MB` / `CORES` change the rest. It
needs KVM and a display; crashes show with `adb logcat -b crash -d` and in the app's own report on the next start.

**Testing the Intel macOS app without a Mac.** `packaging/macos-vm-qemu.sh` runs macOS Ventura in QEMU/KVM with
OpenCore (the [OSX-KVM](https://github.com/kholia/OSX-KVM) setup, pinned): it downloads Ventura's recovery image
from Apple, creates the disk and boots the installer (`--no-installer` afterwards, `--delete` to remove the VM;
the downloads stay in `~/.cache/cosmistream-macos-vm` until you delete that folder). It
needs an Intel CPU with VT-x, KVM with `ignore_msrs=1` (the script prints the command) and, for a window, QEMU's GTK
or SDL backend (on Arch `qemu-ui-gtk`; without one the screen is on VNC at `localhost:5900`).
`packaging/macos-vm.sh` does the same in VirtualBox, but Ventura's recovery doesn't see VirtualBox's keyboard on
every host. Apple's licence allows macOS VMs only on Apple hardware. Status: on the one PC tried so far, Ventura's
install didn't get through (kernel panics); the scripts stay for whoever wants to take it further.

## Project layout and further docs

| Path | What it is |
| --- | --- |
| `core/` | Kotlin Multiplatform shared logic: providers, metadata, skip / Up Next, playback models, updater |
| `desktop/` | Desktop app for GNU/Linux, Windows, macOS, the BSDs and GNU/Hurd (Java Swing, embedded or native-window mpv over JSON IPC, libtorrent4j) |
| `tv-app/` | Samsung Tizen / LG webOS TV web app |
| `android-app/` | Android and Android TV app |
| `notifier/` | Optional self-hosted UnifiedPush notifier |
| `packaging/` | AppImage, Flatpak, Windows / macOS (jpackage), portable BSD / GNU/Hurd and Libre tarballs, libtorrent natives, AppStream metadata, release scripts |
| `guix.scm` | GNU Guix packages: CosmiStream Libre (built from source, GNU/Linux-libre) and its web app (GNU/Hurd) |
| `fastlane/` | F-Droid / store metadata and changelogs |

- [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md): architecture overview
- [`docs/INTEGRATIONS.md`](docs/INTEGRATIONS.md): Stremio add-on protocol, Trakt, Jellyfin, Kodi and torrent boundaries
- [`docs/PLAYBACK.md`](docs/PLAYBACK.md): playback pipeline, skip segments, Up Next and HDR
- [`docs/ROADMAP.md`](docs/ROADMAP.md): plans

## License

CosmiStream is free software: you can redistribute it and/or modify it under the terms of the
[GNU General Public License](LICENSE) as published by the Free Software Foundation, either version 3 of the
License, or (at your option) any later version.

What else is inside each package: [third-party notices](THIRD-PARTY-NOTICES.md).
