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

## Watch together

`SyncplayProcessClient` launches an installed Syncplay client and keeps it optional.

## Android / Android TV

Android/TV retains the shared player, HDR, Intro Skip, and Next Episode contracts for a Media3 implementation; that native Android player integration is still in progress.
