"""Offline checks for REPORT parsing and the automatic stage handoff."""

import argparse
import base64
import importlib.util
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

SPEC = importlib.util.spec_from_file_location(
    "run_tlq", Path(__file__).resolve().parents[1] / "run_tlq.py"
)
runner = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(runner)

REPORT = (
    "REPORT RequestId: test-request\tDuration: 12.50 ms\t"
    "Billed Duration: 13 ms\tMemory Size: 3008 MB\t"
    "Max Memory Used: 200 MB"
)


class BenchmarkRunnerTests(unittest.TestCase):
    def test_report_separates_duration_billed_duration_and_initialization(self):
        result = runner.report(REPORT + "\tInit Duration: 70.25 ms")
        self.assertEqual(result["duration_ms"], 12.5)
        self.assertEqual(result["billed_ms"], 13)
        self.assertEqual(result["init_ms"], 70.25)
        self.assertEqual(result["init_observation"], "init_reported")
        self.assertIsNone(runner.report(REPORT)["init_ms"])

    def test_missing_or_multiple_reports_fail(self):
        for logs in ("START RequestId: test", REPORT + "\n" + REPORT):
            with self.assertRaises(RuntimeError):
                runner.report(logs)

    def test_stage_handoff_and_cleaned_counts(self):
        self.run_pipeline(fail=False)

    def test_failed_stage_stops_before_load(self):
        self.run_pipeline(fail=True)

    def run_pipeline(self, fail):
        calls = []

        def fake_aws(*args):
            event_path = args[args.index("--payload") + 1][7:]
            event = json.loads(Path(event_path).read_text())
            calls.append(event)
            stage = event["stage"]
            filename = {"transform": "cleaned.csv", "load": "sales.sqlite",
                        "query": "query-results.json"}[stage]
            payload = {
                "status": "ok", "run_id": event["run_id"],
                "stage": stage, "implementation": "python",
                "counts": {
                    "transform": {"input_rows": 14, "cleaned_rows": 4,
                                  "duplicate_rows": 1, "rejected_rows": 9},
                    "load": {"loaded_rows": 4},
                    "query": {"queries_executed": 5},
                }[stage],
                "output": {"bucket": "test-bucket",
                           "key": event["output"]["prefix"] + filename},
            }
            Path(args[-1]).write_text(json.dumps(payload))
            return {"StatusCode": 200,
                    **({"FunctionError": "Unhandled"} if fail else {}),
                    "LogResult": base64.b64encode(REPORT.encode()).decode()}

        options = argparse.Namespace(bucket="test-bucket", key="input.csv",
                                     rows=14, duplicate_rows=1, rejected_rows=9)
        with tempfile.TemporaryDirectory() as directory, \
                patch.object(runner, "OPTIONS", options, create=True), \
                patch.object(runner, "SESSION", "test-session", create=True), \
                patch.object(runner, "aws", side_effect=fake_aws):
            if fail:
                with self.assertRaises(RuntimeError):
                    runner.pipeline("python", 1, Path(directory))
                self.assertEqual(len(calls), 1)
                self.assertFalse((Path(directory) / "pipelines.csv").exists())
            else:
                runner.pipeline("python", 1, Path(directory))
                self.assertEqual([e["stage"] for e in calls],
                                 ["transform", "load", "query"])
                self.assertEqual(calls[1]["input"]["key"],
                                 "runs/test-session-001/python/cleaned.csv")
                self.assertEqual(calls[2]["input"]["key"],
                                 "runs/test-session-001/python/sales.sqlite")
                self.assertTrue((Path(directory) / "pipelines.csv").exists())


if __name__ == "__main__":
    unittest.main()
