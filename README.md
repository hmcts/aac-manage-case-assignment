# Manage Case Assignment


[![API Docs](https://img.shields.io/badge/API%20Docs-site-e140ad.svg)](https://hmcts.github.io/cnp-api-docs/swagger.html?url=https://hmcts.github.io/cnp-api-docs/specs/aac-manage-case-assignment.json)

This micro-service provides a set of APIs to manage case access.

**TODO**: add more description / architecture diagram etc

## Getting Started

### Prerequisites
- [JDK 21](https://java.com)

### Building
The project uses [Gradle](https://gradle.org) as a build tool. It already contains
`./gradlew` wrapper script, so there's no need to install gradle.

To build the project execute the following command:
```bash
./gradlew build
```

### Running
Run the application by executing:
```bash
./gradlew bootRun
```

### Consuming this service locally
This image is available in the HMCTS azure container registry. Image url is: `hmctsprod.azurecr.io/aac/manage-case-assignment`
See required config in: [docker-compose.yml](docker-compose.yml)


## API documentation
API documentation is provided with Swagger.
You can view the json spec here: [http://localhost:4454/v2/api-docs](http://localhost:4454/v2/api-docs)
Swagger UI is available here: [http://localhost:4454/swagger-ui.html](http://localhost:4454/swagger-ui.html)

## Developing

### Unit tests
To run all unit tests execute the following command:
```bash
./gradlew test
```

### Integration tests
To run all integration tests execute the following command:
```bash
./gradlew integration
```

### Provider Pact tests

In order to run the provider Pact tests locally, first start the Postgres database and Pact Broker services from the [Pact Broker Docker repository](https://github.com/pact-foundation/pact-broker-docker):

```bash
git clone https://github.com/pact-foundation/pact-broker-docker.git
cd pact-broker-docker
docker compose up -d postgres pact-broker
```

Second, from the consumer repository, publish the consumer Pact to the local broker with its full Git commit SHA as the consumer version and its Git branch as branch metadata. Do not publish or select Pact tags.

Finally, from this repository, run provider verification and publish verification results to the local Pact Broker. `PACT_CONSUMER_BRANCH` overrides branch selection for local runs. If it is unset, deployed or released Pacts are always selected. A provider build on `master` also selects the consumer `master` branch; a provider PR build selects the consumer Pact from the matching branch. CI determines the provider branch from `CHANGE_BRANCH`, falling back to `BRANCH_NAME`. The verification result is published with the provider full Git commit SHA and branch metadata.

```bash
PACT_BROKER_URL=http://localhost:9292 \
PACT_CONSUMER_BRANCH=<consumer-branch> \
./gradlew runProviderPactVerification \
  -Ppact.verifier.publishResults=true \
  --rerun-tasks
```

When finished, stop the broker with `docker compose down` from the `pact-broker-docker` directory.

### Functional tests
These are the tests run against an environment. For example if you would like to test your local
 environment you'll need to export variables on your `.bash_profile` script.

Details of the relevant environment variables can be found in the `aca-docker/README.md`

> Note: For details of the emails and passwords to use in a local environment see the
 [Create users and roles](https://github.com/hmcts/ccd-docker#3-create-users-and-roles) steps in
 [ccd-docker](https://github.com/hmcts/ccd-docker) project.

#### To Run the Functional Tests (FT)

#####  All Functional Tests
Will run all the FT's:

```bash
./gradlew functional
```

#####  Some Functional Tests
Will run both F-1023 and F-777:

```bash
./gradlew functional -P tags="@F-1023 or @F-777"
```


Will run only S-1023.5:

```bash
./gradlew functional -P tags="@S-1023.5"
```

#### Case-role cleanup

F-201, F-202, F-203 and F-209 remove case-user roles after each scenario, including failed scenarios.
The shared case-creation fixtures register newly created case IDs before response assertions. Teardown
searches CCD Data Store for all roles on those cases, deletes them and checks that no roles remain.
This includes creator access and assignments made through the assignment and NoC endpoints.
Deletion preserves organisation IDs from setup requests and resolves other organisations through PRD,
using the organisations with positive persisted case-user counts. Teardown reads the current counts through
Data Store's supplementary-data endpoint with an empty update and verifies that all `orgs_assigned_users`
counts are zero after deletion.

Cleanup uses `BEFTA_IDAM_CAA_USERNAME` and `BEFTA_IDAM_CAA_PASSWORD` for `CCD_DATA_STORE_API_BASE_URL`.
When a case has positive organisation counts, it uses `BEFTA_IDAM_NOC_APPROVER_USERNAME` and
`BEFTA_IDAM_NOC_APPROVER_PASSWORD` for `RD_PROFESSIONAL_API_BASE_URL`. Both services receive the
`aac_manage_case_assignment` S2S token. It runs independently
of AAC's endpoints and the assignees' logins. Each worker records its own scenario's cases; other features
and pre-existing cases are excluded. Cleanup failures fail the scenario and do not stop attempts for
other users or cases. If discovery fails, teardown still attempts recorded `/case-users` assignments
and the creator role, and reports the discovery failure.


### Code quality checks
We use [checkstyle](http://checkstyle.sourceforge.net/) and [PMD](https://pmd.github.io/).
To run all checks execute the following command:

```bash
./gradlew clean checkstyleMain checkstyleTest checkstyleIntegrationTest pmdMain pmdTest pmdIntegrationTest
```

### Docker
Create docker image:

```bash
  docker-compose build
```

Run the distribution by executing the following command:

```bash
  docker-compose up
```
This will start the API container exposing the application's port 4454.

By default, docker-compose.yml is pointing to AAT urls of all downstream dependencies. So, you need to enable hmcts proxy.

You can spin-up full aca docker stack locally. Instructions are available under `aca-docker/README.md`.

## License
This project is licensed under the MIT License - see the [LICENSE](LICENSE.md) file for details.
