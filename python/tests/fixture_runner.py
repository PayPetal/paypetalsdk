"""Runs the shared fixtures (tests/fixtures, synced from spec/fixtures) against the sync and async clients.

The mock is an ``httpx.MockTransport``, so the real httpx request path and exception classification are used.
"""

from __future__ import annotations

import asyncio
import base64
import json
import logging
import re
import threading
import time
from collections.abc import Callable
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime
from decimal import Decimal, InvalidOperation
from pathlib import Path
from typing import Any

import httpx

import paypetal
from paypetal import AsyncPage, AsyncPayPetal, Page, PayPetal
from paypetal._object import to_snake
from paypetal._requester import Clock

FIXTURES_DIR = Path(__file__).parent / "fixtures"
BASE = {"sandbox": "https://sandbox.paypetalhq.xyz", "production": "https://connect.paypetal.co"}
REF_RE = re.compile(r"^pp_sdk_[0-9a-f]{32}$")
ERROR_FIELDS = {"httpStatus": "http_status", "outcomeUnknown": "outcome_unknown", "retryAfter": "retry_after"}


def list_fixtures() -> list[Path]:
    return sorted(p for p in FIXTURES_DIR.rglob("*.json"))


def iso(ts: str) -> float:
    return datetime.fromisoformat(ts.replace("Z", "+00:00")).timestamp()


class Ctx:
    def __init__(self) -> None:
        self.captures: dict[str, Any] = {}
        self.failures: list[str] = []

    def fail(self, msg: str) -> None:
        self.failures.append(msg)


def _dec(s: str) -> Decimal | None:
    try:
        return Decimal(s)
    except InvalidOperation:
        return None


def match(expected: Any, actual: Any, path: str, ctx: Ctx, exact: bool = False) -> None:
    if isinstance(expected, str) and expected.startswith("$"):
        if expected == "$any":
            if actual is None:
                ctx.fail(f"{path}: expected a value")
            return
        if expected == "$absent":
            if actual is not None:
                ctx.fail(f"{path}: expected absent, got {actual!r}")
            return
        if expected == "$ref":
            if not isinstance(actual, str) or not REF_RE.match(actual):
                ctx.fail(f"{path}: expected generated reference, got {actual!r}")
            return
        if expected.startswith("$capture:"):
            ctx.captures[expected[9:]] = actual
            return
        if expected.startswith("$same:"):
            want = ctx.captures.get(expected[6:])
            if want is None or want != actual:
                ctx.fail(f"{path}: expected {want!r} ({expected}), got {actual!r}")
            return
    if isinstance(expected, dict) and "$decimal" in expected:
        if isinstance(actual, (float, bool)):
            ctx.fail(f"{path}: money must not be a float/bool (got {actual!r})")
            return
        want = _dec(str(expected["$decimal"]))
        got = actual if isinstance(actual, Decimal) else (Decimal(actual) if isinstance(actual, int) else None)
        if got is None or got != want:
            ctx.fail(f"{path}: expected decimal {expected['$decimal']}, got {actual!r}")
        return
    if isinstance(expected, list):
        if not isinstance(actual, list):
            ctx.fail(f"{path}: expected list, got {actual!r}")
            return
        if len(actual) != len(expected):
            ctx.fail(f"{path}: expected {len(expected)} items, got {len(actual)}")
            return
        for i, (e, a) in enumerate(zip(expected, actual, strict=True)):
            match(e, a, f"{path}[{i}]", ctx, exact)
        return
    if isinstance(expected, dict):
        if not hasattr(actual, "__getitem__") or isinstance(actual, (str, list)):
            ctx.fail(f"{path}: expected object, got {actual!r}")
            return
        keys = set(actual.keys()) if hasattr(actual, "keys") else set()
        for k, ev in expected.items():
            if ev == "$absent":
                if k in keys and actual[k] is not None:
                    ctx.fail(f"{path}.{k}: expected absent")
                continue
            if k not in keys:
                ctx.fail(f"{path}.{k}: missing")
                continue
            match(ev, actual[k], f"{path}.{k}", ctx, exact)
        if exact:
            for k in keys - set(expected):
                ctx.fail(f"{path}.{k}: unexpected key")
        return
    if isinstance(expected, bool) or isinstance(actual, bool):
        if expected is not actual:
            ctx.fail(f"{path}: expected {expected!r}, got {actual!r}")
        return
    if expected != actual:
        ctx.fail(f"{path}: expected {expected!r}, got {actual!r}")


# ------------------------------------------------------------------ mock server


class MockServer:
    def __init__(self, ctx: Ctx, base_url: str) -> None:
        self.ctx = ctx
        self.base_url = base_url
        self.exchanges: list[dict[str, Any]] = []
        self.urls: list[str] = []
        self.tokens: set[str] = set()
        self.lock = threading.Lock()
        self.sync_event = threading.Event()
        self.async_event: asyncio.Event | None = None

    def load(self, exchanges: list[dict[str, Any]] | None) -> None:
        self.exchanges = [{**e, "used": False} for e in (exchanges or [])]
        self.urls = []
        for e in self.exchanges:
            data = ((e.get("response") or {}).get("body") or {}).get("responseData")
            if isinstance(data, dict) and isinstance(data.get("accessToken"), str):
                self.tokens.add(data["accessToken"])

    def _match_request(self, request: httpx.Request) -> dict[str, Any] | None:
        url = str(request.url)
        self.urls.append(url)
        if not url.startswith(self.base_url + "/"):
            self.ctx.fail(f"request to unexpected host: {url}")
        path = request.url.raw_path.split(b"?")[0].decode()
        with self.lock:
            ex = next((e for e in self.exchanges if not e["used"] and e["request"]["method"] == request.method
                       and e["request"]["path"] == path), None)
            if ex is None:
                self.ctx.fail(f"unexpected request {request.method} {path}?{request.url.query.decode()}")
                return None
            ex["used"] = True
        r = ex["request"]
        label = f"{request.method} {path}"
        if "query" in r:
            match(r["query"], dict(request.url.params), f"{label} query", self.ctx, exact=True)
        headers = {k.lower(): v for k, v in request.headers.items()}
        for k, v in (r.get("headers") or {}).items():
            match(v, headers.get(k.lower()), f"{label} header {k}", self.ctx)
        for h in r.get("headersAbsent") or []:
            if h.lower() in headers:
                self.ctx.fail(f"{label}: header {h} must be absent")
        if "body" in r or "bodyContains" in r:
            try:
                body = json.loads(request.content) if request.content else None
            except ValueError:
                self.ctx.fail(f"{label}: body is not JSON")
                body = None
            if "body" in r:
                match(r["body"], body, f"{label} body", self.ctx, exact=True)
            if "bodyContains" in r:
                match(r["bodyContains"], body, f"{label} body", self.ctx)
        return ex

    @staticmethod
    def _respond(ex: dict[str, Any] | None, request: httpx.Request) -> httpx.Response:
        if ex is None:
            raise httpx.ConnectError("no exchange", request=request)
        resp = ex["response"]
        kind = resp.get("network")
        if kind == "timeout":
            raise httpx.ReadTimeout("mock timeout", request=request)
        if kind == "reset":
            raise httpx.RemoteProtocolError("mock reset", request=request)
        if kind == "not_sent":
            raise httpx.ConnectError("mock connection refused", request=request)
        text = resp["rawBody"] if "rawBody" in resp else json.dumps(resp.get("body"))
        headers = {k.lower(): str(v) for k, v in (resp.get("headers") or {}).items()}
        return httpx.Response(int(resp["status"]), headers=headers, content=text.encode())

    def sync_handler(self, request: httpx.Request) -> httpx.Response:
        ex = self._match_request(request)
        if ex is not None and ex["response"].get("awaitConcurrent"):
            self.sync_event.wait(2)
        return self._respond(ex, request)

    async def async_handler(self, request: httpx.Request) -> httpx.Response:
        ex = self._match_request(request)
        if ex is not None and ex["response"].get("awaitConcurrent") and self.async_event is not None:
            await asyncio.wait_for(self.async_event.wait(), 2)
        return self._respond(ex, request)

    def assert_all_used(self, where: str) -> None:
        for e in self.exchanges:
            if not e["used"]:
                self.ctx.fail(f"{where}: expected request {e['request']['method']} {e['request']['path']} was not made")


# ------------------------------------------------------------------ invocation


def _resolve(client: Any, call: str, raw: bool) -> Callable[..., Any]:
    res_name, method = call.split(".")
    resource = getattr(client, to_snake(res_name))
    if raw:
        resource = resource.with_response
    return getattr(resource, to_snake(method))  # type: ignore[no-any-return]


def _split_args(args: list[Any]) -> tuple[list[Any], dict[str, Any]]:
    positional: list[Any] = []
    kwargs: dict[str, Any] = {}
    for a in args:
        if isinstance(a, dict):
            kwargs.update({to_snake(k): v for k, v in a.items()})
        else:
            positional.append(a)
    return positional, kwargs


def page_view(p: Page[Any] | AsyncPage[Any]) -> dict[str, Any]:
    return {"data": p.data, "page": p.page, "size": p.size, "totalPages": p.total_pages,
            "totalElements": p.total_elements, "hasNextPage": p.has_next_page()}


def _shape(result: Any) -> Any:
    return page_view(result) if isinstance(result, (Page, AsyncPage)) else result


def run_call_sync(client: PayPetal, s: dict[str, Any]) -> dict[str, Any]:
    pos, kw = _split_args(s.get("args") or [])
    try:
        fn = _resolve(client, s["call"], bool(s.get("withResponse")))
        out = fn(*pos, **kw)
        if s.get("iterate"):
            return {"result": list(out.auto_paging_iter())}
        if s.get("withResponse"):
            return {"result": out.data, "response": {"status": out.status, "headers": dict(out.headers)}}
        return {"result": _shape(out)}
    except paypetal.PayPetalError as err:
        return {"error": err}
    except TypeError as err:
        return {"type_error": err}


async def run_call_async(client: AsyncPayPetal, s: dict[str, Any]) -> dict[str, Any]:
    pos, kw = _split_args(s.get("args") or [])
    try:
        fn = _resolve(client, s["call"], bool(s.get("withResponse")))
        out = await fn(*pos, **kw)
        if s.get("iterate"):
            return {"result": [x async for x in out.auto_paging_iter()]}
        if s.get("withResponse"):
            return {"result": out.data, "response": {"status": out.status, "headers": dict(out.headers)}}
        return {"result": _shape(out)}
    except paypetal.PayPetalError as err:
        return {"error": err}
    except TypeError as err:
        return {"type_error": err}


def check_outcome(out: dict[str, Any], expect: dict[str, Any], where: str, ctx: Ctx) -> None:
    if "type_error" in out:
        if not expect.get("staticRejectionAllowed"):
            ctx.fail(f"{where}: unexpected TypeError: {out['type_error']}")
        return
    if "error" in expect:
        err = out.get("error")
        if err is None:
            ctx.fail(f"{where}: expected {expect['error']}, but the call succeeded with {out.get('result')!r}")
            return
        want = dict(expect["error"])
        cls = want.pop("class", None)
        if cls is not None and type(err).__name__ != cls:
            ctx.fail(f"{where}: expected {cls}, got {type(err).__name__}: {err}")
        for secret in want.pop("messageNotContains", []):
            if secret in str(err) or secret in repr(err) or secret in repr(err.raw):
                ctx.fail(f"{where}: error exposes {secret[:6]}...")
        actual = {k: getattr(err, ERROR_FIELDS.get(k, k)) for k in want}
        match(want, actual, f"{where} error", ctx)
        return
    if out.get("error") is not None:
        err = out["error"]
        ctx.fail(f"{where}: unexpected {type(err).__name__}: {err}")
        return
    if "result" in expect:
        match(expect["result"], out.get("result"), f"{where} result", ctx)
    if "response" in expect:
        match(expect["response"], out.get("response"), f"{where} response", ctx)


def check_sleeps(sleeps: list[float], expect: dict[str, Any], where: str, ctx: Ctx) -> None:
    ms = [round(s * 1000) for s in sleeps]
    if "sleepsMs" in expect and expect["sleepsMs"] != ms:
        ctx.fail(f"{where}: expected sleeps {expect['sleepsMs']}, got {ms}")
    if "sleepsCount" in expect and len(ms) != expect["sleepsCount"]:
        ctx.fail(f"{where}: expected {expect['sleepsCount']} sleeps, got {len(ms)}")
    cap = expect.get("maxSleepMs", 60_000)
    for m in ms:
        if m < 0 or m > cap:
            ctx.fail(f"{where}: sleep {m}ms outside [0, {cap}]")


class _LogCapture(logging.Handler):
    def __init__(self) -> None:
        super().__init__(logging.DEBUG)
        self.lines: list[str] = []

    def emit(self, record: logging.LogRecord) -> None:
        self.lines.append(self.format(record))


def run_api_fixture(fx: dict[str, Any], mode: str) -> list[str]:
    import os

    for k in [k for k in os.environ if k.startswith("PAYPETAL_")]:
        del os.environ[k]
    ctx = Ctx()
    config = fx.get("config") or {}
    env = config.get("environment")
    base_url = config.get("baseUrl") or BASE.get(env or "", "https://invalid.example")
    clock = [iso(config.get("now", "2027-01-01T00:00:00Z"))]
    sleeps: list[float] = []

    def sleep(s: float) -> None:
        sleeps.append(s)
        clock[0] += s

    async def async_sleep(s: float) -> None:
        sleeps.append(s)
        clock[0] += s

    server = MockServer(ctx, base_url)
    capture = _LogCapture()
    log = logging.getLogger("paypetal")
    log.addHandler(capture)
    old_level = log.level
    log.setLevel(logging.DEBUG)

    opts: dict[str, Any] = {"_clock": Clock(now=lambda: clock[0], sleep=sleep, async_sleep=async_sleep, random=lambda: 0.5)}
    for src, dst in (("environment", "environment"), ("appId", "app_id"), ("secretKey", "secret_key"), ("baseUrl", "base_url"),
                     ("maxRetries", "max_retries"), ("maxRetryAfter", "max_retry_after")):
        if src in config:
            opts[dst] = config[src]
    if "timeoutMs" in config:
        opts["timeout"] = config["timeoutMs"] / 1000

    secrets: list[str] = []
    if isinstance(config.get("secretKey"), str):
        secrets.append(config["secretKey"])
        if isinstance(config.get("appId"), str):
            secrets.append(base64.b64encode(f"{config['secretKey']}:{config['appId']}".encode()).decode())
    errors: list[BaseException] = []

    loop = asyncio.new_event_loop() if mode == "async" else None

    def make_client() -> Any:
        if mode == "async":
            return AsyncPayPetal(**opts, http_client=httpx.AsyncClient(transport=httpx.MockTransport(server.async_handler)))
        return PayPetal(**opts, http_client=httpx.Client(transport=httpx.MockTransport(server.sync_handler)))

    client: Any = None
    try:
        for i, s in enumerate(fx.get("steps") or []):
            where = f"[{mode}] step {i + 1}"
            if s.get("construct"):
                try:
                    make_client()
                    ctx.fail(f"{where}: construction should have failed")
                except paypetal.PayPetalError as err:
                    errors.append(err)
                    check_outcome({"error": err}, s["expect"], where, ctx)
                continue
            if client is None:
                try:
                    client = make_client()
                except paypetal.PayPetalError as err:
                    ctx.fail(f"{where}: construction failed: {err}")
                    break
            if "advanceSeconds" in s and "call" not in s and "concurrent" not in s:
                clock[0] += s["advanceSeconds"]
                continue
            if s.get("inspectClient"):
                forms = [str(client), repr(client), repr(vars(client))]
                for bad in s["expect"]["notContains"]:
                    if any(bad in f for f in forms):
                        ctx.fail(f"{where}: client form exposes a secret")
                continue
            server.load(s.get("exchanges"))
            sleeps.clear()
            expect = s.get("expect") or {}
            if "concurrent" in s:
                outs = _run_concurrent(client, s["concurrent"], server, mode, loop)
                for j, o in enumerate(outs):
                    if o.get("error") is not None:
                        errors.append(o["error"])
                    check_outcome(o, s["concurrent"][j]["expect"], f"{where}.{j + 1}", ctx)
            else:
                for a in s.get("args") or []:
                    if isinstance(a, str) and re.fullmatch(r"\d{6}", a) and re.search("authorize|release", s["call"], re.I):
                        secrets.append(a)
                if mode == "async":
                    assert loop is not None
                    out = loop.run_until_complete(run_call_async(client, s))
                else:
                    out = run_call_sync(client, s)
                if out.get("error") is not None:
                    errors.append(out["error"])
                check_outcome(out, expect, where, ctx)
                check_sleeps(sleeps, expect, where, ctx)
                if "captured" in expect:
                    match(expect["captured"], ctx.captures, f"{where} captured", ctx)
                if isinstance(expect.get("baseUrl"), str):
                    for u in server.urls:
                        if not u.startswith(expect["baseUrl"] + "/"):
                            ctx.fail(f"{where}: request went to {u}")
            server.assert_all_used(where)
    finally:
        log.removeHandler(capture)
        log.setLevel(old_level)
        if loop is not None:
            loop.close()

    sources = ["\n".join(capture.lines)]
    for e in errors:
        sources += [str(e), repr(e), repr(getattr(e, "raw", None)), repr(vars(e)), repr(e.__context__), repr(e.__cause__)]
    if client is not None:
        sources += [str(client), repr(client), repr(vars(client))]
    secrets += list(server.tokens)
    for secret in secrets:
        if any(secret in src for src in sources):
            ctx.fail(f"secret leak: {secret[:6]}... found in logs/errors/client")
    return ctx.failures


def _run_concurrent(client: Any, calls: list[dict[str, Any]], server: MockServer, mode: str,
                    loop: asyncio.AbstractEventLoop | None) -> list[dict[str, Any]]:
    if mode == "async":
        assert loop is not None

        async def go() -> list[dict[str, Any]]:
            server.async_event = asyncio.Event()
            tasks = [asyncio.ensure_future(run_call_async(client, c)) for c in calls]
            await asyncio.sleep(0.01)
            server.async_event.set()
            return list(await asyncio.gather(*tasks))

        return loop.run_until_complete(go())
    server.sync_event.clear()
    with ThreadPoolExecutor(max_workers=len(calls)) as pool:
        futures = [pool.submit(run_call_sync, client, c) for c in calls]
        time.sleep(0.05)
        server.sync_event.set()
        return [f.result() for f in futures]


def run_webhook_fixture(fx: dict[str, Any]) -> list[str]:
    ctx = Ctx()
    for c in fx.get("cases") or []:
        where = c["name"]
        raw = c["rawBody"].encode("utf-8")
        expect = c["expect"]
        options = c.get("options") or {}
        kwargs: dict[str, Any] = {}
        if "toleranceSeconds" in options:
            kwargs["tolerance_seconds"] = options["toleranceSeconds"]
        if "now" in options:
            fixed = iso(options["now"])
            kwargs["now"] = lambda fixed=fixed: fixed
        if "verifySignature" in expect:
            got = paypetal.verify_signature(raw, c["signature"], c["secrets"])
            if got is not expect["verifySignature"]:
                ctx.fail(f"{where}: verify_signature returned {got}")
        try:
            ev = paypetal.construct_event(raw, c["signature"], c["secrets"], **kwargs)
        except paypetal.SignatureVerificationError as err:
            if "error" not in expect:
                ctx.fail(f"{where}: unexpected {type(err).__name__}: {err}")
                continue
            want = dict(expect["error"])
            cls = want.pop("class", None)
            if cls and type(err).__name__ != cls:
                ctx.fail(f"{where}: expected {cls}, got {type(err).__name__}")
            match(want, {k: getattr(err, k) for k in want}, f"{where} error", ctx)
            for s in c["secrets"]:
                if s in repr(err) or s in str(err):
                    ctx.fail(f"{where}: error exposes the secret")
            continue
        if "error" in expect:
            ctx.fail(f"{where}: expected {expect['error']}, got event {ev.type}")
            continue
        if "type" in expect and ev.type != expect["type"]:
            ctx.fail(f"{where}: type {ev.type}")
        if "eventName" in expect and (ev.type != "unknown" or ev.event_name != expect["eventName"]):
            ctx.fail(f"{where}: event_name {ev.event_name}")
        if "dedupeKey" in expect and paypetal.dedupe_key(ev) != expect["dedupeKey"]:
            ctx.fail(f"{where}: dedupe_key {paypetal.dedupe_key(ev)}")
        if "data" in expect:
            match(expect["data"], ev.data, f"{where} data", ctx)
    return ctx.failures
