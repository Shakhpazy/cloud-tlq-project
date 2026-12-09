# Provided sales dataset

[100 Sales Records.csv](./100%20Sales%20Records.csv) is the user-provided
project dataset, copied unchanged from the supplied attachment on 2026-12-02.
The original publisher and license were not supplied; no external source is
assumed here.

SHA-256 of the original bytes:

```text
D07DBE9C9F841F19D6D0E37BAC73CEBFBE408643FC30FF0763C58AE90773C6E3
```

Initial inspection against the [shared contract](../docs/data-contract.md):

- 100 data records and the expected 14-column header.
- All required fields, categories, IDs, numbers, and dates pass validation.
- Order IDs are unique, so there are no exact duplicate records or ID conflicts.
- No shipping date precedes its order date.
- All supplied totals agree with the contract's decimal calculations.

Expected transform counts are 100 input, 100 cleaned, 0 duplicates, and 0
rejected records. Transform must still normalize dates and money formatting
and append Shipping Days. These inspection results are not evidence that the
Java or Python implementations have passed.

Both implementations must read this same file for baseline correctness and
initial performance trials. Keep the raw file unchanged. Continue using the
[synthetic fixtures](../tests/fixtures/) to exercise cleaning and rejection
cases. Both languages used the same S3 input object at each benchmark size.

## Benchmark datasets in S3

The completed repeated batch used 100, 1000, 5000, 10000, 50000, 100000, 500000,
and 1000000 raw records. The 1500000-record dataset was a separate capacity pilot.
See the [dataset/key table](../docs/benchmarking.md#full-automatic-batch) for the
exact S3 keys and expected duplicate/rejected counts. Large CSVs are kept in S3
rather than Git; the original tracked 100-row baseline remains here unchanged.

The 1000000-record input produced 850009 cleaned records, 50009 duplicates, and
99982 rejected records. The 1500000-record Java Transform produced 1172700
cleaned records, 108604 duplicates, and 218696 rejected records. Load and Query
process cleaned records, so raw input size is not the loaded row count. These
counts describe the tested datasets, not assumptions for arbitrary replacements.

Use the supplied fixture expectations for correctness. Counts alone cannot
establish equality of cleaned records, diagnostics, database contents, or queries.
