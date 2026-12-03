"""Check shared SQL against hand-calculated fixtures, without AWS or packages."""

import csv
import json
from decimal import Decimal
from pathlib import Path
import sqlite3
import unittest


ROOT = Path(__file__).resolve().parents[1]
FIXTURES = ROOT / "tests" / "fixtures"
INTEGER_MAX = 2**63 - 1


def cents(value):
    scaled = Decimal(value) * 100
    if not scaled.is_finite() or scaled != scaled.to_integral_value():
        raise ValueError("Cleaned money must have exact whole cents")
    result = int(scaled)
    if not -(2**63) <= result <= INTEGER_MAX:
        raise OverflowError("Cents exceed SQLite integer range")
    return result


def fixture_values(row):
    """Adapter for this test's already-cleaned fixture, not a Transform."""
    return (
        row["Order ID"], row["Region"], row["Country"], row["Item Type"],
        row["Sales Channel"], row["Order Priority"], row["Order Date"],
        row["Ship Date"], int(row["Units Sold"]), cents(row["Unit Price"]),
        cents(row["Unit Cost"]), cents(row["Total Revenue"]),
        cents(row["Total Cost"]), cents(row["Total Profit"]),
        int(row["Shipping Days"]),
    )


class SharedSQLTests(unittest.TestCase):
    def setUp(self):
        self.assertGreaterEqual(sqlite3.sqlite_version_info, (3, 37, 0))
        self.db = sqlite3.connect(":memory:")
        self.addCleanup(self.db.close)
        self.db.row_factory = sqlite3.Row
        self.db.executescript((ROOT / "sql" / "schema.sql").read_text())
        self.insert = (ROOT / "sql" / "insert-sale.sql").read_text()
        with (FIXTURES / "sales-cleaned.expected.csv").open(
            encoding="utf-8", newline=""
        ) as source:
            self.records = [fixture_values(row) for row in csv.DictReader(source)]
        self.queries = sorted((ROOT / "sql" / "queries").glob("*.sql"))

    def load_fixture(self):
        with self.db:
            self.db.executemany(self.insert, self.records)

    def test_queries_match_expected(self):
        self.load_fixture()
        expected = json.loads(
            (FIXTURES / "sales-queries.expected.json").read_text()
        )
        self.assertEqual(set(expected), {path.stem for path in self.queries})
        for path in self.queries:
            with self.subTest(query=path.stem):
                actual = [dict(row) for row in self.db.execute(path.read_text())]
                self.assertEqual(actual, expected[path.stem])

    def test_mapping_preserves_ids_cents_and_negative_profit(self):
        self.load_fixture()
        row = self.db.execute(
            "SELECT order_id, unit_price_cents, total_revenue_cents, shipping_days "
            "FROM sales WHERE order_id = '0010'"
        ).fetchone()
        self.assertEqual(tuple(row), ("0010", 101, 202, 2))
        self.assertEqual(tuple(self.db.execute(
            "SELECT COUNT(*), SUM(units_sold), SUM(total_revenue_cents), "
            "SUM(total_profit_cents) FROM sales"
        ).fetchone()), (4, 15, 28702, 10002))
        self.assertEqual(self.db.execute(
            "SELECT total_profit_cents FROM sales WHERE order_id = '100002'"
        ).fetchone()[0], -600)
        self.assertEqual(self.db.execute("PRAGMA user_version").fetchone()[0], 1)

    def test_empty_table_returns_empty_results(self):
        for path in self.queries:
            with self.subTest(query=path.stem):
                self.assertEqual(self.db.execute(path.read_text()).fetchall(), [])

    def test_duplicate_primary_key_is_rejected(self):
        self.load_fixture()
        with self.assertRaises(sqlite3.IntegrityError):
            self.db.execute(self.insert, self.records[0])

    def test_invalid_loaded_values_are_rejected(self):
        # Each change violates one aspect of an otherwise valid record.
        changes = [
            (0, "bad-id"), (1, None), (1, ""), (4, "Store"), (5, "X"),
            (6, "1/15/2025"), (6, "2025-02-30"), (7, "2025-01-14"),
            (8, -1), (8, 1.5), (9, -2550), (11, 999), (12, 1),
            (13, 0), (14, 4),
        ]
        for position, value in changes:
            with self.subTest(column_position=position + 1, value=value):
                record = list(self.records[0])
                record[position] = value
                with self.assertRaises(sqlite3.IntegrityError):
                    self.db.execute(self.insert, record)

    def test_load_transaction_rolls_back_on_failure(self):
        with self.assertRaises(sqlite3.IntegrityError):
            with self.db:
                self.db.executemany(
                    self.insert, [self.records[0], self.records[0]]
                )
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM sales").fetchone()[0], 0)

    def test_fractional_cents_and_overflow_fail(self):
        self.assertEqual(cents("-6.00"), -600)
        with self.assertRaises(ValueError):
            cents("1.005")
        with self.assertRaises(OverflowError):
            cents("92233720368547758.08")
        overflow_product = list(self.records[0])
        overflow_product[8] = INTEGER_MAX
        with self.assertRaises(sqlite3.IntegrityError):
            self.db.execute(self.insert, overflow_product)
        # Individually valid rows can still overflow an aggregate: fail SUM.
        record = ("1", "Test", "Test", "Test", "Online", "H", "2025-01-01",
                  "2025-01-01", 1, INTEGER_MAX, 0, INTEGER_MAX, 0, INTEGER_MAX, 0)
        self.db.execute(self.insert, record)
        self.db.execute(self.insert, ("2", *record[1:]))
        with self.assertRaises(sqlite3.OperationalError):
            self.db.execute("SELECT SUM(total_revenue_cents) FROM sales").fetchone()


if __name__ == "__main__":
    unittest.main()
