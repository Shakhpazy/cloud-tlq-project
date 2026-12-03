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
cases. Larger performance datasets, if needed later, must be identical for
both implementations and documented separately.
