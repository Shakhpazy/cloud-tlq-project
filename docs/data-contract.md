# Shared sales CSV contract (v1)

This is the team's agreed starting format, based on the sales fields in the
proposal and checked against the provided
[100 Sales Records dataset](../data/100%20Sales%20Records.csv). Its header and
date format match this contract. Java and Python must implement the same rules
below. Keep the synthetic fixtures for invalid and boundary cases.

## Input format

Use UTF-8 (an optional initial BOM is allowed), comma-separated CSV with a
header, LF or CRLF line endings, and standard double-quote escaping. Parse with
a CSV library so quoted commas and quoted newlines work. Require this exact
header order, with no extra or missing columns:

```csv
Region,Country,Item Type,Sales Channel,Order Priority,Order Date,Order ID,Ship Date,Units Sold,Unit Price,Unit Cost,Total Revenue,Total Cost,Total Profit
```

A missing/wrong header, unparseable CSV quoting, or wrong field count fails the
whole input. Do not publish partial results after such a failure. Otherwise,
reject invalid records individually and continue. An empty field is a missing
value; strings such as `NULL` or `N/A` are not special missing-value markers.
Ignore completely empty physical lines outside quoted fields.

## Field validation

Trim ASCII space, tab, CR, and LF from the ends of every field. All 14 fields
are required. Preserve text case and internal spaces.

| Fields | Rule |
| --- | --- |
| Region, Country, Item Type | Nonempty text; do not invent a country/item whitelist |
| Sales Channel | Exactly `Online` or `Offline` after trimming |
| Order Priority | Exactly `C`, `H`, `M`, or `L` |
| Order ID | Text of one or more ASCII digits; preserve leading zeros |
| Order Date, Ship Date | Calendar-valid `M/d/yyyy`; one or two digits for month/day, four for year (0001-9999) |
| Units Sold | One or more ASCII digits, interpreted as a nonnegative integer |
| Unit Price, Unit Cost, Total Revenue, Total Cost | Nonnegative decimal number |
| Total Profit | Signed decimal number; negative profit is valid |

Decimal syntax is digits with an optional fractional part (`25`, `25.50`,
`1.005`); only Total Profit may have a leading minus. Reject currency symbols,
grouping commas, exponent notation, plus signs, `NaN`, and infinity. Reject a
ship date earlier than its order date. Zero units and same-day shipping are valid.
Use strict proleptic Gregorian calendar parsing and calendar-day subtraction;
do not roll an impossible date into a later month or apply a timezone.

## Cleaning order and calculations

1. Trim and validate each input record. If several checks fail, report the
   first applicable reason in this order: `MISSING_REQUIRED`, `INVALID_CATEGORY`,
   `INVALID_ORDER_ID`, `INVALID_DATE`, `INVALID_NUMBER`, `SHIP_BEFORE_ORDER`.
   Negative amounts in nonnegative fields count as `INVALID_NUMBER`.
2. Among valid records, compare all 14 trimmed input strings for exact
   duplicates. Keep the first occurrence and mark later copies
   `DUPLICATE_RECORD`. Dates or numbers written differently are not exact
   duplicates, even if they have the same value.
3. If remaining valid records share an Order ID but differ in any input
   field, reject every remaining record for that ID as `CONFLICTING_ORDER_ID`.
   Invalid records do not cause conflicts. A duplicate already removed in step
   2 remains classified as a duplicate, even if its ID is later rejected.
4. Round Unit Price and Unit Cost to two decimal places using decimal
   **ROUND_HALF_UP**, then calculate Total Revenue = Units Sold * Unit Price,
   Total Cost = Units Sold * Unit Cost, and Total Profit = Revenue - Cost.
   Replace the supplied totals with these calculated totals. Supplied totals
   must still pass input validation; a numeric mismatch alone is not a rejection.
   Use exact decimal arithmetic (Java BigDecimal / Python decimal), not binary
   floating point. Set sufficient decimal precision to avoid implicit rounding
   during multiplication or subtraction; only unit-price/cost rounding in this
   step is allowed. This means 2 units at input price 1.005 produce 2.02 revenue.
5. Format dates as `YYYY-MM-DD`, units as an integer without leading zeros,
   and all five money fields with exactly two decimal places. Append integer
   `Shipping Days`, the calendar-day difference between ship and order dates.
   Format every monetary zero as `0.00`, never `-0.00`.
6. Write cleaned records in their original input order, using the original
   header plus `Shipping Days`. Write UTF-8 without BOM, LF line endings, and
   a final newline. Quote fields only when CSV syntax requires it.

## Evidence for equivalence

The [provided dataset inspection](../data/README.md) establishes an expected
100 input records, 100 cleaned records, 0 duplicates, and 0 rejected records.
Use this as the baseline dataset for both languages, alongside the synthetic
fixture below. Inspection alone does not establish implementation equivalence.

[Input](../tests/fixtures/sales-input.csv) has 14 data records. Expected results:

- 4 cleaned records in [expected cleaned CSV](../tests/fixtures/sales-cleaned.expected.csv).
- 1 duplicate and 9 rejected records, identified in
  [expected diagnostics](../tests/fixtures/sales-diagnostics.expected.json).

`data_row` counts parsed nonempty CSV records after the header, starting at 1;
it is not a physical line number. Diagnostics contain every removed record in
source order. `rejected_rows` excludes duplicates. These JSON keys define the
shared diagnostics structure; JSON whitespace and object-key order do not matter.

The fixture covers whitespace, duplicates, conflicting IDs, missing values,
invalid dates/numbers, negative profit, zero units, date normalization,
leap-day duration, total replacement, and decimal rounding. It is an initial
fixture, not complete test coverage. Before benchmarking, add parser cases
(quoted commas/newlines, BOM, CRLF, wrong headers), empty input, and further
boundary cases, then check both implementations against the expected results.
Compare logical records and numeric values, not SQLite database bytes.

The [database contract](database-contract.md) defines the shared SQLite schema,
CSV field mapping, SQL queries, and query-result format. Shared SQL and language
tests are implemented. AWS artifact comparisons and
the final measured batch are described in [benchmarking notes](benchmarking.md);
this contract defines the rules rather than serving as pass/fail evidence.
