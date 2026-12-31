#!/usr/bin/env bash
# An Android TV emulator shaped like a low-end Allwinner H618 TV box (e.g. Alpsmart AS514: Android 12, 4 GB RAM,
# 4 cores, the app in a 32-bit process) for testing CosmiStream TV where those boxes struggle.
#
#   packaging/android-tv-emulator.sh                    create the emulator (once) and start it
#   packaging/android-tv-emulator.sh <app.apk>          ... and install that APK (use the x86 one: a 32-bit process,
#                                                       like armeabi-v7a on the box)
#   packaging/android-tv-emulator.sh --delete           remove it
#
# Android 12 has no 32-bit ARM emulator image, so it is Android TV 12 (API 31) on x86 with the app's x86 APK: the
# same 32-bit address space and heap limits as armeabi-v7a, which is what matters for memory crashes.
# Settings: HEAP_MB (Java heap for largeHeap apps, default 384), RAM_MB (4096), CORES (4),
# SLOW_CORES=1 (hybrid Intel: run on the E-cores, closer to a Cortex-A53), PORT (5554), AVD (its name: with
# another name and port a second one runs beside the first, e.g. AVD=CosmiStream-H618-2 PORT=5556).
# Needs KVM (/dev/kvm) and a display. Uses the SDK in .tools/ when present (. .tools/env.sh), else ANDROID_HOME.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
[ -f "$ROOT/.tools/env.sh" ] && . "$ROOT/.tools/env.sh"
: "${ANDROID_HOME:?set ANDROID_HOME (or create .tools/env.sh)}"

AVD="${AVD:-CosmiStream-H618}"
IMAGE="system-images;android-31;android-tv;x86" # Google's current revision: sdkmanager has no way to pin it
HEAP_MB="${HEAP_MB:-384}"
RAM_MB="${RAM_MB:-4096}"
CORES="${CORES:-4}"
die() { echo "error: $*" >&2; exit 1; }
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$PATH"

if [ "${1:-}" = --delete ]; then
  avdmanager delete avd -n "$AVD"
  exit 0
fi
APK="${1:-}"
[ -z "$APK" ] || [ -f "$APK" ] || die "no such APK: $APK"
[ -w /dev/kvm ] || die "/dev/kvm isn't usable: 'sudo modprobe kvm_intel' (and stop VirtualBox / the macOS VM first)"

if [ ! -d "$ANDROID_HOME/system-images/android-31/android-tv/x86" ] || ! command -v emulator >/dev/null; then
  echo "Downloading the Android TV image (about 1 GB, once)..."
  # "yes" is cut off (SIGPIPE) when sdkmanager ends, which pipefail would take for a failure: look at the result instead.
  yes 2>/dev/null | sdkmanager --install "$IMAGE" emulator platform-tools >/dev/null || true
  [ -f "$ANDROID_HOME/system-images/android-31/android-tv/x86/system.img" ] || die "the Android TV image didn't download"
fi

# Where avdmanager keeps AVDs: ANDROID_AVD_HOME, else ANDROID_USER_HOME/avd (.tools/env.sh sets that), else ~/.android.
AVD_HOME="${ANDROID_AVD_HOME:-${ANDROID_USER_HOME:-${ANDROID_SDK_HOME:-$HOME}/.android}/avd}"
[ -n "${ANDROID_USER_HOME:-}" ] && [ -z "${ANDROID_AVD_HOME:-}" ] && AVD_HOME="$ANDROID_USER_HOME/avd"
# avdmanager follows ANDROID_USER_HOME, the emulator only ANDROID_AVD_HOME / ANDROID_SDK_HOME / ~/.android: name it.
export ANDROID_AVD_HOME="$AVD_HOME"
cfg="$AVD_HOME/$AVD.avd/config.ini"
if [ ! -f "$cfg" ]; then
  avdmanager delete avd -n "$AVD" >/dev/null 2>&1 || true # a half-made one from an earlier run
  echo no | avdmanager create avd -n "$AVD" -k "$IMAGE" -d tv_1080p >/dev/null
  [ -f "$cfg" ] || cfg="$(find "$AVD_HOME" "$HOME/.android/avd" -path "*/$AVD.avd/config.ini" 2>/dev/null | head -n 1)"
  [ -f "$cfg" ] || die "avdmanager created $AVD, but its config.ini isn't in $AVD_HOME"
  echo "Created $AVD in $(dirname "$cfg")."
fi
# The box's shape, applied on every start (so changed HEAP_MB / RAM_MB / CORES take effect).
set_cfg() { if grep -q "^$1=" "$cfg"; then sed -i "s|^$1=.*|$1=$2|" "$cfg"; else echo "$1=$2" >> "$cfg"; fi; }
set_cfg hw.cpu.ncore "$CORES"
set_cfg hw.ramSize "$RAM_MB"
set_cfg vm.heapSize "$HEAP_MB"
set_cfg hw.keyboard yes
set_cfg hw.gpu.enabled yes
set_cfg hw.gpu.mode auto
set_cfg disk.dataPartition.size 8G
echo "$AVD: Android TV 12 x86, $CORES cores, $RAM_MB MB RAM, $HEAP_MB MB Java heap."

pin=()
if [ "${SLOW_CORES:-0}" = 1 ] && [ -r /sys/devices/cpu_atom/cpus ] && command -v taskset >/dev/null; then
  pin=(taskset -c "$(cat /sys/devices/cpu_atom/cpus)")
  echo "Running on the E-cores $(cat /sys/devices/cpu_atom/cpus) (slower, closer to a Cortex-A53)."
fi
LOG="${TMPDIR:-/tmp}/cosmistream-$AVD.log"
# Its own port and serial, so other connected devices and emulators don't get in the way.
PORT="${PORT:-5554}"
export ANDROID_SERIAL="emulator-$PORT"
"${pin[@]}" emulator -avd "$AVD" -port "$PORT" -no-snapshot-save -no-boot-anim >"$LOG" 2>&1 &
EMU=$!
echo "Starting the emulator (first boot takes a few minutes; its output: $LOG)…"
# Wait for the boot, but stop with the emulator's own error if it exits instead.
until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do
  if ! kill -0 "$EMU" 2>/dev/null; then
    echo "The emulator exited. Its last lines:" >&2
    tail -n 25 "$LOG" >&2
    exit 1
  fi
  sleep 3
done
echo "Booted: heap $(adb shell getprop dalvik.vm.heapsize | tr -d '\r'), ABIs $(adb shell getprop ro.product.cpu.abilist | tr -d '\r')."

PKG=app.cosmistream.android.tv
if [ -n "$APK" ]; then
  adb install -r "$APK"
  # Debug builds are app.cosmistream.android.tv.debug: read the package from the APK.
  aapt="$(ls "$ANDROID_HOME"/build-tools/*/aapt 2>/dev/null | tail -n 1)"
  [ -n "$aapt" ] && PKG="$("$aapt" dump badging "$APK" 2>/dev/null | sed -n "s/^package: name='\([^']*\)'.*/\1/p")"
  adb shell monkey -p "$PKG" -c android.intent.category.LEANBACK_LAUNCHER 1 >/dev/null 2>&1 || true
fi
cat <<EOF

The emulator is running. The TV remote is the keyboard: arrows, Enter, Esc (back).
Crash details:   adb logcat -b crash -d
Memory of the app: adb shell dumpsys meminfo $PKG | head -30
The app also shows its own crash report on the next start (Share / Copy).
EOF
