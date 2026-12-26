# libtorrent4j natives for FreeBSD, GNU/Hurd and Intel macOS

The desktop app streams torrents through [libtorrent4j](https://github.com/aldenml/libtorrent4j)
2.1.0-35. Upstream ships `libtorrent4j.so` only for Linux, Windows and macOS. Here we build the
same JNI library for **FreeBSD x86_64** and **Debian GNU/Hurd x86_64** in CI. The result is
two jars laid out like upstream's natives jars:

| jar | entry |
|---|---|
| `libtorrent4j-freebsd-2.1.0-35.jar` | `lib/freebsd-x86_64/libtorrent4j.so` |
| `libtorrent4j-hurd-2.1.0-35.jar` | `lib/hurd-x86_64/libtorrent4j.so` |

`TorrentStreamer.nativeResource` extracts `lib/<os>-<arch>/libtorrent4j.<ext>` from the
classpath and points `libtorrent4j.jni.path` at it.

## Running the workflow

1. On GitHub, open **Actions → Build libtorrent4j natives (FreeBSD, GNU/Hurd) → Run workflow**.
   Or use the CLI: `gh workflow run natives.yml -f targets=all`.
2. Inputs:
   - `targets`: `all`, `freebsd` or `hurd`.
   - `freebsd_release`: `14` means the newest 14.x.
   - `hurd_image`: a file name from
     <https://cdimage.debian.org/cdimage/ports/latest/hurd-amd64/>. Only the dated
     `debian-hurd-amd64-YYYYMMDD.img.tar.xz` names are stable, and old ones get removed over
     time. If the job says the name is not listed, pick a current one from the error message.
   - `hurd_mem` and `hurd_cpus`: the VM size.
3. Download the `libtorrent4j-natives-2.1.0-35` artifact. It contains both jars and
   `SHA256SUMS`. The `*-logs` artifacts hold the build logs, `readelf -d` output, the
   exported JNI list and the smoke-test output.
4. Commit the jars into `desktop/lib/`, next to `libtorrent4j-linux-2.1.0-35.jar`. Upstream's
   Linux jar is committed the same way. Record the SHA-256 in the commit message.

The workflow only runs on github.com, and only when started by hand. It needs no secrets and
publishes nothing.

## What a job does

Both jobs run `build-libtorrent4j.sh <platform-dir>`, which:

1. Clones `aldenml/libtorrent4j` at tag `v2.1.0-35` (commit `0245a7bd…`) with recursive
   submodules. It checks that commit and the pinned libtorrent commit (`62eae38e…`). The
   Java API jar in `desktop/lib` is 2.1.0-35, so the JNI library must come from exactly
   that source.
2. Builds the `torrent4j` target of `swig/CMakeLists.txt`, the same way as upstream's
   `linux.yml` (RelWithDebInfo, C++17, Ninja, the committed `libtorrent_jni.cpp`, no SWIG
   run). There are three changes:
   - It builds without `-g`. Code generation stays `-O2`.
   - It sets `CMAKE_POLICY_VERSION_MINIMUM=3.5`. Without it, CMake 4 rejects
     libdatachannel's subprojects.
   - It uses the bundled header-only Boost.JSON.

   Boost is therefore needed only at build time. OpenSSL is linked statically. If static
   linking does not work, the script falls back to the system's shared OpenSSL and says so
   in `notes.txt`.
3. Strips the library and prints `readelf -d`. It then checks that the exported
   `Java_org_libtorrent4j_*` functions are exactly the ones in upstream's Linux
   `libtorrent4j.so`: 3619 functions, compared by the SHA-256 of the sorted list. This
   check catches any ABI drift against the Java API jar.
4. Runs a native smoke test (`smoke/lt_smoke.cpp`). It starts a libtorrent session, waits
   for a listen socket, then stops.
5. If a JDK 11+ is present, runs a Java smoke test (`smoke/SmokeTest.java`). It uses the
   real API jar and `-Dlibtorrent4j.jni.path`, prints `os.name`/`os.arch`, and starts and
   stops `new SessionManager(false)`.

`make-jar.py` packages the stripped `.so` on the host. Its timestamps are fixed, so the
same `.so` always gives the same jar.

### FreeBSD (`freebsd-x86_64`)

- Runs in `vmactions/freebsd-vm` (QEMU on an Ubuntu runner) with 4 CPUs and 12 GB of RAM.
- Uses base clang/libc++ and the base system's OpenSSL (`/usr/lib/libssl.a`).
- Installs `cmake ninja boost-libs git openjdk17` with pkg. Boost is headers only here, and
  openjdk17 is only for the smoke test.
- Expected `NEEDED` libraries: `libc++.so.1`, `libcxxrt.so.1`, `libm.so.5`, `libgcc_s.so.1`,
  `libthr.so.3` and `libc.so.7`. All of these are part of the FreeBSD base system. If the
  log shows `libssl.so.*`/`libcrypto.so.*`, they come from base too (`/usr/lib`), so no pkg
  is needed at run time. They do tie the jar to the FreeBSD major version's OpenSSL.
- The desktop JVM reports `os.name=FreeBSD` and `os.arch=amd64`.

### Debian GNU/Hurd (`hurd-x86_64`)

- `hurd-vm.sh` runs on the Ubuntu runner:
  1. It enables `/dev/kvm` with the documented udev rule.
  2. It downloads the preinstalled hurd-amd64 image. The image is cached and is verified
     against the listing's `SHA512SUMS`. The listing has only MD5 and SHA-512 sums, not
     SHA-256; the log also prints the SHA-256.
  3. It grows the disk by 16 GB.
  4. It installs a fresh SSH key into `/root/.ssh/authorized_keys` with `debugfs`. The
     kernel never mounts the Hurd filesystem.
  5. It boots the image headless with KVM, using the image README's QEMU line: IDE disk,
     `-net nic,model=e1000` and user networking, with guest port 22 forwarded to
     `127.0.0.1:2222`.
- Login: per the image's README, `root` and `demo` have **no password** on the console.
  sshd is installed and starts at boot, but it refuses empty passwords. That is why the key
  is injected. Debian's default `PermitRootLogin prohibit-password` allows key login.
- Inside the guest, `hurd-provision.sh` runs `apt-get install build-essential cmake
  ninja-build libboost-dev libssl-dev git`. The archive is debian-ports sid for hurd-amd64,
  which has all of these: GCC 16, CMake 4.4, Boost 1.92 and OpenSSL 3.6.
- The build runs under `nohup` in the guest. The host polls its log, so a multi-hour build
  does not depend on one SSH connection.
- **No JDK.** Debian has no OpenJDK binaries for hurd-amd64 (or hurd-i386). There are only
  the arch-independent `-doc`/`-source` packages, and `default-jdk` maps to gcj. The Java
  smoke test is therefore skipped, and the native smoke test stands in for it. As a hint,
  the provisioning step prints what gcj/GNU Classpath reports for `os.name`/`os.arch`, plus
  `uname -s`/`-m`. An OpenJDK port would take `os.name` from `uname(2)`'s sysname, which is
  `GNU`, and `os.arch` from its build CPU, which is `amd64` on x86_64.
- **Patches and options needed on Hurd:**
  - `hurd-libtorrent-routes.patch`, applied to libtorrent. libtorrent's `enum_routes()` has
    no Hurd implementation and stops with `#error "don't know how to enumerate network
    routes on this platform"`. Debian's own libtorrent-rasterbar fails to build on
    hurd-amd64 and hurd-i386 for the same reason. The patch returns an empty route table on
    Hurd and keeps `0.0.0.0`/`[::]` listen sockets unexpanded, as libtorrent already does on
    Android. The side effect is that NAT-PMP cannot find a gateway. The build script refuses
    to build for Hurd without this file.
  - `webtorrent=OFF`. libdatachannel's usrsctp has no GNU/Hurd support. The JNI layer has no
    WebRTC entry points, so the JNI ABI check still passes.

### Intel macOS (`macos-x86_64`)

Upstream's `libtorrent4j-macos` jar holds only `lib/arm64/libtorrent4j.dylib`. The Intel
native is built in `build.yml` itself (the `macos` job's `x86_64` leg on `macos-15-intel`), not
in `natives.yml`, because every Intel `.dmg` needs it. It is cached by the hash of this
script and the smoke tests, so it only compiles again when they change.

- OpenSSL 3.5.10 is built from source (SHA-256 checked) as static libraries, with
  `-mmacosx-version-min=11.0`. Homebrew's OpenSSL targets the runner's macOS version.
- `MACOSX_DEPLOYMENT_TARGET=11.0`, so the library runs on Big Sur and later. Boost comes from
  Homebrew, headers only.
- `otool -L` must list only `/usr/lib` and `/System/Library` libraries. The script fails
  otherwise.
- `make-jar.py libtorrent4j.dylib x86_64 …` gives `libtorrent4j-macos-x86_64-2.1.0-35.jar`
  with `lib/x86_64/libtorrent4j.dylib`, the layout upstream uses for macOS
  (`TorrentStreamer.nativeResource` looks for `lib/<arch>/` on macOS).
- The JNI export check, the native smoke test and the Java smoke test all run, as on the
  other platforms.

## Local dry run (Linux)

```sh
WORK=/tmp/lt4j API_JAR=$PWD/desktop/lib/libtorrent4j-2.1.0-35.jar \
  sh packaging/natives/build-libtorrent4j.sh linux-x86_64
python3 packaging/natives/make-jar.py natives-out/linux-x86_64/libtorrent4j.so linux-x86_64 /tmp/test.jar
```

Note: libtorrent at this commit does not compile against OpenSSL 4.x, which made
`ASN1_STRING` opaque; the failure is in `torrent.cpp`'s `verify_peer_cert`. OpenSSL 3.x is
fine. That covers FreeBSD 14 base and Debian sid today.
