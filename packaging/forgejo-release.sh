#!/bin/sh
# Create a Forgejo (CodeFloe) release for a tag, attach/link assets, and prune old attachments.
#
#   forgejo-release.sh create <tag>                       create the release if it doesn't exist yet
#   forgejo-release.sh upload <tag> <file>...             upload files, replacing assets with the same name
#   forgejo-release.sh link <tag> <base-url> <name>...    attach external asset URLs (<base-url>/<basename>)
#   forgejo-release.sh prune <base-url> [keep]            replace uploaded attachments on older releases
#                                                         (and optional EXTERNAL_ASSET_REGEX matches on kept
#                                                         releases) with external links to <base-url>/<tag>/<name>
#
# Needs FORGEJO_API (e.g. https://codefloe.com/api/v1/repos/<owner>/<repo>), FORGEJO_TOKEN (optional when
# DRY_RUN=1 for prune on a public repo), curl and jq.
# Optional env vars:
#   TARGET_COMMIT         commit to create the tag at if it doesn't exist on the Forgejo side yet
#   EXTERNAL_ASSET_REGEX  ERE of asset names to convert to external links even on kept releases (prune)
#   KEEP_ASSET_REGEX      ERE of asset names that are never converted to external links (prune); default
#                         keeps the update-signing files SHA256SUMS and SHA256SUMS.sig hosted on CodeFloe
#   DRY_RUN=1             preview prune actions without modifying CodeFloe
# Tags with a pre-release suffix (v0.1.0-alpha, v1.0.0-rc1) are published as pre-releases.
set -eu
: "${FORGEJO_API:?FORGEJO_API is not set}"
[ $# -ge 2 ] || { echo "usage: $0 create|upload|link|prune ..." >&2; exit 2; }
cmd=$1
shift

DRY_RUN=${DRY_RUN:-0}
FORGEJO_TOKEN=${FORGEJO_TOKEN:-}
if [ "$cmd" != "prune" ] || [ "$DRY_RUN" != "1" ]; then
  : "${FORGEJO_TOKEN:?FORGEJO_TOKEN is not set}"
fi

# Scratch space (auth header file, prune plan); removed on exit.
work_dir=$(mktemp -d)
trap 'rm -rf "$work_dir"' EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

# The token never appears on a command line (visible to other processes via ps / /proc): it goes into a
# mode-600 header file, written with the shell's printf builtin, that curl reads with -H @file.
auth_header="$work_dir/auth-header"
if [ -n "$FORGEJO_TOKEN" ]; then
  (umask 077 && printf 'Authorization: token %s\n' "$FORGEJO_TOKEN" > "$auth_header")
fi

api_curl() {
  if [ -n "$FORGEJO_TOKEN" ]; then
    curl -fsS -H "@$auth_header" "$@"
  else
    curl -fsS "$@"
  fi
}

uri_encode() {
  jq -rn --arg s "$1" '$s | @uri'
}

verify_external_url() {
  curl -fsSI -L -o /dev/null --max-time 20 "$1"
}

delete_asset() {
  rel_id=$1 asset_id=$2
  api_curl -o /dev/null -X DELETE "$FORGEJO_API/releases/$rel_id/assets/$asset_id"
}

attach_external() {
  rel_id=$1 name=$2 url=$3
  enc=$(uri_encode "$name")
  api_curl -o /dev/null --form-string "external_url=$url" "$FORGEJO_API/releases/$rel_id/assets?name=$enc"
}

# replace_asset <release id> <old asset ids> <command adding the new asset...>
# Adds the new asset before deleting the old ones, so a failed request doesn't leave the release without it. If adding
# fails while the old ones are there, delete them and add again.
replace_asset() {
  rep_rel=$1 rep_old=$2
  shift 2
  added=0
  if "$@"; then added=1; fi
  for old in $rep_old; do
    delete_asset "$rep_rel" "$old"
  done
  [ "$added" = 1 ] || "$@"
}

upload_file() {
  api_curl -o /dev/null -F "attachment=@$2" "$FORGEJO_API/releases/$1/assets?name=$3"
}

case "$cmd" in
  create)
    tag=$1
    if api_curl -o /dev/null "$FORGEJO_API/releases/tags/$tag" 2>/dev/null; then
      echo "Release $tag already exists"
      exit 0
    fi
    case "$tag" in *-*) prerelease=true ;; *) prerelease=false ;; esac
    # Release notes: NOTES_FILE (the tagged release commit's message, written by the release job), else a summary.
    if [ -n "${NOTES_FILE:-}" ] && [ -s "$NOTES_FILE" ]; then
      notes=$(cat "$NOTES_FILE")
    else
      notes="CosmiStream for Android, Android TV, GNU/Linux, Windows, macOS, the BSDs, GNU/Hurd and Samsung / LG TVs."
    fi
    jq -n --arg tag "$tag" --argjson pre "$prerelease" --arg target "${TARGET_COMMIT:-}" --arg body "$notes" \
      '{tag_name: $tag, name: ("CosmiStream " + $tag), prerelease: $pre, body: $body}
       + (if $target == "" then {} else {target_commitish: $target} end)' |
      api_curl -o /dev/null -H "Content-Type: application/json" --data @- "$FORGEJO_API/releases"
    echo "Created release $tag (prerelease=$prerelease)"
    ;;
  upload)
    tag=$1
    shift
    [ $# -ge 1 ] || { echo "no files to upload" >&2; exit 2; }
    release=$(api_curl "$FORGEJO_API/releases/tags/$tag")
    id=$(printf '%s' "$release" | jq -r .id)
    for file in "$@"; do
      name=$(basename "$file")
      enc=$(uri_encode "$name")
      old_ids=$(printf '%s' "$release" | jq -r --arg n "$name" '.assets[]? | select(.name == $n) | .id')
      replace_asset "$id" "$old_ids" upload_file "$id" "$file" "$enc"
      echo "Uploaded $name"
    done
    ;;
  link)
    [ $# -ge 3 ] || { echo "usage: $0 link <tag> <base-url> <file-or-name>..." >&2; exit 2; }
    tag=$1
    base_url=${2%/}
    shift 2
    release=$(api_curl "$FORGEJO_API/releases/tags/$tag")
    id=$(printf '%s' "$release" | jq -r .id)
    for item in "$@"; do
      name=$(basename "$item")
      url="$base_url/$name"
      existing_url=$(printf '%s' "$release" | jq -r --arg n "$name" \
        '[.assets[]? | select(.name == $n and (.type // "attachment") == "external")][0].browser_download_url // ""')
      existing_count=$(printf '%s' "$release" | jq -r --arg n "$name" \
        '[.assets[]? | select(.name == $n)] | length')
      if [ "$existing_count" = "1" ] && [ "$existing_url" = "$url" ]; then
        echo "Already linked $name -> $url"
        continue
      fi
      if ! verify_external_url "$url"; then
        echo "ERROR: external asset URL is not reachable: $url" >&2
        exit 1
      fi
      old_ids=$(printf '%s' "$release" | jq -r --arg n "$name" '.assets[]? | select(.name == $n) | .id')
      replace_asset "$id" "$old_ids" attach_external "$id" "$name" "$url"
      echo "Linked $name -> $url"
    done
    ;;
  prune)
    base_url=${1%/}
    keep=${2:-3}
    case "$keep" in ''|*[!0-9]*) echo "keep must be a non-negative integer: $keep" >&2; exit 2 ;; esac
    ext_regex=${EXTERNAL_ASSET_REGEX:-}
    keep_regex=${KEEP_ASSET_REGEX:-'^SHA256SUMS(\.sig)?$'}

    tmp_dir="$work_dir/prune"
    mkdir "$tmp_dir"
    all_json="$tmp_dir/releases.json"
    printf '[]\n' > "$all_json"
    page=1
    while :; do
      page_json="$tmp_dir/page_$page.json"
      api_curl "$FORGEJO_API/releases?limit=50&page=$page" > "$page_json"
      count=$(jq 'length' "$page_json")
      [ "$count" -gt 0 ] || break
      jq -s '.[0] + .[1]' "$all_json" "$page_json" > "$tmp_dir/merged.json"
      mv "$tmp_dir/merged.json" "$all_json"
      [ "$count" -lt 50 ] && break
      page=$((page + 1))
    done

    plan="$tmp_dir/plan.tsv"
    jq -r --argjson keep "$keep" --arg ext "$ext_regex" --arg keepre "$keep_regex" '
      reduce (.[] | select(.draft != true)) as $r (
        {kept: 0, seen_stable: false, rows: []};
        ($r.prerelease == true) as $pre |
        (if ($pre and .seen_stable) or (.kept >= $keep) then true else false end) as $archive |
        .seen_stable = (.seen_stable or ($pre | not)) |
        .kept = (if $archive then .kept else .kept + 1 end) |
        .rows += [
          ($r.assets // [])[]
          | select((.type // "attachment") != "external")
          | select($keepre == "" or (.name | test($keepre) | not))
          | select($archive or ($ext != "" and (.name | test($ext))))
          | [($r.id | tostring), $r.tag_name, (.id | tostring), .name, ((.size // 0) | tostring), (if $archive then "archive" else "secondary" end)]
          | @tsv
        ]
      ) | .rows[]
    ' "$all_json" > "$plan"

    freed_bytes=0
    converted=0
    skipped=0
    while IFS='	' read -r rel_id tag asset_id name size reason; do
      [ -n "$rel_id" ] || continue
      url="$base_url/$tag/$name"
      mib=$(awk -v b="$size" 'BEGIN { printf "%.1f", b / 1048576 }')
      if ! verify_external_url "$url"; then
        echo "SKIP [$tag] $name ($mib MiB): mirror URL not reachable ($url)" >&2
        skipped=$((skipped + 1))
        continue
      fi
      if [ "$DRY_RUN" = "1" ]; then
        echo "[dry-run] [$tag/$reason] $name ($mib MiB) -> $url"
      else
        replace_asset "$rel_id" "$asset_id" attach_external "$rel_id" "$name" "$url"
        echo "Replaced [$tag/$reason] $name ($mib MiB) -> $url"
      fi
      freed_bytes=$((freed_bytes + size))
      converted=$((converted + 1))
    done < "$plan"

    freed_gib=$(awk -v b="$freed_bytes" 'BEGIN { printf "%.2f", b / 1073741824 }')
    if [ "$DRY_RUN" = "1" ]; then
      echo "Dry run complete: would replace $converted attachment(s) (freeing ~$freed_gib GiB), skipped $skipped."
    else
      echo "Prune complete: replaced $converted attachment(s) (freed ~$freed_gib GiB), skipped $skipped."
    fi
    ;;
  *)
    echo "unknown command: $cmd" >&2
    exit 2
    ;;
esac
