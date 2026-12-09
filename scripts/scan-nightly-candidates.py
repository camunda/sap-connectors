#!/usr/bin/env python3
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

import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile


class ScanError(Exception):
    pass


def extract_dependencies(war, destination):
    count = 0
    with zipfile.ZipFile(war) as archive:
        for member in archive.infolist():
            if not re.fullmatch(r"WEB-INF/lib(?:-provided)?/[^/]+\.jar", member.filename):
                continue
            target = destination / member.filename
            target.parent.mkdir(parents=True, exist_ok=True)
            with archive.open(member) as source, target.open("xb") as jar:
                shutil.copyfileobj(source, jar)
            count += 1
    if count == 0:
        raise ScanError("No packaged RFC dependency JARs found.")
    return count


def summarize(report):
    findings = {}
    dependencies = 0

    def read(project):
        nonlocal dependencies
        if (not isinstance(project, dict) or project.get("error") or
                not isinstance(project.get("vulnerabilities"), list) or
                not isinstance(project.get("applications", []), list)):
            raise ScanError("Snyk did not report a complete scan.")
        count = project.get("dependencyCount", 0)
        if type(count) is not int or count < 0:
            raise ScanError("Unexpected Snyk dependency count.")
        dependencies += count
        for finding in project["vulnerabilities"]:
            if not isinstance(finding, dict) or not isinstance(finding.get("id"), str):
                raise ScanError("Unexpected Snyk finding format.")
            issue_id = finding["id"]
            if finding.get("type") == "license" or issue_id.lower().startswith("snyk:lic:"):
                continue
            severity = finding.get("severity")
            if severity == "critical" or (severity == "high" and issue_id not in findings):
                findings[issue_id] = severity
        for application in project.get("applications", []):
            read(application)

    projects = report if isinstance(report, list) else [report]
    if not projects:
        raise ScanError("Snyk returned no scanned projects.")
    for project in projects:
        read(project)
    return list(findings.values()).count("critical"), list(findings.values()).count("high"), dependencies


def scan(cli, args, cwd, report_path):
    command = [cli, *args, f"--org={os.environ['SNYK_ORG']}",
               "--severity-threshold=high", f"--json-file-output={report_path}"]
    # CLI errors and raw reports may contain private dependency details.
    result = subprocess.run(command, cwd=cwd, stdout=subprocess.DEVNULL,
                            stderr=subprocess.DEVNULL, check=False)
    if result.returncode not in (0, 1):
        raise ScanError(f"Snyk failed (exit {result.returncode}).")
    try:
        return summarize(json.loads(report_path.read_text(encoding="utf-8")))
    except (OSError, ValueError) as error:
        raise ScanError("Snyk did not produce a readable JSON report.") from error


def main(cli, war):
    failed = False
    rows = []
    with tempfile.TemporaryDirectory(dir=os.environ["RUNNER_TEMP"]) as temp:
        temp = Path(temp)
        try:
            critical, high, _ = scan(
                cli, ["container", "test", "sap-odata-nightly:local", "--platform=linux/amd64",
                      "--file=odata-connector/Dockerfile", "--app-vulns", "--nested-jars-depth=2"],
                Path.cwd(), temp / "odata.json")
            rows.append(f"| OData image | Complete | {critical} | {high} |")
        except ScanError as error:
            print(f"::error::OData: {error}")
            rows.append("| OData image | Failed | - | - |")
            failed = True

        try:
            jars = temp / "jars"
            count = extract_dependencies(war, jars)
            critical, high, dependencies = scan(
                cli, ["test", "--scan-all-unmanaged"], jars, temp / "rfc.json")
            if dependencies == 0:
                raise ScanError("Snyk did not identify any packaged RFC dependencies.")
            rows.append(f"| RFC WAR ({count} packaged JARs) | Complete | {critical} | {high} |")
        except (OSError, zipfile.BadZipFile):
            print("::error::RFC: could not extract dependency JARs from the WAR.")
            rows.append("| RFC WAR | Failed | - | - |")
            failed = True
        except ScanError as error:
            print(f"::error::RFC: {error}")
            rows.append("| RFC WAR | Failed | - | - |")
            failed = True

    with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as summary:
        summary.write("| Candidate | Scan | Critical | High |\n"
                      "| --- | --- | ---: | ---: |\n" + "\n".join(rows) + "\n")
    return int(failed)


if __name__ == "__main__":
    sys.exit(main(*sys.argv[1:]))
