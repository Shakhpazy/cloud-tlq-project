

# Java implementation workspace

**Owner:** Aileen
**Status:** Implemented, locally tested, and packaged for AWS Lambda
**Language:** Java 25
**Build tool:** Maven

## Overview

This workspace implements the Java versions of the three TLQ pipeline stages:

1. **Transform** — reads the original CSV, validates and cleans records, removes exact duplicates, identifies conflicting order IDs, and produces diagnostics.
2. **Load** — loads the cleaned CSV into a fresh SQLite database using the shared SQL schema and insert statement.
3. **Query** — executes the five shared SQL queries and writes their results as JSON.

Each stage is implemented as a separate AWS Lambda handler. The handlers use S3 for input and output storage.

The Java implementation follows the shared project contracts and uses the shared SQL files, fixtures, and original 100-row dataset. It does not maintain separate Java-specific SQL definitions.

**AWS deployment and integration have not been performed by this workspace.** The deployment package is prepared for handoff to the repository owner / AWS integration teammate, who is responsible for configuring and testing the functions in AWS.

## Project layout

- `src/main/java/tlq/transform/` — Transform engine and artifact writer.
- `src/main/java/tlq/load/` — Load engine and database loading logic.
- `src/main/java/tlq/query/` — Query engine and JSON artifact writer.
- `src/main/java/tlq/lambda/` — Three Lambda handlers, request validation, response formatting, configuration, and S3 storage adapter.
- `src/test/java/tlq/` — Unit tests, handler tests, and the 100-row baseline pipeline test.
- `scripts/package.sh` — Builds, tests, and packages the Java implementation.
- `target/tlq-java-lambda.zip` — Generated deployment ZIP.
- `target/deployment/` — Staged deployment files, including the shaded JAR and shared SQL directory.

## Shared inputs

Follow the [CSV contract](../docs/data-contract.md) and [database/query contract](../docs/database-contract.md), plus the [Lambda request/response and configuration contract](../docs/pipeline-contract.md).

Use the existing [shared SQL](../sql/), [provided dataset](../data/100%20Sales%20Records.csv), and [test fixtures](../tests/fixtures/). The Java implementation uses the shared SQL files directly rather than maintaining separately edited Java-specific SQL sources.

## Runtime and dependencies

**Lambda runtime:** `java25`

**Local build requirement:** JDK 25 and Maven.

Main dependencies:

| Dependency | Version | Purpose |
|---|---:|---|
| Apache Commons CSV | 1.14.0 | CSV parsing and writing |
| SQLite JDBC | 3.49.1.0 | Local SQLite database |
| AWS SDK for Java S3 | 2.31.54 | S3 downloads and uploads |
| AWS Lambda Java Core | 1.2.3 | Lambda handler interfaces |
| Jackson Databind | 2.18.3 | JSON parsing and serialization |
| JUnit Jupiter | 5.11.4 | Automated tests |

The Maven Shade Plugin packages the application and its dependencies into one JAR. The Maven Resources Plugin copies the shared SQL directory into the deployment staging directory.

## Lambda handler identifiers

Use the following handler identifiers when configuring the three Lambda functions:

| Stage | Handler identifier |
|---|---|
| Transform | `tlq.lambda.TransformLambdaHandler::handleRequest` |
| Load | `tlq.lambda.LoadLambdaHandler::handleRequest` |
| Query | `tlq.lambda.QueryLambdaHandler::handleRequest` |

All three functions use the same deployment ZIP.

## Configuration

Required environment variables:

| Variable | Transform | Load | Query | Value |
|---|---|---|---|---|
| `TLQ_IMPLEMENTATION` | Required | Required | Required | `java` |
| `TLQ_SQL_DIR` | Not required | Required | Required | `sql` |

`TLQ_SQL_DIR` is relative to the Lambda task root and points to the packaged shared SQL directory.

The Lambda execution role must have permission to read the configured input objects and write the output artifacts in S3. AWS credentials and region configuration are provided through the Lambda execution environment; no static AWS credentials are included in the code.

The handlers receive the shared pipeline request object directly. They do not use API Gateway request or response wrappers.

## Build and test locally

Run these commands from the `java/` directory:

```bash
# Check Java and Maven
java -version
mvn -version

# Run all tests
mvn test

# Clean build and run tests
mvn clean package
```

The build targets Java 25.

## Package for AWS Lambda

Run:

```bash
./scripts/package.sh
```

The script:

1. Runs `mvn clean package`, including the automated tests.
2. Checks for the shared SQL schema and insert statement.
3. Checks that all five shared query files are present.
4. Copies the shaded JAR into the deployment directory.
5. Creates the deployment ZIP.

The generated deployment artifact is:

```text
target/tlq-java-lambda.zip
```

The ZIP contains:

```text
tlq-java.jar
sql/
    schema.sql
    insert-sale.sql
    queries/
        monthly-revenue.sql
        revenue-profit-by-region.sql
        sales-by-country.sql
        sales-by-item-type.sql
        units-by-sales-channel.sql
```

The shared SQL files are copied from the repository's `../sql/` directory during the Maven build. Do not maintain separate Java-specific copies.

## Output artifacts

Each handler writes its outputs under the configured run-specific Java output prefix:

```text
runs/<run_id>/java/
```

| Stage | Output artifact | Content type |
|---|---|---|
| Transform | `cleaned.csv` | `text/csv` |
| Transform | `diagnostics.json` | `application/json` |
| Load | `sales.sqlite` | `application/octet-stream` |
| Query | `query-results.json` | `application/json` |

The handlers return the shared success or error response envelope. Transform also returns a reference to its diagnostics artifact.

## Local verification results

The Java implementation was tested locally using Maven and JUnit.

**Latest clean build and test result:**

- 22 tests run
- 0 failures
- 0 errors
- 0 skipped
- Maven build successful

Coverage includes:

- Transform validation, cleaning, duplicate detection, diagnostics, and CSV artifact writing.
- Load behavior, database insertion, rollback, and empty input.
- Query execution, query ordering, empty database results, and JSON artifact writing.
- Lambda request validation and configuration checks.
- An end-to-end fixture pipeline using fake object storage.
- An end-to-end pipeline using the original 100-row dataset.

**Shared fixture pipeline:**

| Check | Result |
|---|---:|
| Input rows | 14 |
| Cleaned rows | 4 |
| Duplicate rows | 1 |
| Rejected rows | 9 |
| Loaded rows | 4 |
| Queries executed | 5 |

The generated cleaned CSV, diagnostics JSON, and query results were compared with the shared expected fixture outputs.

**Original dataset baseline:**

| Check | Result |
|---|---:|
| Input rows | 100 |
| Cleaned rows | 100 |
| Duplicate rows | 0 |
| Rejected rows | 0 |
| Loaded rows | 100 |
| Queries executed | 5 |

The local handler tests use fake object storage. They do not constitute an AWS deployment or live S3 integration test.

The generated JAR was also inspected to verify that all three Lambda handler classes and the AWS Lambda `RequestHandler` interface are included. The deployment ZIP was inspected to verify that the JAR and shared SQL files are present.

## Remaining AWS integration work

The Java workspace is packaged for handoff. The repository owner / AWS integration teammate is responsible for:

- Creating or configuring the three AWS Lambda functions.
- Selecting the Java 25 runtime and the corresponding handler identifier for each function.
- Uploading the Java deployment ZIP.
- Configuring the required environment variables.
- Configuring S3 permissions and other AWS resources.
- Running live AWS/S3 integration tests and verifying the complete pipeline.

No AWS deployment or live AWS integration test is claimed as complete by this workspace.

## Shared project references

- [Root project instructions](../AGENTS.md)
- [CSV data contract](../docs/data-contract.md)
- [Database and query contract](../docs/database-contract.md)
- [Lambda pipeline contract](../docs/pipeline-contract.md)
- [Shared SQL](../sql/)
- [Original 100-row dataset](../data/100%20Sales%20Records.csv)
- [Shared test fixtures](../tests/fixtures/)
- [Example requests](../examples/events/)
- [Example responses](../examples/responses/)

## AI assistance log

| AI tool | Purpose |
|---|---|
| ChatGPT (GPT-6) | Debugging, implementation suggestions, test review, and README/documentation assistance |

AI suggestions were reviewed, and relevant changes were checked through local compilation and automated tests.
