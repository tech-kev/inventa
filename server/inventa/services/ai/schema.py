"""Structured-output schema and validation of model answers."""

from __future__ import annotations

import json
import math
import re

ITEM_SCHEMA = {
    "type": "object",
    "properties": {
        "item_id": {"type": "string", "description": "item_id aus dem Kontextblock des Bildes"},
        "name": {"type": "string"},
        "description": {"type": "string"},
        "category": {"type": "string"},
        "tags": {"type": "array", "items": {"type": "string"}},
        "synonyms": {"type": "array", "items": {"type": "string"}},
        "confidence": {"type": "number", "minimum": 0, "maximum": 1},
    },
    "required": ["item_id", "name", "description", "category", "tags", "synonyms", "confidence"],
    "additionalProperties": False,
}

RESPONSE_SCHEMA = {
    "type": "object",
    "properties": {"items": {"type": "array", "items": ITEM_SCHEMA}},
    "required": ["items"],
    "additionalProperties": False,
}


def response_format() -> dict:
    return {"type": "json_schema", "json_schema": {"name": "inventory_items", "strict": True, "schema": RESPONSE_SCHEMA}}


_FENCE = re.compile(r"^\s*```(?:json)?\s*(.*?)\s*```\s*$", re.S)


def _clean_list(value, limit: int) -> list[str] | None:
    if not isinstance(value, list):
        return None
    out, seen = [], set()
    for v in value:
        if not isinstance(v, str):
            continue
        v = " ".join(v.split())[:100]
        if v and v.lower() not in seen:
            seen.add(v.lower())
            out.append(v)
    return out[:limit]


def validate_entry(entry) -> dict | None:
    """A cleaned entry, or None if it does not satisfy the schema."""
    if not isinstance(entry, dict):
        return None
    item_id, name = entry.get("item_id"), entry.get("name")
    if not isinstance(item_id, str) or not isinstance(name, str) or not name.strip():
        return None
    description = entry.get("description", "")
    category = entry.get("category", "")
    if not isinstance(description, str) or not isinstance(category, str):
        return None
    tags = _clean_list(entry.get("tags"), 15)
    synonyms = _clean_list(entry.get("synonyms", []), 15)
    if tags is None or synonyms is None:
        return None
    conf = entry.get("confidence")
    if isinstance(conf, bool) or not isinstance(conf, (int, float)) or math.isnan(conf):
        return None
    return {
        "item_id": item_id.strip(),
        "name": " ".join(name.split())[:300],
        "description": description.strip()[:2000],
        "category": " ".join(category.split())[:100],
        "tags": tags,
        "synonyms": synonyms,
        "confidence": min(1.0, max(0.0, float(conf))),
    }


def parse_content(content) -> object:
    if isinstance(content, (dict, list)):
        return content
    if not isinstance(content, str):
        raise ValueError("Leere Antwort")
    m = _FENCE.match(content)
    return json.loads(m.group(1) if m else content)


def validate_response(content, expected_ids: list[str]) -> tuple[dict[str, dict], list[str]]:
    """Returns (valid entries by item_id, ids that need another attempt).

    Unknown ids and duplicates are ignored; anything broken or missing is retried.
    """
    expected = list(dict.fromkeys(expected_ids))
    try:
        data = parse_content(content)
    except (ValueError, json.JSONDecodeError):
        return {}, expected
    entries = data.get("items") if isinstance(data, dict) else data if isinstance(data, list) else None
    if not isinstance(entries, list):
        return {}, expected
    valid: dict[str, dict] = {}
    for raw in entries:
        entry = validate_entry(raw)
        if entry and entry["item_id"] in expected and entry["item_id"] not in valid:
            valid[entry["item_id"]] = entry
    return valid, [i for i in expected if i not in valid]
