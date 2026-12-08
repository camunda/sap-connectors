#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 2 || ! "$1" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ || ! "$2" =~ ^[0-9a-f]{64}$ ]]; then
  echo "Usage: bash scripts/verify-published-rfc.sh VERSION EXPECTED_SHA256" >&2
  exit 2
fi

war="rfc-$1.war"
download="$(mktemp)"
trap 'rm -f "$download"' EXIT
gh release download "rfc-$1" --repo "${GITHUB_REPOSITORY:?}" --pattern "$war" --output "$download" --clobber
actual="$(sha256sum "$download")"
actual="${actual%% *}"
if [[ "$actual" != "$2" ]]; then
  echo "FAIL: published $war SHA-256 is $actual; expected $2" >&2
  exit 1
fi

printf 'PASS: downloaded %s matches tested SHA-256 %s\n' "$war" "$actual"
if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
  # shellcheck disable=SC2016 # Literal Markdown code spans.
  printf 'RFC `%s` commit `%s`: expected SHA-256 `%s`, confirmed from release download `%s`\n' \
    "$war" "$GITHUB_SHA" "$2" "$actual" >> "$GITHUB_STEP_SUMMARY"
fi
