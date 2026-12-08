#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 2 || ! "$2" =~ ^[0-9a-f]{64}$ ]]; then
  echo "Usage: bash scripts/test-rfc-runtime.sh WAR EXPECTED_SHA256" >&2
  exit 2
fi

war="$1"
expected="$2"
verify_checksum() {
  local actual
  actual="$(sha256sum "$war")"
  if [[ "${actual%% *}" != "$expected" ]]; then
    echo "FAIL: RFC WAR SHA-256 mismatch (expected $expected, got ${actual%% *})" >&2
    exit 1
  fi
}
verify_checksum

script_dir="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
java -cp "$war" "$script_dir/RfcWarCompatibilityCheck.java" "$war"

log_file="$(mktemp)"
pid=""
# shellcheck disable=SC2329 # Invoked by the EXIT trap.
cleanup() {
  local status=$?
  if [[ -n "$pid" ]]; then
    kill "$pid" 2>/dev/null || true
    wait "$pid" 2>/dev/null || true
  fi
  if [[ "$status" != 0 ]]; then
    cat "$log_file" >&2
  fi
  rm -f "$log_file"
}
trap cleanup EXIT

CAMUNDA_CLIENT_MODE=selfManaged \
  CAMUNDA_CLIENT_AUTH_METHOD=none \
  CAMUNDA_CLIENT_GRPCADDRESS=http://127.0.0.1:1 \
  CAMUNDA_CLIENT_RESTADDRESS=http://127.0.0.1:1 \
  CAMUNDA_CONNECTOR_POLLING_ENABLED=false \
  CAMUNDA_CONNECTOR_WEBHOOK_ENABLED=false \
  CAMUNDA_CONNECTOR_SECRETPROVIDER_CONSOLE_ENABLED=false \
  destinations='[]' \
  java -jar "$war" --server.address=127.0.0.1 --server.port=0 \
    --management.endpoint.health.probes.enabled=true \
    --spring.output.ansi.enabled=never >"$log_file" 2>&1 &
pid=$!

for (( attempt = 0; attempt < 60; attempt++ )); do
  if ! kill -0 "$pid" 2>/dev/null; then
    echo "FAIL: RFC WAR exited before completing startup" >&2
    exit 1
  fi
  port="$(sed -nE 's/.*Tomcat started on port ([0-9]+).*/\1/p' "$log_file" | tail -n 1)"
  if [[ -n "$port" ]] && grep -q 'Started ApplicationRuntime' "$log_file" &&
    curl -fsS --noproxy '*' --max-time 3 "http://127.0.0.1:$port/actuator/health/liveness" 2>/dev/null |
      jq -e '.status == "UP"' >/dev/null; then
    if grep -qE 'LinkageError|UnsupportedClassVersionError|NoClassDefFoundError|NoSuchMethodError|ClassNotFoundException' "$log_file"; then
      echo "FAIL: RFC WAR logged a class-loading error" >&2
      exit 1
    fi
    verify_checksum
    printf 'PASS: standalone RFC startup and liveness UP; WAR SHA-256: %s\n' "$expected"
    echo "SAP JCo, Cloud Foundry and Camunda/SAP readiness are not covered."
    if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
      # shellcheck disable=SC2016 # Literal Markdown code spans.
      printf 'RFC WAR `%s` commit `%s`: tested SHA-256 `%s` (packaged Gateway/Protobuf and standalone liveness UP; no JCo/BTP or broker readiness)\n' \
        "$(basename "$war")" "$GITHUB_SHA" "$expected" >> "$GITHUB_STEP_SUMMARY"
    fi
    exit 0
  fi
  sleep 2
done

echo "FAIL: RFC WAR did not complete startup with liveness UP" >&2
exit 1
