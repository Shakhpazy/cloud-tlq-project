import csv
import json
import unittest
from pathlib import Path

from tlq.transform.handler import transform_csv


ROOT = Path(__file__).resolve().parents[2]
FIXTURES = ROOT / "tests" / "fixtures"


class TransformTests(unittest.TestCase):

    def test_synthetic_fixture(self):
        input_path = FIXTURES / "sales-input.csv"
        expected_csv = FIXTURES / "sales-cleaned.expected.csv"
        expected_json = FIXTURES / "sales-diagnostics.expected.json"

        cleaned, diagnostics, counts = transform_csv(
            input_path.read_bytes()
        )

        self.assertEqual(
            counts,
            {
                "input_rows": 14,
                "cleaned_rows": 4,
                "duplicate_rows": 1,
                "rejected_rows": 9,
            },
        )

        self.assertEqual(
            cleaned.decode("utf-8"),
            expected_csv.read_text(encoding="utf-8"),
        )

        actual_diagnostics = json.loads(diagnostics)
        expected_diagnostics = json.loads(
            expected_json.read_text(encoding="utf-8")
        )

        self.assertEqual(actual_diagnostics, expected_diagnostics)

    def test_empty_data(self):
        from tlq.transform.handler import EXPECTED_HEADERS

        import io

        source = io.StringIO()
        writer = csv.writer(source, lineterminator="\n")
        writer.writerow(EXPECTED_HEADERS)

        cleaned, diagnostics, counts = transform_csv(
            source.getvalue().encode("utf-8")
        )

        self.assertEqual(counts["input_rows"], 0)
        self.assertEqual(counts["cleaned_rows"], 0)
        self.assertEqual(counts["duplicate_rows"], 0)
        self.assertEqual(counts["rejected_rows"], 0)


if __name__ == "__main__":
    unittest.main()
