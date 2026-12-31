#!/usr/bin/env bash
# Builds the Windows (portable .zip + .msi + .exe installers) or macOS (.dmg) desktop app with jpackage.
#
# Input: dist/desktop-jars/ holding cosmistream-desktop.jar, the core jar and libtorrent4j-2.1.0-35.jar (built by the
# Linux CI job). Pinned downloads (SHA-256 checked): the libtorrent4j native jar for this OS, and on Windows mpv +
# yt-dlp, on macOS yt-dlp (mpv comes from Homebrew / MacPorts there).
#
# Usage: packaging/build-jpackage.sh windows|macos
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OS="${1:?windows or macos}"
VERSION="$(tr -d '[:space:]' < "$ROOT/VERSION")"
WORK="$ROOT/build/jpackage-$OS"
INPUT="$WORK/input"
OUT="$ROOT/dist"
rm -rf "$WORK"
mkdir -p "$INPUT/bin" "$OUT"

sha256() { if command -v sha256sum >/dev/null; then sha256sum "$1" | cut -d' ' -f1; else shasum -a 256 "$1" | cut -d' ' -f1; fi; }
fetch() { # url sha256 dest
  curl -fsSL --retry 3 -o "$3" "$1"
  local got; got="$(sha256 "$3")"
  if [ "$got" != "$2" ]; then echo "SHA-256 mismatch for $1: $got" >&2; exit 1; fi
}

cp "$ROOT"/dist/desktop-jars/*.jar "$INPUT/"
cp "$ROOT/LICENSE" "$ROOT/THIRD-PARTY-NOTICES.md" "$INPUT/" # next to the jars, in every package

LT4J=https://repo1.maven.org/maven2/org/libtorrent4j
MPV_WIN_URL=https://github.com/shinchiro/mpv-winbuild-cmake/releases/download/20261210/mpv-x86_64-20261210-git-afd386480c.7z
MPV_WIN_SHA=f91b579ecbbf620c7dcd4de100e5a79589fb5ea224e9d2e95c78c792d5eea63a
MPV_WIN_ARM_URL=https://github.com/shinchiro/mpv-winbuild-cmake/releases/download/20261210/mpv-aarch64-20261210-git-afd386480c.7z
MPV_WIN_ARM_SHA=203edeadd55bc82ccf2ef4cd64ce9030d80d2811eb1b7ca50386e5951db70ddd
YTDLP_BASE=https://github.com/yt-dlp/yt-dlp/releases/download/2026.12.12

case "$OS" in
  windows)
    # For the CPU of the JDK that builds it (jlink and jpackage bundle that JDK).
    YTDLP_EXE=yt-dlp.exe YTDLP_SHA=4ecf269cf8d492df9a1e5c8b52658a2b531bb18cb7739045229707fa3d8c76b6
    case "$(java -XshowSettings:properties -version 2>&1 | sed -n 's/.*os\.arch = //p' | tr -d '[:space:]')" in
      aarch64)
        WIN_ARCH=arm64 MPV_WIN_URL="$MPV_WIN_ARM_URL" MPV_WIN_SHA="$MPV_WIN_ARM_SHA"
        YTDLP_EXE=yt-dlp_arm64.exe YTDLP_SHA=3d672ebda85418e572033f6239c9f93f1c93b0db4f85460a84e62333e3e2a229 ;;
      *) WIN_ARCH=x86_64 ;;
    esac
    # libtorrent4j has no Windows ARM64 native: that build has no torrent streaming (the x86_64 one does, emulated).
    [ "$WIN_ARCH" = arm64 ] || fetch "$LT4J/libtorrent4j-windows/2.1.0-35/libtorrent4j-windows-2.1.0-35.jar" \
      91f0c5d9bd392217ff4dbf54cc389d2d6d823f250bc3d7417ea45ace0b1008cf "$INPUT/libtorrent4j-windows-2.1.0-35.jar"
    fetch "$MPV_WIN_URL" "$MPV_WIN_SHA" "$WORK/mpv.7z"
    7z x -y -o"$WORK/mpv" "$WORK/mpv.7z" >/dev/null
    cp "$WORK/mpv/mpv.exe" "$INPUT/bin/"
    [ -f "$WORK/mpv/d3dcompiler_43.dll" ] && cp "$WORK/mpv/d3dcompiler_43.dll" "$INPUT/bin/" || true
    # mpv.exe imports vulkan-1.dll, which only GPU drivers install; without it mpv can't start (exit -1073741515).
    # CI unpacks Khronos' loader into dist/windows-bin (see build.yml); a machine with GPU drivers works without it.
    if [ -f "$ROOT/dist/windows-bin/vulkan-1.dll" ]; then
      cp "$ROOT/dist/windows-bin/vulkan-1.dll" "$ROOT/dist/windows-bin/vulkan-1.LICENSE.txt" "$INPUT/bin/"
    else
      echo "::warning::dist/windows-bin/vulkan-1.dll missing: mpv will only start where GPU drivers installed it"
    fi
    fetch "$YTDLP_BASE/$YTDLP_EXE" "$YTDLP_SHA" "$INPUT/bin/yt-dlp.exe"
    # The AppContainer launcher for add-ons and plugins, built with the C# compiler that is part of Windows.
    for d in FrameworkArm64 Framework64; do
      CSC="$(cygpath -u "${SYSTEMROOT:-C:\\Windows}")/Microsoft.NET/$d/v4.0.30319/csc.exe"
      [ -x "$CSC" ] && break
    done
    MSYS2_ARG_CONV_EXCL='*' "$CSC" /nologo /target:winexe /platform:anycpu /optimize+ \
      "/out:$(cygpath -w "$INPUT/bin/cosmi-sandbox.exe")" "$(cygpath -w "$ROOT/packaging/windows/cosmi-sandbox.cs")"
    test -f "$INPUT/bin/cosmi-sandbox.exe"
    ICON="$ROOT/packaging/icons/cosmistream.ico"
    PEER_OPENS="--add-opens=java.desktop/sun.awt.windows=ALL-UNNAMED"
    ;;
  macos)
    # The .dmg is for the build machine's CPU (jlink bundles that JDK): arm64 on Apple Silicon, x86_64 on Intel.
    case "$(uname -m)" in x86_64) MAC_ARCH=x86_64 ;; *) MAC_ARCH=arm64 ;; esac
    # Upstream's native jar is Apple Silicon (arm64) only. The Intel native is built from source in CI
    # (build.yml, packaging/natives/) and arrives as dist/desktop-jars/libtorrent4j-macos-x86_64-2.1.0-35.jar.
    fetch "$LT4J/libtorrent4j-macos/2.1.0-35/libtorrent4j-macos-2.1.0-35.jar" \
      466648ec0d445b145ca82213e5f8ce06f00fded055e7a7a16b364a31d3d925bf "$INPUT/libtorrent4j-macos-2.1.0-35.jar"
    fetch "$YTDLP_BASE/yt-dlp_macos" 1f5896e8d8f6a29c97ce1b9831923284cbe852d086a52b9d7286065e5bbed619 "$INPUT/bin/yt-dlp"
    chmod +x "$INPUT/bin/yt-dlp"
    ICON="$ROOT/packaging/icons/cosmistream.icns"
    PEER_OPENS="--add-opens=java.desktop/sun.lwawt.macosx=ALL-UNNAMED"
    ;;
  *) echo "unknown OS $OS" >&2; exit 2 ;;
esac

# The other jars (libtorrent4j API + this OS's native, the core jar) go on the main jar's Class-Path, so the class
# path doesn't depend on how this jpackage version writes its launcher .cfg.
(
  cd "$INPUT"
  cp_line="Class-Path:"
  for j in *.jar; do [ "$j" = cosmistream-desktop.jar ] || cp_line="$cp_line $j"; done
  printf '%s\n' "$cp_line" > "$WORK/manifest-add.txt"
  jar --update --file cosmistream-desktop.jar --manifest "$WORK/manifest-add.txt"
)
# Show the result with the JDK's own jar tool (Git Bash on the Windows runners has no unzip).
mkdir -p "$WORK/manifest-check"
(cd "$WORK/manifest-check" && jar --extract --file "$INPUT/cosmistream-desktop.jar" META-INF/MANIFEST.MF \
  && cat META-INF/MANIFEST.MF)

jlink \
  --add-modules java.base,java.desktop,java.net.http,java.xml,java.logging,jdk.crypto.ec,jdk.charsets,jdk.unsupported,java.management,jdk.management,java.scripting,java.sql,java.naming,jdk.dynalink,jdk.localedata,jdk.httpserver \
  --strip-debug --no-man-pages --no-header-files --compress=2 \
  --output "$WORK/runtime"

# jpackage on macOS rejects versions starting with 0 ("The first number in an app-version cannot be zero"), though
# macOS itself is fine with them: package with a placeholder and write the real version into Info.plist below.
PKG_VERSION="$VERSION"
if [ "$OS" = macos ] && [ "${VERSION%%.*}" = 0 ]; then PKG_VERSION="1.0.0"; fi

COMMON=(
  --name CosmiStream
  --app-version "$PKG_VERSION"
  --vendor "CosmiStream"
  --description "Movies, series, live TV and more"
  --copyright "GPL-3.0-or-later"
  --input "$INPUT"
  --main-jar cosmistream-desktop.jar
  --main-class app.cosmistream.CosmiStream
  --runtime-image "$WORK/runtime"
  --icon "$ICON"
  --java-options "--add-exports=java.desktop/sun.awt=ALL-UNNAMED"
  --java-options "--add-exports=java.desktop/sun.font=ALL-UNNAMED"
  --java-options "$PEER_OPENS"
  --java-options "-Dcosmistream.home=\$APPDIR"
  --java-options "-Xms64m"
  --java-options "-Xmx2g"
  --java-options "-XX:+UseG1GC"
  --java-options "-XX:MinHeapFreeRatio=10"
  --java-options "-XX:MaxHeapFreeRatio=30"
  --java-options "-XX:G1PeriodicGCInterval=60000"
  --java-options "-Dawt.useSystemAAFontSettings=on"
  --java-options "-Dswing.aatext=true"
)

jpackage --type app-image --dest "$WORK/image" "${COMMON[@]}"

if [ "$OS" = windows ]; then
  APP="$WORK/image/CosmiStream"
  cfg="$APP/app/CosmiStream.cfg"
  grep -q 'cosmistream-desktop.jar' "$cfg"
  [ "$WIN_ARCH" = arm64 ] || test -f "$APP/app/libtorrent4j-windows-2.1.0-35.jar"
  # The portable zip carries a marker, so the app updates itself with the zip (the installer build has none and
  # updates with the .msi): AutoUpdateClient.detectMode.
  printf 'CosmiStream portable (zip) build\r\n' > "$APP/app/cosmistream-portable"
  (cd "$WORK/image" && 7z a -tzip -mx=7 "$OUT/CosmiStream-$VERSION-windows-$WIN_ARCH.zip" CosmiStream >/dev/null)
  rm -f "$APP/app/cosmistream-portable"
  # The installers need the WiX toolset (preinstalled on GitHub's Windows images). The .exe is jpackage's wrapper
  # around an MSI, for the download page; installed copies update with the .msi whichever of the two installed them.
  # Both must keep the same name, vendor, upgrade UUID and per-user scope, or one installs next to the other.
  INSTALLER=(--app-image "$APP" --name CosmiStream --app-version "$VERSION" --vendor CosmiStream
    --win-menu --win-shortcut --win-dir-chooser --win-per-user-install
    --win-upgrade-uuid 5c0b9b0e-7c3e-4a59-9a1f-2f4c6f9d3c11)
  # Uninstalling removes the link entries the app registered (installer-resources.sh changes jpackage's WiX source for
  # that). Should that ever break an installer, it is built again without the change rather than not at all.
  RES="$WORK/installer-resources"
  "$ROOT/packaging/windows/installer-resources.sh" "$RES" || echo "::warning::Installers will not remove the link registrations on uninstall (template not patched)"
  installer() { # <msi|exe> <jpackage options>...
    local type=$1
    shift
    if [ -f "$RES/main.wxs" ]; then
      if jpackage --type "$type" --dest "$OUT" "${INSTALLER[@]}" "$@" --resource-dir "$RES"; then return 0; fi
      echo "::warning::The .$type did not build with the uninstall step; building it without"
      rm -f -- "${OUT:?}/CosmiStream-${VERSION:?}.$type"
    fi
    jpackage --type "$type" --dest "$OUT" "${INSTALLER[@]}" "$@"
  }
  if installer msi; then
    mv "$OUT/CosmiStream-$VERSION.msi" "$OUT/CosmiStream-$VERSION-windows-$WIN_ARCH.msi"
  else
    echo "::warning::MSI not built (WiX missing?); the portable zip is still available"
  fi
  # --icon: the icon of the .exe file itself (else Java's).
  if installer exe --icon "$ICON"; then
    mv "$OUT/CosmiStream-$VERSION.exe" "$OUT/CosmiStream-$VERSION-windows-$WIN_ARCH.exe"
  else
    echo "::warning::EXE installer not built (WiX missing?); the other downloads are still available"
  fi
else
  APP="$WORK/image/CosmiStream.app"
  cfg="$APP/Contents/app/CosmiStream.cfg"
  grep -q 'cosmistream-desktop.jar' "$cfg"
  test -f "$APP/Contents/app/libtorrent4j-macos-2.1.0-35.jar"
  if [ "$MAC_ARCH" = x86_64 ] && [ ! -f "$APP/Contents/app/libtorrent4j-macos-x86_64-2.1.0-35.jar" ]; then
    echo "missing libtorrent4j-macos-x86_64-2.1.0-35.jar: Intel builds need it for torrent streaming" >&2; exit 1
  fi
  # stremio:// links open CosmiStream (delivered as an Apple event; see CosmiStream.installOpenUriHandler).
  plist="$APP/Contents/Info.plist"
  /usr/libexec/PlistBuddy -c "Add :CFBundleURLTypes array" \
    -c "Add :CFBundleURLTypes:0 dict" \
    -c "Add :CFBundleURLTypes:0:CFBundleURLName string app.cosmistream.stremio" \
    -c "Add :CFBundleURLTypes:0:CFBundleURLSchemes array" \
    -c "Add :CFBundleURLTypes:0:CFBundleURLSchemes:0 string stremio" \
    -c "Add :CFBundleURLTypes:0:CFBundleURLSchemes:1 string cloudstreamrepo" "$plist"
  /usr/libexec/PlistBuddy -c "Set :CFBundleShortVersionString $VERSION" -c "Set :CFBundleVersion $VERSION" "$plist"
  # The launcher and the Java runtime must be for the CPU the .dmg is named after (an Intel JDK on an Apple
  # Silicon builder would give an "arm64" app that only runs under Rosetta).
  for bin in "$APP/Contents/MacOS/CosmiStream" "$APP/Contents/runtime/Contents/Home/lib/server/libjvm.dylib"; do
    kind="$(file -b "$bin")"
    echo "$bin: $kind"
    case "$kind" in
      *universal*) ;;
      *"$MAC_ARCH"*) ;;
      *) echo "$bin isn't $MAC_ARCH code: $kind" >&2; exit 1 ;;
    esac
  done
  # Ad-hoc signature so Apple Silicon runs the edited bundle; harmless on Intel (users still right-click → Open the first time).
  codesign --force --deep --sign - "$APP"
  # --icon again: the app has its icon already, but the opened disk image would show Java's.
  jpackage --type dmg --dest "$OUT" --app-image "$APP" --name CosmiStream --app-version "$PKG_VERSION" --icon "$ICON"
  mv "$OUT/CosmiStream-$PKG_VERSION.dmg" "$OUT/CosmiStream-$VERSION-macos-$MAC_ARCH.dmg"
fi
ls -la "$OUT"
