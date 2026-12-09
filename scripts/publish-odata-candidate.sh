#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 3 || ! "$2" =~ ^sha256:[0-9a-f]{64}$ ]]; then
  echo "Usage: bash scripts/publish-odata-candidate.sh ARCHIVE EXPECTED_DIGEST IMAGE_TAG" >&2
  exit 2
fi

archive="oci-archive:$1"
expected="$2"
target="docker://$3"
inspect_options=()
copy_options=()
if [[ "$3" =~ ^127\.0\.0\.1:[0-9]+/ ]]; then
  inspect_options=(--tls-verify=false)
  copy_options=(--dest-tls-verify=false)
fi

local_hash="$(skopeo inspect --raw "$archive" | sha256sum)"
if [[ "sha256:${local_hash%% *}" != "$expected" ]]; then
  echo "FAIL: candidate manifest does not match tested digest $expected" >&2
  exit 1
fi

remote_digest() {
  local hash
  hash="$(skopeo inspect "${inspect_options[@]}" --raw "$target" | sha256sum)" || return
  printf 'sha256:%s\n' "${hash%% *}"
}

error="$(mktemp)"
trap 'rm -f "$error"' EXIT
if actual="$(remote_digest 2>"$error")"; then
  if [[ "$actual" != "$expected" ]]; then
    echo "FAIL: refusing to overwrite $3: expected $expected, found $actual" >&2
    exit 1
  fi
elif grep -qi 'manifest unknown' "$error"; then
  skopeo copy --preserve-digests "${copy_options[@]}" "$archive" "$target"
  actual="$(remote_digest)"
  if [[ "$actual" != "$expected" ]]; then
    echo "FAIL: $3 resolved to $actual after publication; expected $expected" >&2
    exit 1
  fi
else
  cat "$error" >&2
  exit 1
fi

printf 'PASS: %s resolves to tested manifest %s\n' "$3" "$actual"
if [[ -n "${GITHUB_STEP_SUMMARY:-}" && "$3" != 127.0.0.1:* ]]; then
  # shellcheck disable=SC2016 # Literal Markdown code spans.
  printf 'OData `%s` commit `%s`: expected `%s`, confirmed on registry `%s`\n' \
    "$3" "$GITHUB_SHA" "$expected" "$actual" >> "$GITHUB_STEP_SUMMARY"
fi
