# TCSS 462: Java vs. Python AWS Lambda TLQ

Compare the performance and cost of equivalent Java and Python
Transform-Load-Query (TLQ) pipelines for sales CSV data.

## Start here for teammates and coding agents

Give your agent access to the whole cloned repository, then have it read
[AGENTS.md](AGENTS.md) and the [Python README](python/README.md) or
[Java README](java/README.md). The shared contracts, SQL, examples, and fixture
expectations stay at the repo root; the language folder alone is not enough.
Each language README documents handlers, dependencies, local tests, and packaging.
The [benchmark guide](docs/benchmarking.md) documents the deployed setup and runners.

## Pipeline

1. **Transform:** Read a sales CSV from S3, remove duplicates, handle missing
   or invalid values using shared rules, and derive fields such as shipping
   duration. Save the cleaned CSV to S3.
2. **Load:** Load the cleaned CSV into a shared SQLite schema and save the
   database file to S3.
3. **Query:** Download the database and run the same SQL in both versions:
   revenue/profit by region, sales by item type or country, monthly revenue,
   and units sold by sales channel.

## Team ownership

- Teammate 1 ([Python workspace](python/)): build and test all three Python functions; provide
  dependencies and packaging instructions.
- Teammate 2 ([Java workspace](java/)): build and test all three Java functions; provide
  dependencies and packaging instructions.
- Shared setup/deployment/benchmark owner (you): repo, README, pipeline spec,
  dataset contract, cleaning rules, SQLite schema, SQL queries, fixtures,
  and cross-language equivalence checks. Deploy all six functions,
  configure S3 and permissions, run fair performance/cost comparisons, and
  document AI code review and differences that could bias the benchmark.

Use the [shared CSV format and cleaning rules](docs/data-contract.md) before
modifying either version. Both implementations must also follow the [database and query contract](docs/database-contract.md), using
the [shared schema](sql/schema.sql) and [SQL queries](sql/queries/).

The [pipeline contract](docs/pipeline-contract.md) defines Lambda request and
response JSON, S3 artifact names, errors, and required configuration. Use the
[request examples](examples/events/) and [response examples](examples/responses/)
when implementing the handlers. They use a placeholder bucket and the synthetic
fixture; actual deployed inputs are documented in the benchmark guide. The
external runner invokes each stage sequentially and keeps Java/Python outputs
in separate prefixes.

## Correctness before benchmarking

Use the provided [100 Sales Records dataset](data/100%20Sales%20Records.csv)
as the shared baseline. Its 100 records match our input contract; see the
[dataset notes](data/README.md) for inspection results and the file checksum.
Keep the raw dataset unchanged and use synthetic fixtures for cleaning edge cases.

Both versions must use identical input fixtures, cleaning rules, schema, and
SQL. Include valid rows, duplicates, missing/invalid values, and date and
money edge cases. Check each version against independently defined expected
outputs, then compare cleaned records, database contents, and every query
result across languages. Compare logical SQLite contents, not database file
bytes. Define deterministic ordering and numeric precision in the contract.
Keep reproducible commands and pass/fail evidence with the tests. The initial
fixture is not complete coverage: each teammate must also test parser edge
cases, empty data, handler errors, and repeated invocations as described in
[AGENTS.md](AGENTS.md) and the shared contracts.

Benchmark only after all equivalence checks pass. Hold the dataset, AWS
region, CPU architecture, memory, and invocation configuration constant;
report cold starts separately from warm runs. Measure stage execution time,
cold-start time, records/second, total pipeline duration, and estimated AWS cost.

## AI-assisted code review

Proposed review models: **OpenAI GPT-6.1** and **Anthropic Claude Sonnet 4.6**.
Confirm team access before adopting them. For each review, record the exact
model/version shown by the tool, date, reviewed commit or diff, prompt,
findings, and human decisions. Ask reviewers to check shared-contract
compliance, data handling, SQL, and test coverage. AI review supports human
review; passing executable tests is the evidence of equivalence.

Also document the actual models used to write code, debug, or generate tests,
including the displayed model/version, date, affected work, accepted suggestions,
and validation. Each teammate records this in their language README. Coding
models may differ; apply the same review checklist to both implementations.
Keep coding assistance and completed code reviews identifiable separately.

## Current status

Both language implementations are deployed as six separate Lambda functions.
The Python Transform uses invocation-local input/output files to reduce memory
use while retaining the original cleaning rules and classification passes.

The final measured batch used ARM64, 3008 MB memory, a 300-second timeout,
512 MB temporary storage, and SnapStart disabled in us-east-2. Eight input sizes
from 100 to 1,000,000 records were run with one warm-up and ten measured paired
trials each. This produced 480 successful measured stage invocations and 160
complete measured pipelines. Warm-ups and earlier pilots are kept separate.
At 1,500,000 input records, Java completed; Python Transform timed out at the
configured limit. This capacity pilot is excluded from successful-run averages.

- [Benchmark commands, configuration, and limitations](docs/benchmarking.md)
- [Single-dataset automatic TLQ invocation runner](run_tlq.py)
- [Full warm-up and ten-trial batch runner](benchmark_all.py)
- [Benchmark data and summaries in Google Sheets](https://docs.google.com/spreadsheets/d/175rlV3cJBdMm3aihDKWI7d7EwCS6Rl27GBjsSWsN63M)

The shared cleaning rules, interfaces, and SQL remain unchanged. The language
READMEs distinguish local implementation tests from completed AWS benchmarking.
The repeated measurements did not report initialization durations; this is not
a repeated forced-cold-start study. See the benchmark guide for fairness limits.

## Local checks and automatic invocation

Run from the repository root:

```bash
PYTHONPATH=python/src python3 -m unittest discover -s python/tests -v
python3 -m unittest discover -s tests -v
python3 python/package.py
```

Build Java separately with `cd java` followed by `bash scripts/package.sh`.
Packaging alone does not update AWS. Retain the actual deployed ZIPs: the runner
checks their hashes against all six deployed functions.

Once AWS credentials, S3 inputs, deployment hashes, and settings are verified:

```bash
# One paired Java/Python pipeline trial on the 100-row baseline
python3 run_tlq.py --bucket YOUR_BUCKET --key input/sales.csv --rows 100 --runs 1

# One warm-up plus ten measured paired trials at each of eight sizes
python3 benchmark_all.py --bucket YOUR_BUCKET --region us-east-2
```

These commands invoke live AWS resources and incur usage charges. They are for
reproduction or new experiments; the completed batch does not need to be rerun
to update documentation. Large datasets stay in S3, and generated packages and
local benchmark evidence are excluded from Git.
