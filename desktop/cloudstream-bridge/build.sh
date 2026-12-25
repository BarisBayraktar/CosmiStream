#!/bin/sh
# Builds desktop/src/main/resources/cloudstream/cloudstream-bridge.jar: the small adapter that lets
# CosmiStream Desktop run CloudStream .cs3 plugins (see CloudStreamRuntime.java).
#
# It is compiled against the pinned runtime jars in desktop/src/main/resources/cloudstream/runtime.lock,
# which are downloaded (and SHA-256 checked) into $CS_RUNTIME_CACHE (default build/cloudstream-runtime).
# Run it before compiling the desktop app; without the jar the app falls back to its built-in scraper.
set -eu
ROOT="$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)"
JAVAC="${JAVAC:-javac}"
JAR="${JAR:-jar}"
LOCK="$ROOT/desktop/src/main/resources/cloudstream/runtime.lock"
CACHE="${CS_RUNTIME_CACHE:-$ROOT/build/cloudstream-runtime}"
OUT="$ROOT/desktop/src/main/resources/cloudstream/cloudstream-bridge.jar"
WORK="$ROOT/build/cloudstream-bridge"

mkdir -p "$CACHE" "$WORK"
CP=""
grep -v '^#' "$LOCK" | while read -r sha url; do
  [ -n "${sha:-}" ] || continue
  f="$CACHE/$(printf %s "$sha" | cut -c1-12)-${url##*/}"
  if [ ! -f "$f" ]; then
    # Maven Central / JitPack rate-limit busy CI runners (HTTP 429): retry patiently. curl honours Retry-After.
    curl -fsSL --retry 8 --retry-connrefused --retry-max-time 600 -o "$f.part" "$url"
    got="$(sha256sum "$f.part" | cut -d' ' -f1)"
    if [ "$got" != "$sha" ]; then
      echo "checksum mismatch: $url" >&2
      rm -f "$f.part"
      exit 1
    fi
    mv "$f.part" "$f"
  fi
done
for f in "$CACHE"/*.jar; do CP="$CP:$f"; done

rm -rf "$WORK/api" "$WORK/classes"
mkdir -p "$WORK/api" "$WORK/classes"
# The JDK-only contract the bridge implements (loaded from the app's own class loader at runtime).
"$JAVAC" --release 17 -d "$WORK/api" \
  "$ROOT/desktop/src/main/java/app/cosmistream/CloudStreamEngine.java" \
  "$ROOT/desktop/src/main/java/app/cosmistream/SniBypass.java" \
  "$ROOT/desktop/src/main/java/app/cosmistream/CloudflareSolver.java" \
  "$ROOT/desktop/src/main/java/app/cosmistream/Platform.java" \
  "$ROOT/desktop/src/main/java/app/cosmistream/Libre.java" \
  "$ROOT/desktop/src/main/java/app/cosmistream/Json.java"
"$JAVAC" --release 17 -nowarn -cp "$WORK/api$CP" -d "$WORK/classes" \
  $(find "$ROOT/desktop/cloudstream-bridge/src" -name '*.java')
# The contract classes go into the jar too: in-process they are shadowed by the app's own copies (parent-first
# class loading); the sandboxed worker JVM (app.cosmistream.CloudStreamWorker) has only this jar + the runtime.
"$JAR" --create --file "$OUT" -C "$WORK/classes" . -C "$WORK/api" .
echo "Built $OUT"
