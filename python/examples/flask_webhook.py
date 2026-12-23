"""Flask webhook endpoint.  Run: flask --app examples.flask_webhook run"""

from __future__ import annotations

from flask import Flask, request

from paypetal import PayPetal, SignatureVerificationError

from .webhook_handler import handle_event

paypetal = PayPetal(environment="sandbox")
app = Flask(__name__)


@app.post("/webhooks/paypetal")
def paypetal_webhook() -> tuple[str, int]:
    raw = request.get_data()  # raw bytes, read before anything touches request.json
    try:
        event = paypetal.webhooks.construct_event(raw, request.headers.get("X-PayPetal-Signature"))
    except SignatureVerificationError:
        return "invalid signature", 400
    handle_event(paypetal, event)
    return "ok", 200
