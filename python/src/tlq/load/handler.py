import csv
import io
import json
import os
import re
import sqlite3
import tempfile
from datetime import date
from pathlib import Path


EXPECTED_HEADERS = [
    "Region",
    "Country",
    "Item Type",
    "Sales Channel",
    "Order Priority",
    "Order Date",
    "Order ID",
    "Ship Date",
    "Units Sold",
    "Unit Price",
    "Unit Cost",
    "Total Revenue",
    "Total Cost",
    "Total Profit",
    "Shipping Days",
]

INTEGER_PATTERN = re.compile(r"^[0-9]+$")
DATE_PATTERN = re.compile(r"^[0-9]{4}-[0-9]{2}-[0-9]{2}$")
MAX_INT64 = 9223372036854775807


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

    schema_path = path / "schema.sql"
    insert_path = path / "insert-sale.sql"

    if not schema_path.is_file() or not insert_path.is_file():
        raise ContractError(
            "INVALID_CONFIG",
            "The shared schema.sql or insert-sale.sql file is missing.",
        )

    return implementation, path


def valid_run_id(value):
    return (
        isinstance(value, str)
        and re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_-]{0,63}", value)
        is not None
    )


def validate_event(event, implementation):
    if not isinstance(event, dict):
        raise ContractError("INVALID_EVENT", "Request must be a JSON object.")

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

    if type(event["contract_version"]) is not int or event["contract_version"] != 1:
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

    if event["stage"] != "load":
        raise ContractError(
            "INVALID_EVENT",
            "stage must be load.",
        )

    input_data = event["input"]
    output_data = event["output"]

    if not isinstance(input_data, dict) or set(input_data) != {"bucket", "key"}:
        raise ContractError(
            "INVALID_EVENT",
            "input must contain exactly bucket and key.",
        )

    if not isinstance(output_data, dict) or set(output_data) != {"bucket", "prefix"}:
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

    output_key = output_data["prefix"] + "sales.sqlite"

    if (
        input_data["bucket"] == output_data["bucket"]
        and input_data["key"] == output_key
    ):
        raise ContractError(
            "INVALID_EVENT",
            "Input cannot be overwritten by an output artifact.",
        )

    return run_id, input_data, output_data


def parse_date(value):
    if not DATE_PATTERN.fullmatch(value):
        raise ValueError("Invalid date format")

    year, month, day = map(int, value.split("-"))
    return date(year, month, day)


def parse_integer(value):
    if not INTEGER_PATTERN.fullmatch(value):
        raise ValueError("Invalid integer")

    return int(value)


def decimal_to_cents(value):
    if not re.fullmatch(r"-?[0-9]+(?:\.[0-9]{2})?", value):
        raise ValueError("Money must have exactly two decimal places")

    negative = value.startswith("-")
    unsigned = value[1:] if negative else value

    parts = unsigned.split(".")
    whole = int(parts[0])
    fractional = int(parts[1]) if len(parts) == 2 else 0

    cents = whole * 100 + fractional

    if cents > MAX_INT64:
        raise OverflowError("Money exceeds SQLite integer range")

    if negative:
        cents = -cents

    if cents < -MAX_INT64 - 1:
        raise OverflowError("Money exceeds SQLite integer range")

    return cents


def parse_cleaned_csv(csv_bytes):
    try:
        text = csv_bytes.decode("utf-8-sig")
    except UnicodeDecodeError as exc:
        raise ContractError(
            "INPUT_FORMAT_ERROR",
            "Cleaned CSV must use UTF-8 encoding.",
        ) from exc

    reader = csv.reader(io.StringIO(text, newline=""), strict=True)

    try:
        header = next(reader)
    except StopIteration:
        raise ContractError(
            "INPUT_FORMAT_ERROR",
            "Cleaned CSV is empty.",
        )

    if header != EXPECTED_HEADERS:
        raise ContractError(
            "INPUT_FORMAT_ERROR",
            "Cleaned CSV header does not match the required columns.",
        )

    rows = []

    try:
        for values in reader:
            if not values:
                continue

            if len(values) != len(EXPECTED_HEADERS):
                raise ContractError(
                    "INPUT_FORMAT_ERROR",
                    "A CSV record does not contain exactly 15 fields.",
                )

            record = dict(zip(EXPECTED_HEADERS, values))

            if any(value == "" for value in values):
                raise ContractError(
                    "INPUT_DATA_ERROR",
                    "Cleaned CSV contains an empty required field.",
                )

            try:
                order_date = parse_date(record["Order Date"])
                ship_date = parse_date(record["Ship Date"])

                if ship_date < order_date:
                    raise ValueError("Ship date precedes order date")

                units = parse_integer(record["Units Sold"])
                shipping_days = parse_integer(record["Shipping Days"])

                if units < 0 or shipping_days < 0:
                    raise ValueError("Negative integer")

                if (ship_date - order_date).days != shipping_days:
                    raise ValueError("Incorrect shipping duration")

                if not INTEGER_PATTERN.fullmatch(record["Order ID"]):
                    raise ValueError("Invalid order ID")

                cents = {
                    "unit_price": decimal_to_cents(record["Unit Price"]),
                    "unit_cost": decimal_to_cents(record["Unit Cost"]),
                    "total_revenue": decimal_to_cents(record["Total Revenue"]),
                    "total_cost": decimal_to_cents(record["Total Cost"]),
                    "total_profit": decimal_to_cents(record["Total Profit"]),
                }

                if (
                    cents["unit_price"] < 0
                    or cents["unit_cost"] < 0
                    or cents["total_revenue"] < 0
                    or cents["total_cost"] < 0
                ):
                    raise ValueError("Negative nonnegative money value")

                if units * cents["unit_price"] > MAX_INT64:
                    raise OverflowError("Revenue exceeds SQLite integer range")

                if units * cents["unit_cost"] > MAX_INT64:
                    raise OverflowError("Cost exceeds SQLite integer range")

                if cents["total_revenue"] != units * cents["unit_price"]:
                    raise ValueError("Revenue total does not match units and price")

                if cents["total_cost"] != units * cents["unit_cost"]:
                    raise ValueError("Cost total does not match units and cost")

                if cents["total_profit"] != (
                    cents["total_revenue"] - cents["total_cost"]
                ):
                    raise ValueError("Profit total does not match revenue and cost")

                rows.append((
                    record["Order ID"],
                    record["Region"],
                    record["Country"],
                    record["Item Type"],
                    record["Sales Channel"],
                    record["Order Priority"],
                    record["Order Date"],
                    record["Ship Date"],
                    units,
                    cents["unit_price"],
                    cents["unit_cost"],
                    cents["total_revenue"],
                    cents["total_cost"],
                    cents["total_profit"],
                    shipping_days,
                ))

            except (ValueError, OverflowError) as exc:
                raise ContractError(
                    "INPUT_DATA_ERROR",
                    "Cleaned CSV contains an invalid record.",
                ) from exc

    except csv.Error as exc:
        raise ContractError(
            "INPUT_FORMAT_ERROR",
            "Cleaned CSV contains invalid quoting.",
        ) from exc

    return rows


def create_database(rows, sql_dir, database_path):
    schema_sql = (sql_dir / "schema.sql").read_text(encoding="utf-8")
    insert_sql = (sql_dir / "insert-sale.sql").read_text(encoding="utf-8")

    connection = sqlite3.connect(database_path)

    try:
        connection.execute("PRAGMA foreign_keys = ON")
        connection.executescript(schema_sql)

        with connection:
            for row in rows:
                connection.execute(insert_sql, row)

    finally:
        connection.close()


def error_response(stage, code, message, run_id=None, implementation=None):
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
        implementation, sql_dir = validate_config()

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
            csv_bytes = response["Body"].read()

        except Exception as exc:
            raise ContractError(
                "STORAGE_ERROR",
                "Unable to read the cleaned CSV from S3.",
            ) from exc

        rows = parse_cleaned_csv(csv_bytes)

        temporary_directory = tempfile.TemporaryDirectory()
        database_path = Path(temporary_directory.name) / "sales.sqlite"

        try:
            create_database(rows, sql_dir, database_path)
        except sqlite3.Error as exc:
            raise ContractError(
                "INPUT_DATA_ERROR",
                "Unable to insert cleaned records into the SQLite database.",
            ) from exc

        database_bytes = database_path.read_bytes()
        output_key = output_data["prefix"] + "sales.sqlite"

        try:
            s3.put_object(
                Bucket=output_data["bucket"],
                Key=output_key,
                Body=database_bytes,
                ContentType="application/octet-stream",
            )

        except Exception as exc:
            raise ContractError(
                "STORAGE_ERROR",
                "Unable to upload the SQLite database to S3.",
            ) from exc

        return {
            "contract_version": 1,
            "run_id": run_id,
            "implementation": implementation,
            "stage": "load",
            "status": "ok",
            "output": {
                "bucket": output_data["bucket"],
                "key": output_key,
            },
            "counts": {
                "loaded_rows": len(rows),
            },
        }

    except ContractError as exc:
        return error_response(
            "load",
            exc.code,
            exc.message,
            run_id,
            implementation,
        )

    except Exception:
        return error_response(
            "load",
            "INTERNAL_ERROR",
            "An unexpected internal error occurred.",
            run_id,
            implementation,
        )

    finally:
        if temporary_directory is not None:
            temporary_directory.cleanup()
