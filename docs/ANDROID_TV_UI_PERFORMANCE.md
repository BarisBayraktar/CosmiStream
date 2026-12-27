# Android TV UI performance profiles

CosmiStream TV has two UI rendering profiles. They do not change video resolution or HDR output; playback uses separate `SurfaceView` surfaces.

- **Smooth**: intended for weak TV-box GPUs such as Allwinner H618/H616 and Mali-G31-class Amlogic parts. Artwork uses the existing RGB_565 / 800 px loader path, billboard scrims are flattened, timed billboard rotation/cross-fades are disabled, focus-driven billboard changes wait for D-pad settling, and focus cards do not use `translationZ`.
- **Quality**: retains higher-resolution artwork and richer billboard motion for stronger TVs.
- **Auto**: selects Smooth for known weak SoCs, 32-bit-only devices, low-RAM devices and devices under 3 GB of memory; other devices use Quality. Users can override this under Settings -> Interface -> TV rendering.

The selected/effective profile is written to the app log with the `CosmiFrames` tag at startup. This makes device reports self-describing.

We intentionally do **not** force the Android display/window to 1080p. Android's public Activity APIs do not provide a safe way to lower only the Views UI surface while guaranteeing native-resolution video/HDR on the independent player SurfaceView. Display-mode changes can affect playback too.
