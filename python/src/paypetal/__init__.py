"""Official PayPetal server-side SDK. Server-side only: never expose your secret key to clients."""

from . import types, webhooks
from ._auth import MemoryTokenStore, StoredToken, TokenStore
from ._client import BASE_URLS, AsyncPayPetal, Environment, PayPetal
from ._errors import (
    AuthenticationError,
    ConflictError,
    ConnectionError,
    InvalidRequestError,
    NotFoundError,
    PaymentError,
    PayPetalError,
    RateLimitError,
    ServerError,
    SignatureVerificationError,
    ValidationError,
)
from ._object import PayPetalObject
from ._pagination import AsyncPage, AsyncPageRequest, Page
from ._requester import ApiResponse
from ._version import VERSION
from .webhooks import WebhookEvent, construct_event, dedupe_key, verify_signature

__version__ = VERSION

__all__ = [
    "BASE_URLS",
    "VERSION",
    "ApiResponse",
    "AsyncPage",
    "AsyncPageRequest",
    "AsyncPayPetal",
    "AuthenticationError",
    "ConflictError",
    "ConnectionError",
    "Environment",
    "InvalidRequestError",
    "MemoryTokenStore",
    "NotFoundError",
    "Page",
    "PayPetal",
    "PayPetalError",
    "PayPetalObject",
    "PaymentError",
    "RateLimitError",
    "ServerError",
    "SignatureVerificationError",
    "StoredToken",
    "TokenStore",
    "ValidationError",
    "WebhookEvent",
    "__version__",
    "construct_event",
    "dedupe_key",
    "types",
    "verify_signature",
    "webhooks",
]
