#!/bin/sh
# Build libtorrent4j.so / .dylib (the JNI library behind org.libtorrent4j 2.1.0-35) from the
# upstream tag, strip it, show its dynamic dependencies and smoke-test it.
#
#   build-libtorrent4j.sh <platform-dir>      e.g. freebsd-x86_64, hurd-x86_64, macos-x86_64, linux-x86_64
#
# POSIX sh on purpose: it runs unchanged inside the FreeBSD VM, the Debian GNU/Hurd VM,
# on an Intel macOS runner and on a Linux box (handy for a local dry run). Environment knobs (all optional):
#   WORK        work directory (source + build tree)          default: ./natives-work
#   SRC / BUILD libtorrent4j checkout / CMake build dir        default: $WORK/libtorrent4j, $WORK/build-<platform-dir>
#               (an existing checkout is reused; its commits are still verified)
#   OUT         where libtorrent4j.so and logs end up          default: ./natives-out/<platform-dir>
#   JOBS        parallel compile jobs                          default: CPU count
#   WEBTORRENT  ON/OFF (libtorrent's WebRTC transport)         default: ON
#   OPENSSL_STATIC  ON/OFF/auto (auto: try ON, fall back to OFF on link failure)   default: auto
#   OPENSSL_ROOT_DIR  passed to CMake when set
#   CC / CXX    compilers                                      default: CMake's choice
#   API_JAR     libtorrent4j-2.1.0-35.jar for the Java smoke test (skipped when unset or no JDK 11+)
#   JAVA        java launcher for that test                    default: java on PATH
set -eu

PLATFORM=${1:?usage: $0 <platform-dir, e.g. freebsd-x86_64>}
HERE=$(cd "$(dirname "$0")" && pwd)

# The Java API jar in desktop/lib is 2.1.0-35, so the JNI library must come from exactly
# this tag (and the libtorrent commit it pins), or native method signatures drift.
LT4J_REPO=https://github.com/aldenml/libtorrent4j.git
LT4J_TAG=v2.1.0-35
LT4J_COMMIT=0245a7bd0c479bf007e9d7f130e67048bd73204a
LIBTORRENT_COMMIT=62eae38e4beb80f8290dd230eb008830f5324b11

WORK=${WORK:-$PWD/natives-work}
OUT=${OUT:-$PWD/natives-out/$PLATFORM}
WEBTORRENT=${WEBTORRENT:-ON}
OPENSSL_STATIC=${OPENSSL_STATIC:-auto}
SRC=${SRC:-$WORK/libtorrent4j}
case $PLATFORM in
macos-*) MACOS=1 LIBFILE=libtorrent4j.dylib ;;
*) MACOS="" LIBFILE=libtorrent4j.so ;;
esac
BUILD=${BUILD:-$WORK/build-$PLATFORM}

ncpu() {
	nproc 2>/dev/null && return
	sysctl -n hw.ncpu 2>/dev/null && return
	getconf _NPROCESSORS_ONLN 2>/dev/null && return
	echo 1
}
JOBS=${JOBS:-$(ncpu)}

log() { printf '\n==> %s\n' "$*"; }

mkdir -p "$WORK" "$OUT"
log "platform $PLATFORM, $JOBS job(s), webtorrent=$WEBTORRENT, uname: $(uname -a)"

# ---- source -----------------------------------------------------------------------------
if [ ! -d "$SRC/.git" ]; then
	log "cloning $LT4J_REPO $LT4J_TAG with recursive submodules"
	git clone --depth 1 --branch "$LT4J_TAG" --recurse-submodules --shallow-submodules \
		"$LT4J_REPO" "$SRC"
fi
got=$(git -C "$SRC" rev-parse HEAD)
[ "$got" = "$LT4J_COMMIT" ] || { echo "libtorrent4j is at $got, expected $LT4J_COMMIT" >&2; exit 1; }
got=$(git -C "$SRC/swig/deps/libtorrent" rev-parse HEAD)
[ "$got" = "$LIBTORRENT_COMMIT" ] || { echo "libtorrent is at $got, expected $LIBTORRENT_COMMIT" >&2; exit 1; }
git -C "$SRC" submodule status --recursive

LT=$SRC/swig/deps/libtorrent

# ---- platform patches ---------------------------------------------------------------------
case $PLATFORM in
hurd-*)
	# libtorrent has a GNU/Hurd branch in config.hpp, but enum_routes() has no Hurd
	# implementation and stops at '#error "don't know how to enumerate network routes on
	# this platform"' (the same failure Debian's own libtorrent-rasterbar build hits on
	# hurd-amd64/hurd-i386). The patch returns an empty route table on Hurd and keeps
	# unspecified listen addresses unexpanded, exactly as libtorrent already does on Android.
	if ! grep -q 'defined TORRENT_HURD' "$LT/src/enum_net.cpp"; then
		patch=$HERE/hurd-libtorrent-routes.patch
		if [ ! -f "$patch" ]; then
			echo "missing $patch: libtorrent cannot be built for GNU/Hurd without it (see README.md)" >&2
			exit 1
		fi
		log "applying $(basename "$patch")"
		git -C "$LT" apply "$patch"
	fi
	# Debian sid's Hurd port has OpenSSL 4, where ASN1_STRING is opaque and the X509 name getters return const.
	if ! grep -q 'ASN1_STRING_get0_data(domain)' "$LT/src/torrent.cpp"; then
		patch=$HERE/hurd-libtorrent-openssl4.patch
		log "applying $(basename "$patch")"
		git -C "$LT" apply "$patch"
	fi
	;;
esac

# ---- configure + build ----------------------------------------------------------------------
# Same as upstream's linux.yml (RelWithDebInfo, C++17, Ninja, swig/ as the source dir), plus:
# * no -g: the result is stripped anyway, and debug info roughly doubles compile memory for
#   the 3 MB libtorrent_jni.cpp (matters inside a 4 GB Hurd VM). Code generation stays -O2.
# * CMAKE_POLICY_VERSION_MINIMUM=3.5: CMake 4 refuses libdatachannel's plog/usrsctp
#   (cmake_minimum_required < 3.5) otherwise.
# * boost_json lookup disabled: libtorrent then uses its bundled header-only Boost.JSON,
#   so the library needs nothing from Boost at run time (Boost is header-only otherwise).
set_openssl_static() {
	# swig/CMakeLists.txt hard-codes set(OPENSSL_USE_STATIC_LIBS ON); a -D cannot override a
	# normal variable, so flip it in the (throwaway) checkout when a static build fails.
	sed -i.bak "s/set(OPENSSL_USE_STATIC_LIBS [A-Z]*)/set(OPENSSL_USE_STATIC_LIBS $1)/" "$SRC/swig/CMakeLists.txt"
	rm -f "$SRC/swig/CMakeLists.txt.bak"
}

# A static libcrypto.a may itself use zlib / zstd (Debian builds OpenSSL with both). Those symbols must be
# linked too, or libtorrent4j.so ends up with unresolved references (and the smoke test fails to link).
# Debian keeps libz and libzstd in its base system, so linking them shared costs nothing.
openssl_extra_libs() {
	a=""
	for cand in "${OPENSSL_ROOT_DIR:+$OPENSSL_ROOT_DIR/lib/libcrypto.a}" "$(${CC:-cc} -print-file-name=libcrypto.a 2>/dev/null)"; do
		[ -n "$cand" ] && [ -f "$cand" ] && { a=$cand; break; }
	done
	[ -n "$a" ] || return 0
	extra=""
	nm "$a" 2>/dev/null | grep -q ' U inflateInit_$' && extra="$extra -lz"
	nm "$a" 2>/dev/null | grep -q ' U ZSTD_compress$' && extra="$extra -lzstd"
	printf '%s' "${extra# }"
}

configure_and_build() {
	rm -rf "$BUILD"
	EXTRA_LIBS=""
	grep -q 'set(OPENSSL_USE_STATIC_LIBS ON)' "$SRC/swig/CMakeLists.txt" && EXTRA_LIBS=$(openssl_extra_libs)
	[ -n "$EXTRA_LIBS" ] && log "static libcrypto needs: $EXTRA_LIBS"
	set -- \
		-DCMAKE_BUILD_TYPE=RelWithDebInfo \
		"-DCMAKE_CXX_FLAGS_RELWITHDEBINFO=-O2 -DNDEBUG" \
		"-DCMAKE_C_FLAGS_RELWITHDEBINFO=-O2 -DNDEBUG" \
		-DCMAKE_CXX_STANDARD=17 \
		-DCMAKE_POLICY_VERSION_MINIMUM=3.5 \
		-DCMAKE_DISABLE_FIND_PACKAGE_boost_json=ON \
		-Dwebtorrent="$WEBTORRENT"
	# Appended at the end of every link line, after libcrypto.a, where they resolve its references.
	[ -n "$EXTRA_LIBS" ] && set -- "$@" "-DCMAKE_CXX_STANDARD_LIBRARIES=$EXTRA_LIBS"
	[ -n "${OPENSSL_ROOT_DIR:-}" ] && set -- "$@" -DOPENSSL_ROOT_DIR="$OPENSSL_ROOT_DIR"
	[ -n "${CC:-}" ] && set -- "$@" -DCMAKE_C_COMPILER="$CC"
	[ -n "${CXX:-}" ] && set -- "$@" -DCMAKE_CXX_COMPILER="$CXX"
	cmake "$@" -B "$BUILD" -G Ninja "$SRC/swig" || return 1
	# Without OpenSSL libtorrent silently builds without TLS (no HTTPS trackers, no SSL
	# torrents); upstream's binaries have it, so treat that as a failure.
	if ! grep -q -- '-DTORRENT_USE_OPENSSL' "$BUILD/build.ninja"; then
		echo "Could NOT find OpenSSL: libtorrent was configured without TORRENT_USE_OPENSSL" >&2
		return 1
	fi
	cmake --build "$BUILD" --target torrent4j -j "$JOBS" || return 1
}

# Live output (an emulated build is long) and a log to grep; success is signalled by a
# marker file because a pipeline only reports tee's status in POSIX sh.
run_build() { # $1 = log name
	rm -f "$OUT/.build-ok"
	{ configure_and_build && touch "$OUT/.build-ok"; } 2>&1 | tee "$OUT/build-$1.log"
	[ -f "$OUT/.build-ok" ]
}

start=$(date +%s)
case $OPENSSL_STATIC in
ON | OFF)
	set_openssl_static "$OPENSSL_STATIC"
	run_build "openssl-$OPENSSL_STATIC"
	;;
auto)
	set_openssl_static ON
	if ! run_build openssl-static; then
		# Retry only when the failure is about finding/linking static OpenSSL (e.g. no
		# libssl.a, or an archive built without -fPIC); any other error is real.
		if grep -Eq 'Could NOT find OpenSSL|recompile with -fPIC|can not be used when making a shared object|libssl\.a|libcrypto\.a' \
			"$OUT/build-openssl-static.log"; then
			log "static OpenSSL did not work; retrying with the system's shared OpenSSL"
			OPENSSL_STATIC=OFF
			set_openssl_static OFF
			run_build openssl-shared
		else
			exit 1
		fi
	fi
	;;
*) echo "OPENSSL_STATIC must be ON, OFF or auto" >&2; exit 1 ;;
esac
rm -f "$OUT/.build-ok"
log "build took $(($(date +%s) - start)) s (OpenSSL static: $OPENSSL_STATIC)"

# ---- strip + inspect ------------------------------------------------------------------------
lib=$(find "$BUILD" -maxdepth 1 -name "$LIBFILE" | head -n 1)
[ -n "$lib" ] || { echo "$LIBFILE not found in $BUILD" >&2; exit 1; }
LIB=$OUT/$LIBFILE
cp "$lib" "$LIB"
chmod 0755 "$LIB"
if [ -n "$MACOS" ]; then
	# Same as upstream's macos.yml: drop debug and local symbols, keep the exported JNI ones.
	strip -S -x "$LIB"
	log "otool -L (linked libraries) and minimum macOS version"
	otool -L "$LIB" | tee "$OUT/otool-L.txt"
	otool -l "$LIB" | grep -A3 -E 'LC_BUILD_VERSION|LC_VERSION_MIN_MACOSX' | tee "$OUT/min-macos.txt"
	# Only system libraries may be linked: Homebrew / local paths don't exist on users' Macs.
	tail -n +2 "$OUT/otool-L.txt" | awk '{ print $1 }' > "$OUT/needed.txt"
	if grep -Ev '^(/usr/lib/|/System/Library/|@rpath/libtorrent4j)' "$OUT/needed.txt"; then
		echo "libtorrent4j.dylib links a non-system library (above)" >&2
		exit 1
	fi
else
	strip --strip-unneeded "$LIB" 2>/dev/null || strip "$LIB"
	log "readelf -d (dynamic section)"
	readelf -d "$LIB" | tee "$OUT/readelf-d.txt"
	grep NEEDED "$OUT/readelf-d.txt" | sed 's/.*\[\(.*\)\].*/\1/' > "$OUT/needed.txt"
fi
log "NEEDED: $(tr '\n' ' ' < "$OUT/needed.txt")"
if grep -Eq 'libssl|libcrypto' "$OUT/needed.txt"; then
	echo "NOTE: OpenSSL is linked dynamically; the target system needs the matching libssl/libcrypto" | tee -a "$OUT/notes.txt"
fi
if grep -q 'libboost' "$OUT/needed.txt"; then
	echo "NOTE: Boost is linked dynamically; the target system needs the matching boost libs" | tee -a "$OUT/notes.txt"
fi
# ABI check against the Java API jar: the set of exported JNI entry points must be exactly
# the one in upstream's lib/x86_64/libtorrent4j.so from libtorrent4j-linux-2.1.0-35.jar
# (3619 functions; sha256 of the C-locale-sorted name list, one per line).
JNI_EXPORTS_COUNT=3619
JNI_EXPORTS_SHA256=6f3e7c6b374f3dfbfa28687e462ff942982daa31e0b817b16956cc3a6c609f0d
if [ -n "$MACOS" ]; then
	# Mach-O symbol names carry a leading underscore.
	nm -gU "$LIB" | awk '$2 == "T" && $3 ~ /^_Java_/ { print substr($3, 2) }' | LC_ALL=C sort > "$OUT/jni-exports.txt"
else
	nm -D --defined-only "$LIB" | awk '$2 == "T" && $3 ~ /^Java_/ { print $3 }' |
		LC_ALL=C sort > "$OUT/jni-exports.txt"
fi
jni_count=$(wc -l < "$OUT/jni-exports.txt" | tr -d ' ')
if command -v sha256sum >/dev/null 2>&1; then
	jni_sha=$(sha256sum < "$OUT/jni-exports.txt" | cut -d ' ' -f 1)
elif command -v sha256 >/dev/null 2>&1; then
	jni_sha=$(sha256 -q < "$OUT/jni-exports.txt") # FreeBSD
else
	jni_sha=$(shasum -a 256 < "$OUT/jni-exports.txt" | cut -d ' ' -f 1) # macOS
fi
log "exported JNI functions: $jni_count (sha256 $jni_sha)"
if [ "$jni_count" != "$JNI_EXPORTS_COUNT" ] || [ "$jni_sha" != "$JNI_EXPORTS_SHA256" ]; then
	echo "JNI exports differ from upstream 2.1.0-35 (expected $JNI_EXPORTS_COUNT / $JNI_EXPORTS_SHA256)" >&2
	exit 1
fi
ls -l "$LIB"

# ---- native smoke test ----------------------------------------------------------------------
# Start a real libtorrent session (the same code the JNI library wraps), wait for a listen
# socket, then shut down. It is compiled with the exact defines/includes/libraries ninja
# used for torrent4j, so it exercises the same static libtorrent build.
log "native smoke test (libtorrent session start/stop)"
ninja_var() { # $1 = variable name in the torrent4j blocks of build.ninja
	awk -v want="$1" '
		/^build / { inblk = ($0 ~ /torrent4j\.dir\/libtorrent_jni\.cpp\.o:/ || $0 ~ /libtorrent4j\.(so|dylib):/) }
		inblk && $1 == want && $2 == "=" { sub(/^[ \t]*[A-Z_]+ = /, ""); print; exit }
	' "$BUILD/build.ninja"
}
defines=$(ninja_var DEFINES)
includes=$(ninja_var INCLUDES)
flags=$(ninja_var FLAGS)
libs=$(ninja_var LINK_LIBRARIES)
cxx=$(sed -n 's/^CMAKE_CXX_COMPILER:[A-Z]*=//p' "$BUILD/CMakeCache.txt")
# shellcheck disable=SC2086 # word splitting of the flag lists is intended
(cd "$BUILD" && "$cxx" $defines $includes $flags -fvisibility=default \
	-o "$BUILD/lt-smoke" "$HERE/smoke/lt_smoke.cpp" $libs ${EXTRA_LIBS:-} -lpthread)
"$BUILD/lt-smoke" 2>&1 | tee "$OUT/native-smoke.txt"

# ---- Java smoke test --------------------------------------------------------------------------
java_bin=${JAVA:-java}
if [ -n "${API_JAR:-}" ] && command -v "$java_bin" >/dev/null 2>&1; then
	log "Java smoke test with $($java_bin -version 2>&1 | head -n 1)"
	"$java_bin" -Dlibtorrent4j.jni.path="$LIB" -cp "$API_JAR" \
		"$HERE/smoke/SmokeTest.java" 2>&1 | tee "$OUT/java-smoke.txt"
	grep -q '^SMOKE OK' "$OUT/java-smoke.txt"
else
	log "Java smoke test skipped (API_JAR unset or no '$java_bin' on PATH)"
	echo "java smoke test skipped" > "$OUT/java-smoke.txt"
fi

log "done: $LIB"
