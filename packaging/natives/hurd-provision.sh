#!/bin/sh
# Runs as root inside the Debian GNU/Hurd guest: install the build dependencies.
set -eu
export DEBIAN_FRONTEND=noninteractive

uname -a
cat /etc/debian_version || true
grep -rhv '^#' /etc/apt/sources.list /etc/apt/sources.list.d 2>/dev/null | grep . || true

# The image points at deb.debian.org/debian-ports (sid + unreleased). If this fails with a
# key error, the image is older than the current debian-ports signing key: rerun the
# workflow with a newer hurd_image.
apt-get update
apt-get install -y --no-install-recommends \
	build-essential cmake ninja-build libboost-dev libssl-dev git ca-certificates binutils \
	zlib1g-dev libzstd-dev # Debian's static libcrypto.a uses zlib and zstd

# Debian ships no OpenJDK binaries for hurd-amd64 or hurd-i386 (only the arch:all -doc and
# -source packages; default-jdk there means gcj). Use one if that ever changes.
rm -f /root/java-path
for v in 25 21 17; do
	if apt-cache policy "openjdk-$v-jdk-headless" 2>/dev/null | grep -q 'Candidate: [0-9]'; then
		apt-get install -y --no-install-recommends "openjdk-$v-jdk-headless"
		command -v java > /root/java-path
		break
	fi
done

# Best effort: what a JVM on this system reports, via GCJ/GNU Classpath (OpenJDK takes
# os.name from uname(2) sysname as well). Never fails the job.
if [ ! -f /root/java-path ] && apt-get install -y --no-install-recommends gcj-jdk; then
	mkdir -p /root/props && cd /root/props
	cat > Props.java <<'EOF'
public class Props {
    public static void main(String[] a) {
        for (String p : new String[] {"os.name", "os.arch", "os.version", "java.version", "java.vm.name"})
            System.out.println("gcj " + p + "=" + System.getProperty(p));
    }
}
EOF
	{ gcj -C Props.java && gij -cp . Props; } || echo "gcj probe failed (ignored)"
fi
echo "uname -s=$(uname -s) uname -m=$(uname -m) uname -r=$(uname -r)"
df -h /
