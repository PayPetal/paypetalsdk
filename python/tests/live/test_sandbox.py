"""Optional live tests against the SANDBOX only. Skipped unless both variables are set:

    PAYPETAL_SANDBOX_APP_ID, PAYPETAL_SANDBOX_SECRET_KEY

They never touch production: the client is pinned to the sandbox host and each test aborts otherwise.
"""

from __future__ import annotations

import os
import secrets
import time
from decimal import Decimal

import pytest

from paypetal import AsyncPayPetal, NotFoundError, PayPetal

APP_ID = os.environ.get("PAYPETAL_SANDBOX_APP_ID")
SECRET_KEY = os.environ.get("PAYPETAL_SANDBOX_SECRET_KEY")
SANDBOX = "https://sandbox.paypetalhq.xyz"

pytestmark = pytest.mark.skipif(
    not APP_ID or not SECRET_KEY, reason="set PAYPETAL_SANDBOX_APP_ID and PAYPETAL_SANDBOX_SECRET_KEY to run live sandbox tests"
)


def client() -> PayPetal:
    c = PayPetal(environment="sandbox", app_id=APP_ID, secret_key=SECRET_KEY)
    assert c.base_url == SANDBOX, "live tests must only run against the sandbox"
    return c


def test_read_only_calls() -> None:
    with client() as c:
        banks = c.banks.list()
        assert isinstance(banks, list) and banks
        page = c.customers.list(size=1)
        assert isinstance(page.data, list)
        wallet = c.payouts.get_wallet()
        assert isinstance(wallet.balance, Decimal), "money is an exact Decimal"


def test_payment_link_is_idempotent_on_reference() -> None:
    reference = f"sdk-live-{int(time.time() * 1000)}-{secrets.token_hex(3)}"
    params = {"amount": "100.00", "description": "SDK live test", "redirect_url": "https://example.com/return", "reference": reference}
    with client() as c:
        a = c.payments.create(**params)
        b = c.payments.create(**params)
        assert a.data.transaction_id == b.data.transaction_id, "same reference returns the same transaction"
        assert c.transactions.retrieve(reference).reference == reference


def test_unknown_resource_raises_not_found() -> None:
    with client() as c, pytest.raises(NotFoundError):
        c.payouts.retrieve("po_does_not_exist_sdk_test")


async def test_async_client() -> None:
    async with AsyncPayPetal(environment="sandbox", app_id=APP_ID, secret_key=SECRET_KEY) as c:
        assert c.base_url == SANDBOX
        assert await c.banks.list()
