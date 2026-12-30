#!/usr/bin/env python3
"""Every library Gradle may download is either named in THIRD-PARTY-NOTICES.md or listed as a build-only tool.

A new component in gradle/verification-metadata.xml fails this until someone decides which it is:
  - it ships in an app: add `group:name` to THIRD-PARTY-NOTICES.md with its version, licence (from its POM) and source;
  - it only builds or tests: add group:name to packaging/notices-build-only.txt.
Components are matched by group:name, not version: check the version and licence when you update one. A library that
moves from build-only into an app is not noticed: take it off the build-only list when you add it as a dependency.
"""
import pathlib
import re
import sys
import xml.etree.ElementTree as ET

root = pathlib.Path(__file__).resolve().parent.parent
ns = "{https://schema.gradle.org/dependency-verification}"
tree = ET.parse(root / "gradle" / "verification-metadata.xml")
components = {f"{c.get('group')}:{c.get('name')}" for c in tree.iter(ns + "component")}
if not components:
    sys.exit("no components found in gradle/verification-metadata.xml")
named = set(re.findall(r"`([\w.\-]+:[\w.\-]+)`", (root / "THIRD-PARTY-NOTICES.md").read_text(encoding="utf-8")))
build_only = {line.strip() for line in (root / "packaging" / "notices-build-only.txt").read_text().splitlines()
              if line.strip() and not line.startswith("#")}
missing = sorted(components - named - build_only)
for name in missing:
    print(f"::error file=THIRD-PARTY-NOTICES.md::{name} is neither in THIRD-PARTY-NOTICES.md "
          "nor in packaging/notices-build-only.txt")
if missing:
    sys.exit(1)
print(f"third-party notices: {len(components)} components, {len(components & named)} shipped, the rest build-only")
