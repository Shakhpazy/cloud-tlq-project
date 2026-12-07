
import json
import sqlite3
import tempfile
import unittest
from pathlib import Path

from tlq.load.handler import create_database, parse_cleaned_csv
from tlq.query.handler import execute_queries


ROOT = Path(__file__).resolve().parents[2]
FIXTURES = ROOT / "tests" / "fixtures"
SQL_DIR = ROOT / "sql"
QUERY_DIR = SQL_DIR / "queries"


class QueryTests(unittest.TestCase):

    def test_five_queries_match_expected_results(self):
        cleaned_csv = (
            FIXTURES / "sales-cleaned.expected.csv"
        ).read_bytes()

        expected_path = (
            FIXTURES / "sales-queries.expected.json"
        )

        rows = parse_cleaned_csv(cleaned_csv)

        with tempfile.TemporaryDirectory() as directory:
            database_path = Path(directory) / "sales.sqlite"

            create_database(rows, SQL_DIR, database_path)

            actual = execute_queries(database_path, QUERY_DIR)

        expected = json.loads(
            expected_path.read_text(encoding="utf-8")
        )

        self.assertEqual(actual, expected)
        self.assertEqual(len(actual), 5)

    def test_empty_database_returns_empty_arrays(self):
        with tempfile.TemporaryDirectory() as directory:
            database_path = Path(directory) / "empty.sqlite"

            connection = sqlite3.connect(database_path)

            try:
                schema = (
                    SQL_DIR / "schema.sql"
                ).read_text(encoding="utf-8")

                connection.executescript(schema)
            finally:
                connection.close()

            actual = execute_queries(database_path, QUERY_DIR)

        self.assertEqual(len(actual), 5)

        for query_result in actual.values():
            self.assertEqual(query_result, [])


if __name__ == "__main__":
    unittest.main()
