# Python implementation workspace

Owner: Python teammate. Fill in the three stages, language-specific tests,
dependencies, and package instructions. This is a folder scaffold only;
no Python code or dependency configuration has been added.

## Start here with your coding agent

Open the whole cloned repo, not just this folder. Give your agent this prompt:

> Read the root AGENTS.md, this Python README, and all three shared contracts it
> links to. Implement and test the Python Transform, Load, and Query Lambda
> handlers in the Python workspace. Follow the shared SQL, fixture expectations,
> request/response formats, and configuration rules. Keep shared files and the
> Java workspace unchanged. Test locally without deploying AWS resources.
> Document exact environment setup, test, and packaging commands, handler
> identifiers, dependencies, and artifact paths in this README. Report any
> contract conflict instead of changing expected results to fit the implementation.

[AGENTS.md](../AGENTS.md) defines the detailed ownership and verification checklist.

## Layout

- [src/tlq/transform/](src/tlq/transform/): Transform stage.
- [src/tlq/load/](src/tlq/load/): Load stage.
- [src/tlq/query/](src/tlq/query/): Query stage.
- [tests/](tests/): Python implementation tests.

Empty folders contain `.gitkeep` placeholders so Git preserves the layout.
Remove a placeholder when adding real files to its folder. Add Python package
files and import configuration when implementing; the scaffold is not runnable.

## Shared inputs

Follow the [CSV contract](../docs/data-contract.md) and
[database/query contract](../docs/database-contract.md), plus the
[Lambda request/response and configuration contract](../docs/pipeline-contract.md).
Use the existing
[shared SQL](../sql/), [provided dataset](../data/100%20Sales%20Records.csv),
and [test fixtures](../tests/fixtures/). Include the shared SQL files in the
deployment package from those source files; do not maintain separately edited
Python-specific SQL sources.
The root [shared SQL tests](../tests/test_shared_sql.py) stay separate from
this implementation's tests.

## To fill in before handoff

- Chosen Python runtime, environment setup, and dependency versions.
- Local test commands and package/import setup.
- Lambda handler identifiers for Transform, Load, and Query.
- Required configuration and how to package dependencies and shared SQL.
- Deployment artifact path(s) and test results for the deployment owner.
- AI assistance log: displayed model/version, date, coding/debugging/test/review
  purpose, affected work, accepted suggestions, and validation. Record completed
  code reviews separately from coding assistance; do not claim proposed models
  were used unless they actually were.

Use the shared [request examples](../examples/events/) and
[response examples](../examples/responses/) with `TLQ_IMPLEMENTATION=python`.
Configure `TLQ_SQL_DIR` for Load/Query and include the shared SQL as a readable
directory in the deployment package. Replace the placeholder bucket when the
deployment owner supplies the real one; do not hard-code example row counts.
Record any proposed contract changes for team agreement before implementing them.
