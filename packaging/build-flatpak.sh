#!/bin/sh
set -eu
ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
mkdir -p "$ROOT/dist" "$ROOT/build"
# The runtimes, SDK extension (and org.flatpak.Builder below) are Flathub's current builds of these branches: moving
# targets, verified by Flatpak's repository signature. The sources the manifest builds are pinned (commit / SHA-256).
flatpak remote-add --user --if-not-exists flathub https://flathub.org/repo/flathub.flatpakrepo
flatpak install --user -y flathub \
  org.freedesktop.Platform//26.08 \
  org.freedesktop.Sdk//26.08 \
  org.freedesktop.Sdk.Extension.openjdk17//26.08
# flatpak-builder from the system, or Flathub's org.flatpak.Builder when the distribution package isn't installed.
if command -v flatpak-builder >/dev/null 2>&1; then
  set -- flatpak-builder
else
  flatpak install --user -y flathub org.flatpak.Builder
  set -- flatpak run --filesystem="$ROOT" org.flatpak.Builder
fi
"$@" --user --force-clean \
  --repo="$ROOT/build/flatpak-repo" \
  "$ROOT/build/flatpak" \
  "$ROOT/packaging/flatpak/app.cosmistream.CosmiStream.yml"
flatpak build-bundle \
  "$ROOT/build/flatpak-repo" \
  "$ROOT/dist/CosmiStream-x86_64.flatpak" \
  app.cosmistream.CosmiStream
