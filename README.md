# CosmiStream

CosmiStream is a GPLv3+ privacy-first media-center project targeting GNU/Linux, Android and Android TV.

Current bootstrap build includes a runnable GNU/Linux desktop shell with local profiles and navigation for Home, Discover, Library, Calendar, Add-ons and Settings. Integration boundaries are defined for Trakt, Jellyfin, Kodi, add-on providers and libtorrent-based playback. No piracy catalogs or unauthorized-source scrapers are bundled.

## Run the desktop bootstrap

Requires Java 17+:

```sh
java -jar dist/CosmiStream.jar
```

or:

```sh
dist/CosmiStream.AppDir/AppRun
```

Profiles are stored locally under `~/.config/cosmistream/`.

## AppImage packaging

`packaging/build-appimage.sh` uses AppImageKit `appimagetool`. The AppDir is generated under `dist/CosmiStream.AppDir`.


## Implemented integration source

The source tree now includes the shared profile/player/provider APIs, a data-only Stremio-compatible stream/subtitle client, Trakt PKCE OAuth client, Jellyfin HTTP authentication/playback adapter, Kodi JSON-RPC client, and a libtorrent native-worker boundary for GNU/Linux/Android. See `docs/INTEGRATIONS.md`.

The repository intentionally does not bundle unauthorized-stream catalogs or torrent-index scrapers. User-installed compatible add-ons can return ordinary stream URLs or torrent info hashes to the generic stream/torrent pipeline.

## 0.1.0-alpha playback additions

- GNU/Linux mpv JSON-IPC backend (`MpvIpcPlayer`) using `gpu-next`, hardware decoding and colorspace hints.
- HDR negotiation model for SDR, HDR10, HDR10+, HLG and Dolby Vision, including HDR10/SDR fallbacks and tone-mapping decisions.
- Optional Syncplay process adapter for watch-together rooms.
- Optional isolated Bitsearch and BT4G-compatible torrent search providers. Provider failures do not affect local/Jellyfin/Kodi/Stremio playback.

Torrent indexes are optional discovery providers. CosmiStream does not bundle copyrighted media and users are responsible for using torrent functionality lawfully.

### IPTV
CosmiStream supports user-supplied M3U/M3U8 IPTV playlists and XMLTV EPG sources. IPTV sources and favorites are profile-scoped. Live stream URLs are passed through the normal player pipeline (mpv on GNU/Linux). CosmiStream does not bundle channel lists or provider credentials.

## Automated builds

`.github/workflows/build.yml` builds an Android debug APK, GNU/Linux AppImage, and Flatpak bundle on pushes/PRs. Tags matching `v*` also publish those artifacts to the GitHub Release. Android TV home-screen support is in `android-app/.../tv/HomeScreenPublisher.kt`, with deep links back into CosmiStream and Watch Next publishing.
