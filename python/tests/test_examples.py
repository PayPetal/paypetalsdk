"""Runs every example end-to-end against a mocked transport (no network). Requires the ``examples`` extra."""

from __future__ import annotations

import hashlib
import hmac
import importlib
import json
import sys
from collections.abc import Callable, Iterator
from pathlib import Path
from typing import Any

import httpx
import pytest

from paypetal import AsyncPayPetal, PayPetal

APP = "app_test_example"
SECRET = "sk_test_example_secret"
WEBHOOK_SECRET = "whsec_test_example_secret"
ROOT = Path(__file__).resolve().parent.parent

Call = dict[str, Any]


def ok(data: Any) -> httpx.Response:
    return httpx.Response(200, json={"status": "success", "responseCode": "00", "message": "ok", "responseData": data})


def mock(route: Callable[[Call], httpx.Response]) -> tuple[httpx.MockTransport, list[Call]]:
    calls: list[Call] = []

    def handler(r: httpx.Request) -> httpx.Response:
        assert r.url.host == "sandbox.paypetalhq.xyz", "examples must only call the sandbox"
        c: Call = {"method": r.method, "path": r.url.path, "body": json.loads(r.content) if r.content else None}
        calls.append(c)
        if c["path"] == "/api/auth/login":
            return ok({"accessToken": "tok_example", "expireAt": "2099-01-01T00:00:00Z"})
        return route(c)

    return httpx.MockTransport(handler), calls


def client(transport: httpx.MockTransport) -> PayPetal:
    return PayPetal(environment="sandbox", app_id=APP, secret_key=SECRET, http_client=httpx.Client(transport=transport))


@pytest.fixture(autouse=True)
def _env(monkeypatch: pytest.MonkeyPatch) -> Iterator[None]:
    monkeypatch.setenv("PAYPETAL_APP_ID", APP)
    monkeypatch.setenv("PAYPETAL_SECRET_KEY", SECRET)
    monkeypatch.setenv("PAYPETAL_WEBHOOK_SECRET", WEBHOOK_SECRET)
    monkeypatch.syspath_prepend(str(ROOT))
    yield
    for name in [m for m in sys.modules if m == "examples" or m.startswith("examples.")]:
        del sys.modules[name]


def test_quickstart(capsys: pytest.CaptureFixture[str]) -> None:
    from examples import quickstart

    def route(c: Call) -> httpx.Response:
        if c["path"] == "/api/v1/pay/initiate":
            return ok({"paymentUrl": "https://sandbox.paypetalhq.xyz/pay?pid=x", "data": {"reference": c["body"]["reference"], "amount": 2500}})
        return ok({"transactionId": "T1", "reference": "x", "status": "PENDING", "amount": 2500})

    t, calls = mock(route)
    quickstart.main(client(t))
    assert [c["path"].split("/")[3] for c in calls[1:]] == ["pay", "transaction"]
    assert calls[1]["body"]["amount"] == "2500.00"
    assert calls[2]["path"] == "/api/v1/transaction/" + calls[1]["body"]["reference"]
    assert "PENDING" in capsys.readouterr().out


def test_payout() -> None:
    from examples import payout

    def route(c: Call) -> httpx.Response:
        if c["path"] == "/api/v1/account/payout-wallet":
            return ok({"id": "pw-1", "balance": 50000, "currency": "NGN"})
        if c["path"] == "/api/v1/account/bank/validate":
            return ok({"accountName": "ADA", "accountNumber": "0123456789", "bankCode": "000013", "bankName": "Test Bank"})
        if c["path"] == "/api/v1/payouts":
            return ok({"id": "po_1", "reference": c["body"]["reference"], "status": "AWAITING_AUTHORIZATION"})
        return ok({"id": "po_1", "status": "PROCESSING"})

    t, calls = mock(route)
    payout.main(client(t), "123456")
    create = next(c for c in calls if c["path"] == "/api/v1/payouts")
    assert create["body"]["sourceId"] == "pw-1" and create["body"]["amount"] == "15000.00"
    assert create["body"]["reference"].startswith("vendor-payout-")
    assert next(c for c in calls if c["path"] == "/api/v1/payouts/po_1/authorize")["body"] == {"code": "123456"}


def test_payout_outcome_unknown_checks_state(capsys: pytest.CaptureFixture[str]) -> None:
    from examples import payout

    def route(c: Call) -> httpx.Response:
        if c["path"] == "/api/v1/account/payout-wallet":
            return ok({"id": "pw-1", "balance": 50000, "currency": "NGN"})
        if c["path"] == "/api/v1/account/bank/validate":
            return ok({"accountName": "ADA", "accountNumber": "0123456789", "bankCode": "000013", "bankName": "Test Bank"})
        if c["path"] == "/api/v1/payouts":
            return ok({"id": "po_1", "status": "AWAITING_AUTHORIZATION"})
        if c["path"].endswith("/authorize"):
            return httpx.Response(502, text="bad gateway")
        return ok({"id": "po_1", "status": "PROCESSING"})

    t, calls = mock(route)
    payout.main(client(t), "123456")
    assert sum(c["path"].endswith("/authorize") for c in calls) == 1, "authorize must never be retried"
    assert calls[-1] == {"method": "GET", "path": "/api/v1/payouts/po_1", "body": None}
    assert "outcome was unknown; payout is PROCESSING" in capsys.readouterr().out


def test_trustvault() -> None:
    from examples import trustvault

    def route(c: Call) -> httpx.Response:
        if c["path"] == "/api/v1/customer":
            return ok({"customerId": "cust_0000000000ex01", "fullname": "Ada Example"})
        if c["path"] == "/api/v1/escrow/trustvault/agreement":
            return ok({"paymentInfo": {"paymentUrl": "https://sandbox.paypetalhq.xyz/pay"}, "agreement": {"reference": "TV-1"}})
        if c["path"].endswith("/release/auth"):
            return ok({"message": "sent"})
        return ok({"reference": "TV-1", "status": "RELEASED", "amount": 20000, "releasedNow": 20000, "remainingAmount": 0})

    t, calls = mock(route)
    trustvault.main(client(t), "654321")
    create = next(c for c in calls if c["path"] == "/api/v1/escrow/trustvault/agreement")
    assert create["body"]["customerId"] == "cust_0000000000ex01" and create["body"]["referenceId"].startswith("pp_sdk_")
    release = calls[-1]
    assert release["method"] == "PUT" and release["path"].endswith("/TV-1/release") and release["body"] == {"code": "654321"}


async def test_async_quickstart() -> None:
    from examples import async_quickstart

    def route(c: Call) -> httpx.Response:
        if c["path"] == "/api/v1/pay/initiate":
            return ok({"paymentUrl": "https://sandbox.paypetalhq.xyz/pay", "data": {}})
        page = int(c["path"] and 1)
        return ok({"content": [{"id": f"po_{page}", "reference": "r", "status": "SUCCESSFUL", "amount": "1.5"}],
                   "totalElements": 1, "totalPages": 1, "pageNumber": 1, "pageSize": 100})

    t, calls = mock(route)
    async with AsyncPayPetal(environment="sandbox", app_id=APP, secret_key=SECRET, http_client=httpx.AsyncClient(transport=t)) as c:
        await async_quickstart.main(c)
    assert [c["path"] for c in calls[1:]] == ["/api/v1/pay/initiate", "/api/v1/payouts"]


# ------------------------------------------------------------------ webhook frameworks

BODY = json.dumps({"event": "payment.completed", "reference": "ref_wh_1", "amount": 2500.5, "timestamp": "2027-01-04T10:00:00Z"}).encode()


def sign(body: bytes, secret: str = WEBHOOK_SECRET) -> str:
    return hmac.new(secret.encode(), body, hashlib.sha256).hexdigest()


@pytest.fixture
def webhook_handler() -> Any:
    mod = importlib.import_module("examples.webhook_handler")
    mod._processed.clear()
    return mod


def test_fastapi_webhook(webhook_handler: Any, capsys: pytest.CaptureFixture[str]) -> None:
    pytest.importorskip("fastapi")
    from fastapi.testclient import TestClient

    from examples import fastapi_webhook

    tc = TestClient(fastapi_webhook.app)
    assert tc.post("/webhooks/paypetal", content=BODY, headers={"X-PayPetal-Signature": sign(BODY)}).status_code == 200
    assert tc.post("/webhooks/paypetal", content=BODY, headers={"X-PayPetal-Signature": sign(BODY)}).status_code == 200
    assert tc.post("/webhooks/paypetal", content=BODY, headers={"X-PayPetal-Signature": sign(BODY, "wrong")}).status_code == 400
    assert tc.post("/webhooks/paypetal", content=BODY).status_code == 400
    assert capsys.readouterr().out.count("paid ref_wh_1 2500.5") == 1, "redelivery must be de-duplicated"


def test_flask_webhook(webhook_handler: Any, capsys: pytest.CaptureFixture[str]) -> None:
    pytest.importorskip("flask")
    from examples import flask_webhook

    tc = flask_webhook.app.test_client()
    assert tc.post("/webhooks/paypetal", data=BODY, headers={"X-PayPetal-Signature": sign(BODY)}).status_code == 200
    assert tc.post("/webhooks/paypetal", data=BODY + b" ", headers={"X-PayPetal-Signature": sign(BODY)}).status_code == 400
    assert "paid ref_wh_1" in capsys.readouterr().out


def test_django_webhook(webhook_handler: Any, capsys: pytest.CaptureFixture[str]) -> None:
    pytest.importorskip("django")
    from django.conf import settings

    if not settings.configured:
        settings.configure(DEBUG=False, ALLOWED_HOSTS=["testserver"], ROOT_URLCONF=__name__, SECRET_KEY="django-test-only")
        import django

        django.setup()
    from django.test import RequestFactory

    from examples import django_webhook

    rf = RequestFactory()
    good = rf.post("/webhooks/paypetal", data=BODY, content_type="application/json", headers={"X-PayPetal-Signature": sign(BODY)})
    assert django_webhook.paypetal_webhook(good).status_code == 200
    bad = rf.post("/webhooks/paypetal", data=BODY, content_type="application/json", headers={"X-PayPetal-Signature": "0" * 64})
    assert django_webhook.paypetal_webhook(bad).status_code == 400
    assert django_webhook.paypetal_webhook(rf.get("/webhooks/paypetal")).status_code == 405
    assert "paid ref_wh_1" in capsys.readouterr().out


urlpatterns: list[Any] = []
