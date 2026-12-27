#!/usr/bin/env bash
# Takes the README's desktop screenshots with the test app (dist/test-desktop) and a fresh, empty profile, so no
# library, history or account of yours shows. KDE Plasma (Spectacle).
#
#   packaging/take-desktop-screenshots.sh
#
# For each screen: open it in CosmiStream, press Enter here, then click back into the CosmiStream window; Spectacle
# captures that window 3 seconds later. Type s and Enter to skip a screen. The PNGs go to docs/screenshots/desktop-raw/.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/docs/screenshots/desktop-raw"
APP="$ROOT/dist/test-desktop/run.sh"
[ -x "$APP" ] || { echo "No test app at $APP: build it first." >&2; exit 1; }
command -v spectacle >/dev/null || { echo "Spectacle isn't installed." >&2; exit 1; }
mkdir -p "$OUT"

DEMO="$(mktemp -d)"
trap 'kill "$PID" 2>/dev/null || true; rm -rf "$DEMO"' EXIT
# CosmiStream's own title bar (Settings → Interface → CosmiStream Title Bar), set before the first start.
mkdir -p "$DEMO/.config/cosmistream"
printf 'ui.appTitleBar=true\n' > "$DEMO/.config/cosmistream/playback.properties"
HOME="$DEMO" XDG_CONFIG_HOME="$DEMO/.config" XDG_DATA_HOME="$DEMO/.local/share" XDG_CACHE_HOME="$DEMO/.cache" \
  "$APP" >/dev/null 2>&1 &
PID=$!
echo "Starting CosmiStream with an empty profile… (make the window about 1600x1000)"
sleep 8

shots=(
  "home|Home (wait until the rows have loaded)"
  "details|a title's page (e.g. a series from Popular series)"
  "player|the player with its controls showing (play any free title, e.g. from Documentaries)"
  "live-tv|Live TV with a channel list (e.g. Categories → Documentary)"
  "settings-interface|Settings → Interface"
  "settings-subtitles|Settings → Audio & Subtitles, scrolled to Appearance"
  "settings-player|Settings → Player"
)
for s in "${shots[@]}"; do
  name="${s%%|*}"; what="${s#*|}"
  read -rp "Open $what, press Enter, then click the CosmiStream window (s = skip): " a
  [ "$a" = "s" ] && continue
  spectacle -b -n -a -d 3000 -o "$OUT/$name.png"
  sleep 4
  [ -f "$OUT/$name.png" ] && echo "  saved $name.png" || echo "  $name.png wasn't saved"
done
echo "Done: $OUT"
