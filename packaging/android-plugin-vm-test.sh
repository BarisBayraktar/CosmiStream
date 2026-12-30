#!/usr/bin/env bash
# Checks CloudStream plugin isolation on real Android systems, in emulators without a window (CsVmTest).
#
#   packaging/android-plugin-vm-test.sh              Android 14 and 8.0 (API 34 and 26)
#   packaging/android-plugin-vm-test.sh 34           only that API level
#   packaging/android-plugin-vm-test.sh --delete     remove these emulators and their system images
#
# Needs KVM. The first run downloads the emulator's system images from Google (720 MB and 474 MB) into the project's
# SDK (.tools/). Only the emulator it starts itself is used and stopped. Reports: build/plugin-vm/report-<API>.txt
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
MAIN="$(cd "$ROOT" && cd "$(git rev-parse --git-common-dir)/.." && pwd)" # a worktree uses the main checkout's .tools
[ -f "$MAIN/.tools/env.sh" ] && . "$MAIN/.tools/env.sh"
: "${ANDROID_HOME:?set ANDROID_HOME (or create .tools/env.sh)}"
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH"
export ANDROID_AVD_HOME="${ANDROID_AVD_HOME:-${ANDROID_USER_HOME:-$HOME/.android}/avd}"
die() { echo "error: $*" >&2; exit 1; }
mkdir -p "$ANDROID_AVD_HOME"

if [ "${1:-}" = --delete ]; then
  for api in 26 34; do
    avdmanager delete avd -n "CosmiStream-plugins-$api" || true
    sdkmanager --uninstall "system-images;android-$api;default;x86_64" || true
  done
  exit 0
fi
[ -w /dev/kvm ] || die "/dev/kvm isn't usable: 'sudo modprobe kvm_intel' (and stop VirtualBox / other VMs first)"
[ $# -gt 0 ] || set -- 34 26

# The system images can't be pinned: sdkmanager installs Google's current revision (checked against its own manifest).
OUT="$MAIN/build/plugin-vm"; mkdir -p "$OUT"
APK="$ROOT/android-app/build/outputs/apk/mobile/debug/android-app-x86_64-debug.apk"
TEST="$ROOT/android-app/build/outputs/apk/androidTest/mobile/debug/android-app-mobile-debug-androidTest.apk"
if [ ! -f "$APK" ] || [ ! -f "$TEST" ]; then
  (cd "$ROOT" && gradle :android-app:assembleMobileDebug :android-app:assembleMobileDebugAndroidTest)
fi
PKG=app.cosmistream.android.debug
PORT=5580; SERIAL="emulator-$PORT"; EMU=
stop() { [ -z "$EMU" ] || { adb -s "$SERIAL" emu kill >/dev/null 2>&1 || true; sleep 2; kill "$EMU" 2>/dev/null || true; wait "$EMU" 2>/dev/null || true; EMU=; }; }
trap stop EXIT
! adb devices | grep -q "^$SERIAL" || die "an emulator already uses port $PORT: close it first"

bad=0
for api in "$@"; do
  image="system-images;android-$api;default;x86_64"; avd="CosmiStream-plugins-$api"; report="$OUT/report-$api.txt"
  if [ ! -d "$ANDROID_HOME/system-images/android-$api/default/x86_64" ]; then
    echo "Downloading Android API $api (up to 720 MB)…"
    yes | sdkmanager --install "$image" || [ -d "$ANDROID_HOME/system-images/android-$api/default/x86_64" ] || die "download failed"
  fi
  [ -f "$ANDROID_AVD_HOME/$avd.avd/config.ini" ] || echo no | avdmanager create avd -n "$avd" -k "$image" >/dev/null
  echo "Starting Android API $api (a minute or two)…"
  emulator -avd "$avd" -port $PORT -no-window -no-audio -no-boot-anim -no-snapshot -wipe-data -memory 3072 -cores 4 \
    -gpu swiftshader_indirect >"$OUT/emulator-$api.log" 2>&1 &
  EMU=$!
  for _ in $(seq 120); do
    [ "$(adb -s "$SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break
    kill -0 "$EMU" 2>/dev/null || { tail -n 20 "$OUT/emulator-$api.log" >&2; EMU=; die "the emulator stopped"; }
    sleep 3
  done
  [ "$(adb -s "$SERIAL" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] || die "Android didn't finish starting"
  sleep 10
  adb -s "$SERIAL" install -r -t "$APK" >/dev/null
  adb -s "$SERIAL" install -r -t "$TEST" >/dev/null
  adb -s "$SERIAL" logcat -c || true
  echo "Testing (about 4 minutes)…"
  timeout 900 adb -s "$SERIAL" shell am instrument -w "$PKG.test/app.cosmistream.android.cs.CsVmTest" 2>&1 | tr -d '\r' | tee "$report" || true
  {
    echo; echo "--- log"
    adb -s "$SERIAL" logcat -d 2>/dev/null | tr -d '\r' \
      | grep -E 'avc: *denied.*isolated_app|CsVmTest|AndroidRuntime|csplugins|OutOfMemory' | tail -n 150 || true
  } >>"$report"
  grep -q '^RESULT: ALL PASSED' "$report" || bad=1
  stop
done
echo "Reports: $OUT"
exit $bad
