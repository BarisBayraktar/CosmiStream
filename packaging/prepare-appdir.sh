#!/bin/sh
set -eu
ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
APP="$ROOT/dist/CosmiStream.AppDir"
mkdir -p \
  "$APP/usr/bin" \
  "$APP/usr/lib" \
  "$APP/usr/share/applications" \
  "$APP/usr/share/icons/hicolor/256x256/apps" \
  "$APP/usr/share/icons/hicolor/512x512/apps"

if [ -d "$ROOT/core/build/libs" ]; then
  for jar in "$ROOT/core/build/libs"/*.jar; do
    [ -f "$jar" ] && cp "$jar" "$APP/usr/lib/"
  done
fi

cat > "$APP/usr/bin/cosmistream" <<'BIN'
#!/bin/sh
set -eu
HERE="$(dirname "$(dirname "$(dirname "$(readlink -f "$0")")")")"
exec java -cp "$HERE/usr/lib/*" app.cosmistream.CosmiStream "$@"
BIN
chmod +x "$APP/usr/bin/cosmistream"

cat > "$APP/AppRun" <<'RUN'
#!/bin/sh
set -eu
HERE="$(dirname "$(readlink -f "$0")")"
exec "$HERE/usr/bin/cosmistream" "$@"
RUN
chmod +x "$APP/AppRun"

cat > "$APP/cosmistream.desktop" <<'DESKTOP'
[Desktop Entry]
Type=Application
Name=CosmiStream
Exec=cosmistream
Icon=cosmistream
Categories=AudioVideo;Video;
Terminal=false
DESKTOP
cp "$APP/cosmistream.desktop" "$APP/usr/share/applications/cosmistream.desktop"

cp "$ROOT/packaging/icons/app.cosmistream.CosmiStream-256.png" "$APP/cosmistream.png"
cp "$ROOT/packaging/icons/app.cosmistream.CosmiStream-256.png" "$APP/usr/share/icons/hicolor/256x256/apps/cosmistream.png"
cp "$ROOT/packaging/icons/app.cosmistream.CosmiStream.png" "$APP/usr/share/icons/hicolor/512x512/apps/cosmistream.png"
