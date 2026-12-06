import csv
import sqlite3
import tempfile
import unittest
from pathlib import Path

from tlq.load.handler import (
    create_database,
    parse_cleaned_csv,
)


ROOT = Path(__file__).resolve().parents[2]
FIXTURES = ROOT / "tests" / "fixtures"
SQL_DIR = ROOT / "sql"


class LoadTests(unittest.TestCase):

    def setUp(self):
        self.cleaned_csv = (
            FIXTURES / "sales-cleaned.expected.csv"
        ).read_bytes()

    def test_parse_cleaned_csv(self):
        rows = parse_cleaned_csv(self.cleaned_csv)

        self.assertEqual(len(rows), 4)

        # Order ID must remain text and preserve leading zeros.
        self.assertEqual(rows[3][0], "0010")

        # Money must be stored as integer cents.
        self.assertEqual(rows[0][9], 2550)
        self.assertEqual(rows[0][11], 25500)

        # Negative profit must be preserved.
        self.assertEqual(rows[1][13], -600)

    def test_create_database(self):
        rows = parse_cleaned_csv(self.cleaned_csv)

        with tempfile.TemporaryDirectory() as directory:
            database_path = Path(directory) / "sales.sqlite"

            create_database(rows, SQL_DIR, database_path)

            connection = sqlite3.connect(database_path)

            try:
                stored_rows = connection.execute(
                    """
                    SELECT order_id, units_sold,
                           unit_price_cents, total_revenue_cents,
                           total_profit_cents
                    FROM sales
                    ORDER BY order_id COLLATE BINARY
                    """
                ).fetchall()

                self.assertEqual(len(stored_rows), 4)

                self.assertIn(
                    ("0010", 2, 101, 202, 102),
                    stored_rows,
                )

                self.assertIn(
                    ("100002", 3, 1000, 3000, -600),
                    stored_rows,
                )

            finally:
                connection.close()

    def test_empty_database(self):
        rows = parse_cleaned_csv(
            b"Region,Country,Item Type,Sales Channel,Order Priority,"
            b"Order Date,Order ID,Ship Date,Units Sold,Unit Price,"
            b"Unit Cost,Total Revenue,Total Cost,Total Profit,Shipping Days\n"
        )

        with tempfile.TemporaryDirectory() as directory:
            database_path = Path(directory) / "empty.sqlite"

            create_database(rows, SQL_DIR, database_path)

            connection = sqlite3.connect(database_path)

            try:
                count = connection.execute(
                    "SELECT COUNT(*) FROM sales"
                ).fetchone()[0]

                self.assertEqual(count, 0)

            finally:
                connection.close()


if __name__ == "__main__":
    unittest.main()
