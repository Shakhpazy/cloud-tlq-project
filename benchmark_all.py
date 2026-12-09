"""Run one warm-up and ten measured paired trials for each benchmark dataset."""

import argparse
import json
import subprocess
import sys
import uuid
from datetime import datetime, timezone
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--bucket", required=True)
parser.add_argument("--region", default="us-east-2")
parser.add_argument("--java-zip", default="java/target/tlq-java-lambda.zip")
parser.add_argument("--python-zip", default="build/python-lambda.zip")
options = parser.parse_args()

root = Path("benchmark-results")
batch = root / (
    "batch-" + datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    + "-" + uuid.uuid4().hex[:6]
)
batch.mkdir(parents=True)
manifest = []

datasets = [
    (100, "input/sales.csv", 0, 0),
    (1000, "input/1000 Sales Records.csv", 0, 0),
    (5000, "input/5000 Sales Records.csv", 0, 0),
    (10000, "input/10000 Sales Records.csv", 0, 0),
    (50000, "input/50000 Sales Records.csv", 0, 0),
    (100000, "input/100000 Sales Records.csv", 0, 0),
    (500000, "input/500000 Sales Records.csv", 0, 0),
    (1000000, "input/1000000 Sales Records.csv", 50009, 99982),
]

for rows, key, duplicates, rejected in datasets:
    for phase, runs in (("warmup", 1), ("measured", 10)):
        command = [
            sys.executable, "-u", "run_tlq.py",
            "--bucket", options.bucket,
            "--region", options.region,
            "--java-zip", options.java_zip,
            "--python-zip", options.python_zip,
            "--key", key,
            "--rows", str(rows),
            "--duplicate-rows", str(duplicates),
            "--rejected-rows", str(rejected),
            "--runs", str(runs),
        ]
        before = set(root.glob("bench-*"))
        print(f"\nStarting {rows:,} rows: {phase}, {runs} run(s)",
              flush=True)

        with (batch / f"{rows}-{phase}.log").open("w") as log:
            process = subprocess.Popen(
                command, stdout=subprocess.PIPE,
                stderr=subprocess.STDOUT, text=True,
            )
            for line in process.stdout:
                print(line, end="", flush=True)
                log.write(line)
                log.flush()
            status = process.wait()

        folders = sorted(
            str(path) for path in set(root.glob("bench-*")) - before
        )
        manifest.append({
            "rows": rows, "key": key, "phase": phase,
            "runs_requested": runs, "exit_code": status,
            "result_folders": folders, "command": command,
        })
        (batch / "manifest.json").write_text(
            json.dumps(manifest, indent=2) + "\n"
        )

        if status != 0:
            raise SystemExit(
                f"Stopped after a failure. Keep saved results: {batch}"
            )

print("\nAll batches completed. Batch record:", batch)
