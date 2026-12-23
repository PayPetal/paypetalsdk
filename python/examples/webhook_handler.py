"""Framework-independent webhook handling, shared by the FastAPI, Flask and Django examples."""

from __future__ import annotations

from paypetal import PayPetal, WebhookEvent

# Use a durable store (a database unique constraint, or LyteCache add() on a single server) in production.
_processed: set[str] = set()


def handle_event(paypetal: PayPetal, event: WebhookEvent) -> None:
    key = paypetal.webhooks.dedupe_key(event)
    if key in _processed:
        return  # a redelivery
    _processed.add(key)

    if event.type == "payment.completed":
        print("paid", event.data["reference"], event.data["amount"])
    elif event.type in ("payout.successful", "payout.failed"):
        print("payout", event.data["reference"], event.type, event.data.get("failureCode"))
    elif event.type == "trustcore.milestone.released":
        print("milestone released", event.data["milestoneId"])
    elif event.type == "unknown":
        print("event newer than this SDK:", event.event_name)
