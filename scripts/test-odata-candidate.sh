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

probe="$(mktemp -d)"
image="sap-odata-candidate-$$:$version"
cleanup() {
  docker image rm "$image" >/dev/null 2>&1 || true
  rm -f "$probe/GuavaRuntimeCheck.class" "$probe/check.jar" "$probe/image.tar" "$probe/loaded.tar"
  rmdir "$probe"
}
trap cleanup EXIT

expected_config="$(skopeo inspect --raw "oci-archive:$archive" | jq -er '.config.digest')"
skopeo copy "oci-archive:$archive" "docker-archive:$probe/image.tar:$image"
docker load --input "$probe/image.tar"
image_id="$(docker image inspect --format '{{.Id}}' "$image")"
if [[ "$image_id" != "$expected_config" ]]; then
  # The containerd store reports the loaded manifest digest rather than the config digest.
  docker image save --output "$probe/loaded.tar" "$image_id"
  config_path="$(tar -xOf "$probe/loaded.tar" manifest.json | jq -er 'select(length == 1) | .[0].Config')"
  config_hash="$(tar -xOf "$probe/loaded.tar" "$config_path" | sha256sum)"
  if [[ "sha256:${config_hash%% *}" != "$expected_config" ]]; then
    echo "FAIL: loaded image config does not match candidate manifest $digest" >&2
    exit 1
  fi
fi
DOCKER_DEFAULT_PLATFORM=linux/amd64 bash "$script_dir/test-odata-runtime.sh" "$image_id"

javac --release 21 -d "$probe" "$script_dir/GuavaRuntimeCheck.java"
jar --create --file "$probe/check.jar" -C "$probe" GuavaRuntimeCheck.class
chmod a+r "$probe/check.jar"
docker run --rm --pull=never --platform linux/amd64 --network none \
  --mount "type=bind,src=$probe/check.jar,dst=/opt/custom/guava-release-probe.jar,readonly" \
  -e JAVA_OPTS=-Dloader.main=GuavaRuntimeCheck "$image_id"

printf 'PASS: OData %s startup, liveness and effective Guava for manifest %s\n' "$version" "$digest"
if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
  echo "digest=$digest" >> "$GITHUB_OUTPUT"
fi
if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
  # shellcheck disable=SC2016 # Literal Markdown code spans.
  printf 'OData %s commit `%s`: tested `%s` (linux/amd64, startup, liveness and effective Guava)\n' \
    "$version" "$GITHUB_SHA" "$digest" >> "$GITHUB_STEP_SUMMARY"
fi
