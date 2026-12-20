# Integrations

## Stremio add-ons
CosmiStream consumes data-only Stremio-compatible HTTP resources: catalog, meta, stream and subtitles. Stream responses may contain a URL or an infoHash/fileIdx pair. An infoHash is converted into a magnet descriptor and handed to TorrentEngine. Add-on code is not executed in-process.

## Torrent streaming
TorrentEngine is backed by a NativeTorrentWorker. GNU/Linux targets libtorrent-rasterbar; Android targets jlibtorrent-compatible bindings. The native worker must expose a 127.0.0.1 HTTP Range endpoint, prioritize the selected media file and reprioritize pieces after seeks. Torrent discovery is kept separate from playback via optional `TorrentSearchProvider` adapters.

## Trakt
PKCE OAuth is represented by TraktClient. The sync implementation owns watchlist/history/calendar and scrobble start/pause/stop calls. Credentials belong to a profile and are never exposed to add-ons.

## Jellyfin
JellyfinHttpClient implements password authentication and direct playback URL construction. The gateway keeps library queries behind the shared interface so the official Jellyfin Kotlin SDK can replace the small HTTP adapter without touching UI code.

## Kodi
KodiJsonRpcClient talks to Kodi's JSON-RPC endpoint and supports ping, movie/episode library reads and Player.Open.

## Profiles
Every profile has independent provider credentials, enabled add-ons, history/progress, calendar and parental restrictions. Secrets must be stored in Android Keystore or the GNU/Linux Secret Service, never plaintext profile JSON.

## mpv / HDR / Syncplay
GNU/Linux playback can be controlled through mpv JSON IPC. HDR source/output negotiation distinguishes HDR10, HDR10+, HLG and Dolby Vision and records whether fallback/tone mapping is required. Syncplay is an optional external watch-together adapter.

## Torrent search providers
`TorrentSearchProvider` isolates optional public-index integrations. `BitsearchProvider` and `Bt4gProvider` currently parse magnet links from their public web responses; because public index markup/access policies change, these adapters are deliberately replaceable and failures must be non-fatal.
