#!/bin/sh
set -eu
ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
mkdir -p "$ROOT/dist" "$ROOT/build"
flatpak remote-add --user --if-not-exists flathub https://flathub.org/repo/flathub.flatpakrepo
flatpak install --user -y flathub \
  org.freedesktop.Platform//24.08 \
  org.freedesktop.Sdk//24.08 \
  org.freedesktop.Sdk.Extension.openjdk17//24.08
flatpak-builder --user --force-clean \
  --repo="$ROOT/build/flatpak-repo" \
  "$ROOT/build/flatpak" \
  "$ROOT/packaging/flatpak/app.cosmistream.CosmiStream.yml"
flatpak build-bundle \
  "$ROOT/build/flatpak-repo" \
  "$ROOT/dist/CosmiStream-x86_64.flatpak" \
  app.cosmistream.CosmiStream
