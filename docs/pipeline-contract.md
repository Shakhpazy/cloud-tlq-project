# Shared Lambda pipeline contract (v1)

This defines the common interfaces used by the deployed pipeline. Deployment
settings and completed measurements are recorded in [benchmarking notes](benchmarking.md).
The same request and response format applies to Java and Python. Each language
has three separate functions: Transform, Load, and Query. There are no HTTP
endpoints or S3 event-notification handlers in this initial design.

## Invocation and handoff

The deployment/benchmark owner invokes each function synchronously with Lambda
`RequestResponse`, waits for success, then invokes the next stage. Functions
do not invoke one another. S3 holds the artifacts between stages.

1. Transform reads the raw CSV, writes cleaned CSV and diagnostics, and returns
   their S3 references plus row counts.
2. The caller copies Transform's `output` reference into Load's `input`.
3. Load writes a fresh SQLite database and returns its S3 reference and row count.
4. The caller copies Load's `output` reference into Query's `input`.
5. Query downloads that database, executes all five shared SQL queries, writes
   the result JSON to S3, and returns its reference and query count.

Carry the same `contract_version`, `run_id`, and `output` destination settings
through all three requests. A success response cannot be passed directly as
the next request: build the next request and set its new `stage` and `input`.

<!-- mermaid-checked: every participant uses `participant Id as "Label"`, no \n in aliases/messages/notes, every alt/opt/loop closed by end, no `:` inside any alias -->
```mermaid
sequenceDiagram
    participant Caller as "Deployment and benchmark caller"
    participant Transform as "Transform Lambda"
    participant Load as "Load Lambda"
    participant Query as "Query Lambda"
    participant S3 as "Amazon S3"
    Caller->>Transform: Transform request
    Transform->>S3: Read raw CSV
    Transform->>S3: Write cleaned CSV and diagnostics
    Transform-->>Caller: Success and cleaned CSV reference
    Caller->>Load: Load request with cleaned CSV reference
    Load->>S3: Read cleaned CSV
    Load->>Load: Build and close fresh SQLite database
    Load->>S3: Write database
    Load-->>Caller: Success and database reference
    Caller->>Query: Query request with database reference
    Query->>S3: Read database
    Query->>Query: Execute all five shared SQL queries
    Query->>S3: Write query results JSON
    Query-->>Caller: Success and results reference
    Note over Caller,Query: Stop on any failed stage
```

## Request format

See the example [Transform](../examples/events/transform.request.json),
[Load](../examples/events/load.request.json), and
[Query](../examples/events/query.request.json) requests. These examples use the
14-row synthetic fixture. Their bucket names are placeholders; replace them
with the actual S3 bucket. Deployed dataset keys are listed in the benchmark guide.

Every request is one JSON object with exactly these five properties:

| Property | Type | Rule |
| --- | --- | --- |
| contract_version | integer | Exactly `1` (not a string, float, or boolean) |
| run_id | string | 1-64 ASCII letters, digits, underscores, or hyphens; first character must be a letter or digit |
| stage | string | `transform`, `load`, or `query`; must match the invoked handler |
| input | object | Exactly `bucket` and `key`, both nonempty strings |
| output | object | Exactly `bucket` and `prefix`, both nonempty strings |

Reject missing fields, nulls, wrong types, and unknown properties. Bucket values
are bucket names, not ARNs or S3 URLs. Keys are literal S3 keys; do not URL-decode
them or trim them. A space in `100 Sales Records.csv` stays a space.

Use `output.prefix = runs/<run_id>/<implementation>/`, with the final slash.
`implementation` comes from `TLQ_IMPLEMENTATION` (`java` or `python`), not a
request field. Reject a prefix that does not match this pattern. All output
objects are in `output.bucket`; input and output buckets may differ. Never
overwrite the input object: fail `INVALID_EVENT` if a planned output location
equals the input location.

For the provided dataset, change Transform's input key to
`inputs/100 Sales Records.csv`. For Java, use `runs/demo-001/java/` instead of
`runs/demo-001/python/` and invoke the Java functions. Keep the raw input location
identical for both languages. The caller must upload the appropriate local input
to the specified S3 key before invoking a pipeline. The measured baseline used
`input/sales.csv`; literal input keys come from the caller, not from the handler.

## Artifacts and success responses

Responses are JSON objects, not JSON strings or API Gateway `statusCode/body`
wrappers. Every success response has exactly `contract_version`, `run_id`,
`implementation`, `stage`, `status`, `output`, and `counts`. Transform also has
`diagnostics`. `status` is `ok`; version/run/stage echo the validated request.
`output` and `diagnostics` each contain exactly `bucket` and `key`.

| Stage | Output key appended to prefix | Counts properties |
| --- | --- | --- |
| transform | `cleaned.csv` | input_rows, cleaned_rows, duplicate_rows, rejected_rows |
| load | `sales.sqlite` | loaded_rows |
| query | `query-results.json` | queries_executed (always 5) |

All counts are nonnegative JSON integers. Transform writes a second object at
`<prefix>diagnostics.json`; its response's `diagnostics` references that object.
Diagnostic contents must match the structure in the
[expected diagnostics](../tests/fixtures/sales-diagnostics.expected.json),
including an empty `diagnostics` array when there are no removed records.
Transform counts must agree with the diagnostic object and satisfy
`input_rows = cleaned_rows + duplicate_rows + rejected_rows`.

Use the [CSV contract](data-contract.md) for cleaned output and diagnostics,
and the [database contract](database-contract.md) for SQLite and query results.
The Query artifact is the query-ID-to-results object described there, without
the invocation metadata wrapper. Its synthetic fixture result must equal
[sales-queries.expected.json](../tests/fixtures/sales-queries.expected.json).

S3 content types are `text/csv` for cleaned CSV, `application/json` for
diagnostics/results, and `application/octet-stream` for the SQLite file.
JSON is UTF-8 without BOM; object-key order and whitespace are not significant.
Result-array order and integer values must match. Do not include timestamps,
durations, or request IDs in deterministic artifacts or success responses.

Example success responses: [Transform](../examples/responses/transform.success.json),
[Load](../examples/responses/load.success.json), and
[Query](../examples/responses/query.success.json). They describe the synthetic
fixture's expected 14 input / 4 cleaned / 1 duplicate / 9 rejected rows. With the
provided 100-record dataset, Transform should report 100/100/0/0 and Load 100;
Query still executes five queries.

## Errors, retries, and local files

For handled failures, return exactly `contract_version`, `run_id`,
`implementation`, `stage`, `status`, and `error`. `status` is `error`; `error`
contains exactly `code` and a nonempty human-readable `message`. See the
[failure example](../examples/responses/transform.error.json).
The version is always the supported integer `1`, even if the request supplied
an unsupported version. Echo `run_id` only if valid, otherwise use JSON null.
Use the handler's actual stage. If implementation configuration is missing or
invalid, set `implementation` to JSON null and return `INVALID_CONFIG`.
Otherwise use its configured value. No output references or counts on failure.

| Error code | When to use it |
| --- | --- |
| INVALID_CONFIG | Missing/invalid required configuration or missing packaged SQL |
| INVALID_EVENT | Request does not meet the contract, including wrong handler stage |
| INPUT_FORMAT_ERROR | Invalid header, quoting, encoding, or field count in a CSV |
| INPUT_DATA_ERROR | Load input violates the cleaned CSV/database contract or overflows storage |
| STORAGE_ERROR | Failed S3 read/write, missing input object, or failed local file I/O |
| QUERY_ERROR | Invalid/incompatible database, failed SQL, or query aggregate overflow |
| INTERNAL_ERROR | Other caught unexpected failures |

Validate configuration first, then the request, before any S3 access. A raw
record rejected by Transform is a diagnostic, not a failed invocation. A
header-only or all-rejected input can succeed with zero cleaned rows. Load
then creates an empty table; Query still executes all five queries.

Return `ok` only after every required artifact has been uploaded. S3 uploads
of multiple objects are not a single transaction: partial artifacts may remain
after failure. The caller must ignore them and stop the pipeline. It must check
invocation API errors, Lambda `FunctionError`, and the payload's `status`; an
HTTP success alone is insufficient. Malformed/absent payloads also fail the run.
Runtime crashes/timeouts may produce Lambda errors instead of this envelope.

Do not add application-level retry loops or caches for stage outputs in v1.
Use the SDK's standard retry mode with at most three total attempts per S3
operation (including the initial attempt) in both languages; configure and
document this in each SDK rather than relying on different defaults. The
benchmark caller will not automatically rerun failed stages. A manual retry
must use the same immutable input and rebuild the stage artifact from scratch;
overwriting the fixed output keys is allowed. Never run two attempts concurrently
with the same output prefix. Use a fresh run ID for each independent trial.

Use an invocation-specific temporary directory under `/tmp` in Lambda, close
SQLite connections before upload, and remove temporary files on completion or
failure. Never reuse a database from a previous warm invocation. Do not upload
SQLite journal/WAL sidecars; the uploaded database must be self-contained.

## Configuration and handoff

| Environment variable | Applies to | Value |
| --- | --- | --- |
| TLQ_IMPLEMENTATION | All handlers | Required: `java` or `python`, matching the deployed language |
| TLQ_SQL_DIR | Load and Query | Required path to packaged shared SQL directory; example `sql` |

Resolve a relative `TLQ_SQL_DIR` against the deployment package root. It must
contain `schema.sql`, `insert-sale.sql`, and `queries/` as used by the relevant
stage. Each teammate must explain how their package exposes those files as a
readable directory. Do not expect a path to the developer's repo on Lambda.
There is no default bucket/key environment variable: destinations come from the
required request fields. The deployment owner supplies function names, role,
region, memory, architecture, timeout, and temporary storage settings. The
completed measured setup is recorded in the benchmark guide.

Use the Lambda-provided `AWS_REGION` and execution-role credentials; do not
configure static keys in examples or the repo. SDK retry configuration above
is part of the shared behavior, not an additional custom environment variable.
Do not modify reserved Lambda environment variables.

Teammates must supply handler identifiers, dependency versions (including
SQLite), local test commands, artifact paths, and packaging instructions. Before
benchmarking, test each stage against these events and the shared fixtures,
compare artifacts, and verify counts match across the complete pipeline. This
document and examples define the specification, not executable evidence. Both
implementations and the automatic [invocation runner](../run_tlq.py) now exist.
The runner checks envelopes, counts, output references, and REPORT metrics;
artifact comparisons remain a separate correctness check described in the
benchmark guide.

AWS references: [synchronous Invoke and error reporting](https://docs.aws.amazon.com/lambda/latest/api/API_Invoke.html),
[environment variables](https://docs.aws.amazon.com/lambda/latest/dg/configuration-envvars.html).
