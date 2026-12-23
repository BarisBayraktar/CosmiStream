#!/bin/sh
# Build dist/CosmiStream-x86_64.AppImage from dist/CosmiStream.AppDir.
#   APPIMAGETOOL=/path/to/appimagetool   appimagetool binary (default: appimagetool on PATH)
#   APPIMAGE_RUNTIME=/path/to/runtime    pinned type2 runtime; without it appimagetool downloads the
#                                        "continuous" runtime at build time (unpinned, unverified)
set -eu
ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
TOOL="${APPIMAGETOOL:-appimagetool}"
command -v "$TOOL" >/dev/null 2>&1 || { echo "appimagetool not found; set APPIMAGETOOL=/path/to/appimagetool" >&2; exit 1; }
if [ -n "${APPIMAGE_RUNTIME:-}" ]; then
  [ -f "$APPIMAGE_RUNTIME" ] || { echo "APPIMAGE_RUNTIME does not exist: $APPIMAGE_RUNTIME" >&2; exit 1; }
  set -- --runtime-file "$APPIMAGE_RUNTIME"
else
  echo "warning: APPIMAGE_RUNTIME not set; appimagetool will download an unpinned runtime" >&2
  set --
fi
APPIMAGE_EXTRACT_AND_RUN=1 ARCH=x86_64 "$TOOL" "$@" "$ROOT/dist/CosmiStream.AppDir" "$ROOT/dist/CosmiStream-x86_64.AppImage"
