"""Local validation. Raises ValidationError before anything is sent."""

from __future__ import annotations

import re
import secrets
from collections.abc import Mapping, Sequence
from decimal import Decimal, InvalidOperation
from typing import Any
from urllib.parse import quote, urlparse

from ._errors import ValidationError

_AMOUNT = re.compile(r"^\d+(\.\d{1,2})?$")
_BANK_CODE = re.compile(r"^\d{3,6}$")
_ACCOUNT_NUMBER = re.compile(r"^\d{10}$")
_CODE = re.compile(r"^\d{6}$")


def fail(param: str | None, message: str, reference: str | None = None, code: str = "invalid_parameter") -> ValidationError:
    return ValidationError(message, type="validation_error", code=code, param=param, reference=reference)


def generate_reference() -> str:
    """``pp_sdk_`` + 32 hex characters (128 random bits): fits every reference rule."""
    return "pp_sdk_" + secrets.token_hex(16)


def amount(value: object, param: str, reference: str | None = None) -> str:
    """Accepts a decimal string or :class:`Decimal` with up to 2 places and > 0. Floats and ints are rejected."""
    if isinstance(value, Decimal) and not isinstance(value, bool):
        if not value.is_finite():
            raise fail(param, f"{param} must be a finite amount.", reference, "invalid_amount")
        text = format(value, "f")
    elif isinstance(value, str):
        text = value
    else:
        raise fail(
            param,
            f'{param} must be a decimal string such as "2500.00" or a Decimal (floats and ints are not accepted, '
            "to avoid rounding).",
            reference,
            "invalid_amount",
        )
    if not _AMOUNT.match(text):
        raise fail(param, f'{param} must be a positive amount with up to 2 decimal places, such as "2500.00".',
                   reference, "invalid_amount")
    try:
        if Decimal(text) <= 0:
            raise fail(param, f"{param} must be greater than 0.", reference, "invalid_amount")
    except InvalidOperation as exc:  # pragma: no cover - regex already guards this
        raise fail(param, f"{param} is not a valid amount.", reference, "invalid_amount") from exc
    return text


def currency(value: object, reference: str | None = None) -> str:
    if value is None or value == "NGN":
        return "NGN"
    raise fail("currency", 'currency must be "NGN".', reference, "invalid_currency")


def required(value: object, param: str, reference: str | None = None) -> str:
    if not isinstance(value, str) or not value.strip():
        raise fail(param, f"{param} is required.", reference, "missing_parameter")
    return value


def optional(value: object, param: str, reference: str | None = None) -> str | None:
    if value is None:
        return None
    if not isinstance(value, str):
        raise fail(param, f"{param} must be a string.", reference)
    return value


def pattern(value: str, regex: re.Pattern[str], param: str, message: str, reference: str | None = None) -> str:
    if not regex.match(value):
        raise fail(param, message, reference)
    return value


def path(value: object, param: str) -> str:
    return quote(required(value, param), safe="")


def bank_code(value: object, reference: str | None = None) -> str:
    return pattern(required(value, "bankCode", reference), _BANK_CODE, "bankCode", "bankCode must be 3 to 6 digits.",
                   reference)


def account_number(value: object, reference: str | None = None) -> str:
    return pattern(required(value, "accountNumber", reference), _ACCOUNT_NUMBER, "accountNumber",
                   "accountNumber must be 10 digits (NUBAN).", reference)


def code(value: object) -> str:
    # Never echo the code in the message.
    if not isinstance(value, str) or not _CODE.match(value):
        raise fail("code", "code must be the 6-digit code that was sent.")
    return value


def url(value: object, param: str, reference: str | None) -> str:
    s = required(value, param, reference)
    parsed = urlparse(s)
    if parsed.scheme not in ("http", "https") or not parsed.netloc:
        raise fail(param, f"{param} must be an absolute http(s) URL.", reference)
    return s


def metadata(value: object, reference: str | None) -> dict[str, Any] | None:
    if value is None:
        return None
    if not isinstance(value, Mapping):
        raise fail("metadata", "metadata must be a dict.", reference)
    return dict(value)  # pyright: ignore[reportUnknownArgumentType]


def page_params(page: object, size: object) -> dict[str, int]:
    out: dict[str, int] = {}
    if page is not None:
        if not isinstance(page, int) or isinstance(page, bool) or page < 1:
            raise fail("page", "page must be an integer of 1 or more.")
        out["page"] = page
    if size is not None:
        if not isinstance(size, int) or isinstance(size, bool) or size < 1:
            raise fail("size", "size must be an integer of 1 or more.")
        out["size"] = size
    return out


def milestones(value: object, param: str, reference: str) -> list[dict[str, str]]:
    if not isinstance(value, Sequence) or isinstance(value, (str, bytes)) or len(value) == 0:  # pyright: ignore[reportUnknownArgumentType]
        raise fail(param, f"{param} must be a non-empty list.", reference, "invalid_milestones")
    out: list[dict[str, str]] = []
    for i, m in enumerate(value):  # pyright: ignore[reportUnknownVariableType, reportUnknownArgumentType]
        item: Mapping[str, Any] = m if isinstance(m, Mapping) else {}  # pyright: ignore[reportUnknownVariableType]
        entry = {"amount": amount(item.get("amount"), f"{param}[{i}].amount", reference)}
        if item.get("description") is not None:
            entry["description"] = required(item.get("description"), f"{param}[{i}].description", reference)
        out.append(entry)
    return out
