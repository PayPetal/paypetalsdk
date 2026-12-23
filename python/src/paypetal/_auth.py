"""Access-token caching with a single shared login."""

from __future__ import annotations

import asyncio
import base64
import hashlib
import inspect
import threading
from collections.abc import Awaitable, Callable
from dataclasses import dataclass
from datetime import datetime
from typing import Any, Protocol, runtime_checkable

RENEW_BEFORE_S = 3600.0
MAX_TOKEN_LIFETIME_S = 7 * 24 * 3600.0


@dataclass(frozen=True)
class StoredToken:
    access_token: str
    expires_at: float
    """Epoch seconds after which the token must not be used."""

    def __repr__(self) -> str:
        return f"StoredToken(access_token='[REDACTED]', expires_at={self.expires_at!r})"


@runtime_checkable
class TokenStore(Protocol):
    """Where access tokens are cached. Methods may be sync or ``async``.

    Keys never contain your secret key. Use a shared store (LyteCache, a database) when many processes share one
    app id, so they do not each log in.
    """

    def get(self, key: str) -> StoredToken | Awaitable[StoredToken | None] | None: ...

    def set(self, key: str, token: StoredToken, ttl_seconds: int) -> Awaitable[None] | None: ...

    def delete(self, key: str) -> Awaitable[None] | None: ...


class MemoryTokenStore:
    """In-process token store (the default). Thread-safe."""

    def __init__(self) -> None:
        self._data: dict[str, StoredToken] = {}
        self._lock = threading.Lock()

    def get(self, key: str) -> StoredToken | None:
        with self._lock:
            return self._data.get(key)

    def set(self, key: str, token: StoredToken, ttl_seconds: int) -> None:
        with self._lock:
            self._data[key] = token

    def delete(self, key: str) -> None:
        with self._lock:
            self._data.pop(key, None)


def token_store_key(environment: str, base_url: str, app_id: str) -> str:
    """``paypetal:token:v1:{environment}:{hash12(base_url)}:{app_id}``."""
    h = hashlib.sha256(base_url.encode()).hexdigest()[:12]
    return f"paypetal:token:v1:{environment}:{h}:{app_id}"


def login_payload(app_id: str, secret_key: str) -> dict[str, str]:
    """``base64("secretKey:appId")``, standard alphabet, padded, no line breaks."""
    return {"base64Hashed": base64.b64encode(f"{secret_key}:{app_id}".encode()).decode("ascii")}


def parse_expire_at(value: Any) -> float | None:
    if not isinstance(value, str) or len(value) < 16:
        return None
    text = value.strip()
    if text.endswith("Z"):
        text = text[:-1] + "+00:00"
    try:
        dt = datetime.fromisoformat(text)
    except ValueError:
        return None
    if dt.tzinfo is None:
        return None
    return dt.timestamp()


def _resolve_expiry(started: float, expire_at: Any) -> float:
    parsed = parse_expire_at(expire_at)
    if parsed is None:
        # Unreadable expiry: usable for this call, renewed on the next.
        return started + RENEW_BEFORE_S + 60
    return min(parsed, started + MAX_TOKEN_LIFETIME_S)


LoginResult = tuple[str, Any]  # (access_token, expireAt)


class _Base:
    def __init__(self, store: Any, key: str, now: Callable[[], float]) -> None:
        self._store = store
        self._key = key
        self._now = now
        self._memo: StoredToken | None = None

    def _usable(self, t: object) -> bool:
        return (
            isinstance(t, StoredToken)
            and bool(t.access_token)
            and self._now() < t.expires_at - RENEW_BEFORE_S
        )


class TokenManager(_Base):
    """Thread-safe single-flight token cache for the sync client."""

    def __init__(self, store: Any, key: str, now: Callable[[], float], login: Callable[[], LoginResult]) -> None:
        super().__init__(store, key, now)
        self._login = login
        self._lock = threading.Lock()

    def _store_call(self, name: str, *args: Any) -> Any:
        result = getattr(self._store, name)(*args)
        if inspect.isawaitable(result):
            raise TypeError("This token store is async; use AsyncPayPetal with it.")
        return result

    def get_token(self) -> StoredToken:
        memo = self._memo
        if memo is not None and self._usable(memo):
            return memo
        with self._lock:
            memo = self._memo
            if memo is not None and self._usable(memo):
                return memo
            cached = self._store_call("get", self._key)
            if self._usable(cached):
                self._memo = cached
                return cached  # type: ignore[no-any-return]
            started = self._now()
            access_token, expire_at = self._login()
            token = StoredToken(access_token, _resolve_expiry(started, expire_at))
            ttl = int(token.expires_at - RENEW_BEFORE_S - self._now())
            if ttl > 0:
                self._store_call("set", self._key, token, ttl)
            self._memo = token
            return token

    def invalidate(self, failed: StoredToken) -> None:
        with self._lock:
            if self._memo is not None and self._memo.access_token != failed.access_token:
                return
            self._memo = None
            cached = self._store_call("get", self._key)
            if cached is None or getattr(cached, "access_token", None) == failed.access_token:
                self._store_call("delete", self._key)


class AsyncTokenManager(_Base):
    """Single-flight token cache for the async client (one login per event loop at a time)."""

    def __init__(
        self, store: Any, key: str, now: Callable[[], float], login: Callable[[], Awaitable[LoginResult]]
    ) -> None:
        super().__init__(store, key, now)
        self._login = login
        self._locks: dict[int, asyncio.Lock] = {}

    def _lock(self) -> asyncio.Lock:
        loop_id = id(asyncio.get_running_loop())
        lock = self._locks.get(loop_id)
        if lock is None:
            lock = self._locks[loop_id] = asyncio.Lock()
        return lock

    async def _store_call(self, name: str, *args: Any) -> Any:
        result = getattr(self._store, name)(*args)
        if inspect.isawaitable(result):
            result = await result
        return result

    async def get_token(self) -> StoredToken:
        memo = self._memo
        if memo is not None and self._usable(memo):
            return memo
        async with self._lock():
            memo = self._memo
            if memo is not None and self._usable(memo):
                return memo
            cached = await self._store_call("get", self._key)
            if self._usable(cached):
                self._memo = cached
                return cached  # type: ignore[no-any-return]
            started = self._now()
            access_token, expire_at = await self._login()
            token = StoredToken(access_token, _resolve_expiry(started, expire_at))
            ttl = int(token.expires_at - RENEW_BEFORE_S - self._now())
            if ttl > 0:
                await self._store_call("set", self._key, token, ttl)
            self._memo = token
            return token

    async def invalidate(self, failed: StoredToken) -> None:
        async with self._lock():
            if self._memo is not None and self._memo.access_token != failed.access_token:
                return
            self._memo = None
            cached = await self._store_call("get", self._key)
            if cached is None or getattr(cached, "access_token", None) == failed.access_token:
                await self._store_call("delete", self._key)
