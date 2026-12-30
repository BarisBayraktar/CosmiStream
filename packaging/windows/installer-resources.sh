#!/usr/bin/env bash
# The jpackage --resource-dir for the Windows installers: the main.wxs of the JDK doing the build, plus one step on
# uninstall that runs "CosmiStream.exe --unregister-links" (the app removes its own link entries, never anyone else's)
# before the files are deleted. Nothing of jpackage's template is kept in this repository, so it can't get out of step
# with the JDK. Fails (and writes no main.wxs) when the template isn't what this expects.
#
#   installer-resources.sh <out dir> [main.wxs]     without main.wxs: taken from the running JDK's jdk.jpackage module
set -euo pipefail
out=${1:?output folder}
src=${2:-}
mkdir -p "$out"

if [ -z "$src" ]; then
  home="$(java -XshowSettings:properties -version 2>&1 | sed -n 's/^ *java\.home = //p' | tr -d '\r')"
  jmod_file="$home/jmods/jdk.jpackage.jmod"
  if command -v cygpath >/dev/null; then # Git Bash: $home is a Windows path, which only the tool itself takes
    home="$(cygpath -u "$home")" jmod_file="$(cygpath -w "$jmod_file")"
  fi
  (cd "$out" && "$home/bin/jmod" extract --dir jmod "$jmod_file")
  src="$out/jmod/classes/jdk/jpackage/internal/resources/main.wxs"
fi

# The exe is still there before RemoveFiles. Not on an upgrade (the new version keeps the links), and a failure never
# stops the uninstall (Return="ignore").
if ! awk '
  /<InstallExecuteSequence>/ {
    print "    <CustomAction Id=\"CosmiUnregisterLinks\" Directory=\"INSTALLDIR\""
    print "      ExeCommand=\"&quot;[INSTALLDIR]CosmiStream.exe&quot; --unregister-links\""
    print "      Execute=\"deferred\" Impersonate=\"yes\" Return=\"ignore\" />"
    opened++
  }
  /<\/InstallExecuteSequence>/ {
    print "      <Custom Action=\"CosmiUnregisterLinks\" Before=\"RemoveFiles\">REMOVE=\"ALL\" AND NOT UPGRADINGPRODUCTCODE</Custom>"
    closed++
  }
  { print }
  END { exit !(opened == 1 && closed == 1) }
' "$src" > "$out/main.wxs.new" || ! grep -q 'Directory Id="TARGETDIR"' "$out/main.wxs.new"; then
  rm -f -- "${out:?}/main.wxs.new"
  echo "this JDK's main.wxs isn't the expected one" >&2
  exit 1
fi
mv -- "$out/main.wxs.new" "$out/main.wxs"
