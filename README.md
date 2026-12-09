# Camunda SAP Connectors – Central Repository

This repository serves as the central location for all Camunda SAP connectors, providing integration solutions between Camunda and SAP S/4/ECC systems. It aggregates multiple connector projects, each tailored to a specific SAP protocol and deployment scenario.

## Overview of Connectors

### SAP RFC Connector
- **Protocol:** SAP RFC (Remote Function Calls) to BAPIs and remote-enabled Function Modules
- **Deployment:** Java `.war` application for Cloud Foundry
- **Special Requirement:** Requires SAP Java Connector (JCo) installed on the target system (not distributable via Docker due to SAP licensing)
- **Documentation:** See [`rfc-connector/README.md`](./rfc-connector/README.md)

### SAP OData Connector
- **Protocol:** SAP OData v2 and v4
- **Deployment:** Distributed as a Docker image for SAP BTP
- **Documentation:** See [`odata-connector/README.md`](./odata-connector/README.md)

## Development & Release
See the [RFC connector README](./rfc-connector/README.md) and the
[OData connector README](./odata-connector/README.md) for local development and testing.

### Releasing 8.8

Manually run [Release all artifacts](https://github.com/camunda/sap-connectors/actions/workflows/build-and-publish.yml)
on `release/8.8` with the patch number from the root `pom.xml` (for example,
`10` for `8.8.10-SNAPSHOT`). Set `distribution-approved` only after confirming
that the packaged dependencies, including HeroDevs NES, are approved for
the public GitHub Release, Docker Hub and the internal scanner registry.
Leave it unchecked if approval is missing. Authenticated Maven access is not
distribution approval.

After the connector tests pass, the release job builds and tests both numeric
candidates. It publishes the tested image digest and WAR from the same runner,
then verifies the Docker Hub tag and downloads the published WAR to check its
SHA-256. The scanner image contains that same WAR. The run summary records the
source commit and artifact identities. Candidate binaries are never uploaded
as Actions artifacts. After publication, review and merge the version-only PR.

If the release job fails before publishing anything, rerun the failed job.
If it fails after publication starts, inspect the destinations and compare the
run's recorded digests and hashes before taking action. A fresh runner cannot
reuse the original local candidates; the publishers refuse to overwrite a
conflicting Docker Hub tag or GitHub release asset. Do not dispatch the same version again or
delete an existing tag to force a retry. If only the next-version job failed,
rerun just that failed job without republishing.

### Candidate checks on pull requests

For same-repository pull requests to `release/8.8`, the candidate check builds
the numeric-version OData image and RFC WAR with JDK 21 and authenticated Maven
access. It checks startup and liveness for both artifacts, effective Guava for
OData, and the packaged Gateway/Protobuf classes for RFC. It rehearses image
promotion and retry using a disposable registry on the runner. These checks
do not publish artifacts externally or exercise live SAP BTP/JCo.
