# PayPetal Python SDK

The official server-side Python SDK for the [PayPetal API](https://paypetal.readme.io). Use it for payment links,
bank-transfer collections, payouts, TrustCore and TrustVault escrow, and webhooks.

> **Server-side only.** Your secret key moves money. Never ship it to a browser, a mobile app or any client,
> and never commit it to source control.

- Python 3.11 or later. Sync (`PayPetal`) and async (`AsyncPayPetal`) clients. Fully typed (`py.typed`).
- One runtime dependency: [`httpx`](https://www.python-httpx.org).
- Handles login, token caching and renewal automatically.
- Retries only when it is safe to do so, and never double-pays (see [Errors and retries](#errors-and-retries)).
- Money is `decimal.Decimal`, never `float`.

## Install

```sh
pip install paypetal
```

## 5-minute quickstart

1. In your PayPetal dashboard's developer section (Admin or Developer role):
   - create your **secret key** and copy it: it's shown only once;
   - copy your **webhook secret**, if you receive webhooks;
   - create an application and copy its **App ID**.

   Sandbox and production are separate accounts with separate keys, so start with sandbox.
2. Put them in the environment:

   ```sh
   export PAYPETAL_APP_ID=your_app_id
   export PAYPETAL_SECRET_KEY=your_secret_key
   ```

3. Create a payment link:

   ```python
   from paypetal import PayPetal

   paypetal = PayPetal(environment="sandbox")

   link = paypetal.payments.create(
       amount="2500.00",                       # naira, as a str or Decimal
       description="Order #1001",
       redirect_url="https://shop.example.com/orders/1001",
   )

   print(link.payment_url)                    # send your customer here
   print(link.reference)                      # store this with your order
   ```

4. Check the result with `paypetal.transactions.retrieve(link.reference)`. Better still, listen for the
   `payment.completed` [webhook](#webhooks).

`environment` is **required**: `"sandbox"` (`https://sandbox.paypetalhq.xyz`) or `"production"`
(`https://connect.paypetal.co`). There is no default, so you never move real money by accident.

### Async

`AsyncPayPetal` has the same resources and methods; await every call.

```python
from paypetal import AsyncPayPetal

async with AsyncPayPetal(environment="sandbox") as paypetal:
    link = await paypetal.payments.create(amount="2500.00", description="Order #1001",
                                          redirect_url="https://shop.example.com/orders/1001")
```

Both clients can be used as context managers, or closed with `close()` / `await aclose()`.

## Authentication

You never call the login endpoint yourself. The SDK:

- logs in on the first request, then caches the access token;
- renews the token 1 hour before it expires (tokens last up to 7 days);
- shares a single login between concurrent requests and threads;
- on a `401`, logs in again once and replays the request once.

```python
import os

paypetal = PayPetal(
    environment="production",
    app_id=os.environ["PAYPETAL_APP_ID"],          # defaults to PAYPETAL_APP_ID
    secret_key=os.environ["PAYPETAL_SECRET_KEY"],  # defaults to PAYPETAL_SECRET_KEY
)
```

Create **one client per app ID** at startup and reuse it. The clients are thread-safe. Login is rate limited, so
creating a new client for every request logs in every time.

**Several worker processes** (gunicorn, uvicorn workers, Celery)? Share the token through a
`token_store`, so each process doesn't log in on its own. Store keys contain the environment and app ID, never your
secret. Methods may be plain functions or `async def`; the sync client needs plain ones.

For example, with [redis-py](https://pypi.org/project/redis/):

```python
import json
import os
import redis
from paypetal import PayPetal, StoredToken

class RedisTokenStore:
    def __init__(self, client: redis.Redis) -> None:
        self.redis = client

    def get(self, key: str) -> StoredToken | None:
        v = self.redis.get(key)
        if v is None:
            return None
        d = json.loads(v)
        return StoredToken(d["t"], d["e"])

    def set(self, key: str, token: StoredToken, ttl_seconds: int) -> None:
        self.redis.set(key, json.dumps({"t": token.access_token, "e": token.expires_at}), ex=ttl_seconds)

    def delete(self, key: str) -> None:
        self.redis.delete(key)

r = redis.Redis.from_url(os.environ["REDIS_URL"])
paypetal = PayPetal(environment="production", token_store=RedisTokenStore(r))
```

With `AsyncPayPetal`, write the same methods as `async def` over `redis.asyncio.Redis`.

[Redis](https://redis.io) keeps one token that every process and server can share. It holds access tokens, so
require authentication (a password or ACL user), use TLS (`rediss://`) when it is not on the same host, and never
expose it to the internet.

**Rotating your secret key:**
1. Reset it in the dashboard. The old key stops working at once, and tokens issued with it are cancelled within
   seconds.
2. Deploy the new key.
3. Clear the token store.

Webhooks aren't affected: they're signed with your webhook secret (see [Webhooks](#webhooks)).

## Payment links and collections

```python
# Hosted checkout link
link = paypetal.payments.create(
    amount="2500.00",
    description="Order #1001",
    redirect_url="https://shop.example.com/return",
    reference="order-1001-attempt-1",     # optional: 14 to 64 chars; generated if omitted
    metadata={"orderId": "1001"},
)

# One-time virtual account for a bank transfer
collection = paypetal.collections.create(
    amount="5000",
    description="Invoice 7",
    destination_account_id="lagos-store-01",   # optional: one of your sub-wallet references
)
print(collection.account.account.account_number, collection.account.account.bank)

txn = paypetal.transactions.retrieve(collection.reference)
```

Sending the same `reference` again returns the same link or account instead of creating a new one, so it is safe to
retry.

## Payouts with an authorization code

```python
wallet = paypetal.payouts.get_wallet()                  # wallet.id is a valid source_id
account = paypetal.banks.resolve_account(account_number="0123456789", bank_code="000013")

payout = paypetal.payouts.create(
    source_id=wallet.id,
    amount="15000.00",
    bank_code=account.bank_code,
    account_number=account.account_number,
    description="Vendor settlement",
    reference="settlement-2027-01-04-vendor-9",  # save it before calling; reuse it to retry safely
)

if payout.status == "AWAITING_AUTHORIZATION":
    # PayPetal sent a 6-digit code to the business owner.
    done = paypetal.payouts.authorize(payout.id, code_from_owner)
    print(done.status)  # PROCESSING, then SUCCESSFUL or FAILED (via webhook)
```

- `payouts.resend_code(id)` sends a new code.
- An expired payout ends in `EXPIRED`, and **no webhook is sent** for that. Use `payouts.retrieve(id)` to see it.
- Bank codes are 3 to 6 digits; use `banks.list()` to get them.

See [`examples/payout.py`](examples/payout.py) for the full flow, including what to do when the outcome is unknown.

## TrustVault escrow

The customer pays into escrow. Each release needs a code that PayPetal sends to the customer.

```python
customer = paypetal.customers.create(fullname="Ada Example", email="ada@example.com", phone_number="+2348000000001")

created = paypetal.trust_vault.create(
    customer_id=customer.customer_id,
    amount="20000",
    type="ONETIME",          # or "MILESTONE" with milestone={"milestone_type": "amount", "milestones": [...]}
    fee_payer="SENDER",
    description="Apartment deposit",
    redirect_url="https://shop.example.com/escrow/done",
)
print(created.payment_info.payment_url)            # customer pays here

# When the agreement is PAID and the customer agrees to release:
paypetal.trust_vault.request_release_code(created.agreement.reference)
release = paypetal.trust_vault.release(created.agreement.reference, code_from_customer)
# Milestones: request_milestone_release_code(reference, milestone_id) / release_milestone(reference, milestone_id, code)
```

### TrustCore escrow

TrustCore is merchant-controlled escrow between two of your customers, or funded from one of your sub-wallets.

```python
tc = paypetal.trust_core.create(
    initiator=buyer.customer_id,        # or a sub-wallet id (debited immediately)
    counterparty=seller.customer_id,
    amount="50000",
    description="Laptop",
    redirect_url="https://shop.example.com/return",
    milestone={"milestones": [{"amount": "25000", "description": "Shipped"},
                              {"amount": "25000", "description": "Delivered"}]},
)
paypetal.trust_core.release_milestone(tc.reference_id, milestone_id)
# or, without milestones: trust_core.complete(reference) / trust_core.refund(reference)
```

PayPetal enforces a minimum escrow amount.

## Other resources

| Resource | Methods |
|---|---|
| `customers` | `create`, `retrieve`, `update`, `delete`, `list` |
| `payments` | `create` |
| `collections` | `create` |
| `transactions` | `retrieve(reference_or_transaction_id)` |
| `banks` | `list`, `resolve_account` |
| `sub_wallets` | `create`, `retrieve(reference)`, `list` |
| `payouts` | `create`, `retrieve`, `list`, `authorize`, `resend_code`, `get_wallet` |
| `payout_accounts` | `list`, `add(customer_id, …)`, `update(customer_id, …)`, `remove(customer_id)` |
| `trust_core` | `create`, `retrieve`, `list`, `list_for_customer`, `complete`, `refund`, `list_milestones`, `release_milestone` |
| `trust_vault` | `create`, `retrieve`, `list`, `request_release_code`, `release`, `request_milestone_release_code`, `release_milestone` |
| `webhooks` | `construct_event`, `verify_signature`, `dedupe_key` |

Results are read-only objects. Read fields as snake_case attributes (`payout.total_debit`) or by their API name
(`payout["totalDebit"]`). Fields added to the API after this release are still readable, and `to_dict()` returns
plain data.

### Pagination

```python
page = paypetal.payouts.list(page=1, size=50)      # one page
page.data; page.total_pages; page.has_next_page(); page.get_next_page()

for payout in paypetal.payouts.list(size=100).auto_paging_iter():   # every page
    ...

# async: await for one page, or iterate every page directly
first = await apaypetal.payouts.list(size=50)
async for payout in apaypetal.payouts.list(size=100):
    ...
```

Iterating a `Page` directly (`for p in page`) yields only that page. Lists are newest-first. Auto-paging skips
duplicates that shift between pages, and items created while you iterate may be missed.

### Money

- **Requests:** amounts are `str` or `Decimal` with up to 2 decimals (`"2500"`, `Decimal("2500.50")`). `float` and
  `int` are rejected so that rounding can never change an amount.
- **Responses:** every amount is an exact `Decimal`. Counts and page numbers are `int`.
- **Currency:** always NGN.

### Status and headers

```python
res = paypetal.customers.with_response.retrieve(customer_id)
res.data; res.status; res.headers["x-ratelimit-remaining"]
```

## Webhooks

PayPetal signs every webhook with your **webhook secret**. The `X-PayPetal-Signature` header is the lowercase hex
HMAC-SHA256 of the **raw** request body. Verify the signature before you trust anything in the body, and pass the
exact bytes you received. If you parse the JSON and re-serialise it, verification fails.

The webhook secret is in your dashboard, next to your secret key. Set `PAYPETAL_WEBHOOK_SECRET`, or pass
`webhook_secret` to the client.
It's a separate value from your secret key. Older accounts used one key for both: there, the dashboard shows that
key as your webhook secret until you reset either one.

### FastAPI

```python
from fastapi import FastAPI, Header, HTTPException, Request
from paypetal import PayPetal, SignatureVerificationError

paypetal = PayPetal(environment="production")
app = FastAPI()

@app.post("/webhooks/paypetal")
async def paypetal_webhook(request: Request, x_paypetal_signature: str | None = Header(default=None)):
    raw = await request.body()
    try:
        event = paypetal.webhooks.construct_event(raw, x_paypetal_signature)
    except SignatureVerificationError:
        raise HTTPException(status_code=400, detail="invalid signature") from None

    if already_processed(paypetal.webhooks.dedupe_key(event)):
        return {"received": True}
    if event.type == "payment.completed":
        ...  # event.data.reference, event.data.amount (Decimal)
    elif event.type in ("payout.successful", "payout.failed"):
        ...  # event.data.failure_code
    elif event.type == "unknown":
        ...  # event.event_name: an event newer than this SDK
    return {"received": True}  # respond quickly; do slow work in a queue
```

### Django

```python
from django.http import HttpRequest, HttpResponse, HttpResponseBadRequest
from django.views.decorators.csrf import csrf_exempt
from django.views.decorators.http import require_POST

@csrf_exempt   # webhooks are authenticated by the signature, not a CSRF token
@require_POST
def paypetal_webhook(request: HttpRequest) -> HttpResponse:
    try:
        event = paypetal.webhooks.construct_event(request.body, request.headers.get("X-PayPetal-Signature"))
    except SignatureVerificationError:
        return HttpResponseBadRequest("invalid signature")
    ...
    return HttpResponse("ok")
```

### Flask

```python
@app.post("/webhooks/paypetal")
def paypetal_webhook():
    raw = request.get_data()   # read the raw bytes before anything touches request.json
    try:
        event = paypetal.webhooks.construct_event(raw, request.headers.get("X-PayPetal-Signature"))
    except SignatureVerificationError:
        return "invalid signature", 400
    ...
    return "ok", 200
```

Complete, tested versions are in [`examples/`](examples).

### Notes

- **Rotation:** webhooks are signed with the new secret as soon as you reset it. Redeliveries are too. Accept both
  secrets while you switch, as in
  `construct_event(raw, sig, [new_secret, old_secret])`. The module-level `paypetal.construct_event(raw, sig, secret)`
  works without a client.
- **Duplicates:** a delivery can be repeated. De-duplicate on `webhooks.dedupe_key(event)`, which is
  `event:reference`, plus `milestoneId` for milestone events.
- **Retries:** if you don't answer with a 2xx within 15 seconds, PayPetal resends the event up to 5 times over about 4 hours.
- **Replay window:** `construct_event(raw, sig, tolerance_seconds=300)` rejects old events. It is off by default
  because redeliveries reuse the original timestamp.

## Errors and retries

Every error is a `PayPetalError` with these attributes:

- `http_status`, `type`, `code`, `param`, `message`
- `reference`: the idempotency reference for this call, whether you supplied it or the SDK generated it
- `outcome_unknown`

| Class | When |
|---|---|
| `ValidationError` | A field is invalid (also raised locally, before sending). |
| `NotFoundError` | The object or endpoint doesn't exist. |
| `ConflictError` | The request conflicts with the current state, such as a duplicate. |
| `PaymentError` | A payment rule failed (insufficient balance, expired code, …). |
| `AuthenticationError` | Bad credentials, or the token was rejected twice. |
| `RateLimitError` | Too many requests. `retry_after` is in seconds. |
| `InvalidRequestError` | The request is not valid in this state. |
| `ServerError` | PayPetal had a problem (5xx) or returned an unreadable response. |
| `ConnectionError` | No response: DNS, connection, TLS, timeout. (`paypetal.ConnectionError`, not the builtin.) |
| `SignatureVerificationError` | A webhook signature or payload was invalid. |

Branch on `code` or on the class, never on `message`.

**What the SDK retries.** The default is `max_retries=2`, with exponential backoff and jitter.

- **Always retried:** `429` (after `Retry-After`, up to `max_retry_after`, default 60 s); connections that never
  reached PayPetal; one `401` after re-login.
- **Reads** (`retrieve`, `list`, `banks.resolve_account`): also retried on timeouts and 5xx.
- **Creates that are idempotent on a reference:** `payouts.create`, `payments.create`, `collections.create`,
  `trust_vault.create`, and `trust_core.create` with a customer initiator. These are also retried on timeouts and
  5xx, **with the same reference**. If you don't pass one, the SDK generates it and returns it on the result
  (`reference` / `reference_id`) and on any error.
- **Never retried after a timeout or 5xx:**
  - `payouts.authorize` and `resend_code`;
  - TrustCore `complete`, `refund` and `release_milestone`;
  - every TrustVault release and code request;
  - `trust_core.create` funded from a sub-wallet, which debits immediately;
  - creating customers or sub-wallets;
  - all updates and deletes.

  These raise an error with **`outcome_unknown=True`**. The request may have succeeded, so check the object's state
  (the error message names the method to call) before you try again.

```python
from paypetal import PayPetalError

try:
    paypetal.trust_core.release_milestone(reference, milestone_id)
except PayPetalError as err:
    if not err.outcome_unknown:
        raise
    # Check first: a PENDING milestone does not prove it was not paid.
    milestones = paypetal.trust_core.list_milestones(reference)
```

## Configuration

| Option | Default | |
|---|---|---|
| `environment` | — (required) | `"sandbox"` or `"production"`, or `PAYPETAL_ENVIRONMENT` |
| `app_id`, `secret_key` | `PAYPETAL_APP_ID`, `PAYPETAL_SECRET_KEY` | |
| `webhook_secret` | `PAYPETAL_WEBHOOK_SECRET` | Checks webhook signatures. |
| `base_url` | per environment | for tests and mocks; https only, except localhost |
| `timeout` | `30.0` | seconds per attempt |
| `max_retries` | `2` | `0` disables retries |
| `max_retry_after` | `60.0` | longest `Retry-After` (s) to wait |
| `http_client` | new `httpx.Client` / `httpx.AsyncClient` | your own client, for proxies, custom TLS or instrumentation, e.g. `httpx.Client(proxy="http://proxy:8080")`. Redirects are never followed. |
| `token_store` | in-memory | see [Authentication](#authentication) |

**Logging.** The `paypetal` logger emits retry and response events at `DEBUG` (method, path, status, attempt,
delay). Credentials, tokens and codes are never logged.

## Security

- Secrets, access tokens and authorization codes never appear in logs, exception messages, tracebacks or
  `repr(client)`. Clients cannot be pickled.
- The SDK refuses plain-http base URLs (except localhost) and does not follow redirects.
- Report vulnerabilities as described in [SECURITY.md](SECURITY.md).

## License

MIT
