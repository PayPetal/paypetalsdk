"""Webhook signature verification, parsing and de-duplication.

PayPetal signs every webhook with your **webhook secret**: ``X-PayPetal-Signature`` is the lowercase hex
HMAC-SHA256 of the raw request body. Always verify against the exact bytes you received.
"""

from __future__ import annotations

import hashlib
import hmac
import re
import time
from collections.abc import Callable, Sequence
from dataclasses import dataclass
from datetime import datetime
from decimal import Decimal
from typing import Any, Literal

from ._errors import SignatureVerificationError
from ._json import normalize_metadata, parse_json
from ._object import PayPetalObject
from .types import Customer, Metadata, PayoutDestination

__all__ = [
    "KNOWN_EVENT_TYPES",
    "SIGNATURE_HEADER",
    "PaymentCompletedEvent",
    "PayoutEvent",
    "TrustCoreEvent",
    "TrustCoreMilestoneEvent",
    "TrustVaultEvent",
    "TrustVaultMilestoneSummary",
    "WebhookEvent",
    "construct_event",
    "dedupe_key",
    "verify_signature",
]

SIGNATURE_HEADER = "X-PayPetal-Signature"

EventType = Literal[
    "payment.completed",
    "trustcore.payment.paid",
    "trustcore.payment.completed",
    "trustcore.payment.refund",
    "trustcore.milestone.released",
    "trustcore.milestone.failed",
    "trustvault.milestone.released",
    "trustvault.payment.completed",
    "payout.successful",
    "payout.failed",
    "unknown",
]

KNOWN_EVENT_TYPES: tuple[str, ...] = (
    "payment.completed",
    "trustcore.payment.paid",
    "trustcore.payment.completed",
    "trustcore.payment.refund",
    "trustcore.milestone.released",
    "trustcore.milestone.failed",
    "trustvault.milestone.released",
    "trustvault.payment.completed",
    "payout.successful",
    "payout.failed",
)


# ---------------------------------------------------------------- payloads


class _EventBase(PayPetalObject):
    timestamp: str
    event: str
    business_id: str | None


class PaymentCompletedEvent(_EventBase):
    reference: str
    transaction_id: str
    currency: str | None
    amount: Decimal | None
    fee: Decimal | None
    merchant_charge: Decimal | None
    total_amount: Decimal | None
    status: str
    payment_method: str | None
    operation_type: str | None
    description: str | None
    payer: str | None
    redirect_url: str | None
    metadata: Metadata | None
    created_at: str | None


class TrustCorePaidMilestone(PayPetalObject):
    milestone_id: str
    sequence: int | None
    description: str | None
    amount: Decimal | None
    status: str | None
    created_at: str | None


class TrustCoreEvent(_EventBase):
    """``trustcore.payment.paid``, ``trustcore.payment.completed`` and ``trustcore.payment.refund``."""

    reference: str
    transaction_id: str
    currency: str | None
    amount: Decimal | None
    status: str | None
    payment_type: str | None
    initiator: Customer | str | None
    counterparty: Customer | None
    metadata: Metadata | None
    # paid
    description: str | None
    merchant_charge_amount: Decimal | None
    fee_payer: str | None
    redirect_url: str | None
    created_at: str | None
    has_milestones: bool | None
    milestones: list[TrustCorePaidMilestone] | None
    # refund
    refund_amount: Decimal | None
    merchant_charge_refunded: Decimal | None


class TrustCoreMilestoneEvent(TrustCoreEvent):
    """``trustcore.milestone.released`` and ``trustcore.milestone.failed``. ``milestone_id`` is top-level."""

    agreement_status: str | None
    milestone_id: str
    milestone_description: str | None
    milestone_amount: Decimal | None
    milestone_sequence: int | None
    failure_reason: str | None


class TrustVaultMilestoneSummary(PayPetalObject):
    milestone_id: str
    description: str | None
    milestone_type: str | None
    value: Decimal | None
    amount: Decimal | None
    status: str | None


class TrustVaultEvent(_EventBase):
    """``trustvault.milestone.released`` (with ``milestone``) and ``trustvault.payment.completed`` (with
    ``milestones``)."""

    reference: str
    idempotency_key: str | None
    type: str | None
    currency: str | None
    amount: Decimal | None
    released_now: Decimal | None
    released_amount: Decimal | None
    remaining_amount: Decimal | None
    agreement_status: str | None
    description: str | None
    customer_id: str | None
    metadata: Metadata | None
    released_at: str | None
    milestone: TrustVaultMilestoneSummary | None
    milestones: list[TrustVaultMilestoneSummary] | None


class PayoutEvent(_EventBase):
    """``payout.successful`` and ``payout.failed``. (An expired payout sends no webhook.)"""

    id: str
    reference: str
    status: str
    source_type: str | None
    source_id: str | None
    amount: Decimal
    fee: Decimal | None
    stamp_duty: Decimal | None
    total_debit: Decimal | None
    currency: str | None
    destination: PayoutDestination | None
    description: str | None
    authorization_required: bool | None
    refunded: bool | None
    failure_code: str | None
    failure_reason: str | None
    created_at: str | None
    authorized_at: str | None
    completed_at: str | None


_PAYLOAD: dict[str, type[PayPetalObject]] = {
    "payment.completed": PaymentCompletedEvent,
    "trustcore.payment.paid": TrustCoreEvent,
    "trustcore.payment.completed": TrustCoreEvent,
    "trustcore.payment.refund": TrustCoreEvent,
    "trustcore.milestone.released": TrustCoreMilestoneEvent,
    "trustcore.milestone.failed": TrustCoreMilestoneEvent,
    "trustvault.milestone.released": TrustVaultEvent,
    "trustvault.payment.completed": TrustVaultEvent,
    "payout.successful": PayoutEvent,
    "payout.failed": PayoutEvent,
}


@dataclass(frozen=True)
class WebhookEvent:
    """A verified webhook.

    ``type`` is the event name, or ``"unknown"`` for events newer than this SDK (then ``event_name`` has the
    name). ``data`` is the typed payload; for unknown events it is a generic object.
    """

    type: EventType
    data: PayPetalObject
    event_name: str


# ---------------------------------------------------------------- verification


def _bytes(raw_body: object) -> bytes:
    if isinstance(raw_body, (bytes, bytearray, memoryview)):
        return bytes(raw_body)
    if isinstance(raw_body, str):
        return raw_body.encode("utf-8")
    raise SignatureVerificationError(
        "Webhook body must be the raw request body (bytes or str), exactly as received. It looks like it was "
        "already parsed: use request.body (Django), await request.body() (FastAPI) or request.get_data() (Flask).",
        code="raw_body_required",
    )


def _secrets(secret: str | Sequence[str]) -> list[str]:
    items = [secret] if isinstance(secret, str) else list(secret)
    out = [s for s in items if isinstance(s, str) and s]  # pyright: ignore[reportUnnecessaryIsInstance]
    if not out:
        raise SignatureVerificationError("Pass your webhook secret (or a list of secrets during rotation).",
                                         code="missing_secret")
    return out


_HEX64 = re.compile(r"^[0-9a-f]{64}$")


def _signature(signature: str | bytes | None) -> bytes:
    if isinstance(signature, bytes):
        signature = signature.decode("latin-1")
    if not isinstance(signature, str) or not signature.strip():
        raise SignatureVerificationError("Missing X-PayPetal-Signature header.", code="missing_signature")
    value = signature.strip().lower()
    if not _HEX64.match(value):
        raise SignatureVerificationError("X-PayPetal-Signature is not a SHA-256 hex digest.",
                                         code="invalid_signature_format")
    return bytes.fromhex(value)


def verify_signature(raw_body: bytes | str, signature: str | bytes | None, secret: str | Sequence[str]) -> bool:
    """True if ``signature`` is the HMAC-SHA256 of ``raw_body`` under any of the secrets (constant-time)."""
    try:
        given = _signature(signature)
    except SignatureVerificationError:
        return False
    body = _bytes(raw_body)
    ok = False
    for s in _secrets(secret):
        expected = hmac.new(s.encode("utf-8"), body, hashlib.sha256).digest()
        if hmac.compare_digest(expected, given):
            ok = True
    return ok


def construct_event(
    raw_body: bytes | str,
    signature: str | bytes | None,
    secret: str | Sequence[str],
    *,
    tolerance_seconds: float | None = None,
    now: Callable[[], float] | None = None,
) -> WebhookEvent:
    """Verifies the signature, then parses the event. Raises :class:`SignatureVerificationError` on mismatch.

    Args:
        raw_body: The exact request body bytes.
        signature: The ``X-PayPetal-Signature`` header value.
        secret: Your webhook secret, or several during rotation.
        tolerance_seconds: If set, reject events whose ``timestamp`` is further than this from now. Off by
            default because PayPetal redelivers the original body (and timestamp) when it retries.
    """
    body = _bytes(raw_body)
    given = _signature(signature)
    if not verify_signature(body, given.hex(), secret):
        raise SignatureVerificationError(
            "Webhook signature does not match. Check that you use the raw body and the right webhook secret.",
            code="signature_mismatch",
        )
    try:
        payload = parse_json(body)
    except (ValueError, UnicodeDecodeError):
        raise SignatureVerificationError("Webhook body is not valid JSON.", code="invalid_payload") from None
    if not isinstance(payload, dict):
        raise SignatureVerificationError("Webhook body is not a JSON object.", code="invalid_payload")
    data: dict[str, Any] = normalize_metadata(payload)
    if tolerance_seconds is not None:
        ts = data.get("timestamp")
        current = (now or time.time)()
        try:
            stamp = datetime.fromisoformat(ts.replace("Z", "+00:00")).timestamp() if isinstance(ts, str) else None
        except ValueError:
            stamp = None
        if stamp is None or abs(current - stamp) > tolerance_seconds:
            raise SignatureVerificationError("Webhook timestamp is outside the allowed tolerance.",
                                             code="timestamp_outside_tolerance")
    name = data.get("event")
    name = name if isinstance(name, str) else ""
    cls = _PAYLOAD.get(name)
    if cls is None:
        return WebhookEvent("unknown", PayPetalObject(data), name)
    return WebhookEvent(name, cls(data), name)  # type: ignore[arg-type]


def dedupe_key(event: WebhookEvent) -> str:
    """``event:reference``, plus ``:milestoneId`` for milestone events. Failure events also include their
    ``timestamp`` so a milestone that fails twice is not dropped (a redelivery of the same failure is then not
    de-duplicated)."""
    d = event.data
    name = event.event_name or event.type
    ref = d.get("reference")
    parts = [name, ref if isinstance(ref, str) else str(d.get("id") or "")]
    if ".milestone." in name:
        mid = d.get("milestoneId")
        nested = d.get("milestone")
        if not isinstance(mid, str) and isinstance(nested, PayPetalObject):
            mid = nested.get("milestoneId")
        parts.append(mid if isinstance(mid, str) else "")
    ts = d.get("timestamp")
    if name.endswith(".failed") or (parts[1] == "" and isinstance(ts, str)):
        parts.append(ts if isinstance(ts, str) else "")
    return ":".join(parts)


class Webhooks:
    """Webhook helpers bound to a client's webhook secret."""

    def __init__(self, default_secret: Callable[[], str | None]) -> None:
        self._default_secret = default_secret

    def _secret(self, secret: str | Sequence[str] | None) -> str | Sequence[str]:
        if secret is not None:
            return secret
        s = self._default_secret()
        if not s:
            raise SignatureVerificationError("Pass your webhook secret (or a list of secrets during rotation).",
                                             code="missing_secret")
        return s

    def construct_event(self, raw_body: bytes | str, signature: str | bytes | None,
                        secret: str | Sequence[str] | None = None, *, tolerance_seconds: float | None = None,
                        now: Callable[[], float] | None = None) -> WebhookEvent:
        """See :func:`paypetal.webhooks.construct_event`. Uses the client's webhook secret unless you pass ``secret``."""
        return construct_event(raw_body, signature, self._secret(secret), tolerance_seconds=tolerance_seconds, now=now)

    def verify_signature(self, raw_body: bytes | str, signature: str | bytes | None,
                         secret: str | Sequence[str] | None = None) -> bool:
        return verify_signature(raw_body, signature, self._secret(secret))

    @staticmethod
    def dedupe_key(event: WebhookEvent) -> str:
        return dedupe_key(event)

    def __repr__(self) -> str:
        return "Webhooks()"
