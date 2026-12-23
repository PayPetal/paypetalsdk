"""FastAPI webhook endpoint.  Run: uvicorn examples.fastapi_webhook:app"""

from __future__ import annotations

from fastapi import FastAPI, Header, HTTPException, Request

from paypetal import PayPetal, SignatureVerificationError

from .webhook_handler import handle_event

paypetal = PayPetal(environment="sandbox")
app = FastAPI()


@app.post("/webhooks/paypetal")
async def paypetal_webhook(request: Request, x_paypetal_signature: str | None = Header(default=None)) -> dict[str, bool]:
    raw = await request.body()  # the exact bytes; never re-serialise parsed JSON
    try:
        event = paypetal.webhooks.construct_event(raw, x_paypetal_signature)
    except SignatureVerificationError:
        raise HTTPException(status_code=400, detail="invalid signature") from None
    handle_event(paypetal, event)  # keep this fast; queue slow work
    return {"received": True}
