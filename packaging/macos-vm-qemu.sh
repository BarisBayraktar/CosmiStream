#!/usr/bin/env bash
# Runs an Intel macOS Ventura VM in QEMU/KVM with OpenCore (the OSX-KVM setup) for testing the macOS app
# (the *-macos-x86_64.dmg). More reliable than VirtualBox on newer Intel hosts: OpenCore handles the CPU,
# USB keyboard/mouse and SMC quirks.
#
#   packaging/macos-vm-qemu.sh                 first run: downloads, creates the disk, boots the installer
#   packaging/macos-vm-qemu.sh --no-installer  boot the installed macOS without the recovery disk
#   packaging/macos-vm-qemu.sh --delete        remove the VM's disk (the downloads stay cached)
#
# Downloads, each checked by SHA-256 or Apple's chunklist: Ventura's recovery image from Apple
# (osrecovery.apple.com, via OpenCore's macrecovery.py), and OpenCore.qcow2 + OVMF firmware from
# kholia/OSX-KVM at a pinned commit. Shares the recovery image with packaging/macos-vm.sh.
# Needs: qemu-system-x86_64, qemu-img, python3, curl, /dev/kvm (Intel VT-x), ~40 GB free.
# Settings: CPUS (default 4), RAM_MB (8192), DISK_GB (128), VM_DIR, PCORES_ONLY (1: P-cores only on hybrid CPUs),
# CPU_MODEL (Skylake-Client; try Haswell-noTSX if macOS panics).
# SSH: guest port 22 is forwarded to localhost:2222 (enable Remote Login in macOS, then scp the .dmg in).
# Apple's licence allows macOS VMs only on Apple hardware: this is for testing, at your own discretion.
set -euo pipefail

CPUS="${CPUS:-4}"
RAM_MB="${RAM_MB:-8192}"
# Skylake-Client (OSX-KVM's choice for recent macOS); Haswell-noTSX is the usual alternative when Ventura panics.
CPU_MODEL="${CPU_MODEL:-Skylake-Client}"
DISK_GB="${DISK_GB:-128}"
CACHE="${XDG_CACHE_HOME:-$HOME/.cache}/cosmistream-macos-vm"
VM_DIR="${VM_DIR:-${XDG_DATA_HOME:-$HOME/.local/share}/cosmistream-macos-qemu}"

OC_TAG=1.0.8
MACRECOVERY_SHA256=3023a9b4ca79a5255d93c00f25ab5df37e6f938b729b797d9ecea56184b17aff
VENTURA_BOARD=Mac-B4831CEBD52A0C4C # from OpenCore's recovery_urls.txt
OSXKVM_COMMIT=4c378a4b5e0b219783683012bec680325eb40719
OSXKVM_FILES=( # path in OSX-KVM, SHA-256
  "OpenCore/OpenCore.qcow2 6ed36c0c2a4206ccc695f6b1a734a1cc6f94d288b0517c705d351c63cb92a6f3"
  "OVMF_CODE_4M.fd 7decd7fa9965e7f943a1f79d1d05ce6d881540d625cc2a9641a57f89721b4577"
  "OVMF_VARS-1920x1080.fd 6ed987af3a3c155be71665f510eae3e007eda9b8b94afd59d45e91c4a11565cc"
)

die() { echo "error: $*" >&2; exit 1; }
for c in qemu-system-x86_64 qemu-img python3 curl sha256sum; do command -v "$c" >/dev/null || die "$c is missing"; done

INSTALLER=yes
case "${1:-}" in
  --delete)
    rm -rf -- "$VM_DIR"
    echo "Deleted $VM_DIR. The downloads stay in $CACHE (rm -rf \"$CACHE\" removes them too)."
    exit 0 ;;
  --no-installer) INSTALLER=no ;;
  "") ;;
  *) die "unknown option $1 (--no-installer, --delete)" ;;
esac

[ -w /dev/kvm ] || die "/dev/kvm isn't usable: load KVM ('sudo modprobe kvm_intel') and join the kvm group"
if pgrep -x VirtualBoxVM >/dev/null 2>&1 || pgrep -x VBoxHeadless >/dev/null 2>&1; then
  die "a VirtualBox VM is running: power it off first (VirtualBox and KVM can't use VT-x at the same time)"
fi
# macOS reads MSRs KVM doesn't emulate; without ignore_msrs the guest crashes during boot.
if [ "$(cat /sys/module/kvm/parameters/ignore_msrs 2>/dev/null)" != Y ]; then
  die "KVM must ignore unknown MSRs for macOS. Run:
  echo 1 | sudo tee /sys/module/kvm/parameters/ignore_msrs
(to keep it: echo 'options kvm ignore_msrs=1 report_ignored_msrs=0' | sudo tee /etc/modprobe.d/kvm-macos.conf)"
fi

check() { echo "$2  $1" | sha256sum -c - >/dev/null 2>&1; }

# ---- downloads (cached) ------------------------------------------------------------------------------------------
mkdir -p "$CACHE/osx-kvm" "$VM_DIR"
for entry in "${OSXKVM_FILES[@]}"; do
  read -r path sum <<<"$entry"
  f="$CACHE/osx-kvm/$(basename "$path")"
  if ! check "$f" "$sum"; then
    curl -fsSL --retry 3 -o "$f" "https://raw.githubusercontent.com/kholia/OSX-KVM/$OSXKVM_COMMIT/$path"
    check "$f" "$sum" || die "$path doesn't match its pinned SHA-256"
  fi
done

if [ "$INSTALLER" = yes ] && [ ! -f "$CACHE/BaseSystem.img" ]; then
  tool="$CACHE/macrecovery.py"
  curl -fsSL --retry 3 -o "$tool" \
    "https://raw.githubusercontent.com/acidanthera/OpenCorePkg/$OC_TAG/Utilities/macrecovery/macrecovery.py"
  check "$tool" "$MACRECOVERY_SHA256" || die "macrecovery.py doesn't match its pinned SHA-256"
  # Apple serves its current Ventura recovery image (no fixed URL or hash): macrecovery.py, pinned above, checks it
  # against Apple's signed chunklist instead.
  echo "Downloading the macOS Ventura recovery image from Apple…"
  (cd "$CACHE" && python3 -I "$tool" -b "$VENTURA_BOARD" -m 00000000000000000 -o "$CACHE" download)
  qemu-img convert -p -O raw "$CACHE/BaseSystem.dmg" "$CACHE/BaseSystem.img.part"
  mv "$CACHE/BaseSystem.img.part" "$CACHE/BaseSystem.img"
fi

# ---- VM disk and firmware settings -------------------------------------------------------------------------------
DISK="$VM_DIR/macOS.qcow2"
VARS="$VM_DIR/OVMF_VARS.fd" # writable copy: holds the VM's NVRAM
[ -f "$DISK" ] || qemu-img create -f qcow2 "$DISK" "${DISK_GB}G" >/dev/null
[ -f "$VARS" ] || cp "$CACHE/osx-kvm/OVMF_VARS-1920x1080.fd" "$VARS"

# ---- boot --------------------------------------------------------------------------------------------------------
# As OSX-KVM's OpenCore-Boot.sh: Skylake-Client CPU (fine on 12th/13th-gen hosts), Apple SMC, q35, USB keyboard and
# tablet on xHCI, OpenCore on SATA (snapshot: never modified), virtio network with SSH forwarded to port 2222.
args=(
  -name "CosmiStream macOS"
  -enable-kvm -m "$RAM_MB"
  -cpu "$CPU_MODEL",-hle,-rtm,kvm=on,vendor=GenuineIntel,+invtsc,vmware-cpuid-freq=on,+ssse3,+sse4.2,+popcnt,+avx,+aes,+xsave,+xsaveopt,check
  -machine q35
  -smp "$CPUS",cores="$CPUS",sockets=1
  -device qemu-xhci,id=xhci
  -device usb-kbd,bus=xhci.0 -device usb-tablet,bus=xhci.0
  -device isa-applesmc,osk="ourhardworkbythesewordsguardedpleasedontsteal(c)AppleComputerInc"
  -drive if=pflash,format=raw,readonly=on,file="$CACHE/osx-kvm/OVMF_CODE_4M.fd"
  -drive if=pflash,format=raw,file="$VARS"
  -smbios type=2
  -device ich9-intel-hda -device hda-duplex
  -device ich9-ahci,id=sata
  -drive id=OpenCoreBoot,if=none,snapshot=on,format=qcow2,file="$CACHE/osx-kvm/OpenCore.qcow2"
  -device ide-hd,bus=sata.2,drive=OpenCoreBoot
  -drive id=MacHDD,if=none,file="$DISK",format=qcow2
  -device ide-hd,bus=sata.4,drive=MacHDD
  -netdev user,id=net0,hostfwd=tcp:127.0.0.1:2222-:22
  -device virtio-net-pci,netdev=net0,id=net0,mac=52:54:00:c9:18:27
  -device vmware-svga
)
if [ "$INSTALLER" = yes ]; then
  args+=(-drive id=InstallMedia,if=none,file="$CACHE/BaseSystem.img",format=raw,snapshot=on
         -device ide-hd,bus=sata.3,drive=InstallMedia)
  cat <<EOF
Booting the installer. In the OpenCore menu pick "macOS Base System" (Enter). Then in macOS Recovery:
  1. Disk Utility → View → Show All Devices → the ~${DISK_GB} GB "QEMU HARDDISK" → Erase: name "Macintosh HD",
     format APFS, scheme GUID Partition Map. Quit Disk Utility.
  2. Reinstall macOS Ventura → "Macintosh HD" (downloads ~12 GB from Apple; it restarts a few times: in the
     OpenCore menu pick "macOS Installer" until it's gone, then "Macintosh HD").
  3. Afterwards boot with: $0 --no-installer
Release the mouse from the window with Ctrl+Alt+G (QEMU's GTK window).
EOF
fi
# A window when QEMU has a GUI backend (Arch splits them out: qemu-ui-gtk / qemu-ui-sdl), else VNC on localhost.
backends="$(qemu-system-x86_64 -display help 2>/dev/null || true)"
if grep -qx gtk <<<"$backends"; then
  args+=(-display gtk,zoom-to-fit=on)
elif grep -qx sdl <<<"$backends"; then
  args+=(-display sdl)
else
  args+=(-display none -vnc 127.0.0.1:0)
  echo
  echo "This QEMU has no window backend (install qemu-ui-gtk for one). The screen is on VNC instead:"
  echo "  connect a VNC viewer (KRDC, Remmina, vncviewer) to localhost:5900. Type 'quit' here to stop the VM."
  args+=(-monitor stdio)
fi
# Hybrid Intel CPUs (12th gen and later: P-cores + E-cores): macOS panics when its virtual CPUs move between the
# two kinds (different CPUID / cache / timing). Keep the VM on the P-cores (PCORES_ONLY=0 to turn this off).
pin=()
if [ "${PCORES_ONLY:-1}" = 1 ] && [ -r /sys/devices/cpu_core/cpus ] && command -v taskset >/dev/null; then
  pcores="$(cat /sys/devices/cpu_core/cpus)"
  [ -n "$pcores" ] && pin=(taskset -c "$pcores") && echo "Hybrid CPU: running the VM on P-cores $pcores only."
fi
exec "${pin[@]}" qemu-system-x86_64 "${args[@]}"
