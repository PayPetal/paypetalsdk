"""Django webhook view.  Route it in urls.py:

    path("webhooks/paypetal", django_webhook.paypetal_webhook)
"""

from __future__ import annotations

from django.http import HttpRequest, HttpResponse, HttpResponseBadRequest
from django.views.decorators.csrf import csrf_exempt
from django.views.decorators.http import require_POST

from paypetal import PayPetal, SignatureVerificationError

from .webhook_handler import handle_event

# Create the client once per process (for example in your settings or an AppConfig), not per request.
paypetal = PayPetal(environment="sandbox")


@csrf_exempt  # webhooks are authenticated by the signature, not by a CSRF token
@require_POST
def paypetal_webhook(request: HttpRequest) -> HttpResponse:
    try:
        event = paypetal.webhooks.construct_event(request.body, request.headers.get("X-PayPetal-Signature"))
    except SignatureVerificationError:
        return HttpResponseBadRequest("invalid signature")
    handle_event(paypetal, event)
    return HttpResponse("ok")
