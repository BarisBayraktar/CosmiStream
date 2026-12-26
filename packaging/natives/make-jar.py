#!/usr/bin/env python3
"""Package a native library as a resource jar, laid out like upstream's natives jars.

    make-jar.py <libtorrent4j.so|.dylib> <platform-dir> <out.jar>
    e.g. make-jar.py out/libtorrent4j.so freebsd-x86_64 libtorrent4j-freebsd-2.1.0-35.jar
         make-jar.py out/libtorrent4j.dylib x86_64 libtorrent4j-macos-x86_64-2.1.0-35.jar

The jar holds lib/, lib/<platform-dir>/ and lib/<platform-dir>/<file name> (no manifest,
same as libtorrent4j-linux-2.1.0-35.jar). Entry timestamps and permissions are fixed, so the
same .so always gives a byte-identical jar.
"""
import os
import sys
import zipfile

FIXED_TIME = (2024, 11, 18, 0, 0, 0)  # upstream 2.1.0-35 release day


def entry(name, mode):
    info = zipfile.ZipInfo(name, date_time=FIXED_TIME)
    info.create_system = 3  # unix, so external_attr carries the mode
    info.external_attr = mode << 16
    return info


def main():
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    lib, platform, out = sys.argv[1:]
    with open(lib, "rb") as f:
        data = f.read()
    name = os.path.basename(lib)
    if name.endswith(".dylib"):
        if data[:4] != b"\xcf\xfa\xed\xfe":  # 64-bit Mach-O, little-endian
            sys.exit(f"{lib} is not a 64-bit Mach-O file")
    elif data[:4] != b"\x7fELF":
        sys.exit(f"{lib} is not an ELF file")
    with zipfile.ZipFile(out, "w") as jar:
        for d in ("lib/", f"lib/{platform}/"):
            jar.writestr(entry(d, 0o40755), b"")
        info = entry(f"lib/{platform}/{name}", 0o100755)
        info.compress_type = zipfile.ZIP_DEFLATED
        jar.writestr(info, data, compresslevel=9)
    print(f"{out}: lib/{platform}/{name} ({len(data)} bytes)")


if __name__ == "__main__":
    main()
