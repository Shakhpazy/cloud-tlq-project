# Running the TLQ benchmarks

Run commands from the repository root. The external runner invokes Transform,
Load, and Query synchronously for Java and Python, passing each successful S3
output reference into the next stage. It stops on failed invocations, invalid
responses, unexpected counts, or missing REPORT metrics; it does not retry a
failed stage. Independent trials receive unique S3 output prefixes.

## Prerequisites and packages

- Python 3.12+, AWS CLI v2, JDK 25, and Maven.
- AWS credentials configured locally with Lambda invocation/configuration access,
  plus input/output S3 permissions for the Lambda execution role.
- Functions named `tlq-{java|python}-{transform|load|query}`.
- Immutable raw CSVs uploaded to S3. Large CSVs belong in S3, not Git history.

```bash
PYTHONPATH=python/src python3 -m unittest discover -s python/tests -v
python3 -m unittest discover -s tests -p 'test_shared_sql.py' -v
python3 -m unittest discover -s tests -p 'test_benchmark_runner.py' -v
python3 python/package.py
(cd java && bash scripts/package.sh)
```

Java packaging produces `java/target/tlq-java-lambda.zip`; Python packaging
produces `build/python-lambda.zip`. Build commands do not deploy the code.
The original benchmark used a Java ZIP named `java/target/tlq-java-aws.zip`;
pass `--java-zip java/target/tlq-java-aws.zip` if retaining that exact artifact.
The runner checks each local ZIP's SHA-256 against all three deployed functions
of that language. Rebuilding a ZIP can change its bytes, including timestamps,
so keep the actual deployed ZIP or deploy the rebuilt package before collecting
new timings. Do not bypass a hash mismatch to label a new source build as the
historical deployment.

## Final measured AWS setup

| Setting | Both implementations |
| --- | --- |
| Region | us-east-2 |
| Architecture | arm64 |
| Memory | 3008 MB |
| Timeout | 300 seconds |
| Temporary storage | 512 MB |
| SnapStart | Disabled |
| Runtime | Java 25 / Python 3.12 |
| Implementation variable | `TLQ_IMPLEMENTATION=java` or `python` |
| SQL directory | Java: `sql`; Python: `/var/task/sql` |
| SDK retries | Standard mode, three total S3 attempts |

Python deployments also used `AWS_RETRY_MODE=standard` and
`AWS_MAX_ATTEMPTS=3`. The caller deliberately uses one CLI attempt and a
360-second read timeout. All functions must be Active with a Successful update
status before starting. The scripts inspect configurations but do not change or
deploy functions, and do not automatically enforce every fairness setting above.
Review the saved snapshots before combining results.

## Single dataset

```bash
python3 run_tlq.py \
  --bucket YOUR_BUCKET \
  --key 'input/1000000 Sales Records.csv' \
  --rows 1000000 \
  --duplicate-rows 50009 \
  --rejected-rows 99982 \
  --runs 10
```

`--rows` describes raw input records, excluding the CSV header. Expected cleaned
and loaded rows are raw minus duplicate minus rejected rows: 850009 for this
dataset. Query always executes five SQL files. Counts must be independently
checked for replacement datasets; matching counts alone does not prove artifact
equivalence. Both languages must use the same unchanged S3 object.

## Full automatic batch

```bash
python3 benchmark_all.py --bucket YOUR_BUCKET --region us-east-2
```

This performs one warm-up paired trial and then ten measured paired trials for
each dataset below. It invokes live AWS functions and incurs AWS usage charges.
Within each phase, Java runs first on odd trials and Python on even trials.
Dataset order is ascending; there is no parallel invocation or forced cold start.

| Raw records | S3 input key | Duplicates | Rejected |
| --- | --- | --- | --- |
| 100 | `input/sales.csv` | 0 | 0 |
| 1000 | `input/1000 Sales Records.csv` | 0 | 0 |
| 5000 | `input/5000 Sales Records.csv` | 0 | 0 |
| 10000 | `input/10000 Sales Records.csv` | 0 | 0 |
| 50000 | `input/50000 Sales Records.csv` | 0 | 0 |
| 100000 | `input/100000 Sales Records.csv` | 0 | 0 |
| 500000 | `input/500000 Sales Records.csv` | 0 | 0 |
| 1000000 | `input/1000000 Sales Records.csv` | 50009 | 99982 |

The batch runner also accepts `--java-zip` and `--python-zip`. A failure stops the
batch and preserves partial evidence. Do not treat incomplete pipelines as
successful totals or automatically restart the entire batch to fill gaps.

## Saved evidence and interpretation

Each `benchmark-results/bench-*` directory contains request/response JSON, Invoke
metadata, decoded logs, `arguments.json`, configurations, a Git commit reference,
`stages.csv`, and `pipelines.csv`. A `batch-*` directory contains the phase logs
and `manifest.json`, which distinguishes warm-ups from measured trials.
The Git reference alone cannot describe uncommitted source changes; retain the
tested source and deployed ZIP along with the deployment hash.

- Lambda stage duration comes from the REPORT line and includes S3 and local work.
- Total Lambda pipeline duration is the sum of the three stage durations.
- Client pipeline time also includes caller, invocation, and network overhead.
- `init_reported` means an Init Duration field was present; `no_init_reported`
  means it was absent, not a forced or independently proven warm environment.
- Throughput uses raw input records per total pipeline second; Load and Query
  process cleaned records. Standard deviation uses the sample formula.

The final batch produced 480 successful measured invocations and 160 pipelines
across eight sizes, plus 48 separate warm-up invocations. No measured invocation
reported Init Duration. Earlier pilots used different memory settings and the
original Python Transform; exclude them from the final batch averages.
At 1500000 raw records, Java completed but Python Transform timed out after
300 seconds at 3008 MB reported maximum memory. Keep that capacity pilot separate;
it is not a successful timing or a general limit on the Python language.

Fixture and one-million-record artifact comparisons passed during the AWS work:
cleaned records/order, diagnostics, query JSON, table schema, and logical SQLite
records. The uploaded benchmark evidence archive omitted the downloaded
verification artifacts, so the invocation runners are count/envelope checks,
not a replacement for those artifact comparisons.

The implementations share cleaning rules, schema, and SQL. SDK lifecycle,
decimal/regex implementation, SQLite versions, and runtime behavior still differ.
Report a comparison of these implementations under this configuration rather
than claiming one language is universally faster. Record AI assistance honestly;
do not present proposed review models as completed independent reviews.

[Project data and summary spreadsheet](https://docs.google.com/spreadsheets/d/175rlV3cJBdMm3aihDKWI7d7EwCS6Rl27GBjsSWsN63M)

ChatGPT assisted with the Transform memory fix, benchmark automation, evidence
analysis, and these handoff notes. The exact displayed model for earlier work
was not independently recorded. No additional named-model review is claimed.
