"""The PayPetal sync and async clients."""

from __future__ import annotations

import os
import platform
from collections.abc import Callable
from typing import Any, Literal
from urllib.parse import urlparse

import httpx

from ._auth import AsyncTokenManager, MemoryTokenStore, TokenManager, TokenStore, login_payload, token_store_key
from ._errors import AuthenticationError, ValidationError
from ._requester import AsyncRequester, Clock, EngineConfig, RequestSpec, SyncRequester
from ._version import VERSION
from .resources import (
    AsyncBanks,
    AsyncCollections,
    AsyncCustomers,
    AsyncPayments,
    AsyncPayoutAccounts,
    AsyncPayouts,
    AsyncSubWallets,
    AsyncTransactions,
    AsyncTrustCore,
    AsyncTrustVault,
    Banks,
    Collections,
    Customers,
    Payments,
    PayoutAccounts,
    Payouts,
    SubWallets,
    Transactions,
    TrustCore,
    TrustVault,
)
from .webhooks import Webhooks

Environment = Literal["sandbox", "production"]

BASE_URLS: dict[str, str] = {
    "sandbox": "https://sandbox.paypetalhq.xyz",
    "production": "https://connect.paypetal.co",
}

_LOCAL_HOSTS = {"localhost", "127.0.0.1", "::1"}


def _env(name: str) -> str | None:
    value = os.environ.get(name)
    return value.strip() if value and value.strip() else None


def _config_error(message: str, param: str) -> ValidationError:
    return ValidationError(message, type="validation_error", code="invalid_configuration", param=param)


class _Settings:
    """Validated configuration shared by both clients. Holds the credentials privately."""

    def __init__(
        self,
        *,
        environment: str | None,
        app_id: str | None,
        secret_key: str | None,
        webhook_secret: str | None,
        base_url: str | None,
        timeout: float,
        max_retries: int,
        max_retry_after: float,
        user_agent_suffix: str | None,
        clock: Clock | None,
    ) -> None:
        env = environment or _env("PAYPETAL_ENVIRONMENT")
        if env not in BASE_URLS:
            raise _config_error(
                "environment is required: pass environment='sandbox' or 'production' (or set PAYPETAL_ENVIRONMENT).",
                "environment",
            )
        self.environment: str = env
        url = (base_url or BASE_URLS[env]).rstrip("/")
        parsed = urlparse(url)
        if not parsed.scheme or not parsed.netloc:
            raise _config_error("base_url must be an absolute URL.", "baseUrl")
        if parsed.scheme != "https" and not (parsed.scheme == "http" and parsed.hostname in _LOCAL_HOSTS):
            raise _config_error("base_url must use https (http is allowed only for localhost).", "baseUrl")
        if parsed.username or parsed.password or parsed.query or parsed.fragment:
            raise _config_error("base_url must not contain credentials, a query string or a fragment.", "baseUrl")
        self.base_url = url
        self.app_id: str | None = app_id if app_id is not None else _env("PAYPETAL_APP_ID")
        self.__secret_key: str | None = secret_key if secret_key is not None else _env("PAYPETAL_SECRET_KEY")
        self.__webhook_secret: str | None = (
            webhook_secret if webhook_secret is not None else _env("PAYPETAL_WEBHOOK_SECRET")
        )
        if not (timeout > 0):
            raise _config_error("timeout must be a positive number of seconds.", "timeout")
        if not isinstance(max_retries, int) or isinstance(max_retries, bool) or not 0 <= max_retries <= 10:  # pyright: ignore[reportUnnecessaryIsInstance]
            raise _config_error("max_retries must be an integer from 0 to 10.", "maxRetries")
        self.clock = clock or Clock()
        suffix = f" {user_agent_suffix}" if user_agent_suffix else ""
        self.engine = EngineConfig(
            base_url=url,
            timeout=float(timeout),
            max_retries=max_retries,
            max_retry_after=float(max_retry_after),
            user_agent=f"paypetal-python/{VERSION} python/{platform.python_version()}{suffix}",
            clock=self.clock,
            secrets=self.secrets,
        )

    @property
    def webhook_secret(self) -> str | None:
        return self.__webhook_secret

    def secrets(self) -> list[str | None]:
        out: list[str | None] = [self.__secret_key, self.__webhook_secret]
        if self.app_id and self.__secret_key:
            out.append(login_payload(self.app_id, self.__secret_key)["base64Hashed"])
        return out

    def store_key(self) -> str:
        return token_store_key(self.environment, self.base_url, self.app_id or "")

    def login_spec(self) -> RequestSpec:
        if not self.app_id or not self.__secret_key:
            raise AuthenticationError(
                "Missing credentials: pass app_id and secret_key, or set PAYPETAL_APP_ID and PAYPETAL_SECRET_KEY.",
                code="missing_credentials",
            )
        return RequestSpec("POST", "/api/auth/login", "read", body=login_payload(self.app_id, self.__secret_key),
                           no_auth=True)

    @staticmethod
    def token_from(data: Any, status: int) -> tuple[str, Any]:
        token = data.get("accessToken") if isinstance(data, dict) else None
        if not isinstance(token, str) or not token:
            raise AuthenticationError("Login succeeded but no access token was returned.",
                                      code="invalid_login_response", http_status=status)
        return token, data.get("expireAt")  # pyright: ignore[reportUnknownMemberType]

    def __repr__(self) -> str:
        return (
            f"_Settings(environment={self.environment!r}, app_id={self.app_id!r}, "
            "secret_key='[REDACTED]', webhook_secret='[REDACTED]')"
        )


class _ClientBase:
    _settings: _Settings

    @property
    def environment(self) -> str:
        return self._settings.environment

    @property
    def base_url(self) -> str:
        return self._settings.base_url

    @property
    def app_id(self) -> str | None:
        return self._settings.app_id

    def __repr__(self) -> str:
        return f"{type(self).__name__}(environment={self.environment!r}, app_id={self.app_id!r})"

    def __getstate__(self) -> Any:
        raise TypeError(f"{type(self).__name__} cannot be pickled (it holds credentials).")


class PayPetal(_ClientBase):
    """The PayPetal API client. Create one per app id and reuse it: it caches the access token.

    Args:
        environment: Required: ``"sandbox"`` or ``"production"`` (or ``PAYPETAL_ENVIRONMENT``). There is no
            default, so you never move real money by accident.
        app_id: Defaults to ``PAYPETAL_APP_ID``.
        secret_key: Defaults to ``PAYPETAL_SECRET_KEY``. Server-side only.
        webhook_secret: Checks webhook signatures; not your secret key. Defaults to ``PAYPETAL_WEBHOOK_SECRET``.
        base_url: Override the API host (tests, mocks). https only, except localhost.
        timeout: Seconds per attempt (default 30).
        max_retries: Automatic retries for safe failures (default 2; 0 disables).
        max_retry_after: Longest ``Retry-After`` (seconds) to wait on a 429 before raising (default 60).
        http_client: Your own ``httpx.Client`` (proxies, custom TLS, instrumentation).
        token_store: Where to cache access tokens (default: in memory, per process).
    """

    def __init__(
        self,
        *,
        environment: Environment | None = None,
        app_id: str | None = None,
        secret_key: str | None = None,
        webhook_secret: str | None = None,
        base_url: str | None = None,
        timeout: float = 30.0,
        max_retries: int = 2,
        max_retry_after: float = 60.0,
        http_client: httpx.Client | None = None,
        token_store: TokenStore | None = None,
        user_agent_suffix: str | None = None,
        _clock: Clock | None = None,
    ) -> None:
        self._settings = s = _Settings(
            environment=environment, app_id=app_id, secret_key=secret_key, webhook_secret=webhook_secret,
            base_url=base_url, timeout=timeout, max_retries=max_retries, max_retry_after=max_retry_after,
            user_agent_suffix=user_agent_suffix, clock=_clock,
        )
        self._owns_http = http_client is None
        self._http = http_client or httpx.Client(follow_redirects=False)
        login_requester = SyncRequester(s.engine, self._http, None)

        def login() -> tuple[str, Any]:
            res = login_requester.request(s.login_spec())
            return s.token_from(res.data, res.status)

        tokens = TokenManager(token_store or MemoryTokenStore(), s.store_key(), s.clock.now, login)
        r = SyncRequester(s.engine, self._http, tokens)
        self.customers = Customers(r)
        self.payments = Payments(r)
        self.collections = Collections(r)
        self.transactions = Transactions(r)
        self.banks = Banks(r)
        self.sub_wallets = SubWallets(r)
        self.payouts = Payouts(r)
        self.payout_accounts = PayoutAccounts(r)
        self.trust_core = TrustCore(r)
        self.trust_vault = TrustVault(r)
        get_secret: Callable[[], str | None] = lambda: s.webhook_secret  # noqa: E731
        self.webhooks = Webhooks(get_secret)

    def close(self) -> None:
        """Closes the underlying HTTP client (if the SDK created it)."""
        if self._owns_http:
            self._http.close()

    def __enter__(self) -> PayPetal:
        return self

    def __exit__(self, *exc: object) -> None:
        self.close()


class AsyncPayPetal(_ClientBase):
    """The asyncio client. Same options and resources as :class:`PayPetal`; every method is ``async``."""

    def __init__(
        self,
        *,
        environment: Environment | None = None,
        app_id: str | None = None,
        secret_key: str | None = None,
        webhook_secret: str | None = None,
        base_url: str | None = None,
        timeout: float = 30.0,
        max_retries: int = 2,
        max_retry_after: float = 60.0,
        http_client: httpx.AsyncClient | None = None,
        token_store: TokenStore | None = None,
        user_agent_suffix: str | None = None,
        _clock: Clock | None = None,
    ) -> None:
        self._settings = s = _Settings(
            environment=environment, app_id=app_id, secret_key=secret_key, webhook_secret=webhook_secret,
            base_url=base_url, timeout=timeout, max_retries=max_retries, max_retry_after=max_retry_after,
            user_agent_suffix=user_agent_suffix, clock=_clock,
        )
        self._owns_http = http_client is None
        self._http = http_client or httpx.AsyncClient(follow_redirects=False)
        login_requester = AsyncRequester(s.engine, self._http, None)

        async def login() -> tuple[str, Any]:
            res = await login_requester.request(s.login_spec())
            return s.token_from(res.data, res.status)

        tokens = AsyncTokenManager(token_store or MemoryTokenStore(), s.store_key(), s.clock.now, login)
        r = AsyncRequester(s.engine, self._http, tokens)
        self.customers = AsyncCustomers(r)
        self.payments = AsyncPayments(r)
        self.collections = AsyncCollections(r)
        self.transactions = AsyncTransactions(r)
        self.banks = AsyncBanks(r)
        self.sub_wallets = AsyncSubWallets(r)
        self.payouts = AsyncPayouts(r)
        self.payout_accounts = AsyncPayoutAccounts(r)
        self.trust_core = AsyncTrustCore(r)
        self.trust_vault = AsyncTrustVault(r)
        get_secret: Callable[[], str | None] = lambda: s.webhook_secret  # noqa: E731
        self.webhooks = Webhooks(get_secret)

    async def aclose(self) -> None:
        if self._owns_http:
            await self._http.aclose()

    async def __aenter__(self) -> AsyncPayPetal:
        return self

    async def __aexit__(self, *exc: object) -> None:
        await self.aclose()
