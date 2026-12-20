#!/bin/sh
set -eu
ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
TOOL="${APPIMAGETOOL:-appimagetool}"
command -v "$TOOL" >/dev/null 2>&1 || { echo "appimagetool not found; set APPIMAGETOOL=/path/to/appimagetool" >&2; exit 1; }
APPIMAGE_EXTRACT_AND_RUN=1 ARCH=x86_64 "$TOOL" "$ROOT/dist/CosmiStream.AppDir" "$ROOT/dist/CosmiStream-x86_64.AppImage"
