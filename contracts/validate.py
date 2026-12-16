#!/usr/bin/env python3
"""Validate contracts/ JSON Schemas, naming/versioning rules (doc 08 §3), and OpenAPI spec."""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent
EVENTS_DIR = ROOT / "events"
OPENAPI_FILE = ROOT / "openapi" / "integration-v1.yaml"

EVENT_FILENAME_RE = re.compile(
    r"^(pms|sms)\.[a-z0-9_]+\.[a-z0-9_]+(?:\.[a-z0-9_]+)?\.v[1-9][0-9]*\.schema\.json$"
)
FORBIDDEN_SHIPMENT_FIELDS = {
    "unit_price",
    "price_amount",
    "valuation_amount",
    "tax_amount",
    "invoice_no",
}


def fail(msg: str) -> None:
    print(f"ERROR: {msg}", file=sys.stderr)
    sys.exit(1)


def validate_schemas() -> int:
    if not EVENTS_DIR.is_dir():
        fail(f"Missing events directory: {EVENTS_DIR}")

    files = sorted(EVENTS_DIR.glob("*.schema.json"))
    if not files:
        fail("No *.schema.json files found in contracts/events")

    for path in files:
        name = path.name
        if name != "envelope.schema.json" and not EVENT_FILENAME_RE.match(name):
            fail(f"Invalid event schema filename (expected <producer>.<aggregate>.<verb>.v<N>.schema.json): {name}")

        try:
            data = json.loads(path.read_text(encoding="utf-8"))
        except json.JSONDecodeError as exc:
            fail(f"Invalid JSON in {name}: {exc}")

        if not isinstance(data, dict):
            fail(f"Schema root must be an object: {name}")
        if "json-schema.org" not in str(data.get("$schema", "")):
            fail(f"Missing or non-standard $schema in {name}")
        if data.get("type") != "object":
            fail(f"Schema root type must be 'object' in {name}")
        if not isinstance(data.get("required"), list) or not data["required"]:
            fail(f"Schema must declare non-empty 'required' array in {name}")
        if not isinstance(data.get("properties"), dict) or not data["properties"]:
            fail(f"Schema must declare non-empty 'properties' object in {name}")

        if name.startswith("pms.shipment."):
            props = set(data["properties"].keys())
            bad = sorted(props & FORBIDDEN_SHIPMENT_FIELDS)
            if bad:
                fail(f"Shipment schema {name} declares forbidden financial/tax fields: {bad}")

    return len(files)


def validate_openapi() -> None:
    if not OPENAPI_FILE.is_file():
        fail(f"Missing OpenAPI spec: {OPENAPI_FILE}")
    text = OPENAPI_FILE.read_text(encoding="utf-8")
    if "openapi: 3." not in text or "paths:" not in text:
        fail(f"Invalid OpenAPI 3.x spec in {OPENAPI_FILE.name}")


def main() -> None:
    count = validate_schemas()
    validate_openapi()
    print(f"OK: validated {count} event schemas and {OPENAPI_FILE.name}")


if __name__ == "__main__":
    main()
