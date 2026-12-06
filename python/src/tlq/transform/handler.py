import csv
import io
import json
import os
import re
from collections import defaultdict
from datetime import date
from decimal import Decimal, InvalidOperation, ROUND_HALF_UP, localcontext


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
]

TEXT_FIELDS = [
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
]

MONEY_FIELDS = [
    "Unit Price",
    "Unit Cost",
    "Total Revenue",
    "Total Cost",
    "Total Profit",
]

NONNEGATIVE_MONEY_FIELDS = [
    "Unit Price",
    "Unit Cost",
    "Total Revenue",
    "Total Cost",
]

DATE_PATTERN = re.compile(r"^[0-9]{1,2}/[0-9]{1,2}/[0-9]{4}$")
INTEGER_PATTERN = re.compile(r"^[0-9]+$")
DECIMAL_PATTERN = re.compile(r"^-?[0-9]+(?:\.[0-9]+)?$")

VALID_CHANNELS = {"Online", "Offline"}
VALID_PRIORITIES = {"C", "H", "M", "L"}

CENT = Decimal("0.01")


class ContractError(Exception):
    def __init__(self, code, message):
        super().__init__(message)
        self.code = code
        self.message = message


def validate_config():
    implementation = os.environ.get("TLQ_IMPLEMENTATION")

    if implementation != "python":
        raise ContractError(
            "INVALID_CONFIG",
            "TLQ_IMPLEMENTATION must be set to python.",
        )

    return implementation


def valid_run_id(value):
    return (
        isinstance(value, str)
        and re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_-]{0,63}", value)
        is not None
    )


def validate_event(event, implementation):
    if not isinstance(event, dict):
        raise ContractError("INVALID_EVENT", "Request must be a JSON object.")

    required_properties = {
        "contract_version",
        "run_id",
        "stage",
        "input",
        "output",
    }

    if set(event.keys()) != required_properties:
        raise ContractError(
            "INVALID_EVENT",
            "Request must contain exactly the five required properties.",
        )

    version = event["contract_version"]

    if type(version) is not int or version != 1:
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

    if event["stage"] != "transform":
        raise ContractError(
            "INVALID_EVENT",
            "stage must be transform.",
        )

    input_data = event["input"]
    output_data = event["output"]

    if not isinstance(input_data, dict) or set(input_data.keys()) != {
        "bucket",
        "key",
    }:
        raise ContractError(
            "INVALID_EVENT",
            "input must contain exactly bucket and key.",
        )

    if not isinstance(output_data, dict) or set(output_data.keys()) != {
        "bucket",
        "prefix",
    }:
        raise ContractError(
            "INVALID_EVENT",
            "output must contain exactly bucket and prefix.",
        )

    for value in input_data.values():
        if not isinstance(value, str) or value == "":
            raise ContractError(
                "INVALID_EVENT",
                "Input bucket and key must be nonempty strings.",
            )

    for value in output_data.values():
        if not isinstance(value, str) or value == "":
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

    if not output_data["prefix"].endswith("/"):
        raise ContractError(
            "INVALID_EVENT",
            "Output prefix must end with a slash.",
        )

    output_keys = {
        output_data["prefix"] + "cleaned.csv",
        output_data["prefix"] + "diagnostics.json",
    }

    if (
        input_data["bucket"] == output_data["bucket"]
        and input_data["key"] in output_keys
    ):
        raise ContractError(
            "INVALID_EVENT",
            "Input cannot be overwritten by an output artifact.",
        )

    return run_id, input_data, output_data


def trim_fields(values):
    return [value.strip(" \t\r\n") for value in values]


def parse_date(value):
    if not DATE_PATTERN.fullmatch(value):
        raise ValueError("Invalid date format")

    month, day, year = map(int, value.split("/"))

    parsed = date(year, month, day)

    return parsed


def parse_decimal(value):
    if not DECIMAL_PATTERN.fullmatch(value):
        raise ValueError("Invalid decimal")

    try:
        return Decimal(value)
    except InvalidOperation as exc:
        raise ValueError("Invalid decimal") from exc


def validate_record(record):
    for value in record.values():
        if value == "":
            return "MISSING_REQUIRED"

    if record["Sales Channel"] not in VALID_CHANNELS:
        return "INVALID_CATEGORY"

    if record["Order Priority"] not in VALID_PRIORITIES:
        return "INVALID_CATEGORY"

    if not INTEGER_PATTERN.fullmatch(record["Order ID"]):
        return "INVALID_ORDER_ID"

    try:
        order_date = parse_date(record["Order Date"])
        ship_date = parse_date(record["Ship Date"])
    except (ValueError, OverflowError):
        return "INVALID_DATE"

    if not INTEGER_PATTERN.fullmatch(record["Units Sold"]):
        return "INVALID_NUMBER"

    try:
        units = int(record["Units Sold"])

        if units < 0:
            return "INVALID_NUMBER"

        for field in MONEY_FIELDS:
            amount = parse_decimal(record[field])

            if (
                field in NONNEGATIVE_MONEY_FIELDS
                and amount < 0
            ):
                return "INVALID_NUMBER"

    except (ValueError, InvalidOperation, OverflowError):
        return "INVALID_NUMBER"

    if ship_date < order_date:
        return "SHIP_BEFORE_ORDER"

    return None


def clean_record(record):
    order_date = parse_date(record["Order Date"])
    ship_date = parse_date(record["Ship Date"])

    units = int(record["Units Sold"])

    with localcontext() as context:
        context.prec = max(
            50,
            sum(len(value) for value in record.values()) * 2,
        )

        unit_price = parse_decimal(record["Unit Price"]).quantize(
            CENT,
            rounding=ROUND_HALF_UP,
        )

        unit_cost = parse_decimal(record["Unit Cost"]).quantize(
            CENT,
            rounding=ROUND_HALF_UP,
        )

        revenue = (Decimal(units) * unit_price).quantize(CENT)
        cost = (Decimal(units) * unit_cost).quantize(CENT)
        profit = (revenue - cost).quantize(CENT)

    return {
        "Region": record["Region"],
        "Country": record["Country"],
        "Item Type": record["Item Type"],
        "Sales Channel": record["Sales Channel"],
        "Order Priority": record["Order Priority"],
        "Order Date": order_date.isoformat(),
        "Order ID": record["Order ID"],
        "Ship Date": ship_date.isoformat(),
        "Units Sold": str(units),
        "Unit Price": f"{unit_price:.2f}",
        "Unit Cost": f"{unit_cost:.2f}",
        "Total Revenue": f"{revenue:.2f}",
        "Total Cost": f"{cost:.2f}",
        "Total Profit": f"{profit:.2f}",
        "Shipping Days": str((ship_date - order_date).days),
    }


def transform_csv(csv_bytes):
    try:
        text = csv_bytes.decode("utf-8-sig")
    except UnicodeDecodeError as exc:
        raise ContractError(
            "INPUT_FORMAT_ERROR",
            "Input CSV must use UTF-8 encoding.",
        ) from exc

    reader = csv.reader(
        io.StringIO(text, newline=""),
        strict=True,
    )

    try:
        header = next(reader)
    except StopIteration:
        raise ContractError(
            "INPUT_FORMAT_ERROR",
            "Input CSV is empty.",
        )
    except csv.Error as exc:
        raise ContractError(
            "INPUT_FORMAT_ERROR",
            "Input CSV contains invalid quoting.",
        ) from exc

    header = trim_fields(header)

    if header != EXPECTED_HEADERS:
        raise ContractError(
            "INPUT_FORMAT_ERROR",
            "Input CSV header does not match the required 14 columns.",
        )

    records = []
    diagnostics = []

    try:
        for data_row, values in enumerate(reader, start=1):
            if not values:
                continue

            if len(values) != len(EXPECTED_HEADERS):
                raise ContractError(
                    "INPUT_FORMAT_ERROR",
                    "A CSV record does not contain exactly 14 fields.",
                )

            values = trim_fields(values)

            record = dict(zip(EXPECTED_HEADERS, values))

            reason = validate_record(record)

            records.append({
                "data_row": data_row,
                "record": record,
                "reason": reason,
            })

    except csv.Error as exc:
        raise ContractError(
            "INPUT_FORMAT_ERROR",
            "Input CSV contains invalid quoting.",
        ) from exc

    valid_records = [
        item for item in records
        if item["reason"] is None
    ]

    # Identify exact duplicates after trimming fields.
    seen_records = set()

    for item in valid_records:
        key = tuple(item["record"][field] for field in EXPECTED_HEADERS)

        if key in seen_records:
            item["reason"] = "DUPLICATE_RECORD"
        else:
            seen_records.add(key)

    # Identify conflicting records sharing an Order ID.
    records_by_id = defaultdict(list)

    for item in valid_records:
        if item["reason"] is None:
            order_id = item["record"]["Order ID"]
            records_by_id[order_id].append(item)

    for same_id_records in records_by_id.values():
        unique_versions = {
            tuple(item["record"][field] for field in EXPECTED_HEADERS)
            for item in same_id_records
        }

        if len(unique_versions) > 1:
            for item in same_id_records:
                item["reason"] = "CONFLICTING_ORDER_ID"

    cleaned_records = []
    duplicate_rows = 0
    rejected_rows = 0

    for item in records:
        reason = item["reason"]

        if reason == "DUPLICATE_RECORD":
            duplicate_rows += 1
            diagnostics.append({
                "data_row": item["data_row"],
                "reason": reason,
            })

        elif reason is not None:
            rejected_rows += 1
            diagnostics.append({
                "data_row": item["data_row"],
                "reason": reason,
            })

        else:
            cleaned_records.append(
                clean_record(item["record"])
            )

    output = io.StringIO(newline="")

    writer = csv.DictWriter(
        output,
        fieldnames=EXPECTED_HEADERS + ["Shipping Days"],
        lineterminator="\n",
    )

    writer.writeheader()
    writer.writerows(cleaned_records)

    counts = {
        "input_rows": len(records),
        "cleaned_rows": len(cleaned_records),
        "duplicate_rows": duplicate_rows,
        "rejected_rows": rejected_rows,
    }

    diagnostics_document = {
        "input_rows": counts["input_rows"],
        "cleaned_rows": counts["cleaned_rows"],
        "duplicate_rows": counts["duplicate_rows"],
        "rejected_rows": counts["rejected_rows"],
        "diagnostics": diagnostics,
    }

    cleaned_bytes = output.getvalue().encode("utf-8")

    diagnostics_bytes = json.dumps(
        diagnostics_document,
        indent=2,
    ).encode("utf-8")

    return cleaned_bytes, diagnostics_bytes, counts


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

    try:
        implementation = validate_config()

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
                "Unable to read the input CSV from S3.",
            ) from exc

        cleaned_bytes, diagnostics_bytes, counts = transform_csv(
            csv_bytes
        )

        cleaned_key = output_data["prefix"] + "cleaned.csv"
        diagnostics_key = output_data["prefix"] + "diagnostics.json"

        try:
            s3.put_object(
                Bucket=output_data["bucket"],
                Key=cleaned_key,
                Body=cleaned_bytes,
                ContentType="text/csv",
            )

            s3.put_object(
                Bucket=output_data["bucket"],
                Key=diagnostics_key,
                Body=diagnostics_bytes,
                ContentType="application/json",
            )

        except Exception as exc:
            raise ContractError(
                "STORAGE_ERROR",
                "Unable to upload Transform output artifacts to S3.",
            ) from exc

        return {
            "contract_version": 1,
            "run_id": run_id,
            "implementation": implementation,
            "stage": "transform",
            "status": "ok",
            "output": {
                "bucket": output_data["bucket"],
                "key": cleaned_key,
            },
            "diagnostics": {
                "bucket": output_data["bucket"],
                "key": diagnostics_key,
            },
            "counts": counts,
        }

    except ContractError as exc:
        return error_response(
            stage="transform",
            code=exc.code,
            message=exc.message,
            run_id=run_id,
            implementation=implementation,
        )

    except Exception:
        return error_response(
            stage="transform",
            code="INTERNAL_ERROR",
            message="An unexpected internal error occurred.",
            run_id=run_id,
            implementation=implementation,
        )
