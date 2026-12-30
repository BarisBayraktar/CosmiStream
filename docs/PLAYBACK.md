# Playback pipeline

CosmiStream 0.1.0-alpha routes resolved media through a common player boundary.

## GNU/Linux mpv backend

`MpvIpcPlayer` controls mpv over a private per-process Unix domain socket (`$XDG_RUNTIME_DIR/cosmistream/`), using `gpu-next`, `hwdec=auto-safe`, HDR colorspace hints, chapter queries, and OSD messages.

## Intro Skip & Next Episode (Nuvio-style)

- **Skip segments** (`app.cosmistream.playback.SkipSegments.kt`): supports `RECAP`, `INTRO`, `CREDITS`, and `PREVIEW` segments with per-type `PROMPT`, `AUTO_SKIP`, or `OFF` preferences.
- **Sources**: `IntroDbSkipProvider` fetches timestamps from an IntroDB-compatible API, while `ChapterSkipExtractor` provides an offline fallback from embedded MKV/MP4 chapter markers. `CompositeSkipSegmentProvider` merges sources and isolates failures.
- **Up Next / Next Episode** (`app.cosmistream.playback.NextEpisode.kt`): `NextEpisodeController` activates when credits begin (if known) or near the end of an episode (default 92% progress or 90s remaining), runs a configurable countdown (default 10s), supports `playNow()` and `cancel()`, and signals `shouldPrefetch` ahead of transition so the next episode's stream can be pre-resolved.
- **Coordination**: `PlaybackAutomationCoordinator` drives both controllers together against `Player` and hides redundant "Skip Credits" prompts when the Up Next card is active.

## HDR negotiation

HDR model: SDR, HDR10, HDR10+, HLG and Dolby Vision. `HdrNegotiator` supports `AUTO`, `PASSTHROUGH`, `TONE_MAP`, and `FORCE_SDR` policies, selecting native output where supported, HDR10 fallback for DV/HDR10+, or SDR tone mapping. Actual HDR signaling remains dependent on mpv/libplacebo, GPU driver, compositor/session and display capabilities.

## Audio

- **Desktop (mpv):** every format is decoded to PCM. With *Surround sound* on (default) mpv uses `--audio-channels=auto-safe`, so 5.1 / 7.1 play as such when the output supports them; off, `stereo`.
- **Passthrough** (desktop mpv, off by default): Settings → Player → *Audio passthrough (bitstream)* passes the chosen formats (Dolby Digital, Dolby Digital Plus, DTS, DTS-HD, TrueHD) undecoded with `--audio-spdif`. The receiver must support them, and on Linux the PipeWire / PulseAudio output must have them enabled. Volume doesn't apply. At other speeds than 1× the player decodes instead, and goes back at 1×.
- **VLC engine:** VLC's own channel and passthrough settings apply; the two options above are mpv's.
- **TV app (Samsung / LG), torrents and direct links:** the app sends what it decodes and the preferred audio language. CosmiStream on the computer reads the file's tracks: in that language it takes one the TV decodes, else converts the one with the most channels (surround becomes 5.1 AC-3, else E-AC-3, else AAC, whichever the TV decodes; mono / stereo become AAC). The video is copied; the result is HLS. A file whose own first track is already right is passed on unchanged. So is an MP4 / MKV whose wanted track the TV decodes, when its player can switch tracks: the app turns that track on, and asks for a repackaged stream (once) if that doesn't take. A repackaged stream carries the other tracks the TV decodes as alternate HLS renditions. Playlist (HLS / DASH) sources, live channels and the web sites are not examined, and a direct link that can't be read within 2.5 s plays unchecked.
- **FLAC:** local `.flac` files open like videos (Ctrl+O, drop, a folder that holds no video), up to the file's own rate and channels; Jellyfin music is streamed as the original file. A TV that decodes FLAC gets FLAC soundtracks untouched, else they are converted as above (at 48 kHz at most). A Chromecast takes FLAC up to 96 kHz.
- **Casting to a Chromecast:** a file with no track in AAC, MP3, Opus, Vorbis, FLAC, AC-3 or E-AC-3 is not cast, and a message says so. AC-3 / E-AC-3 still depend on the device and what it is connected to.
- **Jellyfin transcodes:** AAC, MP3, AC-3 or E-AC-3 up to 6 channels.

## Watch together

`SyncplayProcessClient` launches an installed Syncplay client and keeps it optional.

## Android / Android TV

Android/TV retains the shared player, HDR, Intro Skip, and Next Episode contracts for a Media3 implementation; that native Android player integration is still in progress.
