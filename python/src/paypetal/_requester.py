"""The request engine: authentication, retries and error mapping, for the sync and async clients."""

from __future__ import annotations

import asyncio
import email.utils
import logging
import time
from collections.abc import Callable, Mapping, Sequence
from dataclasses import dataclass, field
from typing import Any, Generic, Literal, TypeVar

import httpx

from ._auth import AsyncTokenManager, StoredToken, TokenManager
from ._errors import (
    AuthenticationError,
    ConnectionError,
    PayPetalError,
    RateLimitError,
    ServerError,
    error_class_for,
)
from ._json import dump_json, normalize_metadata, parse_json

logger = logging.getLogger("paypetal")

T = TypeVar("T")

RetryPolicy = Literal["read", "idempotent", "unsafe"]
"""How a call may be retried after a timeout, a reset or a 5xx.

- ``read``: no side effects; always retried.
- ``idempotent``: the server deduplicates on the pinned reference; retried.
- ``unsafe``: never retried; the error is flagged ``outcome_unknown``.

Whatever the policy, 429s (after Retry-After), requests that provably never reached the server and one 401
after re-login are retried: none of them can have taken effect.
"""

FailureKind = Literal["not_sent", "timeout", "reset"]

BACKOFF_BASE_S = 0.5
BACKOFF_CAP_S = 8.0
LOGIN_PATH = "/api/auth/login"


@dataclass
class RequestSpec:
    method: Literal["GET", "POST", "PUT", "DELETE"]
    path: str
    policy: RetryPolicy
    query: Mapping[str, Any] | None = None
    body: Any = None
    reference: str | None = None
    outcome_unknown_codes: Sequence[str] = ()
    outcome_unknown_on_5xx: bool = False
    check_hint: str | None = None
    no_auth: bool = False


@dataclass(frozen=True)
class ApiResponse(Generic[T]):
    """A result together with its HTTP response metadata."""

    data: T
    status: int
    headers: Mapping[str, str]
    response_code: str | None = None
    message: str | None = None


@dataclass
class Clock:
    now: Callable[[], float] = time.time
    sleep: Callable[[float], None] = time.sleep
    async_sleep: Callable[[float], Any] = asyncio.sleep
    random: Callable[[], float] = field(default_factory=lambda: __import__("random").random)


@dataclass
class EngineConfig:
    base_url: str
    timeout: float
    max_retries: int
    max_retry_after: float
    user_agent: str
    clock: Clock
    secrets: Callable[[], Sequence[str | None]]


# ------------------------------------------------------------------ shared helpers


def classify(exc: BaseException) -> FailureKind:
    """Maps an httpx exception to whether the request may have reached the server."""
    if isinstance(exc, (httpx.ConnectError, httpx.ConnectTimeout, httpx.PoolTimeout, httpx.UnsupportedProtocol)):
        return "not_sent"
    if isinstance(exc, httpx.TimeoutException):
        return "timeout"
    return "reset"


def parse_retry_after(value: str | None, now: float | None = None) -> int | None:
    if value is None:
        return None
    v = value.strip()
    if v.isdigit():
        return int(v)
    try:
        dt = email.utils.parsedate_to_datetime(v)
    except (TypeError, ValueError):
        return None
    current = time.time() if now is None else now
    return max(0, int(-(-(dt.timestamp() - current) // 1)))


def scrub(text: str, secrets: Sequence[str | None]) -> str:
    for s in secrets:
        if s and len(s) >= 4:
            text = text.replace(s, "[REDACTED]")
    return text


def scrub_deep(value: Any, secrets: Sequence[str | None]) -> Any:
    if isinstance(value, str):
        return scrub(value, secrets)
    if isinstance(value, list):
        return [scrub_deep(v, secrets) for v in value]  # pyright: ignore[reportUnknownVariableType]
    if isinstance(value, dict):
        return {k: scrub_deep(v, secrets) for k, v in value.items()}  # pyright: ignore[reportUnknownVariableType]
    return value


@dataclass
class _Parsed:
    ok: bool
    value: Any = None


def _parse_body(text: str) -> _Parsed:
    if not text:
        return _Parsed(False)
    try:
        v = parse_json(text)
    except ValueError:
        return _Parsed(False)
    return _Parsed(isinstance(v, (dict, list)), v)


class _Engine:
    """Logic shared by the sync and async request loops. Holds no I/O."""

    def __init__(self, cfg: EngineConfig) -> None:
        self.cfg = cfg

    def backoff(self, retry_index: int) -> float:
        ceiling = min(BACKOFF_CAP_S, BACKOFF_BASE_S * (2**retry_index))
        return self.cfg.clock.random() * ceiling

    def url(self, spec: RequestSpec) -> str:
        return self.cfg.base_url + spec.path

    def params(self, spec: RequestSpec) -> dict[str, str] | None:
        if not spec.query:
            return None
        return {k: str(v) for k, v in spec.query.items() if v is not None} or None

    def headers(self, token: StoredToken | None, has_body: bool) -> dict[str, str]:
        h = {"accept": "application/json", "user-agent": self.cfg.user_agent}
        if has_body:
            h["content-type"] = "application/json"
        if token is not None:
            h["authorization"] = f"Bearer {token.access_token}"
        return h

    def log(self, event: str, spec: RequestSpec, **fields: Any) -> None:
        if logger.isEnabledFor(logging.DEBUG):
            extra = " ".join(f"{k}={v}" for k, v in fields.items())
            logger.debug("paypetal %s %s %s %s", event, spec.method, spec.path, extra)

    def success(self, spec: RequestSpec, res: httpx.Response, text: str) -> ApiResponse[Any] | None:
        if not (200 <= res.status_code < 300):
            return None
        parsed = _parse_body(text)
        env = parsed.value if parsed.ok and isinstance(parsed.value, dict) else None
        if env is None or env.get("status") != "success":  # pyright: ignore[reportUnknownMemberType]
            return None
        rc = env.get("responseCode")  # pyright: ignore[reportUnknownMemberType, reportUnknownVariableType]
        msg = env.get("message")  # pyright: ignore[reportUnknownMemberType, reportUnknownVariableType]
        return ApiResponse(
            data=normalize_metadata(env.get("responseData")),  # pyright: ignore[reportUnknownMemberType]
            status=res.status_code,
            headers={k.lower(): v for k, v in res.headers.items()},
            response_code=rc if isinstance(rc, str) else None,
            message=msg if isinstance(msg, str) else None,
        )

    def _outcome_message(self, base: str, spec: RequestSpec) -> str:
        hint = f" Check its state with {spec.check_hint} before retrying." if spec.check_hint else (
            " Check its state before retrying."
        )
        return f"{base} The request may have succeeded.{hint}"

    def connection_error(self, spec: RequestSpec, kind: FailureKind, outcome_unknown: bool) -> ConnectionError:
        base = {
            "not_sent": "Could not connect to PayPetal (the request was not sent).",
            "timeout": "Timed out waiting for PayPetal to respond.",
            "reset": "The connection to PayPetal failed before a response was received.",
        }[kind]
        message = self._outcome_message(base, spec) if outcome_unknown else base
        return ConnectionError(
            scrub(message, self.cfg.secrets()),
            code={"timeout": "timeout", "not_sent": "connection_failed", "reset": "connection_reset"}[kind],
            reference=spec.reference,
            outcome_unknown=outcome_unknown,
        )

    def api_error(self, spec: RequestSpec, res: httpx.Response, text: str, ambiguous: bool) -> PayPetalError:
        secrets = self.cfg.secrets()
        parsed = _parse_body(text)
        env: dict[str, Any] | None = parsed.value if parsed.ok and isinstance(parsed.value, dict) else None
        data_raw = env.get("responseData") if env else None
        data: dict[str, Any] | None = data_raw if isinstance(data_raw, dict) else None  # pyright: ignore[reportUnknownVariableType]
        err_type = data.get("type") if data and isinstance(data.get("type"), str) else None
        code = data.get("code") if data and isinstance(data.get("code"), str) else (None if parsed.ok else "non_json_response")
        param = data.get("param") if data and isinstance(data.get("param"), str) else None
        status = res.status_code
        if data and isinstance(data.get("message"), str):
            message = str(data["message"])
        elif env and isinstance(env.get("message"), str):
            message = str(env["message"])
        elif parsed.ok:
            message = f"PayPetal returned HTTP {status}."
        else:
            message = f"PayPetal returned HTTP {status} with a non-JSON body."

        special = (code is not None and code in spec.outcome_unknown_codes) or (spec.outcome_unknown_on_5xx and status >= 500)
        outcome_unknown = spec.method != "GET" and (ambiguous or special)
        if outcome_unknown:
            message = self._outcome_message(message, spec)

        cls = error_class_for(err_type, status)
        if spec.no_auth and spec.path == LOGIN_PATH and status != 429 and status < 500:
            cls = AuthenticationError
        if not parsed.ok and status < 500 and status not in (429, 401, 404):
            cls = ServerError

        headers = {k.lower(): v for k, v in res.headers.items()}
        kwargs: dict[str, Any] = {
            "http_status": status,
            "type": err_type,
            "code": code,
            "param": param,
            "reference": spec.reference,
            "outcome_unknown": outcome_unknown,
            "headers": headers,
            "raw": scrub_deep(data, secrets) if parsed.ok else scrub(text[:500], secrets),
        }
        if cls is RateLimitError:
            return RateLimitError(scrub(message, secrets), retry_after=parse_retry_after(headers.get("retry-after")),
                                  **kwargs)
        return cls(scrub(message, secrets), **kwargs)

    @staticmethod
    def with_reference(err: PayPetalError, reference: str | None) -> PayPetalError:
        if reference is None or err.reference == reference:
            return err
        err.reference = reference
        err.outcome_unknown = False
        return err


# ------------------------------------------------------------------ sync


class SyncRequester:
    def __init__(self, cfg: EngineConfig, http: httpx.Client, tokens: TokenManager | None) -> None:
        self.e = _Engine(cfg)
        self.http = http
        self.tokens = tokens

    def request(self, spec: RequestSpec) -> ApiResponse[Any]:
        e, cfg = self.e, self.e.cfg
        body = None if spec.body is None else dump_json(spec.body)
        retries = 0
        reauthed = False
        while True:
            token: StoredToken | None = None
            if not spec.no_auth:
                assert self.tokens is not None
                try:
                    token = self.tokens.get_token()
                except PayPetalError as err:
                    login_error: PayPetalError | None = err
                else:
                    login_error = None
                if login_error is not None:
                    raise e.with_reference(login_error, spec.reference)
            failure: FailureKind = "reset"
            res: httpx.Response | None = None
            text = ""
            try:
                got = self.http.request(
                    spec.method,
                    e.url(spec),
                    params=e.params(spec),
                    content=body,
                    headers=e.headers(token, body is not None),
                    timeout=cfg.timeout,
                    follow_redirects=False,
                )
                text = got.text
                res = got  # only once the body has been read
            except httpx.HTTPError as exc:
                failure = classify(exc)
            # Handled outside the except block so SDK errors never chain to the httpx exception
            # (whose request carries the Authorization header).
            if res is None:
                may_have_run = failure != "not_sent"
                if (not may_have_run or spec.policy != "unsafe") and retries < cfg.max_retries:
                    delay = e.backoff(retries)
                    e.log("retry", spec, attempt=retries + 1, delay=round(delay, 3), reason=failure)
                    retries += 1
                    cfg.clock.sleep(delay)
                    continue
                raise e.connection_error(spec, failure, may_have_run and spec.policy != "read")
            e.log("response", spec, status=res.status_code)

            if res.status_code == 401 and not spec.no_auth and token is not None and not reauthed:
                reauthed = True
                assert self.tokens is not None
                self.tokens.invalidate(token)
                e.log("relogin", spec)
                continue

            if res.status_code == 429:
                ra = parse_retry_after(res.headers.get("retry-after"), cfg.clock.now())
                if retries < cfg.max_retries and (ra is None or ra <= cfg.max_retry_after):
                    delay = float(ra) if ra is not None else e.backoff(retries)
                    e.log("retry", spec, attempt=retries + 1, delay=delay, reason="rate_limited")
                    retries += 1
                    cfg.clock.sleep(delay)
                    continue
                raise e.api_error(spec, res, text, False)

            ok = e.success(spec, res, text)
            if ok is not None:
                return ok
            gateway_or_server = res.status_code >= 500 or 200 <= res.status_code < 300
            if gateway_or_server and spec.policy != "unsafe" and retries < cfg.max_retries and res.status_code != 501:
                delay = e.backoff(retries)
                e.log("retry", spec, attempt=retries + 1, delay=round(delay, 3), reason=f"http_{res.status_code}")
                retries += 1
                cfg.clock.sleep(delay)
                continue
            raise e.api_error(spec, res, text, gateway_or_server and spec.policy != "read")


# ------------------------------------------------------------------ async


class AsyncRequester:
    def __init__(self, cfg: EngineConfig, http: httpx.AsyncClient, tokens: AsyncTokenManager | None) -> None:
        self.e = _Engine(cfg)
        self.http = http
        self.tokens = tokens

    async def request(self, spec: RequestSpec) -> ApiResponse[Any]:
        e, cfg = self.e, self.e.cfg
        body = None if spec.body is None else dump_json(spec.body)
        retries = 0
        reauthed = False
        while True:
            token: StoredToken | None = None
            if not spec.no_auth:
                assert self.tokens is not None
                try:
                    token = await self.tokens.get_token()
                except PayPetalError as err:
                    login_error: PayPetalError | None = err
                else:
                    login_error = None
                if login_error is not None:
                    raise e.with_reference(login_error, spec.reference)
            failure: FailureKind = "reset"
            res: httpx.Response | None = None
            text = ""
            try:
                got = await self.http.request(
                    spec.method,
                    e.url(spec),
                    params=e.params(spec),
                    content=body,
                    headers=e.headers(token, body is not None),
                    timeout=cfg.timeout,
                    follow_redirects=False,
                )
                text = got.text
                res = got  # only once the body has been read
            except httpx.HTTPError as exc:
                failure = classify(exc)
            # Handled outside the except block so SDK errors never chain to the httpx exception
            # (whose request carries the Authorization header).
            if res is None:
                may_have_run = failure != "not_sent"
                if (not may_have_run or spec.policy != "unsafe") and retries < cfg.max_retries:
                    delay = e.backoff(retries)
                    e.log("retry", spec, attempt=retries + 1, delay=round(delay, 3), reason=failure)
                    retries += 1
                    await cfg.clock.async_sleep(delay)
                    continue
                raise e.connection_error(spec, failure, may_have_run and spec.policy != "read")
            e.log("response", spec, status=res.status_code)

            if res.status_code == 401 and not spec.no_auth and token is not None and not reauthed:
                reauthed = True
                assert self.tokens is not None
                await self.tokens.invalidate(token)
                e.log("relogin", spec)
                continue

            if res.status_code == 429:
                ra = parse_retry_after(res.headers.get("retry-after"), cfg.clock.now())
                if retries < cfg.max_retries and (ra is None or ra <= cfg.max_retry_after):
                    delay = float(ra) if ra is not None else e.backoff(retries)
                    e.log("retry", spec, attempt=retries + 1, delay=delay, reason="rate_limited")
                    retries += 1
                    await cfg.clock.async_sleep(delay)
                    continue
                raise e.api_error(spec, res, text, False)

            ok = e.success(spec, res, text)
            if ok is not None:
                return ok
            gateway_or_server = res.status_code >= 500 or 200 <= res.status_code < 300
            if gateway_or_server and spec.policy != "unsafe" and retries < cfg.max_retries and res.status_code != 501:
                delay = e.backoff(retries)
                e.log("retry", spec, attempt=retries + 1, delay=round(delay, 3), reason=f"http_{res.status_code}")
                retries += 1
                await cfg.clock.async_sleep(delay)
                continue
            raise e.api_error(spec, res, text, gateway_or_server and spec.policy != "read")
