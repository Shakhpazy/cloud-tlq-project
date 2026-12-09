# Shared SQLite and query contract (v1)

Both language implementations must use [schema.sql](../sql/schema.sql),
[insert-sale.sql](../sql/insert-sale.sql), and the same five
[query files](../sql/queries/) without language-specific SQL changes. The table
is named `sales`; SQLite must be 3.37.0 or newer to support STRICT tables.
Record the actual SQLite versions used by Python and the Java JDBC dependency
in the benchmark configuration. Use the same SQLite version where feasible.

## Loading cleaned records

Load accepts the output format defined by the [CSV contract](data-contract.md).
Do not feed raw input dates or unrounded input prices directly into this table.
Create a fresh local SQLite database for each run, apply the schema, then insert
all records in one transaction using the shared prepared INSERT. Bind strings
as text and counts/cents as integers. Roll back and fail Load on any invalid
record, duplicate ID, constraint violation, or integer overflow; do not skip rows
or replace existing records. Close the connection before uploading the complete
database file to S3. An empty cleaned CSV with its header produces an empty table.

The INSERT parameter order is:

| Position | Cleaned CSV field | SQLite column | Stored value |
| --- | --- | --- | --- |
| 1 | Order ID | order_id | TEXT, including leading zeros |
| 2 | Region | region | TEXT |
| 3 | Country | country | TEXT |
| 4 | Item Type | item_type | TEXT |
| 5 | Sales Channel | sales_channel | TEXT |
| 6 | Order Priority | order_priority | TEXT |
| 7 | Order Date | order_date | TEXT, YYYY-MM-DD |
| 8 | Ship Date | ship_date | TEXT, YYYY-MM-DD |
| 9 | Units Sold | units_sold | INTEGER |
| 10 | Unit Price | unit_price_cents | INTEGER cents |
| 11 | Unit Cost | unit_cost_cents | INTEGER cents |
| 12 | Total Revenue | total_revenue_cents | INTEGER cents |
| 13 | Total Cost | total_cost_cents | INTEGER cents |
| 14 | Total Profit | total_profit_cents | INTEGER cents, possibly negative |
| 15 | Shipping Days | shipping_days | INTEGER |

CSV money stays decimal text with two fractional digits. Convert it exactly:
`25.50` becomes `2550`, `1.01` becomes `101`, and `-6.00` becomes `-600`.
Use BigDecimal with exact conversion in Java and Decimal in Python. Reject
fractional cents in cleaned input; never convert through a float/double.
All stored integers and query aggregates must fit signed 64-bit integers
(-9223372036854775808 through 9223372036854775807). Fail on overflow instead of
changing to floating point. This database limit does not alter raw CSV syntax;
it is a Load/Query failure if a transformed dataset exceeds storage capacity.

Schema checks enforce required fields, allowed categories, digit-only IDs,
valid normalized dates, nonnegative quantities/prices/costs, calculated totals,
and shipping duration. Order ID is the primary key. Both versions use the same
table and its primary-key index; add no extra indexes for initial comparisons.

## Shared query results

Run the five files in ascending filename order. Each query groups all records
and includes an explicit binary sort so result row order is deterministic.
Grouping is case-sensitive. Monthly revenue uses Order Date; absent months are
omitted. Groups with zero units or revenue are retained. Every query returns
an empty array for an empty table.

| Query ID (filename without .sql) | Meaning |
| --- | --- |
| monthly-revenue | Number of orders and revenue by YYYY-MM order month |
| revenue-profit-by-region | Number of orders, revenue, and profit by region |
| sales-by-country | Units, revenue, and profit by country |
| sales-by-item-type | Units, revenue, and profit by item type |
| units-by-sales-channel | Units sold by Online/Offline channel |

Use one JSON object keyed by query ID, with an ordered array of row objects
for each query. SQL column aliases are the JSON property names. Counts and
money-in-cents are JSON integers, not quoted numbers or decimal currency strings.
JSON object key order and whitespace are irrelevant; array order and values
must match exactly. Convert cents to decimal currency only for human display,
outside the measured query workload. Both versions must execute all five queries.

## Local checks and expected results

The [expected query JSON](../tests/fixtures/sales-queries.expected.json) is
hand-calculated from the four records in the
[expected cleaned CSV](../tests/fixtures/sales-cleaned.expected.csv). Its totals
include 15 units, 28702 revenue cents, and 10002 profit cents.

Run the shared SQL tests from the repo root with Python 3.12+ (standard library
only, linked SQLite 3.37.0+):

```text
python -m unittest discover -s tests -p "test_shared_sql.py" -v
```

These tests validate the shared schema, CSV-to-database mapping, and queries.
They do not implement either teammate's Lambda functions or prove Java/Python
equivalence. Both implementations must produce matching cleaned CSV,
diagnostics, logical table contents (ordered by Order ID as text), and query JSON
for the same inputs before benchmarking. Do not compare database file bytes.

For completed AWS comparisons, measured settings, and evidence limitations, see
[benchmarking notes](benchmarking.md). The schema and query rules above remain
the common specification.
