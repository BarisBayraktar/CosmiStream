# Roadmap

Status as of 0.6.9 (December 2026). The [README](../README.md) describes everything in detail.

## Shipped (0.1 – 0.6.9)
- **Apps:** desktop (GNU/Linux, Windows, macOS, BSD, GNU/Hurd; CosmiStream Libre), Android, CosmiStream TV
  (Android TV), and a Samsung Tizen / LG webOS app.
- **Sources:** Stremio-compatible add-ons with an add-on Marketplace and Home catalog rows, CloudStream `.cs3`
  plugins, Kodi add-on and repository ZIPs, torrents streamed while they download (libtorrent), Jellyfin / Emby /
  Silo, local files and downloads, YouTube channels, free documentary / cartoon / theater sites.
- **Live TV:** iptv-org channels, Pluto TV, M3U playlists, Xtream Codes logins, XMLTV guides.
- **Players:** mpv (embedded, or native on Wayland) and VLC on desktop; Media3, mpv and VLC on Android, with HDR /
  Dolby Vision through Media3; GLSL upscaling presets; Up Next, skip segments, SponsorBlock.
- **Subtitles:** OpenSubtitles v3 and add-on subtitles, preferred languages, appearance settings with a live preview
  on every platform.
- **Tracking:** Trakt (sign-in with PKCE, scrobbling, history, watchlist, calendar) and other trackers (MediaTracker,
  Ryot, Yamtrack, Watcharr, Letterboxd, Simkl, MDBList, webhooks).
- **TV:** the 10-foot UI, Android TV Home channels and Play Next, the Smooth / Quality rendering profiles for weak
  boxes, a baseline profile, frame-time reports (`CosmiFrames`).
- **Also:** Watch Together (Syncplay), profiles, 10 themes and custom themes, 14 languages, backup and restore,
  signed desktop updates, a sandbox for CloudStream and Kodi add-ons on GNU/Linux, a self-hosted release notifier.

## Changed from the first plan
- **No Compose Multiplatform shell:** the desktop app is Swing and the Android apps are Views, chosen for speed on
  weak hardware. Compose returns for the TV app only, screen by screen (below).
- **No SQLDelight:** settings, library and history are kept in local files and preferences.
- **Jellyfin:** CosmiStream's own client (Jellyfin, Emby and Silo) instead of the Jellyfin Kotlin SDK.
- **Kodi:** Kodi add-ons run inside CosmiStream instead of controlling a Kodi install over JSON-RPC.
- **Add-on isolation:** an operating-system sandbox for plugins on GNU/Linux instead of a WASM sandbox.

## Next
- **Real-device checks:** the Samsung `.wgt` and LG `.ipk` on real TVs; CosmiStream TV's `CosmiFrames` on an
  H618 box and a Sony Android TV; macOS by hand; a start-up check for the Windows `.zip` in CI.
  **Testers welcome:** the maintainer can't test these. If you have one of these devices, please try the latest
  release and [open an issue](https://codefloe.com/BarisBayraktar/CosmiStream/issues) with what worked and what
  didn't (Settings → About → Report an Issue fills in the details; on CosmiStream TV, add the `CosmiFrames` lines from
  Settings → About → App log).
- **Add-on trust:** signed add-on manifests and a permission prompt (the permission model exists in the core
  library; nothing asks the user yet).
- **More than one Jellyfin / Emby / Silo server.**
- **Offline metadata cache:** title details that stay available without a network.
- **Optional, user-controlled sync** of profiles, library and settings between devices (nothing is uploaded today).
- **Smaller gaps:** Plex; "New on Netflix / Disney+ / Prime" rows from TMDB's watch providers; right-to-left layout
  for Arabic in the Samsung / LG app.

## Later: Compose + Material 3 for TV (CosmiStream TV)
Move the Android TV interface from Views to Jetpack Compose with Material 3 for TV (`androidx.tv:tv-material`),
screen by screen. Planned for a future major version, not 0.6.x.

Gates:
- A screen is migrated only when Compose solves a concrete problem its Views version makes hard, not for being newer.
- A migrated screen must match or beat the Views version in `CosmiFrames` on an Allwinner H618 box (the weakest
  target) before it replaces it. The Views Home stays the performance control until then.
- The Smooth / Quality rendering profiles carry over: on Smooth, focus stays transform-only (scale and border), with
  no glow, blur, elevation or timed animations; artwork keeps the RGB565 / 800 px limits.
- The baseline profile grows to cover each Compose screen as it lands.
- Playback stays on its own SurfaceViews (Media3, mpv, VLC); the player UI moves last, if at all.

Order: Settings and dialogs, then Details, Search, Live TV, and Home last.

References: NuvioTV (TV Material 3 + Media3 + mpv, baseline profile), JellyPlay (Compose TV with Media3 + mpv +
LibVLC), YallTV (Compose TV IPTV / Xtream / EPG screens). Read for ideas; check each licence before reusing code.
