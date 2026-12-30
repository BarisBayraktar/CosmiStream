#!/usr/bin/env bash
# CosmiStream TV - builds the Samsung Tizen (.wgt, unsigned) and LG webOS (.ipk) packages from src/.
#
#   ./build.sh                 # both
#   SKIP_IPK=1 ./build.sh      # Tizen only (no Node.js / network needed)
#   VERSION=0.6.1 ./build.sh   # override the version (default: ../VERSION, else package.json)
#
# Output in dist/:
#   dist/tizen/                    the Tizen widget tree (config.xml, icon.png, app)
#   dist/webos/                    the webOS app tree (appinfo.json, icons, app)
#   dist/CosmiStream-<v>.wgt       unsigned widget: sign it with your own certificate (Tizen CLI) or install
#                                  it through TizenBrew
#   dist/app.cosmistream.tv_<v>_all.ipk   webOS package (built with @webos-tools/cli when npx is available)
#
# GPL-3.0-or-later.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$HERE"

# Pinned webOS CLI (ares-package) version.
WEBOS_CLI_VERSION="3.2.6"

if [ -z "${VERSION:-}" ] && [ -f ../VERSION ]; then
  # Same version as the rest of CosmiStream (the repository's VERSION file).
  VERSION="$(tr -d '[:space:]' < ../VERSION)"
fi
if [ -z "${VERSION:-}" ]; then
  VERSION="$(sed -n 's/^[[:space:]]*"version":[[:space:]]*"\([^"]*\)".*/\1/p' package.json | head -n1)"
fi
if ! printf '%s' "$VERSION" | grep -Eq '^[0-9]+\.[0-9]+\.[0-9]+$'; then
  echo "build.sh: bad version '$VERSION' (want x.y.z)" >&2
  exit 1
fi
echo "CosmiStream TV $VERSION"

DIST="$HERE/dist"
rm -rf "$DIST"
mkdir -p "$DIST/tizen" "$DIST/webos"

copy_app() {
  local out="$1"
  cp -R src/. "$out/"
  # The GPL text travels with every package.
  if [ -f "$HERE/../LICENSE" ]; then cp "$HERE/../LICENSE" "$out/LICENSE"; fi
  if [ -f "$HERE/../THIRD-PARTY-NOTICES.md" ]; then cp "$HERE/../THIRD-PARTY-NOTICES.md" "$out/"; fi
  # Stamp the version shown in Settings -> About.
  sed -i.bak "s/^CS\.VERSION = '[^']*';/CS.VERSION = '$VERSION';/" "$out/js/core.js" && rm -f "$out/js/core.js.bak"
}

# ---- Tizen ------------------------------------------------------------------------------------------------
copy_app "$DIST/tizen"
sed "s/version=\"[0-9.]*\" viewmodes/version=\"$VERSION\" viewmodes/" tizen/config.xml > "$DIST/tizen/config.xml"
cp tizen/icon.png "$DIST/tizen/icon.png"
# Samsung's TV APIs (webapis: HDR support, screen saver) exist only once the firmware's webapis.js is loaded; the
# shared index.html can't reference it ($WEBAPIS only resolves on a Samsung TV), so the Tizen copy gets it here.
sed -i.bak 's#^\(  <script src="vendor/hls.js/hls.min.js"></script>\)#  <script src="$WEBAPIS/webapis/webapis.js"></script>\n\1#' "$DIST/tizen/index.html" \
  && rm -f "$DIST/tizen/index.html.bak"
grep -q 'webapis/webapis.js' "$DIST/tizen/index.html" || { echo "build.sh: webapis.js not added to the Tizen index.html" >&2; exit 1; }

WGT="$DIST/CosmiStream-$VERSION.wgt"
if ! command -v zip >/dev/null 2>&1; then
  echo "build.sh: 'zip' is required for the .wgt" >&2
  exit 1
fi
( cd "$DIST/tizen" && zip -q -r -X "$WGT" . -x '.*' )
echo "  Tizen:  $WGT (unsigned)"

# ---- webOS ------------------------------------------------------------------------------------------------
copy_app "$DIST/webos"
sed "s/\"version\": \"[0-9.]*\"/\"version\": \"$VERSION\"/" webos/appinfo.json > "$DIST/webos/appinfo.json"
cp webos/icon.png webos/largeIcon.png "$DIST/webos/"

if [ -n "${SKIP_IPK:-}" ]; then
  echo "  webOS:  skipped (SKIP_IPK set); app tree in $DIST/webos"
elif command -v npx >/dev/null 2>&1; then
  if npx --yes -p "@webos-tools/cli@$WEBOS_CLI_VERSION" ares-package --outdir "$DIST" "$DIST/webos"; then
    IPK="$(ls "$DIST"/*.ipk 2>/dev/null | head -n1 || true)"
    echo "  webOS:  ${IPK:-(no .ipk produced)}"
  else
    echo "  webOS:  ares-package failed; app tree left in $DIST/webos" >&2
    [ -n "${REQUIRE_IPK:-}" ] && exit 1
  fi
else
  echo "  webOS:  npx not found, .ipk not built; app tree in $DIST/webos" >&2
  [ -n "${REQUIRE_IPK:-}" ] && exit 1
fi
exit 0
