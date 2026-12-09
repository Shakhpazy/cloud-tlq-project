
# Python TLQ Implementation

Course: TCSS 462
Runtime: Python 3.12
Tested environment: Python 3.12.3, SQLite 3.45.1, boto3 1.34.46

## Overview

This folder contains the Python implementations of three separate Lambda stages:

1. Transform: validates and cleans the sales CSV.
2. Load: loads cleaned CSV records into SQLite.
3. Query: executes five shared SQL queries and produces JSON results.

An external caller invokes the stages sequentially. The handlers do not
invoke one another.

## Project layout

- `src/tlq/transform/handler.py` - Transform handler.
- `src/tlq/load/handler.py` - Load handler.
- `src/tlq/query/handler.py` - Query handler.
- `tests/` - Python unit tests.
- `package.py` - Creates the local Lambda deployment ZIP.

The shared SQL files remain in the repository's root `sql/` directory.
They are included in the generated deployment package.

## Requirements

- Python 3.12 or newer.
- SQLite 3.37.0 or newer.
- boto3 1.34.46 for Lambda S3 operations.
- Python standard-library modules for local tests and packaging.

The local unit tests do not require AWS credentials or deployed AWS resources.
boto3 is imported by the Lambda handlers when they perform S3 operations.

## Running the Python tests

From the repository root:

```bash
PYTHONPATH=python/src python3 -m unittest discover -s python/tests -v
```

## Running the shared SQL tests

From the repository root:

```bash
python3 -m unittest discover -s tests -p "test_shared_sql.py" -v
```

## Syntax verification

From the repository root:

```bash
python3 -m compileall -q python/src python/tests
```

## Lambda handlers

| Stage | Handler |
|---|---|
| Transform | `tlq.transform.handler.lambda_handler` |
| Load | `tlq.load.handler.lambda_handler` |
| Query | `tlq.query.handler.lambda_handler` |

All three handlers require:

`TLQ_IMPLEMENTATION=python`

Load and Query also require:

`TLQ_SQL_DIR=/var/task/sql` for the measured AWS deployment.
A relative `TLQ_SQL_DIR=sql` also resolves the packaged directory.

The SQL directory must contain `schema.sql`, `insert-sale.sql`, and
the `queries/` directory.

## Deployment package

From the repository root, create the local deployment ZIP:

```bash
python3 python/package.py
```

The script creates:

`build/python-lambda.zip`

The ZIP contains this structure:

```text
tlq/
  __init__.py
  transform/
  load/
  query/
sql/
  schema.sql
  insert-sale.sql
  queries/
```

The shared SQL directory is packaged at the ZIP root. The measured deployment
uses `TLQ_SQL_DIR=/var/task/sql` to select that directory explicitly; local
package-root execution can use `TLQ_SQL_DIR=sql`.

To list the ZIP contents:

```bash
python3 -m zipfile -l build/python-lambda.zip
```

To verify all three handlers can be imported from the ZIP:

```bash
PYTHONPATH=build/python-lambda.zip python3 -c "from tlq.transform.handler import lambda_handler as t; from tlq.load.handler import lambda_handler as l; from tlq.query.handler import lambda_handler as q; print('All three Lambda handlers imported successfully.')"
```

The ZIP is built locally. This command does not deploy AWS resources.

## Pipeline artifacts

- Transform: `cleaned.csv` and `diagnostics.json`
- Load: `sales.sqlite`
- Query: `query-results.json`

The handlers use the shared pipeline event contract and write artifacts
to the configured S3 output location.

## Validation performed

- Python unit tests, including file I/O regressions: 12 passed.
- Shared SQL tests: 7 passed.
- Python syntax compilation: passed.
- Original 100-row dataset: 100 cleaned, 0 duplicates, 0 rejected.
- Local end-to-end Transform, Load, and Query execution: passed.
- Deployment ZIP creation and contents verification: passed.
- All three handler imports from the ZIP: passed.

The checks above are local tests. Subsequent AWS deployment and benchmarking
are documented below and in the [benchmark guide](../docs/benchmarking.md).

## Completed AWS deployment and benchmarks

The functions `tlq-python-transform`, `tlq-python-load`, and `tlq-python-query`
were deployed in us-east-2 using this file-backed Transform update. The final
measured setup used Python 3.12, ARM64, 3008 MB memory, a 300-second timeout,
512 MB temporary storage, and SnapStart disabled. Load and Query used
`TLQ_SQL_DIR=/var/task/sql`; all functions used `TLQ_IMPLEMENTATION=python`.
The measured environment set `AWS_RETRY_MODE=standard` and `AWS_MAX_ATTEMPTS=3`.

Eight sizes from 100 to 1000000 raw records completed ten measured Python
pipelines each, following a separate warm-up. The 1500000-record capacity pilot
timed out in Transform at the configured limit and is excluded from means.
These results compare the tested implementations and configuration, not the
languages in general. Earlier timings preceded this memory change or used
different memory allocations and must remain separate.

Use [run_tlq.py](../run_tlq.py) for individual paired trials and
[benchmark_all.py](../benchmark_all.py) for the automatic full batch.
See the [benchmark guide](../docs/benchmarking.md) for exact commands, hash
checks, expected cleaned counts, saved evidence, and fairness limitations.

## AI assistance disclosure

ChatGPT (GPT-6) was used on December 3, 2026, for implementation guidance,
debugging, test troubleshooting, packaging assistance, and documentation
assistance. The implementation was tested locally using the commands
documented above.

## Transform file handling update (2026-12-08)

The Lambda Transform handler now downloads S3 input to an invocation-specific
local temporary file in bounded chunks, parses UTF-8 text from that file, writes
cleaned CSV and diagnostics directly to local files, and uploads open binary
files. Temporary files are removed on success and handled failures. This aligns
artifact I/O with the Java handler. The original `transform_csv(bytes)` API is
retained for local callers and tests; Lambda uses `transform_file` instead.

Validation, exact duplicate classification, Order ID conflict detection,
rounding, output ordering, and the retained list of cleaned records are unchanged.
Duplicate/conflict lookup collections are released after classification, before
building cleaned records. This is still an in-memory row-processing algorithm;
it is not a constant-memory streaming transformation. No Java, Load, Query,
shared SQL, fixture, or contract source was changed.

Validation on Python 3.12.16: 12 Python tests and 7 shared SQL tests passed.
The file-handler regression tests cover fixture answers, the original 100-row
input, BOM/CRLF/quoted Unicode, malformed input without publishing artifacts,
file uploads, cleanup, and repeated invocations. An isolated local comparison
against the original Transform with 100,000 generated valid unique-ID records
produced byte-identical cleaned CSV and diagnostics. Linux process peak RSS was
397568 KiB before and 250884 KiB after. This is a local memory check, not an AWS
performance benchmark or proof of large-dataset Java/Python equivalence.

Rebuild the package and update all three Python deployments if the benchmark
runner requires each deployment hash to match that one package. Keep earlier
benchmark results identified as the original implementation. Recheck AWS
artifacts and collect new timings after deployment; do not mix old/new timings.
The existing Lambda environment overrides (including the absolute SQL directory
used by Load/Query) are preserved by code-only deployment updates.

ChatGPT assisted with this change and regression tests. The exact model/version
was not independently recorded; no specific review model is claimed here.
