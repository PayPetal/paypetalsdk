"""Constants shared by the sync and async resources."""

from __future__ import annotations

import re
from decimal import Decimal
from typing import Any

Amount = str | Decimal
"""A naira amount: a string like ``"2500.00"`` or a :class:`~decimal.Decimal`, with up to 2 decimal places."""

CHECKOUT_REFERENCE = re.compile(r"^[A-Za-z0-9_.-]{14,64}$")
PAYOUT_REFERENCE = re.compile(r"^[A-Za-z0-9_.-]{1,64}$")
SOURCE_ID = re.compile(r"^[A-Za-z0-9-]{1,64}$")

# Customer ids are "cust_" + 14 lowercase letters/digits. Any other TrustCore initiator is a sub-wallet,
# which is debited at creation and must not be retried automatically.
CUSTOMER_ID = re.compile(r"^cust_[a-z0-9]{14}$")

# TrustCore: the server could not confirm a wallet credit; the milestone may have been paid.
TRUSTCORE_RELEASE_UNCONFIRMED = ("wallet_credit_failed",)
# TrustVault: the release is being confirmed; funds may have moved.
TRUSTVAULT_RELEASE_UNCONFIRMED = ("the_release_is_being_confirmed_contact_support_if_it_doesn_t_reflect_shortly",)


def with_field(data: Any, key: str, value: str) -> dict[str, Any]:
    out: dict[str, Any] = dict(data) if isinstance(data, dict) else {}  # pyright: ignore[reportUnknownArgumentType]
    out[key] = value
    return out
