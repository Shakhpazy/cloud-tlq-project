"""Invoke paired Java/Python TLQ trials and save AWS evidence and timings."""

import argparse
import base64
import csv
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import time
from datetime import datetime, timezone
from uuid import uuid4


def aws(*args):
    env = dict(os.environ, AWS_RETRY_MODE="standard", AWS_MAX_ATTEMPTS="1")
    result = subprocess.run(
        ["aws", *args, "--region", OPTIONS.region, "--no-cli-pager",
         "--output", "json", "--cli-connect-timeout", "15",
         "--cli-read-timeout", "360"],
        capture_output=True, text=True, env=env,
    )
    if result.returncode:
        raise RuntimeError(result.stderr.strip())
    return json.loads(result.stdout)


def save(path, value):
    path.write_text(json.dumps(value, indent=2) + "\n", encoding="utf-8")


def append_csv(path, row):
    exists = path.exists()
    with path.open("a", newline="", encoding="utf-8") as stream:
        writer = csv.DictWriter(stream, fieldnames=list(row))
        if not exists:
            writer.writeheader()
        writer.writerow(row)


def report(logs):
    lines = [
        line for line in logs.splitlines()
        if line.startswith("REPORT RequestId:")
    ]
    if len(lines) != 1:
        raise RuntimeError("Missing or ambiguous REPORT line; inspect saved logs.")

    line = lines[0]
    result = {}
    patterns = {
        "duration_ms": r"\bDuration: ([0-9.]+) ms",
        "billed_ms": r"\bBilled Duration: ([0-9.]+) ms",
        "max_memory_mb": r"\bMax Memory Used: ([0-9.]+) MB",
        "init_ms": r"\bInit Duration: ([0-9.]+) ms",
    }
    for key, pattern in patterns.items():
        match = re.search(pattern, line)
        result[key] = float(match[1]) if match else None

    required = ("duration_ms", "billed_ms", "max_memory_mb")
    if any(result[key] is None for key in required):
        raise RuntimeError("Incomplete REPORT metrics; inspect saved logs.")

    result["request_id"] = re.search(r"REPORT RequestId: (\S+)", line)[1]
    result["init_observation"] = (
        "init_reported" if result["init_ms"] is not None
        else "no_init_reported"
    )
    return result


def pipeline(language, trial, directory):
    run_id = f"{SESSION}-{trial:03d}"
    prefix = f"runs/{run_id}/{language}/"
    input_ref = {"bucket": OPTIONS.bucket, "key": OPTIONS.key}
    durations = []
    init_stages = 0
    pipeline_start = time.perf_counter()

    for stage in ("transform", "load", "query"):
        stem = f"{trial:03d}-{language}-{stage}"
        event = {
            "contract_version": 1,
            "run_id": run_id,
            "stage": stage,
            "input": input_ref,
            "output": {"bucket": OPTIONS.bucket, "prefix": prefix},
        }
        event_path = directory / f"{stem}.request.json"
        response_path = directory / f"{stem}.response.json"
        save(event_path, event)

        started = time.perf_counter()
        metadata = aws(
            "lambda", "invoke",
            "--function-name", f"tlq-{language}-{stage}",
            "--invocation-type", "RequestResponse",
            "--log-type", "Tail",
            "--cli-binary-format", "raw-in-base64-out",
            "--payload", f"file://{event_path}",
            str(response_path),
        )
        rtt = time.perf_counter() - started
        save(directory / f"{stem}.invoke.json", metadata)

        logs = base64.b64decode(
            metadata.get("LogResult", "")
        ).decode("utf-8")
        (directory / f"{stem}.log.txt").write_text(logs, encoding="utf-8")
        payload = json.loads(response_path.read_text(encoding="utf-8"))

        if metadata.get("StatusCode") != 200 or metadata.get("FunctionError"):
            raise RuntimeError(
                f"{stem}: invocation failed; inspect saved response/logs."
            )

        identity = (
            payload.get("status"),
            payload.get("run_id"),
            payload.get("stage"),
            payload.get("implementation"),
        )
        if identity != ("ok", run_id, stage, language):
            raise RuntimeError(f"{stem}: invalid/error response: {payload}")

        expected_counts = {
            "transform": {
                "input_rows": OPTIONS.rows,
                "cleaned_rows": OPTIONS.rows - OPTIONS.duplicate_rows - OPTIONS.rejected_rows,
                "duplicate_rows": OPTIONS.duplicate_rows,
                "rejected_rows": OPTIONS.rejected_rows,
            },
            "load": {"loaded_rows": OPTIONS.rows - OPTIONS.duplicate_rows - OPTIONS.rejected_rows},
            "query": {"queries_executed": 5},
        }
        if payload.get("counts") != expected_counts[stage]:
            raise RuntimeError(
                f"{stem}: unexpected counts: {payload.get('counts')}"
            )

        filename = {
            "transform": "cleaned.csv",
            "load": "sales.sqlite",
            "query": "query-results.json",
        }[stage]
        expected_ref = {
            "bucket": OPTIONS.bucket,
            "key": prefix + filename,
        }
        if payload.get("output") != expected_ref:
            raise RuntimeError(f"{stem}: unexpected output reference.")

        values = report(logs)
        durations.append(values["duration_ms"])
        init_stages += values["init_ms"] is not None

        append_csv(directory / "stages.csv", {
            "session": SESSION,
            "trial": trial,
            "language": language,
            "stage": stage,
            "input_key": OPTIONS.key,
            "rows": OPTIONS.rows,
            "run_id": run_id,
            "client_rtt_s": rtt,
            **values,
        })
        print(
            f"{language:6} {stage:9} OK | "
            f"Lambda {values['duration_ms']:.2f} ms | "
            f"{values['init_observation']}",
            flush=True,
        )
        input_ref = payload["output"]

    append_csv(directory / "pipelines.csv", {
        "session": SESSION,
        "trial": trial,
        "language": language,
        "run_id": run_id,
        "input_key": OPTIONS.key,
        "rows": OPTIONS.rows,
        "client_pipeline_s": time.perf_counter() - pipeline_start,
        "sum_lambda_duration_ms": sum(durations),
        "stages_with_init_reported": init_stages,
    })


def main():
    directory = Path(OPTIONS.out).resolve() / SESSION
    directory.mkdir(parents=True, exist_ok=False)
    save(directory / "arguments.json", vars(OPTIONS))
    configs = []

    for language in ("java", "python"):
        zip_path = Path(
            OPTIONS.java_zip if language == "java" else OPTIONS.python_zip
        )
        digest = base64.b64encode(
            hashlib.sha256(zip_path.read_bytes()).digest()
        ).decode()

        for stage in ("transform", "load", "query"):
            config = aws(
                "lambda", "get-function-configuration",
                "--function-name", f"tlq-{language}-{stage}",
            )
            configs.append(config)
            save(directory / "configurations.json", configs)

            if config.get("State") != "Active":
                raise RuntimeError(f"{config['FunctionName']}: not active.")
            if config.get("CodeSha256") != digest:
                raise RuntimeError(
                    f"{config['FunctionName']}: local ZIP differs from deployed code."
                )
            if config.get("LastUpdateStatus") != "Successful":
                raise RuntimeError(
                    f"{config['FunctionName']}: update not successful."
                )

    git = subprocess.run(
        ["git", "rev-parse", "HEAD"], capture_output=True, text=True
    )
    (directory / "git-commit.txt").write_text(git.stdout, encoding="utf-8")

    for trial in range(1, OPTIONS.runs + 1):
        order = (
            ("java", "python") if trial % 2
            else ("python", "java")
        )
        for language in order:
            pipeline(language, trial, directory)

    print(f"Saved responses, logs, configurations, and CSVs: {directory}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Run paired TLQ pipeline trials.")
    parser.add_argument("--bucket", required=True)
    parser.add_argument("--key", required=True)
    parser.add_argument("--rows", required=True, type=int)
    parser.add_argument("--runs", type=int, default=1)
    parser.add_argument("--duplicate-rows", type=int, default=0)
    parser.add_argument("--rejected-rows", type=int, default=0)
    parser.add_argument("--region", default="us-east-2")
    parser.add_argument("--out", default="benchmark-results")
    parser.add_argument("--java-zip", default="java/target/tlq-java-lambda.zip")
    parser.add_argument("--python-zip", default="build/python-lambda.zip")
    OPTIONS = parser.parse_args()

    if OPTIONS.rows < 1 or OPTIONS.runs < 1:
        parser.error("--rows and --runs must be positive")

    if min(OPTIONS.duplicate_rows, OPTIONS.rejected_rows) < 0:
        parser.error("duplicate/rejected counts cannot be negative")
    if OPTIONS.duplicate_rows + OPTIONS.rejected_rows > OPTIONS.rows:
        parser.error("duplicate and rejected counts exceed input rows")

    SESSION = (
        datetime.now(timezone.utc).strftime("bench-%Y%m%dT%H%M%S-")
        + uuid4().hex[:6]
    )
    try:
        main()
    except (RuntimeError, OSError, ValueError) as exc:
        raise SystemExit(f"STOP: {exc}")
