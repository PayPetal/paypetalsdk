from __future__ import annotations

import asyncio
import hashlib
import hmac
import json
import pickle
import socket
import threading
import time
from collections.abc import Iterator
from decimal import Decimal
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any, ClassVar

import httpx
import pytest

import paypetal
from paypetal import AsyncPayPetal, MemoryTokenStore, PayPetal, SignatureVerificationError, StoredToken
from paypetal._auth import token_store_key
from paypetal._json import parse_json
from paypetal._requester import Clock, classify, parse_retry_after
from paypetal.types import Payout

APP = "app_test_unit"
SECRET = "sk_test_unit_secret_value"


def ok(data: Any) -> httpx.Response:
    return httpx.Response(200, json={"status": "success", "responseCode": "00", "message": "ok", "responseData": data})


def login_ok(token: str) -> httpx.Response:
    return ok({"accessToken": token, "expireAt": "2099-01-01T00:00:00Z"})


# ------------------------------------------------------------------ json and objects


def test_exact_decimals_and_integer_keys() -> None:
    v = parse_json('{"amount":12345678901234567.89,"fee":0.10,"totalPages":3,"sequence":2,"x":1E2}')
    assert v["amount"] == Decimal("12345678901234567.89") and isinstance(v["amount"], Decimal)
    assert v["fee"] == Decimal("0.10")
    assert v["totalPages"] == 3 and type(v["totalPages"]) is int
    assert v["x"] == Decimal(100)


@pytest.mark.parametrize("bad", ["NaN", '{"a":Infinity}', '{"a":-Infinity}', "{", "[1,]"])
def test_invalid_json_rejected(bad: str) -> None:
    with pytest.raises(ValueError):
        parse_json(bad)


def test_object_access_and_unknown_fields() -> None:
    p = Payout({"id": "po_1", "totalDebit": Decimal("15050"), "destination": {"bankCode": "000013"}, "brandNew": 1})
    assert p.total_debit == Decimal("15050")
    assert p["totalDebit"] == Decimal("15050")
    assert p.destination.bank_code == "000013"
    assert p.brand_new == 1 and p["brandNew"] == 1
    assert p.failure_code is None  # declared but absent
    with pytest.raises(AttributeError):
        _ = p.not_a_field
    with pytest.raises(AttributeError):
        p.id = "x"  # type: ignore[misc]
    assert p.to_dict()["destination"] == {"bankCode": "000013"}


# ------------------------------------------------------------------ config and secrets


def test_token_store_key() -> None:
    a = token_store_key("sandbox", "https://sandbox.paypetalhq.xyz", APP)
    assert a.startswith("paypetal:token:v1:sandbox:") and a.endswith(":" + APP)
    assert SECRET not in a
    assert a != token_store_key("production", "https://connect.paypetal.co", APP)


def test_env_credentials_and_no_secret_in_repr(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.setenv("PAYPETAL_APP_ID", APP)
    monkeypatch.setenv("PAYPETAL_SECRET_KEY", SECRET)
    monkeypatch.setenv("PAYPETAL_ENVIRONMENT", "sandbox")
    c = PayPetal()
    assert c.app_id == APP and c.environment == "sandbox"
    for form in (repr(c), str(c), repr(vars(c)), repr(StoredToken("tok_secret_value", 1.0))):
        assert SECRET not in form and "tok_secret_value" not in form
    with pytest.raises(TypeError):
        pickle.dumps(c)


def test_webhooks_use_the_webhook_secret_never_the_secret_key(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.delenv("PAYPETAL_WEBHOOK_SECRET", raising=False)
    body = b'{"event":"payment.completed","reference":"r1"}'

    def sign(key: str) -> str:
        return hmac.new(key.encode(), body, hashlib.sha256).hexdigest()

    webhook = "whsec_test_unit_value"
    for client in (PayPetal, AsyncPayPetal):
        c = client(environment="sandbox", app_id=APP, secret_key=SECRET, webhook_secret=webhook)
        assert c.webhooks.construct_event(body, sign(webhook)).type == "payment.completed"
        assert not c.webhooks.verify_signature(body, sign(SECRET))
        assert webhook not in repr(c) + repr(vars(c))
        without = client(environment="sandbox", app_id=APP, secret_key=SECRET)
        with pytest.raises(SignatureVerificationError) as e:
            without.webhooks.construct_event(body, sign(SECRET))
        assert e.value.code == "missing_secret"


def test_invalid_options() -> None:
    for kwargs in ({"timeout": 0}, {"max_retries": -1}, {"base_url": "https://u:p@example.com"}, {"base_url": "http://example.com"}):
        with pytest.raises(paypetal.ValidationError):
            PayPetal(environment="sandbox", **kwargs)  # type: ignore[arg-type]
    PayPetal(environment="sandbox", base_url="http://127.0.0.1:1234")


def test_float_amount_rejected_without_network() -> None:
    calls: list[httpx.Request] = []
    c = PayPetal(environment="sandbox", app_id=APP, secret_key=SECRET,
                 http_client=httpx.Client(transport=httpx.MockTransport(lambda r: (calls.append(r), ok({}))[1])))
    with pytest.raises(paypetal.ValidationError) as ei:
        c.payouts.create(source_id="pw-1", amount=2500.5, bank_code="000013", account_number="0123456789")  # type: ignore[arg-type]
    assert ei.value.reference is not None and ei.value.reference.startswith("pp_sdk_")
    assert calls == []
    # Decimal is accepted and sent as an exact string
    c2_calls: list[Any] = []

    def handler(r: httpx.Request) -> httpx.Response:
        if r.url.path == "/api/auth/login":
            return login_ok("t")
        c2_calls.append(json.loads(r.content))
        return ok({"id": "po_1"})

    c2 = PayPetal(environment="sandbox", app_id=APP, secret_key=SECRET, http_client=httpx.Client(transport=httpx.MockTransport(handler)))
    c2.payouts.create(source_id="pw-1", amount=Decimal("1500.50"), bank_code="000013", account_number="0123456789")
    assert c2_calls[0]["amount"] == "1500.50"


def test_classification() -> None:
    req = httpx.Request("GET", "https://x.example")
    assert classify(httpx.ConnectError("x", request=req)) == "not_sent"
    assert classify(httpx.ConnectTimeout("x", request=req)) == "not_sent"
    assert classify(httpx.PoolTimeout("x", request=req)) == "not_sent"
    assert classify(httpx.ReadTimeout("x", request=req)) == "timeout"
    assert classify(httpx.WriteTimeout("x", request=req)) == "timeout"
    assert classify(httpx.RemoteProtocolError("x", request=req)) == "reset"
    assert classify(httpx.ReadError("x", request=req)) == "reset"
    assert parse_retry_after("7") == 7
    assert parse_retry_after(None) is None
    assert parse_retry_after("Wed, 21 Oct 2015 07:28:10 GMT", now=1445412480.0) == 10


def test_errors_never_chain_to_httpx_exceptions() -> None:
    def handler(r: httpx.Request) -> httpx.Response:
        if r.url.path == "/api/auth/login":
            return login_ok("tok_chain_secret")
        raise httpx.ReadTimeout("t", request=r)

    c = PayPetal(environment="sandbox", app_id=APP, secret_key=SECRET, max_retries=0,
                 http_client=httpx.Client(transport=httpx.MockTransport(handler)))
    with pytest.raises(paypetal.ConnectionError) as ei:
        c.payouts.authorize("po_1", "123456")
    err = ei.value
    assert err.outcome_unknown is True
    assert err.__context__ is None and err.__cause__ is None, "error must not reference the request (Authorization header)"
    assert "123456" not in repr(err) and "tok_chain_secret" not in repr(vars(err))


# ------------------------------------------------------------------ auth edge cases


def test_concurrent_401s_cause_one_relogin_threads() -> None:
    state = {"logins": 0, "revoked": False, "rejected": 0}
    lock = threading.Lock()

    def handler(r: httpx.Request) -> httpx.Response:
        if r.url.path == "/api/auth/login":
            with lock:
                state["logins"] += 1
                n = state["logins"]
            time.sleep(0.02)
            return login_ok(f"tok{n}")
        if state["revoked"] and r.headers.get("authorization") == "Bearer tok1":
            with lock:
                state["rejected"] += 1
            time.sleep(0.02)
            return httpx.Response(401, json={"status": "error", "responseData": {"type": "authentication_error", "code": "token_expired"}})
        return ok([])

    c = PayPetal(environment="sandbox", app_id=APP, secret_key=SECRET, http_client=httpx.Client(transport=httpx.MockTransport(handler)))
    c.banks.list()
    state["revoked"] = True
    threads = [threading.Thread(target=c.banks.list) for _ in range(4)]
    for t in threads:
        t.start()
    for t in threads:
        t.join()
    assert state["rejected"] >= 2
    assert state["logins"] == 2


async def test_concurrent_401s_cause_one_relogin_async() -> None:
    state = {"logins": 0, "revoked": False, "rejected": 0}

    async def handler(r: httpx.Request) -> httpx.Response:
        if r.url.path == "/api/auth/login":
            state["logins"] += 1
            n = state["logins"]
            await asyncio.sleep(0.01)
            return login_ok(f"tok{n}")
        if state["revoked"] and r.headers.get("authorization") == "Bearer tok1":
            state["rejected"] += 1
            await asyncio.sleep(0.01)
            return httpx.Response(401, json={"status": "error", "responseData": {"type": "authentication_error", "code": "token_expired"}})
        return ok([])

    async with AsyncPayPetal(environment="sandbox", app_id=APP, secret_key=SECRET,
                             http_client=httpx.AsyncClient(transport=httpx.MockTransport(handler))) as c:
        await c.banks.list()
        state["revoked"] = True
        await asyncio.gather(*(c.banks.list() for _ in range(4)))
    assert state["rejected"] == 4
    assert state["logins"] == 2


def test_shared_store_one_login() -> None:
    logins = []

    def handler(r: httpx.Request) -> httpx.Response:
        if r.url.path == "/api/auth/login":
            logins.append(1)
            return login_ok("tok_shared")
        return ok([])

    store = MemoryTokenStore()
    t = httpx.MockTransport(handler)
    PayPetal(environment="sandbox", app_id=APP, secret_key=SECRET, token_store=store, http_client=httpx.Client(transport=t)).banks.list()
    PayPetal(environment="sandbox", app_id=APP, secret_key=SECRET, token_store=store, http_client=httpx.Client(transport=t)).banks.list()
    assert len(logins) == 1


async def test_async_token_store_supported() -> None:
    class AsyncStore:
        def __init__(self) -> None:
            self.data: dict[str, StoredToken] = {}

        async def get(self, key: str) -> StoredToken | None:
            return self.data.get(key)

        async def set(self, key: str, token: StoredToken, ttl_seconds: int) -> None:
            assert ttl_seconds > 0 and SECRET not in key
            self.data[key] = token

        async def delete(self, key: str) -> None:
            self.data.pop(key, None)

    store = AsyncStore()

    async def handler(r: httpx.Request) -> httpx.Response:
        return login_ok("tok_async") if r.url.path == "/api/auth/login" else ok([])

    async with AsyncPayPetal(environment="sandbox", app_id=APP, secret_key=SECRET, token_store=store,
                             http_client=httpx.AsyncClient(transport=httpx.MockTransport(handler))) as c:
        await c.banks.list()
    assert len(store.data) == 1


def test_async_store_with_sync_client_is_a_clear_error() -> None:
    class AsyncStore:
        async def get(self, key: str) -> None:
            return None

        async def set(self, key: str, token: StoredToken, ttl_seconds: int) -> None: ...

        async def delete(self, key: str) -> None: ...

    c = PayPetal(environment="sandbox", app_id=APP, secret_key=SECRET, token_store=AsyncStore(),
                 http_client=httpx.Client(transport=httpx.MockTransport(lambda r: ok([]))))
    with pytest.warns(RuntimeWarning), pytest.raises(TypeError, match="async"):
        c.banks.list()


def test_failed_login_is_not_cached() -> None:
    n = {"logins": 0}

    def handler(r: httpx.Request) -> httpx.Response:
        if r.url.path == "/api/auth/login":
            n["logins"] += 1
            if n["logins"] == 1:
                return httpx.Response(400, json={"status": "error", "responseData": {"type": "validation_error", "code": "invalid_credentials", "message": "Invalid Credentials"}})
            return login_ok("tok")
        return ok([])

    c = PayPetal(environment="sandbox", app_id=APP, secret_key=SECRET, http_client=httpx.Client(transport=httpx.MockTransport(handler)))
    with pytest.raises(paypetal.AuthenticationError):
        c.banks.list()
    c.banks.list()
    assert n["logins"] == 2


# ------------------------------------------------------------------ real HTTP


class _Handler(BaseHTTPRequestHandler):
    delay = 0.0
    seen: ClassVar[list[dict[str, Any]]] = []

    def log_message(self, *args: Any) -> None:  # silence
        pass

    def _send(self, body: str) -> None:
        data = body.encode()
        self.send_response(200)
        self.send_header("content-type", "application/json")
        self.send_header("x-request-id", "req_1")
        self.send_header("content-length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_POST(self) -> None:
        length = int(self.headers.get("content-length") or 0)
        body = self.rfile.read(length).decode()
        _Handler.seen.append({"path": self.path, "auth": self.headers.get("authorization"), "body": body})
        if self.path == "/api/auth/login":
            self._send(json.dumps({"status": "success", "responseData": {"accessToken": "tok_http", "expireAt": "2099-01-01T00:00:00.000+00:00"}}))
            return
        time.sleep(_Handler.delay)
        self._send('{"status":"success","responseData":{"id":"po_1","status":"PROCESSING"}}')

    def do_GET(self) -> None:
        _Handler.seen.append({"path": self.path, "auth": self.headers.get("authorization"), "body": ""})
        self._send('{"status":"success","responseCode":"00","responseData":{"id":"pw","balance":99999999999999999.99,"currency":"NGN"}}')


@pytest.fixture
def server() -> Iterator[str]:
    _Handler.seen = []
    _Handler.delay = 0.0
    srv = ThreadingHTTPServer(("127.0.0.1", 0), _Handler)
    t = threading.Thread(target=srv.serve_forever, daemon=True)
    t.start()
    try:
        yield f"http://127.0.0.1:{srv.server_address[1]}"
    finally:
        srv.shutdown()
        srv.server_close()


def test_real_http_login_and_money(server: str) -> None:
    with PayPetal(environment="sandbox", app_id=APP, secret_key=SECRET, base_url=server) as c:
        res = c.payouts.with_response.get_wallet()
    assert res.data.balance == Decimal("99999999999999999.99")
    assert res.status == 200 and res.headers["x-request-id"] == "req_1"
    login, call = _Handler.seen[0], _Handler.seen[1]
    assert login["auth"] is None
    assert json.loads(login["body"]) == paypetal._auth.login_payload(APP, SECRET)
    assert call["auth"] == "Bearer tok_http"


def test_real_http_timeout_is_outcome_unknown(server: str) -> None:
    _Handler.delay = 0.5
    with PayPetal(environment="sandbox", app_id=APP, secret_key=SECRET, base_url=server, timeout=0.1) as c, \
            pytest.raises(paypetal.ConnectionError) as ei:
        c.payouts.authorize("po_1", "123456")
    assert ei.value.outcome_unknown is True and ei.value.code == "timeout"


async def test_real_http_async(server: str) -> None:
    async with AsyncPayPetal(environment="sandbox", app_id=APP, secret_key=SECRET, base_url=server) as c:
        w = await c.payouts.get_wallet()
    assert w.balance == Decimal("99999999999999999.99")


def test_connection_refused_is_not_sent() -> None:
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        port = s.getsockname()[1]
    sleeps: list[float] = []
    c = PayPetal(environment="sandbox", app_id=APP, secret_key=SECRET, base_url=f"http://127.0.0.1:{port}",
                 _clock=Clock(sleep=sleeps.append))
    with pytest.raises(paypetal.ConnectionError) as ei:
        c.payouts.authorize("po_1", "123456")
    assert ei.value.outcome_unknown is False
    assert len(sleeps) == 2


async def test_async_list_is_awaitable_and_iterable() -> None:
    pages = {
        "1": [{"id": "po_3"}, {"id": "po_2"}],
        "2": [{"id": "po_2"}, {"id": "po_1"}],  # po_2 shifted onto page 2: must not be yielded twice
    }
    seen_pages: list[str] = []

    async def handler(r: httpx.Request) -> httpx.Response:
        if r.url.path == "/api/auth/login":
            return login_ok("t")
        p = r.url.params.get("page", "1")  # first request leaves page to the server default
        seen_pages.append(p)
        return ok({"content": pages[p], "totalElements": 4, "totalPages": 2, "pageNumber": int(p), "pageSize": 2})

    async with AsyncPayPetal(environment="sandbox", app_id=APP, secret_key=SECRET,
                             http_client=httpx.AsyncClient(transport=httpx.MockTransport(handler))) as c:
        first = await c.payouts.list(size=2)
        assert isinstance(first, paypetal.AsyncPage) and [p.id for p in first] == ["po_3", "po_2"]
        assert first.has_next_page()
        assert seen_pages == ["1"]
        ids = [p.id async for p in c.payouts.list(size=2)]
        assert ids == ["po_3", "po_2", "po_1"]
        ids2 = [p.id async for p in (await c.payouts.list(size=2)).auto_paging_iter()]
        assert ids2 == ids
        with pytest.raises(paypetal.ValidationError):
            c.payouts.list(size=0)  # validated when called, before any request
