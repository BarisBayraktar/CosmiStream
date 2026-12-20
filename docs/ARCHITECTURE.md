# Architecture

UI -> Unified Library -> Providers

Providers:
- Trakt: identity/sync/calendar/scrobble
- Jellyfin: remote library and playback
- Kodi: JSON-RPC library/control bridge
- Local: filesystem library
- Add-ons: catalogs, streams, subtitles
- Torrent: user-supplied magnet/.torrent -> local HTTP stream -> player

## Security boundaries

Each add-on declares capabilities. Core-owned OAuth tokens are never passed to add-ons. Network, local-file, torrent, Jellyfin and Kodi access are separate permissions. Add-on metadata is data, never executable Kotlin/JVM bytecode by default. A future WASM runtime is preferred for executable third-party add-ons.

## Torrent playback

The torrent engine selects the requested video file, prioritizes the current playback window and a forward buffer, and exposes a loopback HTTP endpoint to the media player. Seeking reprioritizes pieces around the target. The core accepts user-provided magnets/torrent files; discovery/indexing is an add-on concern.

## UI

Navigation: Home / Discover / Library / Calendar / Add-ons / Settings.
Home merges Continue Watching, Next Up, Jellyfin recently added, and installed catalogs. Calendar uses Trakt's personalized calendar when connected and degrades gracefully without Trakt.
