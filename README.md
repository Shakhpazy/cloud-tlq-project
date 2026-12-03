# TCSS 462: Java vs. Python AWS Lambda TLQ

Compare the performance and cost of equivalent Java and Python
Transform-Load-Query (TLQ) pipelines for sales CSV data.

## Start here for teammates and coding agents

Give your agent access to the whole cloned repository, then have it read
[AGENTS.md](AGENTS.md) and the [Python README](python/README.md) or
[Java README](java/README.md). The shared contracts, SQL, examples, and fixture
expectations stay at the repo root; the language folder alone is not enough.
Each language README includes a starter prompt and a handoff checklist.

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
  and cross-language equivalence checks. Later, deploy all six functions,
  configure S3 and permissions, run fair performance/cost comparisons, and
  document AI code review and differences that could bias the benchmark.

Use the [shared CSV format and cleaning rules](docs/data-contract.md) before
implementing either version. Teammate names and the team lead will be assigned
explicitly. Both implementations must
also follow the [database and query contract](docs/database-contract.md), using
the [shared schema](sql/schema.sql) and [SQL queries](sql/queries/).

The [pipeline contract](docs/pipeline-contract.md) defines Lambda request and
response JSON, S3 artifact names, errors, and required configuration. Use the
[request examples](examples/events/) and [response examples](examples/responses/)
when implementing the handlers. They use a placeholder bucket and the synthetic
fixture; no AWS resources have been created. The deployment owner invokes each
stage sequentially and keeps Java/Python outputs in separate prefixes.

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

Local setup includes a [shared data contract](docs/data-contract.md) and
[synthetic fixtures with expected outputs](tests/fixtures/), plus the provided
[100-record baseline dataset](data/100%20Sales%20Records.csv). The
[database contract](docs/database-contract.md), [shared SQL](sql/), and
[shared SQL tests](tests/test_shared_sql.py) are ready for local validation:

```text
python -m unittest discover -s tests -p "test_shared_sql.py" -v
```

These tests require Python 3.12+ and SQLite 3.37.0+ with no extra packages.
They validate shared SQL against expected fixtures, not either language's
Lambda implementation. Next, teammates implement their functions against the
shared contracts in the [Java](java/) and [Python](python/) scaffolds. Those
folders currently contain layout placeholders and handoff instructions only.
Then we add cross-language equivalence tests. No equivalence
or benchmark results exist yet. AWS deployment and benchmarking come later.
