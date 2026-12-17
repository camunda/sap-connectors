#!/usr/bin/env bash
# Copyright Camunda Services GmbH and/or licensed to Camunda Services GmbH
# under one or more contributor license agreements. See the NOTICE file
# distributed with this work for additional information regarding copyright
# ownership. Camunda licenses this file to you under the Apache License,
# Version 2.0; you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#     http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

set -euo pipefail

branch="${1:?expected source branch}"
destination="${2:?expected output directory}"
maven=(mvn -B -ntp)

case "$branch" in
  main|release/8.9|release/8.10) ;;
  release/8.8)
    if [[ ! -r "${NES_MAVEN_SETTINGS:-}" ]]; then
      echo 'SAP 8.8 needs read-only NES Maven settings (NES_MAVEN_SETTINGS).' >&2
      exit 1
    fi
    maven+=(-s "$NES_MAVEN_SETTINGS")
    ;;
  *)
    echo 'Unsupported nightly build branch.' >&2
    exit 1
    ;;
esac

maven_version() {
  "${maven[@]}" -N -q -Dstyle.color=never -DforceStdout help:evaluate "-Dexpression=$1" \
    | sed $'s/\033\\[[0-9;]*m//g'
}

version=$(maven_version project.version)
base=$(maven_version version.camunda)
if [[ ! "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+-SNAPSHOT$ ||
      ! "$base" =~ ^[0-9]+\.[0-9]+\.[0-9]+(-[a-zA-Z0-9.-]+)?$ ]]; then
  echo 'Expected a connector patch snapshot and a valid Camunda Connectors base tag.' >&2
  exit 1
fi
if [[ "$base" =~ ^([0-9]+\.[0-9]+)\.[0-9]+-SNAPSHOT$ ]]; then
  base="${BASH_REMATCH[1]}-SNAPSHOT"
fi

if [[ "$branch" != main ]]; then
  line="${branch#release/}"
  if [[ "$version" != "$line".* ]]; then
    echo 'Connector version does not match the release branch.' >&2
    exit 1
  fi
  version="${version%-SNAPSHOT}"
  "${maven[@]}" -N versions:set "-DnewVersion=$version" -DgenerateBackupPoms=false
fi

"${maven[@]}" -PcheckFormat clean package -DskipTests
war="rfc-connector/target/rfc-$version.war"
if [[ ! -s "$war" ]]; then
  echo 'RFC build did not produce the expected WAR.' >&2
  exit 1
fi
docker buildx build --pull --load --platform linux/amd64 \
  --build-arg "CAMUNDA_CONNECTORS_VERSION=$base" \
  --tag sap-odata-nightly:local odata-connector

mkdir -p "$destination"
cp "$war" "$destination/rfc.war"
cp odata-connector/Dockerfile "$destination/odata.Dockerfile"
