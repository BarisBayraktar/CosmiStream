#!/usr/bin/env bash
# Creates an Intel macOS Ventura VirtualBox VM for testing the macOS app (the *-macos-x86_64.dmg).
#
#   packaging/macos-vm.sh            create the VM (downloads ~700 MB from Apple once), then start it
#   packaging/macos-vm.sh --delete   remove the VM and its disks
#
# Installer: Ventura's recovery image, straight from Apple's osrecovery.apple.com via OpenCore's macrecovery.py
# (pinned by SHA-256; it checks the image against Apple's chunklist). Recovery then downloads macOS itself.
# Needs: VirtualBox 7 (kernel module loaded), qemu-img, python3, an Intel CPU with VT-x, ~40 GB free.
# Based on https://blog.thomasdamgaard.dk/posts/2025/08/19/install-mac-os-x-on-virtualbox/
# Apple's licence allows macOS VMs only on Apple hardware: this is for testing, at your own discretion.
set -euo pipefail

VM="${VM:-CosmiStream-macOS}"
CPUS="${CPUS:-4}"
RAM_MB="${RAM_MB:-8192}"
DISK_MB="${DISK_MB:-81920}"
CACHE="${XDG_CACHE_HOME:-$HOME/.cache}/cosmistream-macos-vm"
OC_TAG=1.0.8
MACRECOVERY_SHA256=3023a9b4ca79a5255d93c00f25ab5df37e6f938b729b797d9ecea56184b17aff
VENTURA_BOARD=Mac-B4831CEBD52A0C4C # from OpenCore's recovery_urls.txt

die() { echo "error: $*" >&2; exit 1; }
for c in VBoxManage qemu-img python3 curl sha256sum; do command -v "$c" >/dev/null || die "$c is missing"; done

if [ "${1:-}" = --delete ]; then
  VBoxManage controlvm "$VM" poweroff 2>/dev/null || true
  VBoxManage unregistervm "$VM" --delete
  echo "Deleted $VM (the downloaded recovery image stays in $CACHE)"
  exit 0
fi

VBoxManage showvminfo "$VM" >/dev/null 2>&1 && die "a VM named $VM exists already (--delete removes it)"
[ -e /dev/vboxdrv ] || die "VirtualBox's kernel module isn't loaded: run 'sudo modprobe vboxdrv' (or 'sudo /sbin/vboxconfig')"
grep -qw vmx /proc/cpuinfo || die "no Intel VT-x: this needs an Intel CPU with virtualization enabled in the firmware"

# ---- recovery image ----------------------------------------------------------------------------------------------
mkdir -p "$CACHE"
if [ ! -f "$CACHE/BaseSystem.img" ]; then
  tool="$CACHE/macrecovery.py"
  curl -fsSL --retry 3 -o "$tool" \
    "https://raw.githubusercontent.com/acidanthera/OpenCorePkg/$OC_TAG/Utilities/macrecovery/macrecovery.py"
  echo "$MACRECOVERY_SHA256  $tool" | sha256sum -c - >/dev/null || die "macrecovery.py doesn't match its pinned SHA-256"
  # Apple serves its current Ventura recovery image (no fixed URL or hash): macrecovery.py, pinned above, checks it
  # against Apple's signed chunklist instead.
  echo "Downloading the macOS Ventura recovery image from Apple…"
  (cd "$CACHE" && python3 -I "$tool" -b "$VENTURA_BOARD" -m 00000000000000000 -o "$CACHE" download)
  qemu-img convert -p -O raw "$CACHE/BaseSystem.dmg" "$CACHE/BaseSystem.img.part"
  mv "$CACHE/BaseSystem.img.part" "$CACHE/BaseSystem.img"
fi

# ---- VM ----------------------------------------------------------------------------------------------------------
VBoxManage createvm --name "$VM" --ostype MacOS1013_64 --register
DIR="$(VBoxManage showvminfo "$VM" --machinereadable | sed -n 's/^CfgFile="\(.*\)\/[^/]*"$/\1/p')"
[ -n "$DIR" ] || die "couldn't find the VM's folder"

VBoxManage modifyvm "$VM" \
  --firmware efi --chipset ich9 --cpus "$CPUS" --memory "$RAM_MB" --vram 128 --graphicscontroller vmsvga \
  --ioapic on --rtc-use-utc on --mouse usbtablet --keyboard usb --usb-xhci on --audio-enabled off \
  --nic1 nat --nic-type1 82545EM
# A Skylake CPU profile and a Mac identity, so macOS accepts the virtual hardware. (The guide's --cpuidset
# 00000001 000106e5 … hangs the Ventura kernel right after boot.efi's ExitBootServices on newer Intel hosts,
# e.g. a 13th-gen Core i7.)
VBoxManage modifyvm "$VM" --cpu-profile "Intel Core i7-6700K"
x() { VBoxManage setextradata "$VM" "$1" "$2"; }
x "VBoxInternal/Devices/efi/0/Config/DmiSystemProduct" "iMac19,3"
x "VBoxInternal/Devices/efi/0/Config/DmiSystemVersion" "1.0"
x "VBoxInternal/Devices/efi/0/Config/DmiBoardProduct" "Mac-AA95B1DDAB278B95"
x "VBoxInternal/Devices/smc/0/Config/DeviceKey" "ourhardworkbythesewordsguardedpleasedontsteal(c)AppleComputerInc"
x "VBoxInternal/Devices/smc/0/Config/GetKeyFromRealSMC" 0
x "VBoxInternal/TM/TSCMode" "RealTSCOffset"
x "VBoxInternal2/EfiGraphicsResolution" "1920x1080"

VBoxManage createmedium disk --filename "$DIR/$VM.vdi" --size "$DISK_MB" --format VDI >/dev/null
VBoxManage convertfromraw "$CACHE/BaseSystem.img" "$DIR/BaseSystem.vdi" --format VDI >/dev/null
VBoxManage storagectl "$VM" --name SATA --add sata --controller IntelAhci --portcount 2 --hostiocache on
VBoxManage storageattach "$VM" --storagectl SATA --port 0 --device 0 --type hdd --nonrotational on --medium "$DIR/$VM.vdi"
VBoxManage storageattach "$VM" --storagectl SATA --port 1 --device 0 --type hdd --medium "$DIR/BaseSystem.vdi"

cat <<EOF

Created $VM in $DIR. Starting it now. In macOS Recovery:
  1. Disk Utility → View → Show All Devices → select "VBOX HARDDISK" → Erase: name "Macintosh HD",
     format APFS, scheme GUID Partition Map. Quit Disk Utility.
  2. Reinstall macOS Ventura → install onto "Macintosh HD" (it downloads ~12 GB from Apple; the VM
     restarts a few times: pick "macOS Installer", later "Macintosh HD", if the boot menu asks).
  3. After setup, remove the recovery disk:
       VBoxManage storageattach "$VM" --storagectl SATA --port 1 --device 0 --medium none
  4. Copy the .dmg in (e.g. download it from the GitHub Actions run inside the VM), open it, drag
     CosmiStream to Applications, right-click → Open the first time.

If it hangs on a flashing keyboard/mouse icon, power off and try:  VBoxManage modifyvm "$VM" --usb-xhci off --usb-ehci on
If it stops after "EXITBS:START", try fewer CPUs:  VBoxManage modifyvm "$VM" --cpus 2
If VirtualBox says VT-x is in use (KVM loaded):  sudo modprobe -r kvm_intel
EOF
VBoxManage startvm "$VM"
