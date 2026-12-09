#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 3 || ! "$1" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  echo "Usage: bash scripts/test-odata-candidate.sh VERSION BASE_VERSION ARCHIVE" >&2
  exit 2
fi

version="$1"
archive="$3"
script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
if [[ ! -f "odata-connector/target/odata-$version-with-dependencies.jar" ]]; then
  echo "FAIL: missing packaged OData JAR for $version" >&2
  exit 1
fi

docker buildx build --platform linux/amd64 --provenance=false --sbom=false \
  --build-arg "CAMUNDA_CONNECTORS_VERSION=$2" \
  --output "type=oci,dest=$archive,oci-mediatypes=false" odata-connector
manifest="$(skopeo inspect --raw "oci-archive:$archive" | sha256sum)"
digest="sha256:${manifest%% *}"

scratch="$(mktemp -d)"
image="sap-odata-candidate-$$:$version"
cleanup() {
  docker image rm "$image" >/dev/null 2>&1 || true
  rm -f "$scratch/image.tar" "$scratch/loaded.tar"
  rmdir "$scratch"
}
trap cleanup EXIT

expected_config="$(skopeo inspect --raw "oci-archive:$archive" | jq -er '.config.digest')"
skopeo copy "oci-archive:$archive" "docker-archive:$scratch/image.tar:$image"
docker load --input "$scratch/image.tar"
image_id="$(docker image inspect --format '{{.Id}}' "$image")"
if [[ "$image_id" != "$expected_config" ]]; then
  # The containerd store reports the loaded manifest digest rather than the config digest.
  docker image save --output "$scratch/loaded.tar" "$image_id"
  config_path="$(tar -xOf "$scratch/loaded.tar" manifest.json | jq -er 'select(length == 1) | .[0].Config')"
  config_hash="$(tar -xOf "$scratch/loaded.tar" "$config_path" | sha256sum)"
  if [[ "sha256:${config_hash%% *}" != "$expected_config" ]]; then
    echo "FAIL: loaded image config does not match candidate manifest $digest" >&2
    exit 1
  fi
fi
DOCKER_DEFAULT_PLATFORM=linux/amd64 bash "$script_dir/test-odata-runtime.sh" "$image_id"

printf 'PASS: OData %s startup, liveness and effective Guava for manifest %s\n' "$version" "$digest"
if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
  echo "digest=$digest" >> "$GITHUB_OUTPUT"
fi
if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
  # shellcheck disable=SC2016 # Literal Markdown code spans.
  printf 'OData %s commit `%s`: tested `%s` (linux/amd64, startup, liveness and effective Guava)\n' \
    "$version" "$GITHUB_SHA" "$digest" >> "$GITHUB_STEP_SUMMARY"
fi
