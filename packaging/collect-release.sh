#!/usr/bin/env bash
# The release's files, from the artifacts of the build jobs (build.yml; bash 4+).
#
#   collect-release.sh <downloaded> <code version> <tag version> <out>
#
# <downloaded> holds one folder per artifact. Only the files each job is meant to produce are moved to <out>, which is
# what gets signed and published: any other file in one of these artifacts stops the release, and artifacts not listed
# here are left out (so a new release file needs a "take" line). Also writes <out>/SHA256SUMS: a "# CosmiStream
# <tag version>" line, then sha256sum lines sorted by file name. webos-*.json are released but not listed in it.
set -euo pipefail
shopt -s nullglob dotglob
src=${1:?downloaded folder} V=${2:?code version} tag_version=${3:?tag version} out=${4:?output folder}
mkdir "$out"

take() { # <artifact> <allowed file name or pattern>...
  local dir="$src/$1" f name pattern ok
  shift
  for f in "$dir"/*; do
    name="${f##*/}" ok=
    for pattern in "$@"; do
      if [[ $name == $pattern && -f $f && ! -L $f ]]; then ok=1; fi
    done
    if [ -z "$ok" ]; then
      echo "::error::unexpected file in ${dir#"$src"/}: $name" >&2
      exit 1
    fi
    # A natives jar that is already there stays (not mv -n: on Ubuntu 24.04 it fails when it skips a file).
    [ -e "$out/$name" ] || mv -- "$f" "$out/"
  done
}
take CosmiStream-Android android-app-{arm64-v8a,armeabi-v7a,x86,x86_64,universal}-release.apk \
  "CosmiStream-TV-$V-"{arm64,armv7,x86_64,x86}.apk
take CosmiStream-AppImage CosmiStream-x86_64.AppImage
take CosmiStream-Flatpak CosmiStream-x86_64.flatpak
take CosmiStream-Notifier cosmistream-notifier.jar
take CosmiStream-Linux-arm64 "CosmiStream-$V-linux-arm64.tar.gz"
take CosmiStream-Windows-x86_64 "CosmiStream-$V-windows-x86_64".{zip,msi,exe}
take CosmiStream-Windows-arm64 "CosmiStream-$V-windows-arm64".{zip,msi,exe}
take CosmiStream-macOS-arm64 "CosmiStream-$V-macos-arm64.dmg"
take CosmiStream-macOS-x86_64 "CosmiStream-$V-macos-x86_64.dmg"
take CosmiStream-Portable "CosmiStream-$V-unix-portable.tar.gz" "CosmiStream-Libre-$V-portable.tar.gz"
take CosmiStream-TV-Tizen "CosmiStream-$V.wgt"
take CosmiStream-TV-webOS "app.cosmistream.tv_${V}_all.ipk" webos-repo.json webos-manifest.json
# The natives jobs' own jars first; the portable job's copy only fills in jars committed to desktop/lib.
take libtorrent4j-freebsd-jar 'libtorrent4j-freebsd-[0-9]*.jar' 'libtorrent4j-freebsd-[0-9]*.jar.sha256'
take libtorrent4j-hurd-jar 'libtorrent4j-hurd-[0-9]*.jar' 'libtorrent4j-hurd-[0-9]*.jar.sha256'
rm -f -- "${out:?}"/*.sha256
if [ -d "$src/CosmiStream-libtorrent4j-natives" ]; then
  take CosmiStream-libtorrent4j-natives 'libtorrent4j-freebsd-[0-9]*.jar' 'libtorrent4j-hurd-[0-9]*.jar'
fi

# The required ones; everything else is included when its job built it.
for name in android-app-{arm64-v8a,armeabi-v7a,x86,x86_64,universal}-release.apk \
    "CosmiStream-TV-$V-"{arm64,armv7,x86_64,x86}.apk \
    CosmiStream-x86_64.AppImage CosmiStream-x86_64.flatpak cosmistream-notifier.jar; do
  [ -f "$out/$name" ] || { echo "::error::missing release file: $name" >&2; exit 1; }
done

cd "$out"
released=(*.apk *.AppImage *.flatpak cosmistream-notifier.jar *-linux-arm64.tar.gz
  *-windows-x86_64.{zip,msi,exe} *-windows-arm64.{zip,msi,exe} *-macos-arm64.dmg *-macos-x86_64.dmg *portable.tar.gz
  *.wgt *.ipk libtorrent4j-freebsd-*.jar libtorrent4j-hurd-*.jar)
# The first line binds the files to this version (sha256sum skips comments; the apps insist on it).
printf '# CosmiStream %s\n' "$tag_version" > SHA256SUMS
printf '%s\0' "${released[@]}" | LC_ALL=C sort -z | xargs -0 sha256sum -- >> SHA256SUMS
