#!/usr/bin/env python3
"""Writes the Homebrew Channel repository for CosmiStream TV (LG webOS) next to the built .ipk:

    dist/webos-manifest.json   this release's app manifest (ipk URL, SHA-256, size)
    dist/webos-repo.json       a one-app repository in Homebrew Channel's format, pointing at that manifest

CI attaches both to the GitHub release, so this fixed URL always serves the newest one:
    https://github.com/BarisBayraktar/CosmiStream/releases/latest/download/webos-repo.json
Add it in Homebrew Channel (Settings → Extra repositories); updates then show up there.

    python3 tv-app/make-webos-repo.py <version> <tag>
"""
import hashlib
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
GH = "https://github.com/BarisBayraktar/CosmiStream"
APP_ID = "app.cosmistream.tv"


def main():
    version, tag = sys.argv[1], sys.argv[2]
    dist = os.path.join(HERE, "dist")
    ipk_name = f"{APP_ID}_{version}_all.ipk"
    ipk = os.path.join(dist, ipk_name)
    with open(ipk, "rb") as f:
        data = f.read()
    icon = "https://raw.githubusercontent.com/BarisBayraktar/CosmiStream/main/tv-app/webos/largeIcon.png"
    manifest = {
        "id": APP_ID,
        "version": version,
        "type": "web",
        "title": "CosmiStream",
        "appDescription": "Movies, series and Stremio add-on streams on your LG TV. Torrents and CloudStream / Kodi "
                          "sources play through CosmiStream on a computer on your network.",
        "iconUri": icon,
        "sourceUrl": "https://codefloe.com/BarisBayraktar/CosmiStream",
        "rootRequired": False,
        "ipkUrl": f"{GH}/releases/download/{tag}/{ipk_name}",
        "ipkHash": {"sha256": hashlib.sha256(data).hexdigest()},
        "ipkSize": len(data),
    }
    repo = {
        "paging": {"page": 1, "count": 1, "maxPage": 1, "itemsTotal": 1, "prevUrl": None, "nextUrl": None},
        "packages": [{
            "id": APP_ID,
            "title": "CosmiStream",
            "iconUri": icon,
            "manifestUrl": f"{GH}/releases/download/{tag}/webos-manifest.json",
            "manifest": manifest,
            "pool": "main",
            "category": "multimedia",
            "requirements": {"webosRelease": ">=5.0"},
            "shortDescription": "Libre media center: Stremio add-ons, direct streams, torrents through your PC",
        }],
    }
    for name, obj in (("webos-manifest.json", manifest), ("webos-repo.json", repo)):
        with open(os.path.join(dist, name), "w") as f:
            json.dump(obj, f, indent=2)
            f.write("\n")
    print("wrote", os.path.join(dist, "webos-repo.json"), "for", ipk_name, manifest["ipkHash"]["sha256"])


if __name__ == "__main__":
    main()
