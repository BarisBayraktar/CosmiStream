# CosmiStream TV (Samsung Tizen and LG webOS)

CosmiStream TV is the Smart TV app of CosmiStream. One plain HTML, CSS and JavaScript codebase (`src/`)
is packaged for:

- **Samsung TVs, Tizen 4.0 and later (2018+).** The app id is `CosmStream.CosmiStream` and the output is an unsigned `.wgt`.
- **LG TVs, webOS 5 and later (2020+).** The app id is `app.cosmistream.tv` and the output is an `.ipk`.

It uses no framework and has no build step. It only uses JavaScript that Chromium 56 runs natively (ES2017).
The one dependency, [hls.js](https://github.com/video-dev/hls.js) 1.5.20, is vendored in
`src/vendor/hls.js/` with its license. It is only used when the TV has no native HLS.

## What it does

- **Profiles.** "Choose a profile" with the same built-in pictures as the other CosmiStream apps, and a drawn
  background of your choice (Settings → Themes), tinted to the theme.
- **Home.** Shows Continue watching plus Cinemeta rows: popular movies and series, documentaries and animation.
  Posters of films in cinemas now carry an "In cinema" badge (release dates from Trakt, no account needed).
  A hero area at the top shows the focused title.
- **Your language.** Titles are shown in the app's language where Wikidata has a translation (`src/js/titles.js`; the
  IMDb ids of the titles on screen are sent there), and so are dates and episodes without a name of their own.
  A series made in the app's language goes by its own title (TVmaze), and its description and episode plots come from
  its tabii page where it has one (`src/js/platforms.js`).
- **Where to watch.** Title pages name the streaming services that have the title (TVmaze, Wikidata), with logos loaded
  from the services' own sites. They may not have it in every country.
- **A theme per profile.** Each profile keeps the theme picked in it.
- **Documentaries and Cartoons.** Cinemeta genre rows (popular and top rated films and series). With CosmiStream
  on your PC connected, rows from the free documentary (ihavenotv) and cartoon (SuperCartoons) sites come first;
  a series opens as a grid of its episodes.
- **Theater.** Plays, opera and ballet from theater channels (Shakespeare Network, National Theatre, OperaVision…),
  through CosmiStream on your PC.
- **Live TV.** Free channels by country from [iptv-org](https://github.com/iptv-org/iptv); pick the country with the
  Country button.
- **Calendar.** When the episodes of the series in your Library (and the ones you watch) air, a month at a time;
  an episode to come can go to your own calendar with a QR code, or all of them at once through CosmiStream on your PC.
- **Library.** Continue watching, and the titles you saved with *Add to Library* on their page (per profile).
- **Search.** Searches Cinemeta. You can type on the on-screen keyboard (including ç ğ ı ö ş ü), or press OK on
  the text field to use the TV's own keyboard.
- **Details.** Shows the backdrop, poster, description and cast. Series get a season picker and episodes.
- **Sources.** Lists streams from your Stremio add-ons. Torrentio and OpenSubtitles v3 are installed by default,
  and you can add or remove add-ons in Settings.
  - A language filter reads flags, language words and dub/sub tags, like the desktop app does.
  - Streams with a direct link play on the TV.
  - Torrent-only streams need CosmiStream on your PC (see below). Without it they are greyed out and marked
    *Needs CosmiStream on your network*.
- **Player.** Has play/pause, ±10 s seeking (←/→, or ⏪/⏩ for ±30 s), a progress bar, audio and subtitle
  track pickers where the TV exposes the tracks, and an on-screen Back (also under the spinner while a stream
  starts). Stremio add-on subtitles work too (`.srt` files are converted to WebVTT). Resume positions are saved.
  Near the end of an episode the **Up next** card offers the following one; it starts by itself from a similar source
  (Settings → Playback → *Auto-play Next Episode*).
- **Settings.** Pages like the other apps: **Interface** (language: English or Türkçe), **Themes** (palette and
  profile background), **Playback** (preferred audio and subtitle languages, picture), **Streaming** (CosmiStream
  on your PC), **Add-ons** and **About**.

### Using it with CosmiStream on your PC (LAN mode)

The desktop app can serve torrents, CloudStream plugins, Kodi add-ons, OK.ru and its other sources to the TV:

1. Start CosmiStream on your PC. The address and a 6-digit PIN are under **Settings → Streaming → TV app**, each
   with a *Copy* button.
2. On the TV, open **Settings → Streaming** and enter the PC's address and the PIN. The address can be
   `192.168.1.20` or `192.168.1.20:11475`; the port defaults to 11475. Text fields take a paste (Ctrl+V) too.

The PIN is used once, to pair (CPace): it is never sent, and what it agrees on is a strong key that both sides keep.
From then on every request and answer is encrypted and authenticated (ChaCha20-Poly1305, `src/js/crypto.js` and the
desktop's `TvCrypto.java`); the video stream itself is plain HTTP at an address only the paired TV is given.

The TV remembers the pairing and reconnects when the app starts. It also retries the last address that answered.
There is no mDNS discovery. After a new PIN on the PC, the TV asks to pair again. The TV app and the desktop app both
have to be 0.7.3 or later.

Once connected, the Sources list adds everything the PC finds. That can take up to about 45 s, so your add-on
rows show first and a spinner marks the wait. Rows for the same torrent are merged by info hash. Starting a
torrent can take a minute or so while metadata and the first pieces arrive; the player shows the PC's progress
(*Fetching torrent info from 12 peers…*) and waits up to 5 minutes. The PC streams one video at a time.

The PC also:

- **Converts audio the TV can't decode.** The TV app tells the PC which audio formats its player decodes. When a
  file's audio isn't one of them (DTS, TrueHD; Dolby Digital Plus in a PC browser), the PC's FFmpeg turns the
  audio into stereo AAC and copies the video as it is, served as HLS. Seeking then reaches only as far as the
  conversion has got.
- **Plays Theater and the free sites** (`/api/web/…`): it lists them and hands the TV a stream it can play
  (the site's own video through the PC, or YouTube's combined video + audio stream).
- **Relays live channels** for a player without built-in HLS (the app opened in a PC browser): most channel
  servers don't allow browsers (no CORS), so hls.js gets the stream through the PC instead.

**Testing in a PC browser.** `src/index.html` (or `dist/tizen/index.html`) runs in Chromium or Firefox; the arrow
keys, Enter and Esc work as the remote. A browser decodes fewer formats than a TV: HEVC (x265) sources are marked
*HEVC: can't play in this browser* when the browser has no HEVC decoder (Firefox), and Dolby Digital Plus / DTS
audio is converted by the PC as above.

### Remote control

| Key | Action |
| --- | --- |
| Arrows | Move the focus (gold ring) |
| OK / Enter | Select. On a text field, open the keyboard |
| Back (Tizen Return, webOS Back 461, Esc, Backspace) | Go back. Press twice on Home to exit |
| Play / Pause / Stop / ⏪ / ⏩ | Control the player. Tizen media keys are registered via `tizen.tvinputdevice` |

On webOS you can also point and click with the Magic Remote.

## Building

```sh
./build.sh               # dist/CosmiStream-<version>.wgt and dist/app.cosmistream.tv_<version>_all.ipk
SKIP_IPK=1 ./build.sh    # Tizen only
```

`build.sh` copies `src/` into `dist/tizen` and `dist/webos` and adds `tizen/config.xml` or
`webos/appinfo.json` and the icons. It then zips the unsigned `.wgt`. It builds the `.ipk` with
`npx @webos-tools/cli@3.2.6 ares-package` when Node.js is installed. The version comes from `package.json`,
and you can override it with `VERSION=x.y.z`.

For quick testing you can open `src/index.html` in a desktop browser. The arrow keys, Enter and Esc work like
the remote.

## Installing on a Samsung TV (Tizen)

**Option A: TizenBrew (no Samsung developer certificate)**

1. Install [TizenBrew](https://github.com/reisxd/TizenBrew) on the TV. Follow its README; this uses Developer
   Mode and a one-time install from a PC.
2. In TizenBrew's module manager, add the npm module **`cosmistream-tv`** and start it.
3. **Updates are automatic:** CI publishes each release to npm, and TizenBrew loads the newest published version
   when you start CosmiStream. (`tv-app/package.json` is the TizenBrew *app module* definition: `packageType:
   "app"`, `appPath: "src/index.html"`, plus the media keys to register.)
4. If your TizenBrew version can install `.wgt` files, you can install `dist/CosmiStream-<version>.wgt`
   directly instead. TizenBrew signs it for your TV. That copy doesn't update by itself; the app tells you when a
   new version exists.

**Option B: Tizen Studio / Tizen CLI with your own certificate**

1. Put the TV in Developer Mode: open *Apps*, type `12345` on the remote, turn Developer Mode on, and enter your
   PC's IP. Then restart the TV.
2. In Tizen Studio's Certificate Manager, create a **Samsung** certificate profile for your TV (for example
   `MyTV`).
3. Sign and install:

   ```sh
   tizen package -t wgt -s MyTV -- dist/tizen          # signs into dist/tizen/CosmiStream.wgt
   sdb connect <tv-ip>
   tizen install -n CosmiStream.wgt -- dist/tizen -t <device-name-from-"sdb devices">
   ```

   You can also re-sign the unsigned `.wgt` from `build.sh` with `tizen package -t wgt -s MyTV -- CosmiStream-<version>.wgt`.

## Installing on an LG TV (webOS)

**Option A: Homebrew Channel (rooted TVs), with updates**

1. In Homebrew Channel, open *Settings → Extra repositories* and add
   `https://github.com/BarisBayraktar/CosmiStream/releases/latest/download/webos-repo.json`
   (it always points at the newest release; CI writes it from the release's `.ipk`, with its SHA-256).
2. CosmiStream then shows up in Homebrew Channel's app list: install it there. New releases appear as an update in
   the same place, and the app also tells you when one exists.

You can also install one release by hand: copy `dist/app.cosmistream.tv_<version>_all.ipk` to the TV, or serve it
over HTTP, then install it from the Homebrew Channel (*Settings → Install from file / URL*), or over SSH with
`luna-send-pub -i 'luna://com.webos.appInstallService/dev/install' '{"id":"app.cosmistream.tv","ipkUrl":"/tmp/app.ipk","subscribe":true}'`.

**Option B: Developer Mode and `ares-install`**

1. Install the **Developer Mode** app from the LG Content Store and sign in with an LG developer account.
   Turn on *Dev Mode Status* and *Key Server*. The developer session expires; extend it in the app.
2. On the PC:

   ```sh
   npx -p @webos-tools/cli@3.2.6 ares-setup-device      # add the TV (IP, port 9922, user prisoner)
   npx -p @webos-tools/cli@3.2.6 ares-novacom --device tv --getkey   # passphrase is shown in the Dev Mode app
   npx -p @webos-tools/cli@3.2.6 ares-install --device tv dist/app.cosmistream.tv_<version>_all.ipk
   npx -p @webos-tools/cli@3.2.6 ares-launch --device tv app.cosmistream.tv
   ```

## Layout

```
tv-app/
  build.sh              packaging for both platforms
  package.json          version and TizenBrew module metadata
  tizen/config.xml      Tizen widget config (internet + tv.inputdevice privileges) and icon.png
  webos/appinfo.json    webOS app info, icon.png (80x80) and largeIcon.png (130x130)
  src/index.html        the app
  src/css/app.css       10-foot dark theme (CosmiStream gold)
  src/js/               core, i18n, store, languages, subtitles, platform keys, spatial nav, api, ui, app
  src/js/screens/       home, search, details, sources, player, settings
  src/vendor/hls.js/    hls.js 1.5.20 (Apache-2.0), unmodified
```

## License

The CosmiStream TV app is free software under the GNU GPL v3 or later, the same as the rest of CosmiStream. The
build copies `../LICENSE` into every package. hls.js is licensed under Apache-2.0; see `src/vendor/hls.js/LICENSE`.
The overall approach, one web codebase packaged for both TV platforms, follows NuvioWeb (GPL-3). No code was copied
from it.
