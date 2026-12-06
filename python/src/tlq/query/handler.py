
import json
import os
import re
import sqlite3
import tempfile
from pathlib import Path


QUERY_FILES = [
    "monthly-revenue.sql",
    "revenue-profit-by-region.sql",
    "sales-by-country.sql",
    "sales-by-item-type.sql",
    "units-by-sales-channel.sql",
]


class ContractError(Exception):
    def __init__(self, code, message):
        super().__init__(message)
        self.code = code
        self.message = message


def validate_config():
    implementation = os.environ.get("TLQ_IMPLEMENTATION")
    sql_dir = os.environ.get("TLQ_SQL_DIR")

    if implementation != "python":
        raise ContractError(
            "INVALID_CONFIG",
            "TLQ_IMPLEMENTATION must be set to python.",
        )

    if not sql_dir:
        raise ContractError(
            "INVALID_CONFIG",
            "TLQ_SQL_DIR must identify the shared SQL directory.",
        )

    path = Path(sql_dir)

    if not path.is_absolute():
        path = Path(__file__).resolve().parents[4] / path

    if not path.is_dir():
        raise ContractError(
            "INVALID_CONFIG",
            "The configured shared SQL directory does not exist.",
        )

    query_directory = path / "queries"

    for filename in QUERY_FILES:
        if not (query_directory / filename).is_file():
            raise ContractError(
                "INVALID_CONFIG",
                f"Shared query file is missing: {filename}",
            )

    return implementation, query_directory


def valid_run_id(value):
    return (
        isinstance(value, str)
        and re.fullmatch(
            r"[A-Za-z0-9][A-Za-z0-9_-]{0,63}",
            value,
        ) is not None
    )


def validate_event(event, implementation):
    if not isinstance(event, dict):
        raise ContractError(
            "INVALID_EVENT",
            "Request must be a JSON object.",
        )

    if set(event.keys()) != {
        "contract_version",
        "run_id",
        "stage",
        "input",
        "output",
    }:
        raise ContractError(
            "INVALID_EVENT",
            "Request must contain exactly the five required properties.",
        )

    if (
        type(event["contract_version"]) is not int
        or event["contract_version"] != 1
    ):
        raise ContractError(
            "INVALID_EVENT",
            "contract_version must be the integer 1.",
        )

    run_id = event["run_id"]

    if not valid_run_id(run_id):
        raise ContractError(
            "INVALID_EVENT",
            "run_id must contain 1-64 valid characters.",
        )

    if event["stage"] != "query":
        raise ContractError(
            "INVALID_EVENT",
            "stage must be query.",
        )

    input_data = event["input"]
    output_data = event["output"]

    if (
        not isinstance(input_data, dict)
        or set(input_data) != {"bucket", "key"}
    ):
        raise ContractError(
            "INVALID_EVENT",
            "input must contain exactly bucket and key.",
        )

    if (
        not isinstance(output_data, dict)
        or set(output_data) != {"bucket", "prefix"}
    ):
        raise ContractError(
            "INVALID_EVENT",
            "output must contain exactly bucket and prefix.",
        )

    for value in input_data.values():
        if not isinstance(value, str) or not value:
            raise ContractError(
                "INVALID_EVENT",
                "Input bucket and key must be nonempty strings.",
            )

    for value in output_data.values():
        if not isinstance(value, str) or not value:
            raise ContractError(
                "INVALID_EVENT",
                "Output bucket and prefix must be nonempty strings.",
            )

    expected_prefix = f"runs/{run_id}/{implementation}/"

    if output_data["prefix"] != expected_prefix:
        raise ContractError(
            "INVALID_EVENT",
            "Output prefix does not match the required run prefix.",
        )

    output_key = output_data["prefix"] + "query-results.json"

    if (
        input_data["bucket"] == output_data["bucket"]
        and input_data["key"] == output_key
    ):
        raise ContractError(
            "INVALID_EVENT",
            "Input cannot be overwritten by an output artifact.",
        )

    return run_id, input_data, output_data


def execute_queries(database_path, query_directory):
    connection = sqlite3.connect(database_path)

    try:
        results = {}

        for filename in QUERY_FILES:
            query_path = query_directory / filename
            query_sql = query_path.read_text(encoding="utf-8")

            cursor = connection.execute(query_sql)

            column_names = [
                description[0]
                for description in cursor.description
            ]

            rows = cursor.fetchall()

            results[filename.removesuffix(".sql")] = [
                dict(zip(column_names, row))
                for row in rows
            ]

        return results

    finally:
        connection.close()


def error_response(
    stage,
    code,
    message,
    run_id=None,
    implementation=None,
):
    return {
        "contract_version": 1,
        "run_id": run_id,
        "implementation": implementation,
        "stage": stage,
        "status": "error",
        "error": {
            "code": code,
            "message": message,
        },
    }


def lambda_handler(event, context):
    implementation = None
    run_id = None
    temporary_directory = None

    try:
        implementation, query_directory = validate_config()

        if isinstance(event, dict) and valid_run_id(event.get("run_id")):
            run_id = event["run_id"]

        run_id, input_data, output_data = validate_event(
            event,
            implementation,
        )

        import boto3

        s3 = boto3.client("s3")

        try:
            response = s3.get_object(
                Bucket=input_data["bucket"],
                Key=input_data["key"],
            )

            database_bytes = response["Body"].read()

        except Exception as exc:
            raise ContractError(
                "STORAGE_ERROR",
                "Unable to read the SQLite database from S3.",
            ) from exc

        temporary_directory = tempfile.TemporaryDirectory()

        database_path = (
            Path(temporary_directory.name) / "sales.sqlite"
        )

        database_path.write_bytes(database_bytes)

        try:
            results = execute_queries(
                database_path,
                query_directory,
            )

        except sqlite3.Error as exc:
            raise ContractError(
                "QUERY_ERROR",
                "Unable to execute the shared SQL queries.",
            ) from exc

        except OSError as exc:
            raise ContractError(
                "INVALID_CONFIG",
                "Unable to read the shared SQL query files.",
            ) from exc

        results_bytes = json.dumps(
            results,
            indent=2,
        ).encode("utf-8")

        output_key = (
            output_data["prefix"] + "query-results.json"
        )

        try:
            s3.put_object(
                Bucket=output_data["bucket"],
                Key=output_key,
                Body=results_bytes,
                ContentType="application/json",
            )

        except Exception as exc:
            raise ContractError(
                "STORAGE_ERROR",
                "Unable to upload Query results to S3.",
            ) from exc

        return {
            "contract_version": 1,
            "run_id": run_id,
            "implementation": implementation,
            "stage": "query",
            "status": "ok",
            "output": {
                "bucket": output_data["bucket"],
                "key": output_key,
            },
            "counts": {
                "queries_executed": len(results),
            },
        }

    except ContractError as exc:
        return error_response(
            "query",
            exc.code,
            exc.message,
            run_id,
            implementation,
        )

    except Exception:
        return error_response(
            "query",
            "INTERNAL_ERROR",
            "An unexpected internal error occurred.",
            run_id,
            implementation,
        )

    finally:
        if temporary_directory is not None:
            temporary_directory.cleanup()
