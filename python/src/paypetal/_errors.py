"""Error classes. Every error raised by the SDK is a :class:`PayPetalError`.

The class is chosen from the API's ``type`` field, then from the HTTP status, never from ``message``.
"""

from __future__ import annotations

from collections.abc import Mapping
from typing import Any

__all__ = [
    "AuthenticationError",
    "ConflictError",
    "ConnectionError",
    "InvalidRequestError",
    "NotFoundError",
    "PayPetalError",
    "PaymentError",
    "RateLimitError",
    "ServerError",
    "SignatureVerificationError",
    "ValidationError",
]


class PayPetalError(Exception):
    """Base class for all PayPetal errors.

    Attributes:
        http_status: HTTP status of the response, or ``None`` when no response was received.
        type: Error class reported by the API, such as ``validation_error``.
        code: Machine-readable error code, such as ``insufficient_balance``. Branch on this.
        param: Request field the error refers to, when known.
        reference: The idempotency reference used by the call (yours or generated). Reuse it to retry.
        outcome_unknown: ``True`` when the request may have taken effect although it failed.
            Check the object's state before retrying.
        headers: Response headers (lower-cased), when a response was received.
        raw: The error ``responseData`` (or a body excerpt), for debugging. Never contains credentials.
    """

    def __init__(
        self,
        message: str,
        *,
        http_status: int | None = None,
        type: str | None = None,
        code: str | None = None,
        param: str | None = None,
        reference: str | None = None,
        outcome_unknown: bool = False,
        headers: Mapping[str, str] | None = None,
        raw: Any = None,
    ) -> None:
        super().__init__(message)
        self.message = message
        self.http_status = http_status
        self.type = type
        self.code = code
        self.param = param
        self.reference = reference
        self.outcome_unknown = outcome_unknown
        self.headers: dict[str, str] = dict(headers or {})
        self.raw = raw

    def __str__(self) -> str:
        return self.message

    def __repr__(self) -> str:
        return (
            f"{type(self).__name__}(message={self.message!r}, http_status={self.http_status!r}, "
            f"type={self.type!r}, code={self.code!r}, param={self.param!r}, reference={self.reference!r}, "
            f"outcome_unknown={self.outcome_unknown!r})"
        )


class ValidationError(PayPetalError):
    """A field is missing or invalid. Also raised locally before anything is sent."""


class NotFoundError(PayPetalError):
    """The object or endpoint does not exist (HTTP 404)."""


class ConflictError(PayPetalError):
    """The request conflicts with the current state, such as a duplicate."""


class PaymentError(PayPetalError):
    """A payment rule rejected the request (insufficient balance, expired code, ...)."""


class AuthenticationError(PayPetalError):
    """Login failed or the access token was rejected. Check app id, secret key and environment."""


class RateLimitError(PayPetalError):
    """Too many requests (HTTP 429). ``retry_after`` is in seconds."""

    def __init__(self, message: str, *, retry_after: int | None = None, **kwargs: Any) -> None:
        super().__init__(message, **kwargs)
        self.retry_after = retry_after


class InvalidRequestError(PayPetalError):
    """The request is not valid in this context (wrong method, wrong state)."""


class ServerError(PayPetalError):
    """PayPetal returned a server error (5xx) or an unreadable response."""


class ConnectionError(PayPetalError):
    """No response was received: DNS, connection, TLS, timeout or reset."""


class SignatureVerificationError(PayPetalError):
    """A webhook signature did not match any secret, or the payload was malformed."""


_BY_TYPE: dict[str, type[PayPetalError]] = {
    "validation_error": ValidationError,
    "resource_not_found": NotFoundError,
    "not_found_error": NotFoundError,
    "conflict_error": ConflictError,
    "payment_error": PaymentError,
    "authentication_error": AuthenticationError,
    "rate_limit_error": RateLimitError,
    "invalid_request_error": InvalidRequestError,
    "server_error": ServerError,
    "api_error": ServerError,
}


def error_class_for(error_type: str | None, http_status: int | None) -> type[PayPetalError]:
    """Picks the error class: ``type`` first, then HTTP status."""
    if http_status == 429:
        return RateLimitError
    if http_status == 401:
        return AuthenticationError
    if error_type and error_type in _BY_TYPE:
        return _BY_TYPE[error_type]
    if http_status is None:
        return ConnectionError
    if http_status == 404:
        return NotFoundError
    if http_status == 409:
        return ConflictError
    if http_status == 403:
        return AuthenticationError
    if http_status >= 500:
        return ServerError
    if http_status >= 400:
        return InvalidRequestError
    return ServerError
