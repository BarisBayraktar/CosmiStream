<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/cosmistream-logo-dark.png" />
    <source media="(prefers-color-scheme: light)" srcset="docs/assets/cosmistream-logo-light.png" />
    <img src="docs/assets/cosmistream-logo.png" alt="CosmiStream" width="200" />
  </picture>
</p>

# CosmiStream

[![Get it on Obtainium](docs/assets/badge_obtainium.svg)](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22app.cosmistream.android%22%2C%22url%22%3A%22https%3A%2F%2Fcodefloe.com%2FBarisBayraktar%2FCosmiStream%22%2C%22author%22%3A%22BarisBayraktar%22%2C%22name%22%3A%22CosmiStream%22%2C%22overrideSource%22%3A%22Codeberg%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%7D%22%7D) [![Get it on Barış' F-Droid Repo](docs/assets/badge_fdroid.svg)](https://barisbayraktar.codefloe.page/fdroid-repo/)

CosmiStream is a GPLv3+ privacy-first media-center project targeting GNU/Linux, Android and Android TV.

## Installation

- **Barış' F-Droid Repo (F-Droid / Droid-ify / Neo Store):** [Setup page & QR code](https://barisbayraktar.codefloe.page/fdroid-repo/)
  - Repository URL: `https://barisbayraktar.codefloe.page/fdroid-repo/repo`
  - Repository SHA-256 fingerprint: `C2:67:0C:2F:59:25:EA:99:7F:4C:24:81:1F:58:CD:C9:78:DE:7D:1E:4B:9E:23:10:40:08:4F:BC:64:91:FF:19`
- **Obtainium:** tap the *Get it on Obtainium* badge above to track CodeFloe releases directly (prereleases enabled for alpha builds).
- **Direct download:** Android APKs (per ABI or universal), the GNU/Linux AppImage and the Flatpak bundle are attached to every release on [CodeFloe](https://codefloe.com/BarisBayraktar/CosmiStream/releases) and [GitHub](https://github.com/BarisBayraktar/CosmiStream/releases).

Current bootstrap build includes a runnable GNU/Linux desktop shell with local profiles and navigation for Home, Discover, Library, Calendar, Add-ons and Settings. Integration boundaries are defined for Trakt, Jellyfin, Kodi, add-on providers and libtorrent-based playback. No copyrighted media or curated piracy catalogs are bundled.

## Run the desktop bootstrap

Requires Java 17+:

```sh
gradle :core:jvmJar
mkdir -p build/desktop-classes dist/CosmiStream.AppDir/usr/lib
javac --release 17 -cp 'desktop/lib/*' -d build/desktop-classes desktop/src/main/java/app/cosmistream/*.java
cp -r desktop/src/main/resources/* build/desktop-classes/
jar --create --main-class app.cosmistream.CosmiStream --file dist/CosmiStream.AppDir/usr/lib/cosmistream-desktop.jar -C build/desktop-classes .
packaging/prepare-appdir.sh
dist/CosmiStream.AppDir/AppRun
```

Profiles are stored locally under `${XDG_CONFIG_HOME:-~/.config}/cosmistream/`.

## AppImage packaging

`packaging/build-appimage.sh` uses AppImageKit `appimagetool`. The AppDir is generated under `dist/CosmiStream.AppDir`.


## Implemented integration source

The source tree now includes the shared profile/player/provider APIs, a data-only Stremio-compatible stream/subtitle client, Trakt PKCE OAuth client, Jellyfin HTTP authentication/playback adapter, Kodi JSON-RPC client, and a libtorrent native-worker boundary for GNU/Linux/Android. See `docs/INTEGRATIONS.md`.

The repository does not bundle copyrighted media or curated unauthorized-stream catalogs. User-installed compatible add-ons can return ordinary stream URLs or torrent info hashes to the generic stream/torrent pipeline, and optional public torrent-index adapters (`BitsearchProvider`, `Bt4gProvider`) are isolated behind `TorrentSearchProvider`.

## 0.1.0-alpha playback additions

- Nuvio / Stremio Kai / Prime Video–inspired UI for GNU/Linux Desktop and Android / Android TV: minimalist circular profile picker & floating profile switcher, switchable slim left rail or top bar layout, full-bleed hero carousel, split-view Details + Episode & Stream picker, Library sort/category pills, 7-column monthly grid Calendar, two-column Settings, and interactive player HUD.
- **Custom Themes**: 8 built-in presets (`Event Horizon` — the new default —, `OLED Obsidian`, `Cosmic Gold`, `Midnight Violet`, `Deep Indigo`, `Emerald Cinema`, `Crimson Theater`, and `Cosmic Light` with automatic dark/light logo switching) plus user-created themes and JSON import/export stored under `${XDG_CONFIG_HOME:-~/.config}/cosmistream/themes/`.
- **Metadata Picker (Nuvio-Style)**: Configurable primary and fallback metadata providers (`TMDB`, `Cinemeta`, `TheTVDB`, `AniList`, `AIO / Add-on Native`) per media type (Movies / Series / Anime), metadata locale & original-language artwork fallback, TMDB enrichment, MDBList multi-source ratings (IMDb / RT / Metacritic), RPDB/Fanart.tv poster selection, optional local API key storage, and per-title metadata overrides directly from the Details screen (`MetadataPickerConfig` & `MetadataResolver` in `:core`).
- **Auto-Update**: Automatic HTTPS release checks against CodeFloe Releases with one-click AppImage atomic self-update, Flatpak bundle download, and Android APK update links.
- GNU/Linux mpv JSON-IPC backend (`MpvIpcPlayer`) using `gpu-next`, hardware decoding and colorspace hints.
- **Desktop in-app player**: mpv is embedded in the CosmiStream window (X11/XWayland `--wid`; the launchers pass the needed `--add-exports`/`--add-opens` JDK flags) and driven over JSON IPC. Subtitle (incl. Off), audio and video track selection with language/codec/channel/resolution labels, subtitle/audio delay, speed, chapter-based Skip Intro, screenshots, fullscreen and keyboard control (Space/K, ←/→ ±10 s, Shift+←/→ ±60 s, ↑/↓ volume, M, F, C/A cycle subtitles/audio, Z/X subtitle delay, [/] speed, S screenshot, I skip intro, T tracks panel, Esc/Backspace back). Torrent streams show live peer health (0–4 signal, connected peers/seeds, swarm size, ↓/↑ speed, progress, availability). Without an X11 window id, mpv opens its own window and the in-app screen works as a remote. Set `player.embedded=false` in `~/.config/cosmistream/playback.properties` to always use a separate window.
- **Desktop Jellyfin**: sign in under Settings → Jellyfin (LAN addresses such as `192.168.1.10:8096` work; a pasted `/web/…` URL is trimmed). Home shows *Continue watching (Jellyfin)*, *Next up* and *Latest in …* rows; Library lists the server's libraries (paginated grids); details pages show seasons/episodes with watched and progress badges, Play / Resume / Start over and mark watched/unwatched (also on right-click). Playback uses the in-app mpv player with direct play (auth headers sent to mpv over IPC, never on its command line), an `api_key` retry when the server answers 401, the server's HLS transcode when direct play fails, a Quality menu (Original, 20…1 Mbps) that keeps the position and audio/subtitle choice, external subtitles, resume, progress reporting and an *Up next* countdown (`next.countdown`). Music albums play as an audio-only queue with a now-playing bar; photo libraries open a full-screen viewer (←/→, Esc); books download to `~/.cache/cosmistream/jellyfin/books` and open in the default app. Search results from the server appear in Discover. Only the access token is stored, in `~/.config/cosmistream/jellyfin.properties` (mode 600); the password is never saved.
- **Desktop local files**: play MKV/MP4/WebM/AVI/MOV/TS/… files in the embedded player via *Open file…* (top bar, profile menu, Ctrl+O), drag & drop onto the window (a dropped folder plays its videos in natural order as a playlist with *Up next*), pasting a path or `file://` URL into *Search or paste link*, or the command line (`cosmistream /path/movie.mkv`; the desktop entry registers `%F` and the common video MIME types). Subtitles next to the video with the same base name (`.srt/.ass/.ssa/.vtt/.sub`) load automatically. Home shows a per-profile *Local files* row (12 most recent, video thumbnails, resume position per file, remove with the × or right-click); history lives in `~/.config/cosmistream/local_media.json`.
- **Desktop downloads**: a download button on Details stream rows (direct HTTP(S) streams and torrents; key D on a focused row) and on Jellyfin movies/episodes. The *Downloads* rail page lists active and finished downloads with progress, size, speed, ETA and peers, and offers Pause/Resume, Cancel, Delete file, Open folder, Play, and *Play while downloading* for torrents. HTTP downloads run two at a time (the rest queue) into `.part` files with Range resume (also after a restart), follow redirects (auth headers are dropped when the host changes), check free space first and are renamed atomically when complete. Torrent downloads share the streaming libtorrent session but are kept apart from the streaming cache; the chosen file downloads in normal order, unfinished torrents are re-added and rechecked after a restart, and *Seed after download* (Settings → Downloads, off by default) seeds until CosmiStream quits. Files go to `$XDG_VIDEOS_DIR/CosmiStream` (or `~/Videos/CosmiStream`), changeable in Settings → Downloads; the list is kept in `~/.config/cosmistream/downloads.json`. Finished downloads also appear under Library → *Downloaded* and in the Home *Local files* row.
- Nuvio-style **Intro / Recap / Credits Skip** (`SkipController`, `IntroDbSkipProvider`, and embedded MKV/MP4 chapter fallback via `ChapterSkipExtractor`) supporting `PROMPT`, `AUTO_SKIP`, and `OFF` per segment type.
- Nuvio-style **Next Episode ("Up Next")** (`NextEpisodeController`, `SequentialEpisodeCatalog`, `PlaybackAutomationCoordinator`) triggered on credits start or end-of-episode threshold, with configurable countdown, Cancel / Play Now actions, and stream prefetching.
- HDR negotiation model for SDR, HDR10, HDR10+, HLG and Dolby Vision, including HDR10/SDR fallbacks and tone-mapping decisions.
- Optional Syncplay process adapter for watch-together rooms.
- Optional isolated Bitsearch and BT4G-compatible torrent search providers. Provider failures do not affect local/Jellyfin/Kodi/Stremio playback.

Torrent indexes are optional discovery providers. CosmiStream does not bundle copyrighted media and users are responsible for using torrent functionality lawfully.

### Web Sources
CosmiStream includes an open & user-configurable **Web Sources** manager (**Add-ons → Web Sources** on Desktop, **Sources** tab on Android):
- Built-in open directories:
  - **IHavenoTV** (`https://ihavenotv.com/`) — curated free online documentaries
  - **Famelack** (`https://famelack.com/`) — free global live TV, news, radio & public webcams
  - **uflix.cc** (`https://uflix.cc/`) — free ad-supported movies and TV series with multi-language support
  - **dizilla.so** (`https://dizilla.so/`) — free ad-supported movies and TV series with multi-language support
  - **supercartoons.net** (`https://supercartoons.net/`) — free ad-supported cartoons and kids' content with multi-language support
- **Custom HTTPS Sources**: Add or remove your own personal HTTPS media/catalog websites locally via **+ Add Web Source** in the UI (stored locally in `${XDG_CONFIG_HOME:-~/.config}/cosmistream/web_sources.txt` on Desktop as tab-separated `id`, `name`, `url`, `category`, `description`, or in local app preferences on Android).

### IPTV
CosmiStream supports user-supplied M3U/M3U8 IPTV playlists and XMLTV EPG sources. IPTV sources and favorites are profile-scoped. Live stream URLs are passed through the normal player pipeline (mpv on GNU/Linux). CosmiStream does not bundle channel lists or provider credentials.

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

Put it behind a TLS reverse proxy and enter its URL and token in the app. See
[`notifier/README.md`](notifier/README.md) for configuration, the HTTP API and the payload format.

## Automated builds

`.github/workflows/build.yml` builds R8-minified Android release APKs (one per ABI plus a universal APK), a GNU/Linux AppImage, a Flatpak bundle and the notifier jar (plus a container-image smoke build) on pushes/PRs.

Android release signing reads `COSMISTREAM_KEYSTORE` (path), `COSMISTREAM_KEYSTORE_PASSWORD`, `COSMISTREAM_KEY_ALIAS` and `COSMISTREAM_KEY_PASSWORD` from the environment; in CI set the repository secrets `COSMISTREAM_KEYSTORE_B64` (base64 keystore) and the three others. Without them release APKs are signed with the debug key. R8 keep rules live in `android-app/proguard-rules.pro`; the mapping file is uploaded as a CI artifact for deobfuscating crash traces. Tags matching `v*` also publish those artifacts to the GitHub Release.

The same release job then mirrors those files to the matching [CodeFloe release](https://codefloe.com/BarisBayraktar/CosmiStream/releases) (the source Obtainium and Barış' F-Droid Repo read) via `packaging/forgejo-release.sh`, creating the release if needed; tags with a `-suffix` become pre-releases. Everything is built on GitHub runners only, and the jobs skip themselves if CodeFloe's Actions pick up this workflow. The mirror step needs a `CODEFLOE_TOKEN` secret (CodeFloe access token with repository write scope) and refuses to publish when the release-signing secrets are missing, so debug-signed APKs never reach CodeFloe. Android TV home-screen support is in `android-app/.../tv/HomeScreenPublisher.kt`, with deep links back into CosmiStream and Watch Next publishing.
