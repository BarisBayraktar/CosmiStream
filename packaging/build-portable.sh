#!/bin/sh
# Builds the portable Unix package (FreeBSD, OpenBSD, NetBSD, DragonFly BSD, GNU/Hurd, and any GNU/Linux):
#   dist/CosmiStream-<version>-unix-portable.tar.gz
# It runs on the system's Java 17+ and mpv (installed with the OS package manager) instead of a bundled runtime.
# Torrent natives: GNU/Linux x86_64 (upstream libtorrent4j) plus the FreeBSD / GNU/Hurd jars in desktop/lib when
# present (built by .github/workflows/natives.yml).
#
# LIBRE=1 builds CosmiStream Libre instead (dist/CosmiStream-Libre-<version>-portable.tar.gz) for free system
# distributions on GNU/Linux-libre (Trisquel, Parabola, PureOS…) and GNU/Hurd: the launcher starts the FSDG edition
# (see desktop/src/main/java/app/cosmistream/Libre.java). GNU Guix users build it from source with guix.scm instead.
#
# JRE=<jlink image> LT4J_JAR=<native jar> builds the GNU/Linux ARM64 package instead
# (dist/CosmiStream-<version>-linux-arm64.tar.gz): the same layout with its own Java in jre/ and the ARM64 torrent
# native. It is a tarball and not CosmiStream-arm64.AppImage because CosmiStream up to 0.7.2 updates to the first
# *.AppImage / *.flatpak of a release whatever its CPU: an ARM one would replace x86_64 installs.
#
# Input: dist/desktop-jars/ (cosmistream-desktop.jar, core jar), desktop/lib/*.jar.
set -eu
ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
VERSION="$(tr -d '[:space:]' < "$ROOT/VERSION")"
LIBRE="${LIBRE:-0}"
JRE="${JRE:-}"
if [ "$LIBRE" = 1 ]; then NAME="CosmiStream-Libre-$VERSION"; else NAME="CosmiStream-$VERSION"; fi
WORK="$ROOT/build/portable/$NAME"
rm -rf "$ROOT/build/portable"
mkdir -p "$WORK/lib" "$WORK/bin" "$WORK/share/applications" "$WORK/share/icons/hicolor/512x512/apps"

cp "$ROOT"/dist/desktop-jars/*.jar "$WORK/lib/"
if [ -n "$JRE" ]; then
  cp "$ROOT/desktop/lib/libtorrent4j-2.1.0-35.jar" "${LT4J_JAR:?set LT4J_JAR}" "$WORK/lib/"
  cp -R "$JRE" "$WORK/jre"
  ln -sf java "$WORK/jre/bin/CosmiStream" # the process shows up as CosmiStream in task managers
else
  for jar in "$ROOT"/desktop/lib/*.jar; do cp "$jar" "$WORK/lib/"; done
fi
cp "$ROOT/packaging/icons/app.cosmistream.CosmiStream.png" "$WORK/share/icons/hicolor/512x512/apps/"
cp "$ROOT/LICENSE" "$ROOT/THIRD-PARTY-NOTICES.md" "$WORK/"
# The CosmiStream web app (the Samsung / LG TV app, which also runs in a desktop browser): used where no Java 17 runtime
# exists, e.g. GNU/Hurd, whose Debian port has no OpenJDK but does have Firefox.
cp -R "$ROOT/tv-app/src" "$WORK/share/cosmistream-web"

cat > "$WORK/bin/cosmistream" <<'BIN'
#!/bin/sh
# CosmiStream launcher: finds Java 17+ (JAVA_HOME, the BSD / Debian GNU/Hurd JDK folders, or PATH).
set -eu
self="$0"
while [ -h "$self" ]; do
  link="$(ls -ld "$self" | sed 's/.* -> //')"
  case "$link" in /*) self="$link" ;; *) self="$(dirname "$self")/$link" ;; esac
done
HERE="$(CDPATH= cd -- "$(dirname -- "$self")/.." && pwd)"

JAVA_BIN=""
for cand in \
  "$HERE/jre/bin/CosmiStream" \
  "${JAVA_HOME:-}/bin/java" \
  /usr/local/openjdk21/bin/java /usr/local/openjdk17/bin/java /usr/local/openjdk25/bin/java \
  /usr/local/jdk-21/bin/java /usr/local/jdk-17/bin/java \
  /usr/pkg/java/openjdk21/bin/java /usr/pkg/java/openjdk17/bin/java \
  /usr/lib/jvm/java-21-openjdk*/bin/java /usr/lib/jvm/java-17-openjdk*/bin/java /usr/lib/jvm/java-25-openjdk*/bin/java \
  /usr/lib/jvm/default-runtime/bin/java \
  "$(command -v java 2>/dev/null || true)"; do
  if [ -n "$cand" ] && [ -x "$cand" ]; then
    ver="$("$cand" -version 2>&1 | head -n 1 | sed -n 's/.*"\([0-9][0-9]*\).*/\1/p')"
    if [ -n "$ver" ] && [ "$ver" -ge 17 ] 2>/dev/null; then JAVA_BIN="$cand"; break; fi
  fi
done
# --web, or no Java 17 at all (GNU/Hurd has no OpenJDK port yet): open the CosmiStream web app in a browser instead.
# It browses catalogs and plays add-on / direct streams itself; torrents and plugins come from CosmiStream on
# another computer (Settings → Streaming → TV app there, then Settings → CosmiStream on your network here).
open_web() {
  page="$HERE/share/cosmistream-web/index.html"
  [ -f "$page" ] || return 1
  for b in firefox firefox-esr icecat librewolf chromium; do
    if command -v "$b" >/dev/null 2>&1; then exec "$b" --new-window "file://$page"; fi
  done
  command -v xdg-open >/dev/null 2>&1 && exec xdg-open "file://$page"
  return 1
}
if [ "${1:-}" = "--web" ]; then
  open_web || { echo "No web browser found (install Firefox)." >&2; exit 1; }
fi
if [ -z "$JAVA_BIN" ]; then
  if open_web; then exit 0; fi
  echo "CosmiStream needs Java 17 or newer:" >&2
  echo "  FreeBSD: pkg install openjdk17    OpenBSD: pkg_add jdk    NetBSD: pkgin install openjdk17" >&2
  echo "  GNU/Hurd (Debian): apt install openjdk-17-jre" >&2
  exit 1
fi

# --add-exports/--add-opens: EmbeddedMpv reads the X11 window id to embed mpv (--wid).
exec "$JAVA_BIN" \
  --add-exports=java.desktop/sun.awt=ALL-UNNAMED \
  --add-exports=java.desktop/sun.font=ALL-UNNAMED \
  --add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED \
  -Dcosmistream.libre=@LIBRE@ \
  -Dcosmistream.home="$HERE" \
  -Xms64m -Xmx2g -XX:+UseG1GC -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=30 -XX:G1PeriodicGCInterval=60000 \
  -Dawt.useSystemAAFontSettings=on \
  -Dswing.aatext=true \
  -cp "$HERE/lib/*" \
  app.cosmistream.CosmiStream "$@"
BIN
if [ "$LIBRE" = 1 ]; then sed -i.bak 's/@LIBRE@/true/' "$WORK/bin/cosmistream"; else sed -i.bak 's/@LIBRE@/false/' "$WORK/bin/cosmistream"; fi
rm -f "$WORK/bin/cosmistream.bak"
chmod +x "$WORK/bin/cosmistream"

cat > "$WORK/share/applications/app.cosmistream.CosmiStream.desktop" <<'DESK'
[Desktop Entry]
Type=Application
Name=CosmiStream
Comment=Movies, series, live TV and more
Exec=cosmistream %U
Icon=app.cosmistream.CosmiStream
Categories=AudioVideo;Video;Player;
MimeType=x-scheme-handler/stremio;x-scheme-handler/cloudstreamrepo;
StartupWMClass=app.cosmistream.CosmiStream
DESK

cat > "$WORK/install.sh" <<'INST'
#!/bin/sh
# Installs CosmiStream into PREFIX (default ~/.local; use PREFIX=/usr/local as root for all users).
set -eu
HERE="$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)"
PREFIX="${PREFIX:-$HOME/.local}"
DEST="$PREFIX/lib/cosmistream"
rm -rf "$DEST"
mkdir -p "$DEST" "$PREFIX/bin" "$PREFIX/share/applications" "$PREFIX/share/icons/hicolor/512x512/apps"
cp -R "$HERE/lib" "$HERE/bin" "$HERE/LICENSE" "$HERE/THIRD-PARTY-NOTICES.md" "$DEST/"
if [ -d "$HERE/jre" ]; then cp -R "$HERE/jre" "$DEST/"; fi
# The web app: what the launcher opens on a system without Java 17.
if [ -d "$HERE/share/cosmistream-web" ]; then
  mkdir -p "$DEST/share"
  cp -R "$HERE/share/cosmistream-web" "$DEST/share/"
fi
ln -sf "$DEST/bin/cosmistream" "$PREFIX/bin/cosmistream"
cp "$HERE/share/applications/app.cosmistream.CosmiStream.desktop" "$PREFIX/share/applications/"
cp "$HERE/share/icons/hicolor/512x512/apps/app.cosmistream.CosmiStream.png" "$PREFIX/share/icons/hicolor/512x512/apps/"
command -v update-desktop-database >/dev/null 2>&1 && update-desktop-database "$PREFIX/share/applications" || true
echo "Installed. Run: $PREFIX/bin/cosmistream"
INST
chmod +x "$WORK/install.sh"

cat > "$WORK/README.txt" <<'TXT'
CosmiStream portable package for FreeBSD, OpenBSD, NetBSD, DragonFly BSD, GNU/Hurd and GNU/Linux.

Needs Java 17+ and mpv from your package manager:
  FreeBSD / DragonFly:  pkg install openjdk17 mpv yt-dlp
  OpenBSD:              pkg_add jdk mpv yt-dlp
  NetBSD:               pkgin install openjdk17 mpv yt-dlp
  GNU/Hurd (Debian):    apt install openjdk-17-jre mpv yt-dlp

Run without installing:  ./bin/cosmistream
Install for your user:   ./install.sh              (into ~/.local)
Install for everyone:    PREFIX=/usr/local ./install.sh   (as root)

Torrent streaming works on GNU/Linux x86_64 and FreeBSD x86_64. On OpenBSD, NetBSD and DragonFly BSD everything
else works, but torrent sources can't play.

GNU/Hurd: there's no OpenJDK for the Hurd yet, so ./bin/cosmistream opens the CosmiStream web app in Firefox
instead (apt install firefox-esr mpv). It browses catalogs and plays add-on and direct streams by itself. For
torrents and CloudStream / Kodi plugins, run CosmiStream on another computer, turn on Settings → Streaming → TV app
there, and enter its address and PIN under Settings → CosmiStream on your network in the web app.
Any system can open the web app with:  ./bin/cosmistream --web
TXT

if [ "$LIBRE" = 1 ]; then
  sed -i.bak 's/^Name=CosmiStream$/Name=CosmiStream Libre/' "$WORK/share/applications/app.cosmistream.CosmiStream.desktop"
  # No CloudStream plugins in Libre, so it doesn't claim their links.
  sed -i.bak 's|x-scheme-handler/cloudstreamrepo;||' "$WORK/share/applications/app.cosmistream.CosmiStream.desktop"
  rm -f "$WORK/share/applications/app.cosmistream.CosmiStream.desktop.bak"
  cat >> "$WORK/README.txt" <<'TXT'

CosmiStream Libre follows the GNU Free System Distribution Guidelines: it never offers or installs nonfree
software (no CloudStream or Kodi plugin repositories, no UMedia, no Chrome / Edge / Vivaldi, no self-updater).
Everything here is free software: CosmiStream (GPL-3.0-or-later), libtorrent4j (MIT) with libtorrent (BSD-3).
Source code: https://codefloe.com/BarisBayraktar/CosmiStream and https://github.com/aldenml/libtorrent4j
TXT
  OUTFILE="$ROOT/dist/$NAME-portable.tar.gz"
elif [ -n "$JRE" ]; then
  cat > "$WORK/README.txt" <<'TXT'
CosmiStream for GNU/Linux on ARM64 (aarch64). Java is included; install mpv from your package manager:
  Debian / Ubuntu / Raspberry Pi OS:  sudo apt install mpv
  Fedora / Asahi:                     sudo dnf install mpv
  Arch Linux ARM:                     sudo pacman -S mpv

Run without installing:  ./bin/cosmistream
Install for your user:   ./install.sh              (into ~/.local)
Install for everyone:    PREFIX=/usr/local ./install.sh   (as root)

Needs glibc 2.35 or newer (Ubuntu 22.04, Debian 12, Fedora 36 and later).
TXT
  OUTFILE="$ROOT/dist/$NAME-linux-arm64.tar.gz"
else
  OUTFILE="$ROOT/dist/$NAME-unix-portable.tar.gz"
fi
(cd "$ROOT/build/portable" && tar -czf "$OUTFILE" "$NAME")
ls -la "$OUTFILE"
