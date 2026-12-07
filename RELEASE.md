# Release Guide

This document explains how to cut a new release of the Camunda SAP Connectors.

## Version scheme

Versions follow `MAJOR.MINOR.PATCH`, where:

- `MAJOR.MINOR` is locked to the Camunda product release (e.g. `8.9` for Camunda 8.9).
- `PATCH` is incremented for each connector release within that minor line.

Example: `sap-rfc-connector-8.9.3` is the third release of the RFC connector for Camunda 8.9.

Each `MAJOR.MINOR` line has its own long-lived branch: `release/8.9`, `release/8.8`, etc.

## What gets released

A single release run publishes **both** connectors at the same version:

| Connector | Artifact | Destination |
|-----------|----------|-------------|
| OData | Docker image `camunda/sap-odata-connector:X.Y.Z` | Docker Hub |
| OData | Element templates JSON + `mtad.yaml.example` | GitHub Release (`odata-X.Y.Z`) |
| RFC | `.war` file + element templates JSON + `mtad.yaml.example` | GitHub Release (`rfc-X.Y.Z`) |
| RFC | `scratch` image containing only the released WAR (for CVE scanning, not a supported runtime) | Internal GAR `europe-west1-docker.pkg.dev/team-infosec/camunda/sap-rfc-connector:X.Y.Z` |

## Prerequisites

1. **You are on the right release branch.** The workflow refuses to run on `main` or feature branches — it must be `release/X.Y` (e.g. `release/8.9`).
2. **The branch holds the version to release as `-SNAPSHOT`.** The root `pom.xml` of `release/X.Y` always contains the next patch as `X.Y.Z-SNAPSHOT` (patch only — never touch major or minor). The workflow refuses a `patch-version` that does not match it, and versions that are already released.
3. **CI is green.** Confirm that the latest commit on the release branch passes the `build-and-test` workflow.

## Step-by-step release

### 1. Check the version to release

The root `pom.xml` must contain the version you are about to release as `-SNAPSHOT`, e.g. to release `8.9.4`:

```xml
<version>8.9.4-SNAPSHOT</version>
```

This is normally already the case, because the branch is advanced right after each release (see step 5). Don't bump the project version in regular feature/fix PRs.

### 2. Trigger the release workflow

Go to **Actions → "Release all artifacts"** in the GitHub UI, or use the direct link:

```
https://github.com/camunda/sap-connectors/actions/workflows/build-and-publish.yml
```

Click **"Run workflow"** and fill in the two fields:

| Field | Value | Example |
|-------|-------|---------|
| **Branch** | The release branch to cut from | `release/8.9` |
| **patch-version** | The patch number only (not the full version) | `4` |

The final version is assembled automatically: the workflow reads `MAJOR.MINOR` from the `pom.xml` on the selected branch and appends the patch number you provided → `8.9.4`. The patch number must match the `-SNAPSHOT` version in `pom.xml` (`8.9.4-SNAPSHOT`), otherwise the workflow fails.

### 3. What the workflow does

```
validate-branch
    └── build-final-version          (checks PATCH against the pom.xml -SNAPSHOT version and existing tags)
        └── verify-candidates        (build and test the numeric image and WAR)
            ├── odata-release        (tests → promote verified image → GitHub release)
            ├── rfc-release          (tests → upload verified WAR → download and compare → scanner image)
            └── next-development-version (after both releases: opens the PR to the next -SNAPSHOT version)
```

Both connector releases run in parallel after candidate verification passes. Only one release per branch runs at a time: a second run waits until the first one has finished.

**OData pipeline:**
1. Runs build + tests (including CAP bookshop smoke tests).
2. Publishes the verified `linux/amd64` image manifest to `camunda/sap-odata-connector:X.Y.Z` without rebuilding and checks that the tag resolves to the tested digest.
3. Creates a GitHub release tagged `odata-X.Y.Z` with element templates and `mtad.yaml.example`.

**RFC pipeline:**
1. Runs unit tests and smoke tests.
2. Checks the saved WAR's SHA-256 and attaches that exact file to the `rfc-X.Y.Z` GitHub release with the element templates and `mtad.yaml.example`.
3. Downloads the published WAR by name and checks its SHA-256 against the tested file.
4. Stages the same WAR into the internal `scratch` image for CVE scanning. This image is not a supported RFC runtime distribution — see the SAP JCo licensing note in `rfc-connector/README.md`.

### 4. Verify the release

After the workflow succeeds:

- [ ] The Actions run summary records the source commit, smoke results, OData registry manifest digest, and tested and published RFC WAR SHA-256.
- [ ] GitHub releases exist for `odata-X.Y.Z` and `rfc-X.Y.Z` with the correct artifacts.
- [ ] `camunda/sap-odata-connector:X.Y.Z` is visible on Docker Hub.
- [ ] `europe-west1-docker.pkg.dev/team-infosec/camunda/sap-rfc-connector:X.Y.Z` is visible in the internal Artifact Registry.
- [ ] Download and sanity-check the element templates JSON from each release.

### 5. Advance to the next development version

Once both connectors are released, the `next-development-version` job opens a version-only PR against `release/X.Y` that sets the next patch `-SNAPSHOT`. E.g. after releasing `8.9.4`, it opens the PR from the branch `chore/next-version-8.9.5-SNAPSHOT` with the result of:

```bash
mvn versions:set -DnewVersion=8.9.5-SNAPSHOT -DgenerateBackupPoms=false
```

The PR is never merged automatically: merge it once CI is green.

## What the 8.10 candidate check covers

PRs run the same candidate checks and exercise the artifact handoff in Actions.
They copy the downloaded image only to a disposable registry on the runner and
do not create a release.
The manual 8.10 release run builds its own candidates from the selected commit,
then passes the verified OCI archive and WAR to the publishing jobs.

- **OData:** completed startup, liveness `UP`, and fingerprints of the Guava classes
  selected by the image's launcher. When Guava is updated, review and update the expected
  fingerprints in `scripts/GuavaRuntimeCheck.java`. The published identity is the registry
  manifest digest, not the local image ID or the archive checksum.
- **RFC:** the WAR's packaged Gateway/Protobuf descriptor and gRPC round trip,
  plus completed startup and standalone liveness `UP`. This does not cover
  SAP JCo, SAP BTP/Cloud Foundry, or live Camunda/SAP connectivity. Run any
  deployment checks separately.

## Releasing multiple minor lines

When you need to release across several supported branches (e.g. backporting a fix to 8.7, 8.8, and 8.9), run the workflow once per branch.

> **Release from oldest to newest.** The `latest` Docker tag is driven by whichever push lands last. To ensure `latest` always points to the newest version, release `release/8.7` first, then `release/8.8`, then `release/8.9`.

## Creating a new release branch

When a new Camunda minor version ships (e.g. Camunda 8.10):

1. Create `release/8.10` from `main`.
2. Open a PR to bump `<version>` in `pom.xml` to `8.10.0-SNAPSHOT` and update `version.camunda` to the matching Camunda BOM version.
3. Merge and verify CI is green on the new branch before cutting the first release.

## Troubleshooting

**Workflow fails with "can only be run on branches with 'release/' prefix"**  
You triggered the workflow on `main` or a feature branch. Re-run it and select a `release/X.Y` branch.

**Version mismatch**  
The patch-version input is just the number (e.g. `4`), not the full string `8.9.4`, and it must match the `-SNAPSHOT` version in `pom.xml` (`8.9.4-SNAPSHOT`). If the workflow reports the version as already released, the branch was not advanced after the previous release: merge the PR from step 5 first.

**Release failed partway**  
Use **Re-run failed jobs** on the original run so the publisher reuses the tested
artifacts. Do not use **Re-run all jobs** or dispatch the workflow again for the same
version. If the OData tag already exists, the publisher accepts it only if its digest
matches. A partial GitHub draft is resumed only if it points to the same commit.
The workflow keeps assets whose SHA-256 matches and fills in missing uploads before
publishing. It verifies existing published releases without changing them. If the
candidates have expired, the draft targets a different commit, or an asset checksum
differs, stop and escalate to the release owner.

**OData tests fail due to missing CAP bookshop image**  
The reusable test workflow builds the CAP bookshop image as part of CI — this should not happen in the workflow, but if tests fail locally, run:
```bash
docker build -t camunda/sap-odata-connector/cap-bookshop odata-connector/cap-bookshop
```

**RFC JCo classes not found (local build only)**  
The JCo dependency is excluded for licensing reasons. For a local build only, install it manually:
```bash
mvn install:install-file -Dfile=sapjco3.jar \
  -DgroupId=com.sap.conn.jco \
  -DartifactId=com.sap.conn.jco.sapjco3 \
  -Dversion=3.1.10 \
  -Dpackaging=jar
```
Then uncomment the `sapjco` section in `rfc-connector/pom.xml`. This is not needed for the CI release workflow.

**Code formatting check fails**  
Run `mvn spotless:apply` to auto-format, then commit and push.
