#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 1 || ! "$1" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  echo "Usage: bash scripts/test-odata-candidate.sh X.Y.Z (after packaging from the repository root)" >&2
  exit 2
fi

if [[ ! -f "odata-connector/target/odata-$1-with-dependencies.jar" ]]; then
  echo "FAIL: missing packaged OData JAR for $1" >&2
  exit 1
fi

base_version="$(mvn -B -ntp -q help:evaluate -Dexpression=version.camunda -DforceStdout)"
candidate="sap-odata-candidate-$$:$1"
archive="$(mktemp)"
cleanup() {
  docker image rm "$candidate" >/dev/null 2>&1 || true
  rm -f "$archive"
}
trap cleanup EXIT

docker buildx build --platform linux/amd64 --provenance=false \
  --build-arg "CAMUNDA_CONNECTORS_VERSION=$base_version" \
  --output "type=docker,dest=$archive" --tag "$candidate" odata-connector

config_path="$(tar -xOf "$archive" manifest.json | jq -er 'select(length == 1) | .[0].Config')"
config_digest="$(tar -xOf "$archive" "$config_path" | sha256sum)"
config_digest="sha256:${config_digest%% *}"
archive_digest="$(sha256sum "$archive")"
docker load --input "$archive"
image_id="$(docker image inspect --format '{{.Id}}' "$candidate")"
# The classic store uses the config digest as the ID; containerd can use the manifest digest instead.
if [[ "$image_id" != "$config_digest" ]]; then
  manifest_digest="$(tar -xOf "$archive" index.json |
    jq -er '.manifests | select(length == 1) | .[0].digest | select(test("^sha256:[0-9a-f]{64}$"))')"
  manifest="$(tar -xOf "$archive" "blobs/sha256/${manifest_digest#sha256:}")"
  archive_config="$(jq -er '.config.digest' <<<"$manifest")"
  if [[ "$image_id" != "$manifest_digest" || "$config_digest" != "$archive_config" ]]; then
    echo "FAIL: loaded OData image does not match the candidate archive" >&2
    exit 1
  fi
fi

DOCKER_DEFAULT_PLATFORM=linux/amd64 bash scripts/test-odata-runtime.sh "$image_id"
printf 'OData %s (linux/amd64): tested local image ID %s; Docker archive SHA-256 %s\n' \
  "$1" "$image_id" "${archive_digest%% *}"
if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
  printf 'OData %s (linux/amd64, startup and liveness UP): local image ID %s; Docker archive SHA-256 %s\n' \
    "$1" "$image_id" "${archive_digest%% *}" >> "$GITHUB_STEP_SUMMARY"
fi
