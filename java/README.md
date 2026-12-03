# Java implementation workspace

Owner: Java teammate. Fill in the three stages, language-specific tests,
dependencies, and build/package instructions. This is a folder scaffold only;
no Java code or build configuration has been added.

## Start here with your coding agent

Open the whole cloned repo, not just this folder. Give your agent this prompt:

> Read the root AGENTS.md, this Java README, and all three shared contracts it
> links to. Implement and test the Java Transform, Load, and Query Lambda
> handlers in the Java workspace. Follow the shared SQL, fixture expectations,
> request/response formats, and configuration rules. Keep shared files and the
> Python workspace unchanged. Test locally without deploying AWS resources.
> Document exact build, test, and packaging commands, handler identifiers,
> dependencies, and artifact paths in this README. Report any contract conflict
> instead of changing expected results to fit the implementation.

[AGENTS.md](../AGENTS.md) defines the detailed ownership and verification checklist.

## Layout

- [src/main/java/tlq/transform/](src/main/java/tlq/transform/): Transform stage.
- [src/main/java/tlq/load/](src/main/java/tlq/load/): Load stage.
- [src/main/java/tlq/query/](src/main/java/tlq/query/): Query stage.
- [src/test/java/tlq/](src/test/java/tlq/): Java implementation tests.

Empty folders contain `.gitkeep` placeholders so Git preserves the layout.
Remove a placeholder when adding real files to its folder.

## Shared inputs

Follow the [CSV contract](../docs/data-contract.md) and
[database/query contract](../docs/database-contract.md), plus the
[Lambda request/response and configuration contract](../docs/pipeline-contract.md).
Use the existing
[shared SQL](../sql/), [provided dataset](../data/100%20Sales%20Records.csv),
and [test fixtures](../tests/fixtures/). Include the shared SQL files in the
deployment package from those source files; do not maintain separately edited
Java-specific SQL sources.

## To fill in before handoff

- Chosen Java runtime and build tool, with dependency versions.
- Build and local test commands.
- Lambda handler identifiers for Transform, Load, and Query.
- Required configuration and how to package dependencies and shared SQL.
- Deployment artifact path(s) and test results for the deployment owner.
- AI assistance log: displayed model/version, date, coding/debugging/test/review
  purpose, affected work, accepted suggestions, and validation. Record completed
  code reviews separately from coding assistance; do not claim proposed models
  were used unless they actually were.

Use the shared [request examples](../examples/events/) and
[response examples](../examples/responses/). Set `TLQ_IMPLEMENTATION=java` and
adapt every run-specific `python/` path segment to `java/`: the output prefix,
Load/Query input keys, success-output and diagnostic keys. Responses must use
`implementation: "java"`. Keep the raw input bucket/key unchanged. Configure
`TLQ_SQL_DIR` for Load/Query and package the shared SQL as a readable directory.
Record any proposed contract changes for team agreement before implementing them.
