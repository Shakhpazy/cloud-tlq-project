# Agent handoff instructions

This is a three-person TCSS 462 project comparing equivalent Java and Python
AWS Lambda Transform-Load-Query pipelines. Read the whole repository's shared
contracts before modifying either language. Both language implementations are
complete and deployed; the repository also contains automatic invocation runners.
Read [benchmarking notes](docs/benchmarking.md) before changing measured code or
collecting new timings. Preserve the distinction between final measured runs,
warm-ups, and earlier pilots.

## Read first

1. [Project README](README.md) for team ownership and current status.
2. The assigned language's [Java README](java/README.md) or
   [Python README](python/README.md).
3. [CSV contract](docs/data-contract.md) for cleaning and diagnostics.
4. [Database contract](docs/database-contract.md) for field mapping and results.
5. [Pipeline contract](docs/pipeline-contract.md) for Lambda interfaces,
   configuration, output paths, retries, and error handling.
6. [Shared SQL](sql/), [test fixtures](tests/fixtures/),
   [request examples](examples/events/), and [response examples](examples/responses/).

These files define the common behavior. Language README files describe layout
and packaging, not alternative processing rules. If shared documents, SQL, or
fixtures disagree, report the specific conflict to the shared setup owner;
do not silently choose different rules for the two implementations.

## Ownership and scope

- Python teammate: implement and test all three stages inside [python/](python/).
- Java teammate: implement and test all three stages inside [java/](java/).
- Shared setup owner: shared contracts, SQL, fixture expectations, cross-language
  equivalence checks, AWS deployment, and benchmarking.

For a teammate implementation task, keep edits inside the assigned language
folder unless the user explicitly assigns broader work. Do not implement the
other language, overwrite another teammate's edits, deploy AWS resources, or
publish changes just to complete local implementation. Propose shared contract
changes to the shared setup owner. Do not alter fixture answers or shared SQL
to make a failing language test pass.

## Implementation reminders

- Transform, Load, and Query are separate Lambda handlers. The external caller
  invokes them sequentially; handlers do not invoke one another.
- Keep the provided [100-record dataset](data/100%20Sales%20Records.csv) unchanged.
  The synthetic fixtures intentionally contain errors and use different records.
- Use a real CSV parser and strict calendar-date validation. Implement the
  documented validation, duplicate, conflict, rounding, and output-order rules.
- Use exact decimal arithmetic for CSV money and integer cents in SQLite.
  Preserve Order ID as text, including leading zeros. Never use floats for money.
- Read and package the existing shared SQL files. Copying them into a generated
  deployment artifact is expected; maintaining edited language-specific SQL
  sources is not. Load must create a fresh database on every invocation.
- Use the request/response examples as shapes, not hard-coded answers. Counts,
  diagnostics, and query results must come from the actual input.
- Examples use Python paths and a placeholder bucket. Java must adapt all
  run-specific input/output keys and response implementation labels to `java`.
  Keep the raw input reference the same for both languages.
- Set the documented `TLQ_IMPLEMENTATION` and applicable `TLQ_SQL_DIR` values.
  Expose shared SQL as a readable directory in the package, including for Java.
- Keep credentials out of the repository. Implement S3 access for the deployment
  owner's execution role; local tests should use mocks or temporary files.

## Verification and handoff

Add implementation tests inside the assigned language's test folder. Verify:

- Synthetic Transform: 14 input, 4 cleaned, 1 duplicate, 9 rejected; cleaned CSV
  and diagnostics match the shared fixture expectations.
- Synthetic Load: 4 rows, correct types/cents, leading-zero IDs, and negative profit.
- Synthetic Query: all five query results match the expected query JSON.
- Provided dataset: 100 input and cleaned records, 0 duplicates/rejections,
  and 100 loaded records. Compute its query results; do not substitute the
  synthetic fixture's four-row query answers.
- Success/error envelopes, malformed input, empty data, S3 failures, and repeated
  invocations agree with the contracts. Use a new local temporary directory and
  clean it up for each invocation.

The existing [shared SQL tests](tests/test_shared_sql.py) validate schema and SQL
against a pre-cleaned fixture. They do not test either language's Transform or
Lambda handlers. Run from the repo root with Python 3.12+ / SQLite 3.37.0+:

```text
python -m unittest discover -s tests -p "test_shared_sql.py" -v
```

Before handing work back, update the assigned language README with runtime and
dependency versions (including SQLite), exact local build/test/package commands,
three handler identifiers, environment settings, packaged SQL location, and
artifact paths. Report the actual test outcomes and any unfinished work.
Record the exact model/version actually used for AI review; proposed review
models in the project README are not evidence of completed reviews.

Do not claim cross-language equivalence or benchmark results from one language's
tests. The shared setup owner performed AWS artifact comparisons and collected the
final measured batch; see [benchmarking notes](docs/benchmarking.md) for the
evidence scope and limitations. Revalidate outputs after implementation changes.
