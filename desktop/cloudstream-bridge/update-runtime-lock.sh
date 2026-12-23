#!/bin/sh
# Re-resolves the CloudStream runtime (library-jvm + transitive deps + dex2jar) with coursier and
# rewrites desktop/src/main/resources/cloudstream/runtime.lock with each jar's URL and SHA-256.
# Usage: update-runtime-lock.sh [library-jvm version]   (default: version currently in the lock)
set -eu
ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)"
LOCK="$ROOT/desktop/src/main/resources/cloudstream/runtime.lock"
VER="${1:-$(grep -o 'library-jvm/[^/]*' "$LOCK" | head -n1 | cut -d/ -f2)}"
D2J="${D2J_VERSION:-2.4.39}"
WORK="$ROOT/build/cs-lock"
mkdir -p "$WORK"
[ -f "$WORK/coursier.jar" ] || curl -fsSL -o "$WORK/coursier.jar" https://github.com/coursier/coursier/releases/download/v2.1.24/coursier.jar
export COURSIER_CACHE="$WORK/cache"
{
  java -jar "$WORK/coursier.jar" fetch -r jitpack -r https://maven.google.com \
    "com.github.recloudstream.cloudstream:library-jvm:$VER"
  java -jar "$WORK/coursier.jar" fetch "de.femtopedia.dex2jar:dex-translator:$D2J"
} | sort -u > "$WORK/jars.txt"
{
  echo "# CloudStream plugin runtime for CosmiStream Desktop: CloudStream library (JVM) + dependencies + dex2jar."
  echo "# Format: <sha256> <url>. Downloaded on first CloudStream use into ~/.config/cosmistream/cloudstream-runtime/."
  echo "# Regenerate with desktop/cloudstream-bridge/update-runtime-lock.sh"
  while read -r f; do
    echo "$(sha256sum "$f" | cut -d' ' -f1) https://${f#"$COURSIER_CACHE"/https/}"
  done < "$WORK/jars.txt"
} > "$LOCK"
echo "Updated $LOCK ($(grep -vc '^#' "$LOCK") jars)"
