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
import sys
import tempfile
import unittest
import zipfile


SCRIPT = Path(__file__).with_name("scan-nightly-candidates.py").resolve()

MOCK_SNYK = """#!/usr/bin/env python3
import json
import os
from pathlib import Path
import sys

if sys.argv[1] == "container":
    assert "--nested-jars-depth=2" in sys.argv
    status = int(os.environ["MOCK_ODATA_EXIT"])
else:
    assert "--scan-all-unmanaged" in sys.argv
    assert set(Path(".").rglob("*.jar")) == {
        Path("WEB-INF/lib/app.jar"), Path("WEB-INF/lib-provided/provided.jar")
    }
    status = int(os.environ["MOCK_RFC_EXIT"])

print("PRIVATE_SCAN_DETAILS")
report = Path(next(arg.split("=", 1)[1] for arg in sys.argv if arg.startswith("--json-file-output=")))
if status in (0, 1):
    vulnerabilities = [
        {"id": "SNYK-CRITICAL", "severity": "critical"},
        {"id": "SNYK-CRITICAL", "severity": "high"},
        {"id": "SNYK-HIGH", "severity": "high"},
        {"id": "snyk:lic:sample", "severity": "high"},
        {"id": "different-license-id", "severity": "high", "type": "license"},
        {"id": "SNYK-LOW", "severity": "low"},
    ] if status == 1 else []
    project = {"dependencyCount": int(os.environ["MOCK_DEPENDENCIES"]), "vulnerabilities": vulnerabilities}
    if sys.argv[1] == "container":
        project = {"dependencyCount": 1, "vulnerabilities": [], "applications": [project]}
    elif os.environ["MOCK_PARTIAL"] == "true":
        project = [project, {"error": "PRIVATE_SCAN_DETAILS"}]
    report.write_text(json.dumps(project))
sys.exit(status)
"""


class NightlyScanTest(unittest.TestCase):
    def run_scan(self, odata=0, rfc=0, dependencies=2, partial=False, packaged=True):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory)
            cli = path / "snyk"
            cli.write_text(MOCK_SNYK)
            cli.chmod(0o700)
            war = path / "rfc.war"
            with zipfile.ZipFile(war, "w") as archive:
                archive.writestr("WEB-INF/classes/unrelated.jar", b"not a dependency")
                if packaged:
                    archive.writestr("WEB-INF/lib/app.jar", b"app")
                    archive.writestr("WEB-INF/lib-provided/provided.jar", b"provided")
            summary = path / "summary"
            result = subprocess.run(
                [sys.executable, str(SCRIPT), str(cli), str(war)],
                env={**os.environ, "RUNNER_TEMP": directory,
                     "GITHUB_STEP_SUMMARY": str(summary), "SNYK_ORG": "mock-org",
                     "MOCK_ODATA_EXIT": str(odata), "MOCK_RFC_EXIT": str(rfc),
                     "MOCK_DEPENDENCIES": str(dependencies),
                     "MOCK_PARTIAL": str(partial).lower()},
                capture_output=True, text=True, check=False,
            )
            report = summary.read_text()
            self.assertNotIn("PRIVATE_SCAN_DETAILS", result.stdout + result.stderr + report)
            self.assertNotIn("SNYK-CRITICAL", report)
            self.assertEqual({"snyk", "rfc.war", "summary"}, {p.name for p in path.iterdir()})
            return result, report

    def test_clean_scans(self):
        result, report = self.run_scan()
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("| RFC WAR (2 packaged JARs) | Complete | 0 | 0 |", report)

    def test_findings_are_not_scan_failures(self):
        result, report = self.run_scan(odata=1, rfc=1)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn("| OData image | Complete | 1 | 1 |", report)
        self.assertIn("| RFC WAR (2 packaged JARs) | Complete | 1 | 1 |", report)

    def test_infrastructure_errors_fail_and_keep_other_results(self):
        result, report = self.run_scan(odata=2)
        self.assertEqual(result.returncode, 1)
        self.assertIn("Snyk failed (exit 2)", result.stdout)
        self.assertIn("| RFC WAR (2 packaged JARs) | Complete | 0 | 0 |", report)
        result, report = self.run_scan(rfc=3)
        self.assertEqual(result.returncode, 1)
        self.assertIn("Snyk failed (exit 3)", result.stdout)
        self.assertIn("| OData image | Complete | 0 | 0 |", report)

    def test_partial_scan_is_not_reported_as_clean(self):
        result, report = self.run_scan(partial=True)
        self.assertEqual(result.returncode, 1)
        self.assertIn("| RFC WAR | Failed | - | - |", report)

    def test_no_rfc_dependencies_fails(self):
        for settings in ({"dependencies": 0}, {"packaged": False}):
            with self.subTest(settings=settings):
                result, report = self.run_scan(**settings)
                self.assertEqual(result.returncode, 1)
                self.assertIn("| RFC WAR | Failed | - | - |", report)


if __name__ == "__main__":
    unittest.main()
