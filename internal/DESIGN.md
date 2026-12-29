# DESIGN — PayPetal server-side SDKs (Node, Python, PHP, Java, Go)

> **INTERNAL. Never publish.** §7 cites backend files to prove retry safety. Public READMEs get a
> rewritten version with no paths or service names.
> Status: **approved 2026-12-23** (all recommendations; Q4 = NGN only). Items marked **[Qn]** depend on an answer in `QUESTIONS.md`.

---

## 1. Scope and sources

- **Public surface** = the 39 operations and 10 webhook events in `spec/openapi.json`, merged from the
  embedded OpenAPI 3.1 definitions on the docs reference pages (fetched 2026-12-23), minus:
  - `POST /api/auth/login`, which the SDK handles internally (no public method);
  - anything listed under "docs but not code" in QUESTIONS Q2.
- **Behaviour** = backend `bnpl` @ `5fd0ac8e`, identical for these paths to `master` @ `b9061dd2` **[Q0]**.
- Shared across all five SDKs:
  - `spec/openapi.json` (the contract);
  - `spec/fixtures/*.json` (behaviour tests, §13);
  - this document.
- Every package folder is self-contained (its own README, CHANGELOG, LICENSE, SECURITY.md and CI) and
  contains nothing from `internal/`.

## 2. Configuration (identical options everywhere)

| Option | Default | Notes |
|---|---|---|
| `environment` | **required** | `sandbox` or `production`. No default. Construction fails without it. Env var `PAYPETAL_ENVIRONMENT` is accepted (explicit, so not a silent default). |
| `appId` / `secretKey` | `PAYPETAL_APP_ID` / `PAYPETAL_SECRET_KEY` | Constructor arguments win. Missing values raise `AuthenticationError` at construction, before any network call. |
| `baseUrl` | from `environment` | Override for tests and mocks. Must be `https://`, except `http://localhost`, `127.0.0.1` and `[::1]`. |
| `timeout` | 30 s | Per attempt. |
| `maxRetries` | 2 | 0 disables retries. |
| `maxRetryAfter` | 60 s | Longest `Retry-After` the SDK will sleep through **[Q18]**. |
| `httpClient` | language default | Node: `fetch`-compatible function or undici `Dispatcher` (proxy). Python: `httpx.Client`/`AsyncClient`. PHP: any PSR-18 client and PSR-17 factories. Java: `java.net.http.HttpClient` (proxy via its builder). Go: `*http.Client`. |
| `tokenStore` | in-memory | §3.4. |
| `logger` | none | Receives redacted events only (§3.5). |
| `userAgentSuffix` | none | Appended to `paypetal-<lang>/<version>`. |

Base URLs: sandbox `https://sandbox.paypetalhq.xyz`, production `https://connect.paypetal.co`.

## 3. Authentication

### 3.1 Login

```
POST {baseUrl}/api/auth/login
Content-Type: application/json
(no Authorization header, ever: see MISMATCHES M8)

{"base64Hashed": base64std("{secretKey}:{appId}")}   // padded, no line breaks
→ 200 {status:"success", responseCode:"00", responseData:{accessToken, expireAt}}
```

- `expireAt` is ISO-8601 with an offset (`2027-01-01T10:00:00.000+00:00`), normally now + 7 days. The SDK
  parses both the `+00:00` and `Z` forms.
- Login failures always raise `AuthenticationError` **[Q19]**, carrying the server's `code`:
  - `invalid_credentials`
  - `invalid_authorization`
  - `your_business_not_permitted_to_use_this_service`
- A 429 on login raises `RateLimitError` after the normal Retry-After handling.

### 3.2 Token lifecycle

1. **Lazy.** No network call at construction.
2. **Single-flight.** Every caller that needs a token awaits the same in-flight login promise, future or
   lock. Two concurrent first calls produce **one** login. This is covered by fixture `auth/concurrent-login`.
3. **Proactive renewal.** A token is reused while `now < expireAt − 1h`. Beyond that, one caller logs in
   and the others wait on the same single flight.
4. **401 on an API call** (`token_expired`, `invalid_token`, `missing_token`): discard the token **only if
   it is still the one that failed**, so that two concurrent 401s cause one login. Then re-login (single
   flight) and replay the request **once**.
   - Safe for every endpoint, money-moving ones included, because the JWT filter rejects before any
     controller code runs (`API/auth/filter/JwtAuthFilter.java`).
   - A second 401 raises `AuthenticationError`.
   - The 401 replay does not consume the retry budget.
5. **No refresh endpoint exists.** Renewal is always a fresh login.

### 3.3 Clock safety

The SDK records the local time at login and uses `min(expireAt, loginTime + 7d)`, with `expireAt` parsed
as absolute. Server/client clock skew larger than 1h only leads to a 401, which step 4 handles.

### 3.4 Token store

```
interface TokenStore {
  get(key): {accessToken, expireAt} | null
  set(key, value, ttlSeconds)
  delete(key)
}
```

- **Key:** `paypetal:token:v1:{environment}:{hash12(baseUrl)}:{appId}`. It never includes the secret
  **[Q29]**. `hash12` = first 12 hex characters of SHA-256 of the base URL.
- **TTL:** `expireAt − now − 1h`.
- **Default:** a process-local in-memory map.
- **PHP:** every request is a fresh process under PHP-FPM, so an in-memory store logs in on **every**
  request and quickly hits the login rate limit. `PsrSimpleCacheTokenStore(CacheInterface $cache)` is
  provided, and the README explains why to use it (APCu or Memcached; its main example is a Redis TokenStore). Without a PSR-16 cache, a
  warning is logged once per process when running under FPM.
- **Python async and Go:** the stores are concurrency-safe.
- The single-flight guarantee is per process. Cross-process stores reduce logins but do not guarantee one.

### 3.5 Secret hygiene

- `secretKey`, `accessToken`, the `base64Hashed` body, the `Authorization` header and every `code` field
  (payout and release authorization codes) are **never** logged, put in errors, or shown by
  `toString`/`repr`/`var_dump`/`__debugInfo`/`String()`/`GoString()`.
- Implementation:
  - Every language wraps secrets in a `Secret` type whose string form is `"[REDACTED]"`.
  - The debug logger runs a redaction pass over headers and bodies using a deny-list (`authorization`,
    `secretKey`, `base64Hashed`, `accessToken`, `code`).
- A fixture-driven test (`security/no-secret-leak`) runs every fixture with a capturing logger and asserts
  that the made-up secret, token and code strings never appear in the logs, in error strings, or in the
  string form of the client.
- Every README opens with **"Server-side only. Never ship your secret key to a browser or mobile app."**

## 4. Requests and responses

- Every call goes to `{baseUrl}{path}` with `Authorization: Bearer <token>`, `Accept: application/json`,
  `User-Agent`, and `Content-Type: application/json` on bodies.
- Path parameters are percent-encoded and are never empty: an empty value raises `ValidationError` locally.
- **Envelope.**
  - Success = `status == "success"` and HTTP 2xx. The SDK returns typed `responseData`.
  - Anything else goes to §8.
  - `responseCode` and `message` are kept on the response metadata.
- **Response metadata** is available without changing the return type:
  - Node: `const {data, response} = await client.payouts.create(...).withResponse()`. Plain `await` gives `data`.
  - Python: `client.payouts.with_raw_response.create(...)` returns `.parsed`, `.status_code`, `.headers`.
  - PHP: `$client->lastResponse()`, and `ApiResponse` via `->withResponse()`.
  - Java: `client.payouts().createWithResponse(params)` returns `ApiResponse<Payout>`.
  - Go: every method returns `(*T, error)`. `T` embeds `paypetal.ResponseMeta{StatusCode, Header}`.
- **Tolerance.**
  - Unknown fields are kept (Node and Python: on the object; PHP: `->raw()`; Java: `getAdditionalProperties()`;
    Go: `Raw json.RawMessage`).
  - Unknown enum values are kept as their string (Node: `Status | (string & {})`; Python: `str` subclass enum
    with a fallback; Java: an `UNKNOWN` constant plus `rawValue()`; Go: string types).
- **`metadata` normalisation [Q24].** If a TrustCore or TrustVault `metadata` field arrives as a string that
  parses to a JSON object, the SDK exposes the object. The original string stays available in raw form.

## 5. Money

- **Requests.**
  - Amount parameters accept a decimal string matching `^\d+(\.\d{1,2})?$`, greater than 0.
  - Python also accepts `Decimal`; Java also accepts `BigDecimal`. Both are checked for scale ≤ 2 and
    serialised with `toPlainString`, never `float`.
  - Numbers (`number`/`float`/`double`) are **rejected** with `ValidationError` in every language.
  - Validation happens before any network call.
- **Responses.** Every JSON number is decoded without passing through binary floating point, **except**
  fields the spec types as `integer`: `totalElements`, `totalPages`, `pageNumber`, `pageSize`, `sequence`,
  `milestoneSequence`.
  - Node: string. Uses `JSON.parse` with a reviver reading `context.source` (source-text access, on by
    default in Node 22). A startup self-check falls back to a small in-house lossless parser if that is
    unavailable. No dependency.
  - Python: `decimal.Decimal` via `json.loads(parse_float=Decimal, parse_int=…)`.
  - PHP: string. `json_decode(..., JSON_BIGINT_AS_STRING)` is not enough for decimals, so a small number-
    preserving decoder rewrites the numeric tokens of the raw text to strings first. No dependency.
  - Java: `BigDecimal` via Jackson `USE_BIG_DECIMAL_FOR_FLOATS` and BigDecimal-typed fields.
  - Go: `paypetal.Amount` (a string type) via `json.Decoder.UseNumber()`. It has helpers `.String()`,
    `.Kobo() (int64, error)` and `.Cmp`.
- **Currency** is `"NGN"` only **[Q4 decided]**. It is optional and defaults to `"NGN"`. Any other value raises `ValidationError` before sending. Responses keep whatever string the server returns.
- No SDK code ever does arithmetic on amounts.

## 6. Pagination

- All list endpoints are **1-based** `page` and `size`, returning `{content[], totalElements, totalPages,
  pageNumber, pageSize}`. Defaults: payouts, customers, sub-wallets and TrustVault 20; TrustCore and payout accounts 10.
  The payouts `size` is capped at 100.
- `list(params)` returns one `Page<T>`, with `items`, `totalElements`, `totalPages`, `page`, `size` and `hasMore()`.
- `listAutoPaging(params)` / iteration (Node `for await`, Python `for`/`async for`, PHP `Generator`,
  Java `Iterable<T>`, Go `iter.Seq2[T, error]` with a `*Iter` fallback for Go < 1.23) walks pages from
  `params.page ?? 1` until `page ≥ totalPages` or an empty page.
  - Lists are newest-first offset pages, so an item inserted mid-walk shifts later pages. The iterator
    therefore **dedupes by id** and documents that it can miss at most the items created during the walk.
  - The iterator retries per page under GET rules.
  - A hard ceiling of 10 000 pages protects against a server that never ends.

## 7. Retries and the double-payment proof

### 7.1 Engine (same in every language)

```
attempt(req):
  for n in 0..maxRetries:
    try send
    on 401 (once per call, not counted)           → re-login, resend
    on 429                                        → sleep(Retry-After, else backoff); continue   (all endpoints)
    on NOT_SENT (DNS, refused, TLS handshake)     → backoff; continue                            (all endpoints) [Q16]
    on timeout / reset / 5xx / non-JSON 502-504   → if policy == RETRY: backoff; continue
                                                    else raise error(outcomeUnknown = policy != READ)
    on other 4xx                                  → raise (never retried)
  raise last error (outcomeUnknown = policy != READ and last failure was ambiguous)
backoff(n) = random(0, min(8s, 0.5s · 2^n))     // full jitter
```

- **429 is safe for every endpoint.** Both rate limiters reject before any handler side effects:
  - the global filter (`API/auth/filter/RateLimitFilter.java`), which sends `X-RateLimit-*` and `Retry-After`;
  - the `@RateLimit` aspect (`API/core/validation/RateLimitAspect.java`), which runs before the method body.
- `Retry-After` is in seconds. When it is longer than `maxRetryAfter`, the SDK raises `RateLimitError(retryAfter)` instead of sleeping.
- **Policies:** `READ` (retry), `IDEMPOTENT_CREATE` (retry with a pinned reference), `NO_RETRY` (raise
  `outcomeUnknown`). A policy is fixed per method and cannot be overridden per call. Developers can only
  lower `maxRetries`.

### 7.2 Reference pinning

For `IDEMPOTENT_CREATE` methods:
- If the developer omits the reference, the SDK generates `pp_sdk_` + 32 lowercase hex characters from a
  CSPRNG. That is 39 characters: it meets the 14-character minimum for payments and collections, the
  64-character maximum for payouts, and the `[A-Za-z0-9_.-]` charset.
- It is generated **once per method call**, reused for every retry, and exposed as `result.reference`
  (or `referenceId`) and as `error.reference` on **every** error from that call, including local validation errors.
- References are random rather than derived, because references are global, not per-merchant (M6).

### 7.3 Per-endpoint proof

**Legend:** ✅ proven safe to auto-retry · ⛔ not auto-retried (`outcomeUnknown` on timeout or 5xx) · R = read.

| Method | HTTP | Money at this call? | What stops a double effect (evidence) | Policy |
|---|---|---|---|---|
| `payouts.create` | `POST /api/v1/payouts` | Debit is deferred until authorize, or happens immediately when no authorization is required | Unique `(business_id, reference)`, `saveAndFlush`, catch → replay if `sourceId`/`amount`/`bankCode`/`accountNumber` match, else `reference_already_used` (`API/payout/PayoutHandler.java:170-207`). Debit is ledger-idempotent on `debitReference`. Proven, including concurrent duplicates. | ✅ `IDEMPOTENT_CREATE` (`reference`) |
| `payouts.authorize` | `POST /api/v1/payouts/{id}/authorize` | Yes | Atomic `UPDATE … WHERE status = AWAITING_AUTHORIZATION` (`PayoutHandler.java:254-255`), so a double debit is impossible. But a repeat returns `payout_not_awaiting_authorization`, not the payout (M14), so a retry would give a misleading error. | ⛔ (your rule). Error hint: "call `payouts.retrieve(id)`" |
| `payouts.resendCode` | `POST /api/v1/payouts/{id}/resend-code` | No (SMS/e-mail) | Cooldown `resend_too_soon`. A retry could invalidate the code just sent. | ⛔ |
| `payments.create` | `POST /api/v1/pay/initiate` | No (creates a pending link) | Same reference → **replay** of the existing transaction (`API/developer/DeveloperHandler.java:110-115`). Race: check-then-insert, no unique index (M5). SDK retries are sequential (one in flight), so the SDK never causes the race. | ✅ `IDEMPOTENT_CREATE` (`reference`) **[Q12]** |
| `collections.create` | `POST /api/v1/collect/initiate` | No (opens a virtual account) | Same reference → **replay** while pending and cached (`API/developer/collect/CollectHandler.java:69-82`). Same race as above. A retry after the first attempt timed out *during* the provider call (`:120`) can open a second account only if the first insert never happened, and then the first account is orphaned, unreferenced and unpayable. | ✅ `IDEMPOTENT_CREATE` (`reference`) **[Q12]** |
| `trustCore.create` (initiator = customer `cust_…`) | `POST /api/v1/escrow/trustcores` | No (creates a pending checkout) | While unpaid, a repeat replays the pending transaction and `paymentUrl` (`TrustCoreHandler.java:139-158`). Once funded, it returns `agreement_exists`. | ✅ `IDEMPOTENT_CREATE` (`referenceId`) |
| `trustCore.create` (initiator = sub-wallet) | same | **Yes, debits the sub-wallet at create** | **Nothing.** The debit (`TrustCoreHandler.java:807`) happens before the row exists and has no idempotency key (`SubwalletIntegration.java:54`). The unique `reference` fires only after the money moved (M1). | ⛔ **[Q11]**. The decision is made client-side on `^cust_[a-z0-9]{14}$` |
| `trustCore.complete` | `PUT …/trustcore/{reference}/complete` | Yes (payout) | Row-locked claim (`API/escrow/trustcore/ReservationOps.java:125`). A concurrent duplicate gets `payout_in_progress`. Safe, but your rule puts it in the no-retry class. | ⛔ |
| `trustCore.refund` | `PUT …/trustcore/{reference}/refund` | Yes | Row-locked claim (`ReservationOps.java:246`) → `refund_in_progress`. | ⛔ |
| `trustCore.releaseMilestone` | `PUT …/trustcore/{reference}/milestones/{milestoneId}/release` | Yes | Bank path: `SELECT FOR UPDATE` and deterministic `MilestoneReferences`, so safe. **Wallet path (`000000`): not safe.** The credit reference is fresh on each call (`TrustCoreHandler.java:576`), and on an unknown outcome it returns `wallet_credit_failed` with the milestone left PENDING (M2). | ⛔. `wallet_credit_failed` is flagged `outcomeUnknown = true` **[Q13]** |
| `trustVault.create` | `POST /api/v1/escrow/trustvault/agreement` | No | Global unique `idempotency_key`, with replay for the same merchant (`API/escrow/db/entity/Agreement.java:46`, `TrustVaultHandler.java`). | ✅ `IDEMPOTENT_CREATE` (`referenceId`) |
| `trustVault.requestReleaseCode` / `requestMilestoneReleaseCode` | `PUT …/release/auth` | No (sends a code to the customer) | A new code replaces the old one, so a retry could invalidate the code the customer just received. | ⛔ |
| `trustVault.release` / `releaseMilestone` | `PUT …/release` | Yes | Row-lock claim plus deterministic credit reference `TV-RELEASE-{business}-{reference}-{milestoneId}`, so a double credit is impossible. An unknown outcome returns **400** with code `the_release_is_being_confirmed_contact_support_if_it_doesn_t_reflect_shortly` (M4). | ⛔. That code is flagged `outcomeUnknown = true` |
| `customers.create` | `POST /api/v1/customer` | No | Duplicate e-mail/phone check (not a unique key). | ⛔ (your rule) |
| `subWallets.create` | `POST /api/v1/account/subwallet/create` | No | `reference` is required. Uniqueness is enforced in the wallet service (not read). | ⛔ (your rule). The developer supplies `reference` (required by the docs); the SDK does **not** generate it |
| `customers.update`, `customers.delete`, `payoutAccounts.add`/`update`/`remove` | PUT/DELETE/POST | No | — | ⛔ (all other writes) |
| `banks.resolveAccount` | `POST /api/v1/account/bank/validate` | No | No side effects except a cache. | R **[Q15]** |
| All `GET`s | — | No | — | R |

**Outcome-unknown codes** (matched on `code`, whatever the HTTP status, on the listed methods only):
- `trustVault.release*`: `the_release_is_being_confirmed_contact_support_if_it_doesn_t_reflect_shortly`
- `trustCore.releaseMilestone`: `wallet_credit_failed`
- `trustCore.complete` / `refund`: HTTP 5xx with `internal_error` (M20)

These codes are fragile (M12), so a fixture pins each of them, and the backend should give them stable codes **[Q17]**.

## 8. Errors

```
PayPetalError (base)
  httpStatus, type, code, param, message, reference, outcomeUnknown, requestId?, raw
  ├─ ValidationError         type validation_error (400)
  ├─ NotFoundError           type resource_not_found, or HTTP 404 (incl. endpoint_not_found)
  ├─ ConflictError           type conflict_error
  ├─ PaymentError            type payment_error
  ├─ AuthenticationError     type authentication_error, HTTP 401, any login failure
  ├─ RateLimitError          HTTP 429, + retryAfter (seconds)
  ├─ InvalidRequestError     type invalid_request_error, HTTP 405, any other 4xx
  ├─ ServerError             type api_error / server_error, or HTTP 5xx
  └─ ConnectionError         no response (DNS, refused, TLS, timeout, reset); outcomeUnknown per §7
```

- **Mapping order:** `responseData.type` → class; otherwise HTTP status → class; otherwise `ServerError`.
  `message` is never inspected.
- Login failures are always `AuthenticationError` **[Q19]**.
- **Non-JSON bodies** (nginx 502/504 HTML, or the unknown-merchant leak in M36) become
  `ServerError`/`ConnectionError` with `code = "non_json_response"` and the body truncated to 500
  characters, redacted.
- `reference` is set whenever the call had one, generated or supplied.
- `outcomeUnknown` messages always end with: *"The request may have succeeded. Check its state with
  `<retrieve method>` before retrying."*
- Error codes are exposed as raw strings. Constants are published only for codes both documented and emitted **[Q20]**.

## 9. Webhooks

- `webhooks.constructEvent(rawBody, signatureHeader, secretOrSecrets, {tolerance?})`:
  1. `rawBody` must be bytes or a string exactly as received. Passing a parsed object raises a clear error
     explaining how to get the raw body.
  2. The header value is trimmed and must be 64 lowercase hex characters (uppercase is accepted after
     lowercasing); otherwise `SignatureVerificationError`.
  3. For each secret, compute HMAC-SHA256(secret, rawBody) and compare **in constant time** (Node
     `timingSafeEqual`, Python `hmac.compare_digest`, PHP `hash_equals`, Java `MessageDigest.isEqual`, Go
     `hmac.Equal`). Every secret is tried, without short-circuiting on length.
  4. Only after a match, parse JSON with money rules (§5) and `metadata` normalisation (§4).
  5. Optional `tolerance` checks the body's `timestamp`. It is off by default **[Q23]**.
- **Typed events:**
  - `payment.completed`
  - `trustcore.payment.paid`, `trustcore.payment.completed`, `trustcore.payment.refund`
  - `trustcore.milestone.released`, `trustcore.milestone.failed`
  - `trustvault.milestone.released`, `trustvault.payment.completed`
  - `payout.successful`, `payout.failed`

  Anything else becomes `UnknownEvent{event, data}`. Discriminated union keyed on `event`.
- `webhooks.dedupeKey(event)` = `event:reference`, plus `:milestoneId` for `*.milestone.*` events. The
  milestoneId comes from the top level (TrustCore) or `milestone.milestoneId` (TrustVault) **[Q7]**.
  `*.failed` handling depends on **[Q22]**.
- `webhooks.verifySignature(...)` returns a boolean, for frameworks that parse the body themselves.
- **Framework examples** (README, each showing how to get the raw body):
  - Express: `express.raw({type:'application/json'})`
  - Next.js route handler: `await req.text()`
  - FastAPI: `await request.body()`
  - Django: `request.body` with `@csrf_exempt`
  - Laravel: `$request->getContent()`, excluded from CSRF
  - Spring Boot: `@RequestBody byte[]` or `String`
  - Go net/http: `io.ReadAll(http.MaxBytesReader(...))`
- **README guidance:**
  - respond 2xx fast (no response timeout is enforced server-side, M21, but the docs say 15 s);
  - deliveries are at most 3 attempts in total (M22);
  - `payout.failed` is not sent on EXPIRED **[Q8]**;
  - the signing key is the webhook secret (`webhookSecret`), not the API secret key; rotate by passing both secrets.

## 10. Resource methods

camelCase shown; each language uses its own convention (Python/PHP-snake where idiomatic).

| Resource | Method | HTTP |
|---|---|---|
| customers | `create({fullname, email, phoneNumber})` | POST `/api/v1/customer` |
| | `retrieve(customerId)` | GET `/api/v1/customer/{customerId}` |
| | `update(customerId, {fullname?, email?, phoneNumber?})` | PUT `/api/v1/customer/{customerId}` |
| | `delete(customerId)` | DELETE `/api/v1/customer/{customerId}` |
| | `list({page?, size?})` + auto-paging | GET `/api/v1/customer/all` |
| payments | `create({amount, currency, description, redirectUrl, reference?, metadata?})` → `PaymentLink` | POST `/api/v1/pay/initiate` |
| collections | `create({amount, currency, description, destinationAccountId?, reference?, metadata?})` → `Collection` | POST `/api/v1/collect/initiate` |
| transactions | `retrieve(referenceOrId)` **[Q14]** | GET `/api/v1/transaction/{id}` |
| banks | `list()` | GET `/api/v1/account/banks` |
| | `resolveAccount({accountNumber, bankCode})` | POST `/api/v1/account/bank/validate` |
| subWallets | `create({name, currency, reference})` | POST `/api/v1/account/subwallet/create` |
| | `retrieve(reference)` | GET `/api/v1/account/subwallet?recordId=` |
| | `list({page?, size?})` + auto-paging | GET `/api/v1/account/subwallets` |
| payouts | `create({sourceId, amount, bankCode, accountNumber, description?, reference?})` | POST `/api/v1/payouts` |
| | `retrieve(id)` | GET `/api/v1/payouts/{id}` |
| | `list({page?, size?})` + auto-paging | GET `/api/v1/payouts` |
| | `authorize(id, code)` | POST `/api/v1/payouts/{id}/authorize` |
| | `resendCode(id)` | POST `/api/v1/payouts/{id}/resend-code` |
| | `getWallet()` | GET `/api/v1/account/payout-wallet` |
| payoutAccounts | `list({page?, size?})` + auto-paging | GET `/api/v1/escrow/payout-accounts` |
| | `add(customerId, {accountNumber, bankCode})` | POST `/api/v1/escrow/payout-accounts/{customerId}` |
| | `update(customerId, {accountNumber, bankCode})` | PUT `…/{customerId}` |
| | `remove(customerId)` | DELETE `…/{customerId}` |
| trustCore | `create({initiator, counterparty, currency, amount, description, redirectUrl, merchantCharge?, milestone?, metadata?, referenceId?})` | POST `/api/v1/escrow/trustcores` |
| | `retrieve(reference)` | GET `/api/v1/escrow/trustcore/{reference}` |
| | `list({page?, size?})` + auto-paging | GET `/api/v1/escrow/trustcores/all` |
| | `listForCustomer(customerId, {page?, size?})` + auto-paging | GET `/api/v1/escrow/trustcores?customerId=` |
| | `complete(reference)` | PUT `…/trustcore/{reference}/complete` |
| | `refund(reference)` | PUT `…/trustcore/{reference}/refund` |
| | `listMilestones(reference)` | GET `…/trustcore/{reference}/milestones` |
| | `releaseMilestone(reference, milestoneId)` | PUT `…/milestones/{milestoneId}/release` |
| trustVault | `create({customerId, currency, amount, type, feePayer, description, redirectUrl, milestone?, metadata?, referenceId?})` | POST `/api/v1/escrow/trustvault/agreement` |
| | `retrieve(reference)` | GET `…/agreement/{reference}` |
| | `list({page?, size?})` + auto-paging | GET `/api/v1/escrow/trustvault/agreements` |
| | `requestReleaseCode(reference)` | PUT `…/agreement/{reference}/release/auth` |
| | `release(reference, code)` | PUT `…/agreement/{reference}/release` |
| | `requestMilestoneReleaseCode(reference, milestoneId)` | PUT `…/milestones/{milestoneId}/release/auth` |
| | `releaseMilestone(reference, milestoneId, code)` | PUT `…/milestones/{milestoneId}/release` |
| webhooks | `constructEvent`, `verifySignature`, `dedupeKey` | local |
| sandbox | `simulateTransfer(...)` **[Q5]**: not in 0.1.0 unless approved. Always refuses in production. | — |

Client-side validation (before any network call) uses only patterns in the spec:
- amount pattern;
- `bankCode` `^\d{3,6}$`;
- `accountNumber` `^\d{10}$`;
- codes `^\d{6}$`;
- `sourceId` `^[A-Za-z0-9-]{1,64}$`;
- payout `reference` `^[A-Za-z0-9_.-]{0,64}$`;
- payment/collection `reference` length ≥ 14.

Server limits that are not in the spec (₦1,000 escrow minimum, payout min/max) are **not** enforced client-side.

## 11. Public interface sketches

### Node (TypeScript) — `paypetal`
```ts
import PayPetal, { PayPetalError, OutcomeUnknown } from 'paypetal';

const client = new PayPetal({ environment: 'sandbox' });            // appId/secretKey from env
const link = await client.payments.create({
  amount: '2500.00', currency: 'NGN', description: 'Order 1001',
  redirectUrl: 'https://shop.example/return',
});
link.paymentUrl; link.reference;                                     // generated pp_sdk_… if omitted

const payout = await client.payouts.create({
  sourceId: 'sw_ref_1', amount: '15000', bankCode: '000013', accountNumber: '0123456789',
});
await client.payouts.authorize(payout.id, '123456');

for await (const c of client.customers.list({ size: 50 })) { /* auto-paging */ }
const page = await client.customers.list({ page: 2 });              // Page: data, totalPages, hasNextPage()

const event = client.webhooks.constructEvent(rawBody, req.headers['x-paypetal-signature'], [newSecret, oldSecret]);
switch (event.type) { case 'payout.failed': event.data.failureCode; break; case 'unknown': event.eventName; }

try { /* … */ } catch (e) {
  if (e instanceof PayPetalError && e.outcomeUnknown) { /* check state first */ }
}
```
- Typing: `list()` returns `PagePromise<T>`, which is awaitable (gives `Page<T>`) and async-iterable.
- Packaging: dual ESM/CJS via `exports`, `.d.ts`, zero runtime dependencies (global `fetch` and `node:crypto`).

### Python — `paypetal`
```python
from paypetal import PayPetal, AsyncPayPetal, errors
from decimal import Decimal

client = PayPetal(environment="sandbox")
link = client.payments.create(amount="2500.00", currency="NGN", description="Order 1001",
                              redirect_url="https://shop.example/return")
payout = client.payouts.create(source_id="sw_ref_1", amount=Decimal("15000"),
                               bank_code="000013", account_number="0123456789")
client.payouts.authorize(payout.id, "123456")
for c in client.customers.list(size=50).auto_paging_iter(): ...
event = client.webhooks.construct_event(raw_body, sig, secrets=[new_key, old_key])

async with AsyncPayPetal(environment="sandbox") as aclient:
    async for c in aclient.customers.list(): ...
```
- Request and response models are `TypedDict`s and frozen dataclasses with `extra` kept, and are fully typed (`py.typed`).
- Dependency: **`httpx`** only (sync and async in one client, proxies, timeouts).

### PHP — `paypetal/paypetal-php`
```php
use PayPetal\PayPetalClient;
use PayPetal\TokenStore\PsrSimpleCacheTokenStore;

$client = new PayPetalClient([
    'environment' => 'production',
    'tokenStore'  => new PsrSimpleCacheTokenStore($psr16Cache),   // strongly recommended under FPM
]);
$link   = $client->payments->create(['amount' => '2500.00', 'currency' => 'NGN',
             'description' => 'Order 1001', 'redirectUrl' => 'https://shop.example/return']);
$payout = $client->payouts->create([...]);
$client->payouts->authorize($payout->id, '123456');
foreach ($client->customers->list(['size' => 50])->autoPagingIterator() as $c) { }
$event  = $client->webhooks->constructEvent($request->getContent(), $sig, [$new, $old]);
```
- Dependencies: `psr/http-client`, `psr/http-factory`, `psr/simple-cache` (interfaces only), and
  `php-http/discovery` to find the developer's installed PSR-18 client. The README suggests Guzzle or Symfony HttpClient.
- Readonly model classes with `->raw()`.

### Java — `africa.paypetal:paypetal-java`
```java
PayPetalClient client = PayPetalClient.builder()
    .environment(Environment.SANDBOX)
    .appId(System.getenv("PAYPETAL_APP_ID"))
    .secretKey(System.getenv("PAYPETAL_SECRET_KEY"))
    .timeout(Duration.ofSeconds(30))
    .build();

PaymentLink link = client.payments().create(PaymentCreateParams.builder()
    .amount("2500.00").currency(Currency.NGN).description("Order 1001")
    .redirectUrl("https://shop.example/return").build());
Payout p = client.payouts().create(PayoutCreateParams.builder()
    .sourceId("sw_ref_1").amount(new BigDecimal("15000")).bankCode("000013")
    .accountNumber("0123456789").build());
client.payouts().authorize(p.getId(), "123456");
for (Customer c : client.customers().list(ListParams.builder().size(50).build()).autoPagingIterable()) { }
Event e = client.webhooks().constructEvent(rawBody, sig, List.of(newKey, oldKey));
```
- Sync only in 0.1.0 (`*Async` returning `CompletableFuture` is possible later).
- Dependency: **Jackson databind** (exact BigDecimal, unknown-field tolerance, polymorphic events). Java 11 has no JSON API.
- `java.net.http.HttpClient`.

### Go — `github.com/PayPetal/paypetal-go` [Q27]
```go
client, err := paypetal.NewClient(paypetal.Config{Environment: paypetal.Sandbox}) // env vars for creds
link, err := client.Payments.Create(ctx, &paypetal.PaymentCreateParams{
    Amount: "2500.00", Currency: paypetal.NGN, Description: "Order 1001",
    RedirectURL: "https://shop.example/return",
})
payout, err := client.Payouts.Create(ctx, &paypetal.PayoutCreateParams{ /* … */ })
_, err = client.Payouts.Authorize(ctx, payout.ID, "123456")
for c, err := range client.Customers.ListAutoPaging(ctx, &paypetal.ListParams{Size: 50}) { _ = c; _ = err }
ev, err := webhook.ConstructEvent(body, r.Header.Get("X-PayPetal-Signature"), []string{newSecret, oldSecret})
var pe *paypetal.Error
if errors.As(err, &pe) && pe.OutcomeUnknown { /* check state */ }
```
- Every call takes `context.Context` (cancellation counts as an unknown outcome on writes).
- Errors are `*paypetal.Error` with `Kind` (Validation, NotFound, …) plus `errors.Is` sentinels.
- Standard library only.

## 12. Dependencies

| SDK | Runtime dependencies | Why |
|---|---|---|
| Node | none | Node 22 has `fetch`, `crypto`, `AbortSignal.timeout`. |
| Python | `httpx` | One client for sync and async with timeouts and proxies; `urllib` has no async. |
| PHP | `psr/http-client`, `psr/http-factory`, `psr/simple-cache`, `php-http/discovery` | PSR-18/16 were required by you; discovery avoids forcing Guzzle. |
| Java | `com.fasterxml.jackson.core:jackson-databind` | No JSON in the JDK; needed for exact `BigDecimal` and unknown fields. |
| Go | none | stdlib. |

## 13. Shared fixtures (`spec/fixtures/`)

- **Format:** one JSON file per case.
  ```
  { name, description, config: {environment, baseUrl:"mock", maxRetries, timeoutMs, clock},
    steps: [ { call: "payouts.create", args: {...},
               expect_requests: [ {method, path, headers_match, body_match} ],
               responses: [ {status, headers, body | raw | "timeout" | "reset" | "not_sent"} ],
               expect: {result_match} | {error: {class, code, httpStatus, outcomeUnknown, reference, retryAfter}} } ] }
  ```
- Each SDK has a small runner with a mock transport and a fake clock (no real sleeps).
- **Coverage:**
  - auth: login body encoding, lazy login, renewal at `expireAt − 1h`, concurrent single login, 401 → one re-login and retry, second 401 → error, `invalid_credentials` → AuthenticationError, no Authorization header on login;
  - each error class and fallback (non-JSON 502, 405, 404 endpoint_not_found);
  - 429 with and without Retry-After, and above `maxRetryAfter`;
  - timeouts for each policy, with `outcomeUnknown` on NO_RETRY;
  - pinned reference reused across retries, and generated-reference format;
  - pagination and dedupe;
  - money: `1e2`, `0.10`, `12345678901234567.89` stay exact; float input rejected;
  - unknown fields and enums;
  - metadata string normalisation;
  - webhooks: valid, tampered body, wrong key, rotated key list, uppercase hex, missing header, unknown event, dedupe keys for every event;
  - secret-leak scan;
  - sandbox refusing to run in production.
- **Made-up data only:** `app_test_…`, `sk_test_fixture_…`, example.com, account numbers `0123456789`, and so on.

## 14. CI and release (each package)

- **CI:**
  - lint and format;
  - type check (tsc, mypy --strict and pyright, phpstan max, javac -Werror and SpotBugs, go vet and staticcheck);
  - unit and fixture tests on the supported runtime matrix;
  - dependency audit (npm audit, pip-audit, composer audit, OWASP dependency-check, govulncheck);
  - secret scan (gitleaks).
- Optional live sandbox tests run only when `PAYPETAL_SANDBOX_APP_ID` and `PAYPETAL_SANDBOX_SECRET_KEY` are
  set. They hard-fail if the base URL is not the sandbox host.
- Release (Phase 4) uses trusted publishing (npm provenance, PyPI OIDC, Packagist webhook, Maven Central portal
  with GPG, Go tags). **Nothing is published without your explicit approval.**

## 15. Known limits and untested items (to be reported honestly per SDK)

- Behaviour that depends on config values I did not read (payout fees and limits, forward headers) **[Q30]**.
- The narrow payment/collection race (M5) cannot be prevented client-side.
- `outcomeUnknown` codes matched on message slugs (§7.3) break if the backend rewords those messages.
- Webhook dedupe for repeated `*.failed` events **[Q22]**.
- Sandbox resource **[Q5]**.

## 16. Implementation notes (Node, Phase 2)

These are the decisions made while building Node. The other four SDKs mirror them.

- **Webhook events** are `{type, data}`. `type` is the event name, or `'unknown'` with `eventName` for events
  newer than the SDK. This gives clean narrowing in TypeScript and maps to sealed classes or enums elsewhere.
- **Create results** carry the pinned reference at the top level: `reference` for payments and collections,
  `referenceId` for TrustCore and TrustVault. Payouts already return `reference`.
- **TrustCore customer-funded create replays** the pending transaction on a repeat (`TrustCoreHandler.java:139-158`),
  so no special conflict handling is needed.
- **Currency** is optional and always sent as `"NGN"`. Anything else is rejected locally (Q4).
- **Logger** events carry no bodies or headers at all, only method, path, status, attempt, delay and reason.
  Error messages and `raw` are scrubbed of the secret key and the base64 login string.
- **Redirects** are refused (`redirect: 'error'`), so credentials can never be replayed to another host.
- **Fixtures** live in `spec/fixtures` (150 files from `spec/tools/build_fixtures.py`) and are copied into
  `node/test/fixtures` by `scripts/sync-fixtures.mjs`. CI fails if the copy drifts.

## 17. Implementation notes (Java, Phase 3, 2026-12-23)

Deviations from §11 (Java) and §12, all deliberate:

- **JSON:** `jackson-core` (streaming) instead of `jackson-databind`. The SDK builds maps, lists and `BigDecimal`
  itself, so no data binding or polymorphic typing is on the classpath. Integer keys (§5) become `Long`.
- **Status fields are `String`**, not enums with `UNKNOWN`, matching Python and PHP. Enums can come in a minor
  release.
- **`...WithResponse`** variants on every method return `ApiResponse<T>`. There is no client-wide "last response".
- **Builders accept the environment as `Environment` or as a string** (`"sandbox"`/`"production"`), so an invalid
  value is a runtime `ValidationException` (fixture `auth/invalid-environment`).
- **Thread interruption** surfaces as `ConnectionException` with code `interrupted`. It is never retried, the
  interrupt flag is restored, and it is outcome-unknown for non-GET calls that are not reads.
- Exceptions are unchecked, never carry a cause (`initCause` throws), and have transient `headers`/`raw`.
- Default `HttpClient` is HTTP/1.1, `Redirect.NEVER`, connect timeout = `timeout`; per-request timeout = `timeout`.
- Logging is `System.Logger` (`africa.paypetal`, DEBUG), with no SLF4J dependency.
- The Maven wrapper pins the `.zip` distribution's SHA-256, so it needs `unzip`. Without it, the wrapper falls back
  to `.tar.gz` and fails the check.

Fixture spec changes made during the Java port (Node, Python and PHP re-synced and still passing):

- `money/amount-number-rejected` and `money/amount-integer-number-rejected` now set `staticRejectionAllowed`. Java
  and Go cannot pass a JSON number to a typed amount.
- New webhook case "rotated keys: the first secret matches". Without it, an implementation that only kept the
  last secret's result passed (found by mutation testing).

All four SDKs' `.gitleaks.toml` now allowlist the made-up `tv-fixture-key-N` idempotency keys. gitleaks flagged
them as `generic-api-key`, which would have failed every CI secret scan.

## 18. Implementation notes (Go, Phase 3, 2026-12-23)

Module `github.com/PayPetal/paypetal-go` (package `paypetal`, plus `webhook`), Go 1.23+, standard library only.
Deviations from §11 (Go), all deliberate:

- **Status and headers** come from a call option, `paypetal.CaptureResponse(&res)`, instead of `...WithResponse`
  twins. Every method takes `opts ...CallOption`.
- **One error type**, `*paypetal.Error`, with `Kind` and `errors.Is` sentinels (`ErrNotFound`, ...). It never
  wraps the underlying HTTP error. A caller context that ends gives `KindConnection` with code `canceled` or
  `timeout`; it is never retried and is checked before every attempt (Go's `select` picks randomly when both
  the lock and `ctx.Done()` are ready, which let one request through in a flaky test).
- **Money and amounts are `string`**. Response numbers are rewritten as exact plain decimal strings; exponents
  above 1000 keep their literal form, so one `1e999999` cannot allocate a megabyte.
- **Optional values:** `ListParams` and `Config.MaxRetries` use `*int` (`paypetal.Int`), because page 0 must be
  rejected and `MaxRetries: 0` must mean "no retries". `CustomerUpdateParams` and milestone descriptions use
  `*string`. A nil `Milestones` slice means none; an empty non-nil slice is rejected.
- **Models** are generated (`spec/tools/gen_go_models.py`, from the Python types). Each has a `Raw map[string]any`
  holding every field as sent. The TrustCore webhook initiator is `Initiator *Customer` or `InitiatorID string`.
- **Webhooks** live in the `webhook` package and take the secrets explicitly; there is no client method, because
  `webhook` imports `paypetal`.
- The secret key lives only in closures. `Client` implements `fmt.Formatter`, `GoString` and `MarshalJSON`.
- The default transport copies the caller's `*http.Client`, ignores its `Timeout` (per-attempt context timeout
  instead) and never follows redirects. `httptrace.WroteHeaders` decides "not sent" versus "may have run".
- Logging is an optional `*slog.Logger`: Debug for requests and retries, Warn for token-store failures.
- **Leak check:** a Go module publishes the whole repository, so `scripts/leakcheck.go` holds no internal names.
  It reads them from `internal/leak-patterns.txt`, or from the `PAYPETAL_LEAK_PATTERNS` CI secret, and prints
  only pattern numbers. On 2026-12-23 the Node, Python, PHP and Java checkers were changed the same way (they
  had listed the names in their repo `scripts/` folders). Paths are matched against the patterns too.

Verification: the 148 shared fixtures, plus unit, real-HTTP (`httptest`, refused, RST, redirect) and example tests,
pass with `-race` on Go 1.27 and in Docker on Go 1.23.12. staticcheck is clean. A mutation run catches 24 of 24
planted bugs (`spec/tools/go_mutate.py`).

## 19. Release workflows (Phase 4, 2026-12-23)

See `internal/RELEASE-CHECKLIST.md`. Summary of the design choices:

- **Manual dispatch, not tag push.** Packagist and the Go proxy publish any tag they see, so a tag-triggered
  workflow would publish before approval. Every SDK therefore runs `release.yml` by hand on `main`; the tag is
  created by the approved job, on the tested commit, after (npm, PyPI, Maven) or as (PHP, Go) the publication.
- **One approval gate:** a GitHub environment with required reviewers per registry. Maven Central uses
  `autoPublish=true`, `waitUntil=published`, so there is no second manual step in the Portal.
- **Build once where possible:** npm and PyPI publish the exact files the build job tested. Maven rebuilds in the
  publish job (on JDK 21, from the same commit), because signing needs the secrets that only that job has.
- **Credentials:** OIDC for npm and PyPI; environment-scoped secrets for Maven Central; none for Go and PHP.
- Actions are pinned to SHAs; `persist-credentials: false` on checkouts; `GITHUB_TOKEN` gets `contents: write`
  only in the publish job.
