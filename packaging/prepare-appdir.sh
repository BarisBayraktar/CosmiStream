#!/bin/sh
set -eu
ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
APP="$ROOT/dist/CosmiStream.AppDir"
mkdir -p \
  "$APP/usr/bin" \
  "$APP/usr/lib" \
  "$APP/usr/share/applications" \
  "$APP/usr/share/metainfo" \
  "$APP/usr/share/icons/hicolor/256x256/apps" \
  "$APP/usr/share/icons/hicolor/512x512/apps"

if [ -d "$ROOT/core/build/libs" ]; then
  for jar in "$ROOT/core/build/libs"/*.jar; do
    [ -f "$jar" ] && cp "$jar" "$APP/usr/lib/"
  done
fi

# Third-party desktop jars (libtorrent4j Java API + Linux native library)
for jar in "$ROOT/desktop/lib"/*.jar; do
  [ -f "$jar" ] && cp "$jar" "$APP/usr/lib/"
done

cat > "$APP/usr/bin/cosmistream" <<'BIN'
#!/bin/sh
set -eu
HERE="${APPDIR:-$(dirname "$(dirname "$(dirname "$(readlink -f "$0")")")")}"

JAVA_BIN=""
if [ -x "$HERE/usr/jre/bin/CosmiStream" ]; then
  # The bundled java under the app's name (a link), so task managers list the process as CosmiStream, not java.
  JAVA_BIN="$HERE/usr/jre/bin/CosmiStream"
elif [ -x "$HERE/usr/jre/bin/java" ]; then
  JAVA_BIN="$HERE/usr/jre/bin/java"
else
  # Prefer a Java 17+ runtime if host default java is older (e.g. Java 8)
  for cand in \
    "${JAVA_HOME:-}/bin/java" \
    /usr/lib/jvm/java-21-openjdk/bin/java \
    /usr/lib/jvm/java-17-openjdk/bin/java \
    /usr/lib/jvm/java-25-openjdk/bin/java \
    /usr/lib/jvm/java-27-openjdk/bin/java \
    /usr/lib/jvm/default-runtime/bin/java \
    "$(command -v java 2>/dev/null || true)"; do
    if [ -n "$cand" ] && [ -x "$cand" ]; then
      ver="$("$cand" -version 2>&1 | sed -n 's/.* version "\([0-9][0-9]*\).*/\1/p' | head -n 1)"
      if [ -n "$ver" ] && [ "$ver" -ge 17 ] 2>/dev/null; then
        JAVA_BIN="$cand"
        break
      fi
    fi
  done
fi

if [ -z "$JAVA_BIN" ]; then
  echo "CosmiStream requires Java 17 or newer, and no bundled JRE was found." >&2
  exit 1
fi

# --add-exports/--add-opens: EmbeddedMpv reads the X11 window id to embed mpv (--wid).
exec "$JAVA_BIN" \
  --add-exports=java.desktop/sun.awt=ALL-UNNAMED \
  --add-exports=java.desktop/sun.font=ALL-UNNAMED \
  --add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED \
  -Xms64m -Xmx2g -XX:+UseG1GC -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=30 -XX:G1PeriodicGCInterval=60000 \
  -Dawt.useSystemAAFontSettings=on \
  -Dswing.aatext=true \
  -cp "$HERE/usr/lib/*" \
  app.cosmistream.CosmiStream "$@"
BIN
chmod +x "$APP/usr/bin/cosmistream"
# A process is named after the file it was started from: java started as "CosmiStream" shows up as CosmiStream in
# task managers (the launcher still finds its runtime, which it locates through the real file).
if [ -x "$APP/usr/jre/bin/java" ]; then
  ln -sf java "$APP/usr/jre/bin/CosmiStream"
fi

cat > "$APP/AppRun" <<'RUN'
#!/bin/sh
set -eu
HERE="${APPDIR:-$(dirname "$(readlink -f "$0")")}"
export APPDIR="$HERE"
exec "$HERE/usr/bin/cosmistream" "$@"
RUN
chmod +x "$APP/AppRun"

rm -f "$APP/cosmistream.desktop" "$APP/cosmistream.png" \
  "$APP/usr/share/applications/cosmistream.desktop" \
  "$APP/usr/share/metainfo/cosmistream.appdata.xml"

cat > "$APP/app.cosmistream.CosmiStream.desktop" <<'DESKTOP'
[Desktop Entry]
Type=Application
Name=CosmiStream
Comment=Privacy-first media center
Exec=cosmistream %U
Icon=app.cosmistream.CosmiStream
Categories=AudioVideo;Video;Player;
MimeType=video/x-matroska;video/mp4;video/webm;video/x-msvideo;video/quicktime;audio/flac;audio/x-flac;x-scheme-handler/stremio;x-scheme-handler/magnet;x-scheme-handler/cosmistream;x-scheme-handler/cloudstreamrepo;
Terminal=false
StartupWMClass=app.cosmistream.CosmiStream
DESKTOP
cp "$APP/app.cosmistream.CosmiStream.desktop" "$APP/usr/share/applications/app.cosmistream.CosmiStream.desktop"
cp "$ROOT/packaging/metainfo/app.cosmistream.CosmiStream.appdata.xml" "$APP/usr/share/metainfo/app.cosmistream.CosmiStream.appdata.xml"

# The licence and what else is in here (the bundled Java carries its own texts in usr/jre/legal).
mkdir -p "$APP/usr/share/doc/cosmistream"
cp "$ROOT/LICENSE" "$ROOT/THIRD-PARTY-NOTICES.md" "$APP/usr/share/doc/cosmistream/"

cp "$ROOT/packaging/icons/app.cosmistream.CosmiStream-256.png" "$APP/app.cosmistream.CosmiStream.png"
cp "$ROOT/packaging/icons/app.cosmistream.CosmiStream-256.png" "$APP/.DirIcon"
cp "$ROOT/packaging/icons/app.cosmistream.CosmiStream-256.png" "$APP/usr/share/icons/hicolor/256x256/apps/app.cosmistream.CosmiStream.png"
cp "$ROOT/packaging/icons/app.cosmistream.CosmiStream.png" "$APP/usr/share/icons/hicolor/512x512/apps/app.cosmistream.CosmiStream.png"
