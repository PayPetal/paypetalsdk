"""Exact JSON decoding for money.

Every JSON number becomes a :class:`decimal.Decimal`, except the fields the API defines as integers
(page counters and sequence numbers), which become :class:`int`. No amount ever passes through float.
"""

from __future__ import annotations

import json
from decimal import Decimal
from typing import Any

INTEGER_KEYS = frozenset({"totalElements", "totalPages", "pageNumber", "pageSize", "sequence", "milestoneSequence"})


def _reject_constant(name: str) -> Any:
    raise ValueError(f"Invalid JSON number constant {name}")


def _pairs_hook(pairs: list[tuple[str, Any]]) -> dict[str, Any]:
    out: dict[str, Any] = {}
    for k, v in pairs:
        if k in INTEGER_KEYS and isinstance(v, Decimal) and v == v.to_integral_value():
            v = int(v)
        out[k] = v
    return out


def parse_json(text: str | bytes) -> Any:
    """Parses JSON with exact decimals. Raises ``ValueError`` on invalid input (including NaN/Infinity)."""
    return json.loads(
        text,
        parse_float=Decimal,
        parse_int=Decimal,
        parse_constant=_reject_constant,
        object_pairs_hook=_pairs_hook,
    )


def normalize_metadata(value: Any) -> Any:
    """Turns ``metadata`` sent as a JSON-encoded string into a dict. Applied recursively."""
    if isinstance(value, list):
        return [normalize_metadata(v) for v in value]  # pyright: ignore[reportUnknownVariableType]
    if isinstance(value, dict):
        out: dict[str, Any] = {}
        for k, v in value.items():  # pyright: ignore[reportUnknownVariableType]
            if k == "metadata" and isinstance(v, str) and v.strip().startswith("{"):
                try:
                    parsed = parse_json(v)
                except ValueError:
                    parsed = None
                out[k] = parsed if isinstance(parsed, dict) else v
            else:
                out[str(k)] = normalize_metadata(v)  # pyright: ignore[reportUnknownArgumentType]
        return out
    return value


class _Encoder(json.JSONEncoder):
    def default(self, o: Any) -> Any:
        if isinstance(o, Decimal):
            return str(o)
        return super().default(o)


def dump_json(value: Any) -> str:
    """Serialises a request body. Decimals become strings (the API takes amounts as strings)."""
    return json.dumps(value, cls=_Encoder, separators=(",", ":"), ensure_ascii=False)
