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

import os
from pathlib import Path
import subprocess
import tempfile
import unittest


SCRIPT = Path(__file__).with_name("build-nightly-candidates.sh").resolve()


class SapNightlyBuildTest(unittest.TestCase):
    def run_build(self, branch, version, base, nes=False, missing_war=False):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            (root / "odata-connector").mkdir()
            (root / "odata-connector/Dockerfile").write_text("FROM scratch\n")
            tools = {
                "mvn": """#!/usr/bin/env bash
echo "mvn $*" >> commands
case "$*" in
  *-Dexpression=project.version*) printf '%s' "$PROJECT_VERSION";;
  *-Dexpression=version.camunda*) printf '%s' "$BASE_VERSION";;
  *versions:set*) for arg; do case "$arg" in -DnewVersion=*) echo "${arg#*=}" > version;; esac; done;;
  *package*) if [[ "$MISSING_WAR" == false ]]; then
      mkdir -p rfc-connector/target
      v="$PROJECT_VERSION"; if [[ -f version ]]; then v=$(cat version); fi
      echo candidate > "rfc-connector/target/rfc-$v.war"
    fi;;
esac
""",
                "docker": "#!/usr/bin/env bash\necho \"docker $*\" >> commands\n",
            }
            for name, content in tools.items():
                tool = root / name
                tool.write_text(content)
                tool.chmod(0o700)
            settings = root / "settings.xml"
            if nes:
                settings.touch()
            env = dict(os.environ, PATH=f"{root}:{os.environ['PATH']}", PROJECT_VERSION=version,
                       BASE_VERSION=base, NES_MAVEN_SETTINGS=str(settings), MISSING_WAR=str(missing_war).lower())
            result = subprocess.run(["bash", str(SCRIPT), branch, "output"], cwd=root, env=env,
                                    capture_output=True, text=True)
            log = (root / "commands").read_text() if (root / "commands").exists() else ""
            return result, log, (root / "output/rfc.war").is_file(), (root / "output/odata.Dockerfile").is_file()

    def test_main_refreshes_snapshot_base_and_never_pushes(self):
        result, log, war, dockerfile = self.run_build("main", "8.11.1-SNAPSHOT", "8.11.0-SNAPSHOT")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertTrue(war and dockerfile)
        self.assertIn("docker buildx build --pull --load --platform linux/amd64 "
                      "--build-arg CAMUNDA_CONNECTORS_VERSION=8.11-SNAPSHOT", log)
        self.assertNotIn("versions:set", log)
        self.assertNotIn("--push", log)

    def test_release_uses_release_version_and_preserves_the_base(self):
        result, log, war, _ = self.run_build("release/8.9", "8.9.19-SNAPSHOT", "8.9.25")
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertTrue(war)
        self.assertIn("versions:set -DnewVersion=8.9.19", log)
        self.assertIn("CAMUNDA_CONNECTORS_VERSION=8.9.25", log)

    def test_88_requires_and_uses_explicit_nes_settings(self):
        result, log, _, _ = self.run_build("release/8.8", "8.8.10-SNAPSHOT", "8.8.32")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("needs read-only NES", result.stderr)
        self.assertEqual(log, "")
        result, log, _, _ = self.run_build("release/8.8", "8.8.10-SNAPSHOT", "8.8.32", nes=True)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertTrue(all(" -s " in line for line in log.splitlines() if line.startswith("mvn ")))

    def test_mismatch_or_missing_war_prevents_image_build(self):
        for branch, version, missing in [("release/8.10", "8.9.1-SNAPSHOT", False), ("main", "8.11.1-SNAPSHOT", True)]:
            with self.subTest(branch=branch):
                result, log, war, _ = self.run_build(branch, version, "8.11.0-alpha2", missing_war=missing)
                self.assertNotEqual(result.returncode, 0)
                self.assertFalse(war)
                self.assertNotIn("docker", log)
