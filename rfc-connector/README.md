# Camunda-SAP integration: SAP RFC protocol outbound Connector

Camunda Connector to interact with an SAP S/4 and ECC system via RFC.

This project provides a Camunda connector for SAP RFC (Remote Function Calls) to BAPIs (Business Application Programming
Interface) and RFM (remote-enabled Function Modules). It allows you to interact with SAP systems by sending and
receiving data through RFC.

The reason that this Connector is not distributed as a Docker image like other Camunda Connectors is a technical
requirement: the SAP Java Connector (JCo) needs to be installed on the system where the Connector is running. 
Due to SAP's license restrictions, this is not possible within a redistributable Docker image. 
So the Connector needs to be deployed as a `.war` Java application on Cloud Foundry.

## Development

On `release/8.8`, the RFC build uses HeroDevs Spring Boot and Spring Framework
security backports. Configure authenticated read access to the Maven mirror
before building, as described in the [NES dependencies setup](../odata-connector/README.md#herodevs-never-ending-support-nes-dependencies).
On fork PRs, CI skips the RFC unit-test job and the Maven-based Spotless hook
because the Maven mirror credentials are unavailable. Other pre-commit hooks
still run.

(optional) compile in a version of JCo for local dev: `mvn install:install-file -Dfile=sapjco3.jar -DgroupId=com.sap.conn.jco -DartifactId=com.sap.conn.jco.sapjco3 -Dversion=3.1.10 -Dpackaging=jar`

- create a `<dest>.jcoDestination` file in the classpath to configure the connection to the SAP system
- add the environment variable to the "Run/Debug" configuration (needs to be a JSON array)    
  `destinations=[{"name": "<dest>", "type": "RFC"}]`
- uncomment `sapjco` section in `pom.xml` to include the SAP JCo dependency
- make IDE recognize local `sapjco3.jar`, fex by setting "add dependencies with 'provided' scope to classpath"
- source code formatting is done with `maven-spotless-plugin` upon build/compile
- on PRs
    - don't bump the project version in regular feature/fix PRs. The maintenance branch already carries the next patch as `-SNAPSHOT`; after each release it is advanced in a dedicated version PR.
    - don't change major or minor, as they indicate the Camunda 8 release association
      &rarr; `sap-rfc-connector-8.5.2` is the version for Camunda 8.5, and the connector version 2

### RFC E2E

Live RFC E2E is manual only. After confirming the SAP Cloud Connector tunnel to
SAP ERP is available, select the release branch in **Actions → rfc-e2e-test**
and click **Run workflow**. RFC unit tests still run in regular CI.

The RFC E2E workflow creates separate, temporary Camunda clients in its deploy and
test jobs. It passes only cluster metadata between jobs and uses secure Cloud Foundry
parameters for deployment; do not upload logs or descriptors containing credentials.

### Release cutting

See [Releasing 8.8](../README.md#releasing-88) for the manual release workflow.
