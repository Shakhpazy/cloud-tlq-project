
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

`TLQ_SQL_DIR=sql`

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

The shared SQL directory is packaged at the ZIP root so that
`TLQ_SQL_DIR=sql` resolves correctly.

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

- Python unit tests: 7 passed.
- Shared SQL tests: 7 passed.
- Python syntax compilation: passed.
- Original 100-row dataset: 100 cleaned, 0 duplicates, 0 rejected.
- Local end-to-end Transform, Load, and Query execution: passed.
- Deployment ZIP creation and contents verification: passed.
- All three handler imports from the ZIP: passed.

All validation was performed locally. No AWS deployment or performance
benchmark is claimed by this README.

## AI assistance disclosure

ChatGPT (GPT-6) was used on December 3, 2026, for implementation guidance,
debugging, test troubleshooting, packaging assistance, and documentation
assistance. The implementation was tested locally using the commands
documented above.
