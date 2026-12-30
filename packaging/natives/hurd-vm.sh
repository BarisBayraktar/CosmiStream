#!/bin/bash
# Host-side helper for the Debian GNU/Hurd (hurd-amd64) build VM used by natives.yml.
# Runs on an Ubuntu GitHub runner (needs sudo for the loop mount in "prepare").
#
#   hurd-vm.sh fetch     download + verify the preinstalled image tarball (pinned SHA-512; SHA512SUMS for others)
#   hurd-vm.sh prepare   unpack, grow the disk, put an SSH key into /root/.ssh
#   hurd-vm.sh boot      start QEMU (KVM if available) in the background
#   hurd-vm.sh wait      wait until sshd in the guest answers
#   hurd-vm.sh ssh CMD   run CMD in the guest as root
#   hurd-vm.sh put SRC.. DEST / get SRC DEST    scp to / from the guest
#   hurd-vm.sh run-detached CMD   run CMD in the guest under nohup, stream its log, return its status
#   hurd-vm.sh screendump FILE    save the guest's screen (debugging a boot that never reaches sshd)
#   hurd-vm.sh stop      power the guest off
#
# Login facts (from the image's README and debian-hurd.img.txt on cdimage.debian.org):
# root and demo have no password on the console; sshd (openssh-server) is installed and
# starts at boot, but it refuses empty passwords, so "prepare" injects a fresh key into
# /root/.ssh/authorized_keys (Debian's default PermitRootLogin prohibit-password allows it).
set -euo pipefail

: "${HURD_DIR:=$PWD/hurd}"
: "${HURD_BASE_URL:=https://cdimage.debian.org/cdimage/ports/latest/hurd-amd64}"
: "${HURD_IMAGE:=debian-hurd-amd64-20260314.img.tar.xz}"
: "${HURD_GROW:=16G}"     # extra disk space: toolchain + Boost + a libtorrent build tree
: "${HURD_MEM:=4G}"
: "${HURD_CPUS:=1}"       # Debian's hurd-amd64 GNU Mach is uniprocessor by default
: "${HURD_SSH_PORT:=2222}"
# The default image, pinned here (Debian publishes MD5 and SHA-512 sums only). To move to a newer one, change the name
# above (and natives.yml's hurd_image) and both lines below, taking the SHA-512 from the listing's SHA512SUMS.
PINNED_IMAGE=debian-hurd-amd64-20260314.img.tar.xz
PINNED_SHA512=0c6151e7a402c065ef337841a2586e5c6a9799955d4f25d454cb7c6e6d54e7e2d52768aea0874a794aa285089a085c3b99702de475bc2fc4f250a2ce5a9f6cf0
: "${HURD_BOOT_TIMEOUT:=1200}" # seconds

KEY=$HURD_DIR/id_ed25519
IMG=$HURD_DIR/disk.img
COMMON_OPTS=(-i "$KEY" -o StrictHostKeyChecking=no -o UserKnownHostsFile=/dev/null
	-o LogLevel=ERROR -o ConnectTimeout=15 -o ServerAliveInterval=30 -o ServerAliveCountMax=40)
SSH_OPTS=("${COMMON_OPTS[@]}" -p "$HURD_SSH_PORT")
SCP_OPTS=("${COMMON_OPTS[@]}" -P "$HURD_SSH_PORT")

log() { printf '==> %s\n' "$*" >&2; }

cmd_fetch() {
	[[ $HURD_IMAGE =~ ^debian-hurd[A-Za-z0-9._-]*\.img\.tar\.xz$ ]] ||
		{ echo "unexpected image name: $HURD_IMAGE" >&2; exit 1; }
	mkdir -p "$HURD_DIR"
	cd "$HURD_DIR"
	if [ "$HURD_IMAGE" = "$PINNED_IMAGE" ]; then
		printf '%s  %s\n' "$PINNED_SHA512" "$HURD_IMAGE" > image.sha512
	else
		# Another image was asked for by hand (workflow input): only the server's own list can vouch for it.
		log "WARNING: $HURD_IMAGE is not the pinned image; checking it against the server's SHA512SUMS"
		curl -fsSL --retry 5 -o SHA512SUMS "$HURD_BASE_URL/SHA512SUMS"
		grep -E "^[0-9a-f]{128}  (\./)?$HURD_IMAGE\$" SHA512SUMS | sed 's#  \./#  #' > image.sha512 ||
			{ echo "$HURD_IMAGE is not listed in $HURD_BASE_URL/SHA512SUMS; pick a current one:" >&2
			  grep -o 'debian-hurd[^ ]*\.img\.tar\.xz' SHA512SUMS >&2; exit 1; }
	fi
	if [ -f "$HURD_IMAGE" ] && sha512sum -c --status image.sha512; then
		log "$HURD_IMAGE: cached copy verified"
	else
		log "downloading $HURD_BASE_URL/$HURD_IMAGE"
		curl -fSL --retry 5 -o "$HURD_IMAGE" "$HURD_BASE_URL/$HURD_IMAGE"
		sha512sum -c image.sha512
	fi
	log "sha256 $(sha256sum "$HURD_IMAGE")"
}

cmd_prepare() {
	cd "$HURD_DIR"
	rm -rf unpack && mkdir unpack
	tar -xJSf "$HURD_IMAGE" -C unpack # -S keeps the 4 GiB image sparse
	mv "$(find unpack -name 'debian-hurd*.img' | head -n 1)" "$IMG"
	rm -rf unpack
	qemu-img resize -f raw "$IMG" "+$HURD_GROW"

	# Layout (msdos label): swap, then / — / may be a logical partition inside an extended
	# one (README's resize recipe grows partitions 2 and 5). Grow the extended partition,
	# then the largest Linux (0x83) partition, which is the root filesystem.
	read -r ext root < <(sfdisk -J "$IMG" | python3 -c '
import json, sys, re
parts = json.load(sys.stdin)["partitiontable"]["partitions"]
num = lambda p: int(re.search(r"(\d+)$", p["node"]).group(1))
ext = [num(p) for p in parts if p["type"].lower() in ("5", "f", "85")]
root = max((p for p in parts if p["type"] == "83"), key=lambda p: p["size"])
print(ext[0] if ext else 0, num(root))')
	[ -n "${root:-}" ] || { echo "could not find the root partition in $IMG" >&2; sfdisk -l "$IMG"; exit 1; }
	log "root filesystem is partition $root (extended partition: $ext)"
	sfdisk -l "$IMG"
	[ "$ext" != 0 ] && parted -s "$IMG" resizepart "$ext" 100%
	parted -s "$IMG" resizepart "$root" 100%
	sfdisk -l "$IMG"

	rm -f "$KEY" "$KEY.pub"
	ssh-keygen -q -t ed25519 -N '' -C hurd-ci -f "$KEY"
	local loop
	loop=$(sudo losetup -fP --show "$IMG")
	trap 'sudo losetup -d "$loop" 2>/dev/null || true' EXIT
	local dev=${loop}p$root
	sudo e2fsck -fy "$dev" || [ $? -le 1 ] # 1 = errors corrected
	sudo resize2fs "$dev"
	# Edit the Hurd ext2 filesystem with debugfs instead of a kernel mount: nothing depends
	# on how Linux's ext4 driver treats a "hurd" creator-OS filesystem, and owner/mode are
	# set explicitly (sif) instead of being inherited from the runner user.
	printf '%s\n' \
		'mkdir /root/.ssh' \
		"write $KEY.pub /root/.ssh/authorized_keys" \
		'sif /root/.ssh mode 040700' 'sif /root/.ssh uid 0' 'sif /root/.ssh gid 0' \
		'sif /root/.ssh/authorized_keys mode 0100600' \
		'sif /root/.ssh/authorized_keys uid 0' 'sif /root/.ssh/authorized_keys gid 0' \
		> "$HURD_DIR/debugfs.cmds"
	sudo debugfs -w -f "$HURD_DIR/debugfs.cmds" "$dev"
	sudo debugfs -R 'cat /root/.ssh/authorized_keys' "$dev" | grep -q hurd-ci ||
		{ echo "failed to install the SSH key into the image" >&2; exit 1; }
	sudo debugfs -R 'cat /etc/ssh/sshd_config' "$dev" | grep -E '^[[:space:]]*(PermitRootLogin|PubkeyAuthentication)' ||
		echo "sshd_config: PermitRootLogin/PubkeyAuthentication at Debian defaults (root key login allowed)"
	sudo e2fsck -fn "$dev"
	sudo losetup -d "$loop"
	trap - EXIT
}

cmd_boot() {
	cd "$HURD_DIR"
	local accel=(-machine accel=kvm)
	if [ ! -w /dev/kvm ]; then
		log "WARNING: /dev/kvm not usable, falling back to TCG emulation (very slow)"
		accel=(-machine accel=tcg)
	fi
	# As in the image README (e1000 NIC, user-mode networking with the guest's port 22 forwarded),
	# headless, except that the disk is on an AHCI (SATA) controller: with QEMU 10+/11's emulated IDE
	# controller the Hurd's rumpdisk fails to read the root partition ("ext2fs: part:2:device:wd0:
	# Input/output error") and the boot stops before sshd. GNU Mach / rumpdisk support AHCI.
	qemu-system-x86_64 "${accel[@]}" -m "$HURD_MEM" -smp "$HURD_CPUS" \
		-drive "file=$IMG,format=raw,cache=writeback,if=none,id=hd0" \
		-device ahci,id=ahci -device ide-hd,drive=hd0,bus=ahci.0 \
		-net "user,hostfwd=tcp:127.0.0.1:$HURD_SSH_PORT-:22" -net nic,model=e1000 \
		-display none -vga std -serial "file:$HURD_DIR/serial.log" \
		-monitor "unix:$HURD_DIR/monitor.sock,server,nowait" \
		-daemonize -pidfile "$HURD_DIR/qemu.pid"
	log "QEMU started (pid $(cat qemu.pid))"
}

cmd_wait() {
	local start=$SECONDS
	until ssh "${SSH_OPTS[@]}" root@127.0.0.1 true 2>/dev/null; do
		if [ $((SECONDS - start)) -ge "$HURD_BOOT_TIMEOUT" ]; then
			echo "guest sshd did not answer within $HURD_BOOT_TIMEOUT s" >&2
			return 1
		fi
		kill -0 "$(cat "$HURD_DIR/qemu.pid")" 2>/dev/null || { echo "QEMU exited" >&2; return 1; }
		sleep 10
	done
	log "guest is up after $((SECONDS - start)) s: $(ssh "${SSH_OPTS[@]}" root@127.0.0.1 uname -a)"
}

cmd_ssh() { ssh "${SSH_OPTS[@]}" root@127.0.0.1 "$@"; }

cmd_put() { # put SRC... DEST
	local dest=${*: -1}
	scp -q "${SCP_OPTS[@]}" "${@:1:$#-1}" "root@127.0.0.1:$dest"
}

cmd_get() { scp -q "${SCP_OPTS[@]}" -r "root@127.0.0.1:$1" "$2"; }

cmd_run_detached() {
	# A multi-hour build should not die with one SSH connection: run it under nohup in the
	# guest and poll its log.
	local cmd="$*"
	cmd_ssh "rm -f /root/job.rc /root/job.log; nohup sh -c '$cmd; echo \$? > /root/job.rc' > /root/job.log 2>&1 < /dev/null &"
	local off=0 finished=0 chunk=$HURD_DIR/job.chunk
	while :; do
		sleep 30
		# Look for the exit status first, then fetch the rest of the log, so the last lines
		# are never lost. Offsets are counted locally, so there is no race with the writer.
		cmd_ssh "test -f /root/job.rc" 2>/dev/null && finished=1
		if cmd_ssh "tail -c +$((off + 1)) /root/job.log" > "$chunk" 2>/dev/null; then
			cat "$chunk"
			off=$((off + $(wc -c < "$chunk")))
		fi
		if [ "$finished" = 1 ]; then
			return "$(cmd_ssh "cat /root/job.rc")"
		fi
	done
}

cmd_screendump() {
	python3 - "$HURD_DIR/monitor.sock" "$1" <<'EOF'
import socket, sys, time
s = socket.socket(socket.AF_UNIX); s.connect(sys.argv[1])
s.sendall(f"screendump {sys.argv[2]}\n".encode()); time.sleep(2); s.close()
EOF
}

cmd_stop() {
	cmd_ssh 'poweroff' 2>/dev/null || true
	local pid; pid=$(cat "$HURD_DIR/qemu.pid" 2>/dev/null || true)
	for _ in $(seq 60); do
		[ -n "$pid" ] && kill -0 "$pid" 2>/dev/null || return 0
		sleep 2
	done
	kill "$pid" 2>/dev/null || true
}

sub=${1:?usage: $0 fetch|prepare|boot|wait|ssh|put|get|run-detached|screendump|stop}
shift
case $sub in
fetch | prepare | boot | wait | ssh | put | get | screendump | stop) "cmd_$sub" "$@" ;;
run-detached) cmd_run_detached "$@" ;;
*) echo "unknown command $sub" >&2; exit 2 ;;
esac
