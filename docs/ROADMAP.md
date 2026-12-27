# Roadmap

## 0.1 foundation
- Compose Multiplatform shell
- SQLDelight local DB
- Trakt PKCE + encrypted token storage
- Trakt calendar/watchlist/history/scrobble
- Jellyfin Kotlin SDK provider
- Kodi JSON-RPC provider
- Media3 player on Android; libVLC/MPV backend on GNU/Linux
- libtorrent-backed torrent engine
- signed add-on manifests and permission UI

## 0.2 TV + add-ons
- Android TV 10-foot UI and Trakt device flow
- WASM add-on sandbox
- subtitle providers
- add-on repository format

## 0.3 polish
- offline metadata cache
- multiple Jellyfin/Kodi instances
- import/export settings
- optional user-controlled sync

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
