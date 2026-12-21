#!/bin/sh
# Create a Forgejo (CodeFloe) release for a tag and attach files to it.
#
#   forgejo-release.sh create <tag>            create the release if it doesn't exist yet
#   forgejo-release.sh upload <tag> <file>...  attach files, replacing assets with the same name
#
# Needs FORGEJO_API (e.g. https://codefloe.com/api/v1/repos/<owner>/<repo>), FORGEJO_TOKEN, curl and jq.
# Optional TARGET_COMMIT: the commit to create the tag at if it doesn't exist on the Forgejo side yet.
# Tags with a pre-release suffix (v0.1.0-alpha, v1.0.0-rc1) are published as pre-releases.
set -eu
: "${FORGEJO_API:?FORGEJO_API is not set}" "${FORGEJO_TOKEN:?FORGEJO_TOKEN is not set}"
[ $# -ge 2 ] || { echo "usage: $0 create|upload <tag> [file...]" >&2; exit 2; }
cmd=$1 tag=$2
shift 2
auth="Authorization: token $FORGEJO_TOKEN"

case "$cmd" in
  create)
    if curl -fsS -o /dev/null -H "$auth" "$FORGEJO_API/releases/tags/$tag" 2>/dev/null; then
      echo "Release $tag already exists"
      exit 0
    fi
    case "$tag" in *-*) prerelease=true ;; *) prerelease=false ;; esac
    jq -n --arg tag "$tag" --argjson pre "$prerelease" --arg target "${TARGET_COMMIT:-}" \
      '{tag_name: $tag, name: ("CosmiStream " + $tag), prerelease: $pre,
        body: "Android APKs (one per ABI plus universal), GNU/Linux AppImage, Flatpak bundle and the self-hosted notifier jar."}
       + (if $target == "" then {} else {target_commitish: $target} end)' |
      curl -fsS -o /dev/null -H "$auth" -H "Content-Type: application/json" --data @- "$FORGEJO_API/releases"
    echo "Created release $tag (prerelease=$prerelease)"
    ;;
  upload)
    [ $# -ge 1 ] || { echo "no files to upload" >&2; exit 2; }
    release=$(curl -fsS -H "$auth" "$FORGEJO_API/releases/tags/$tag")
    id=$(printf '%s' "$release" | jq -r .id)
    for file in "$@"; do
      name=$(basename "$file")
      old=$(printf '%s' "$release" | jq -r --arg n "$name" '.assets[]? | select(.name == $n) | .id')
      if [ -n "$old" ]; then
        curl -fsS -o /dev/null -X DELETE -H "$auth" "$FORGEJO_API/releases/$id/assets/$old"
      fi
      curl -fsS -o /dev/null -H "$auth" -F "attachment=@$file" "$FORGEJO_API/releases/$id/assets?name=$name"
      echo "Uploaded $name"
    done
    ;;
  *)
    echo "unknown command: $cmd" >&2
    exit 2
    ;;
esac
