# QUESTIONS — decisions needed before Phase 2

> **INTERNAL. Never publish.** References backend behaviour and file paths. See `MISMATCHES.md` for the
> evidence behind each item (`M#` = row number there).

Each question has **my recommendation** (what the SDK will do if you approve without changes).
Answer by number, e.g. "Q5: B, Q9: approve, rest approve".

---

## A. Source and scope

**Q0. Is the code I read what production runs?**
I read `PaypetalBackend` branch `bnpl` @ `5fd0ac8e`. `master` is `b9061dd2`, an ancestor of it.
`git diff master...bnpl` is empty for `PaypetaApi/src/main` and the merchant webhook code, so for the
SDK surface both branches are the same.
→ Please confirm that production (`connect.paypetal.co`) and sandbox both run `master` @ `b9061dd2` or later,
and that nothing deployed is ahead of it.

**Q1. Endpoints that are in the code but not in the docs (treated as internal, left out of the SDK).**
Following your rule, these are **excluded** unless you say otherwise:
- `/pay/verify`, `/pay/checkout/*`, `/pay/sandbox/*` (hosted checkout and simulator plumbing).
- `/internal/**`, `/actuator/**`, admin endpoints.
- Sub-wallet lookup variants other than `GET /api/v1/account/subwallet?recordId=`.
- Undocumented response fields: `transfer` on `GET /transaction/{id}`; `fee`, `merchantReceives` and
  `creditedAmount` on escrow responses (M35). The SDK will **pass them through untyped** (unknown fields
  are tolerated), but they will not be typed or documented.
- Undocumented webhook `subwallet.transaction.successful` (M27). It parses as an unknown event.
- Undocumented error codes: `amount_below_minimum`, `initiator_not_found` and others (M18, M19). They map
  to the right error class by `type`, but they will not be listed as constants.
→ **Recommend: approve.** Tell me if any of them should become public. If so, the docs need updating first.

**Q2. Items that are in the docs but not in the code (not built).**
- `POST /api/v1/verify` (payments and collections guides). Only the unauthenticated `/pay/verify` exists (M7).
  → Not built. Developers use `transactions.retrieve(id)`.
- Webhook `trustvault.payment.paid` (webhooks and TrustVault guides). It is never emitted (M25) and is also
  missing from the reference spec. → No typed class. If it ever arrives, it parses as an unknown event.
- `GET /api/v1/escrow/payout-accounts/{customerId}` (bank-accounts guide, M41). → Not built.
- Sub-wallet guide paths `?id=` and `/by-reference` (M32). → Not built.
- TrustVault "authorization URL" and guide-only fields (M34). → Not built.
→ **Recommend: approve.** Please also fix the guides.

**Q3. Product name: TrustCore or VaultCore?**
The code (118 files, every path, event, enum and table) and every docs page say **TrustCore**.
"VaultCore" appears only on the marketing website (`newlandingpage/.../business/vaultcore`).
→ **Recommend: `trustCore`** (`client.trustCore`, `trustcore.*` events). Renaming later would be a breaking
SDK change, so please confirm now.

**Q4. Currency: your rule says NGN only, but docs and code accept USD.**
The docs enum and the code both accept `NGN | USD` on payments, collections, TrustCore and TrustVault
(`DeveloperHandler.java:106`, `TrustCoreHandler.java:86`, `TrustVaultHandler.java:78`). Collections do not
validate currency at all (M31). Payouts have no currency field and are NGN only.
- **A.** Type `currency` as `"NGN" | "USD"` (as documented), with no default.
- **B.** Type it as `"NGN"` only and reject USD on the client side.
- **C.** Accept any string and default to `"NGN"`.
→ **Recommend A**, with no default, because the field is required. Is USD actually live?

**Q5. Sandbox resource (`sandbox.simulateTransfer`).**
The documented `POST /api/v1/sandbox/simulate-transfer` does **not** exist. The real simulator is
`/pay/sandbox/*`. It is unauthenticated, uses a different envelope and is not in the reference spec (M26).
- **A.** Leave `sandbox` out of 0.1.0. Ship it once the backend serves the documented path.
- **B.** Build it against `/pay/sandbox/*` (an internal path, which breaks your rule).
- **C.** The backend adds `/api/v1/sandbox/*` (authenticated, standard envelope). The SDK ships it then.
→ **Recommend A now and C on the backend.** Whichever you pick, the method will refuse to run when
`environment = production`, and also when the base URL is the production host.

---

## B. The five "resolve first" items (answered from code, please confirm)

**Q6. Name.** See Q3: **TrustCore**.

**Q7. Where does `milestoneId` appear in milestone webhooks?**
- `trustcore.milestone.released` and `trustcore.milestone.failed`: **top level** `milestoneId`, alongside
  `milestoneDescription`, `milestoneAmount`, `milestoneSequence`, `agreementStatus` and `status` (the
  milestone's own status). Failed events also carry `failureReason` (`TrustCoreWebhookPublisher.java:136-139`).
- `trustcore.payment.paid`: in `milestones[].milestoneId`, one per milestone (`:52`, `:74`).
- `trustcore.payment.completed`: no milestoneId, including when the last milestone completes the agreement.
- `trustvault.milestone.released`: **nested** at `milestone.milestoneId` (`TrustVaultWebhookPublisher.java:47`, `:104`).
- `trustvault.payment.completed`: in `milestones[].milestoneId` (`:53`).
→ The dedupe helper reads the top level first, then `milestone.milestoneId`.

**Q8. Full `payout.successful` and `payout.failed` payloads.**
```
{ timestamp,            // ISO-8601 instant "…Z", added by the delivery service
  event, businessId, id, reference,
  status,               // SUCCESSFUL | FAILED  (public set: AWAITING_AUTHORIZATION, PROCESSING, SUCCESSFUL, FAILED, EXPIRED)
  sourceType, sourceId,
  amount, fee, stampDuty, totalDebit,      // JSON numbers
  currency,             // "NGN"
  destination: { bankCode, bankName, accountNumber, accountName },
  description, authorizationRequired,
  authorizationCodeExpiresAt,              // only while AWAITING_AUTHORIZATION (so never in these two events)
  refunded, failureCode, failureReason,    // only on FAILED/EXPIRED
  createdAt, authorizedAt, completedAt }
```
- `failureCode` is `debit_failed` (with `refunded: false`) or `bank_transfer_failed`.
- **`payout.failed` is not sent when a payout EXPIRES.** Developers must poll `payouts.retrieve` to see EXPIRED.
- Payout webhooks are sent only if the merchant's dashboard webhook switch is on.
→ Please confirm. Should EXPIRED also emit `payout.failed`, or a new `payout.expired`?

**Q9. Bank codes: always 6 digits, or 3 to 6?**
**3 to 6.** The bank list has 3-, 5- and 6-digit codes. Validation accepts either `code` or `longCode`
(M24). The guides wrongly say "always 6 digits".
→ The SDK validates `^\d{3,6}$` client-side (the reference spec pattern). Please fix the guides.

**Q10. Is the webhook signing key the same secret key used for login?**
**No, since the keys were split (December 2026).** The SDKs take a separate `webhookSecret`, with no fallback to
the secret key. Accounts from before the split keep one value for both until they reset either one. The original
answer, from before the split:

**Yes.** The webhook signer is keyed with the same developer secret that login checks (`WebhookSigner.java:39`;
the secret comes from `InternalApiHandler.java:187`). The signature is lowercase hex HMAC-SHA256 over the
exact UTF-8 body sent. Unsigned webhooks are never sent.
→ The consequence: after a key reset, events already queued may still be signed with the old key. That is
why `constructEvent` accepts a list of secrets.

---

## C. Retries and double payment (see DESIGN §7 for the proofs)

**Q11. TrustCore with a sub-wallet initiator: no automatic retry.**
This is the **only** create that moves money at creation time, and it can debit twice (M1). The debit
happens before the unique `reference` row exists, and no idempotency key is sent.
The SDK cannot reliably tell a sub-wallet initiator from a customer one. Customer IDs look like
`cust_` + 14 characters, so anything else is treated as a sub-wallet.
→ **Recommend:** `trustCore.create` auto-retries **only** when `initiator` matches `^cust_[a-z0-9]{14}$`.
Otherwise timeouts and 5xx raise `outcomeUnknown`. Please also fix the backend: pass the reference as the
debit idempotency key, since `SubwalletIntegration.java:62` already has the overload.

**Q12. Payments, collections, TrustVault and TrustCore (customer-funded): retry despite the narrow race?**
No money moves at creation for any of these. Same-reference behaviour, from the code:
- **Payments:** a repeat with the same `reference` **returns the existing transaction** (replay), even if
  the amount or description differ (`DeveloperHandler.java:110-115`, M30).
- **Collections:** a repeat **replays** the existing transaction while it is pending and its virtual account
  is still cached. It returns `transaction_id_already_exist` once SUCCESS, and `transaction_expired` once the
  account has expired (`CollectHandler.java:69-82`).
- **TrustVault:** replays the same agreement for the same merchant (unique `idempotency_key`).
- **TrustCore (customer initiator):** while unpaid, a repeat **replays** the pending transaction and its `paymentUrl` (`TrustCoreHandler.java:139-158`). Once funded, it returns `agreement_exists`. No money moves at create.
- **Race:** payments and collections are check-then-insert with no unique key (M5). Two *concurrent* identical
  requests can create two pending rows, of which the customer pays only one link or account. This needs two
  in-flight attempts within milliseconds. SDK retries are sequential, so the SDK itself never causes this.
→ **Recommend: retry them** as you specified, with the same reference on every attempt. Because the
server replays, a retry after a lost response returns the original object. (Verified while building Node:
TrustCore replays too, so no special conflict handling is needed.)

**Q13. TrustCore milestone release to a PayPetal wallet can pay twice (M2).**
`releaseMilestone` is already on the never-auto-retry list. But a developer who retries by hand after an
`outcomeUnknown` error can double-pay, because the milestone stays PENDING and the credit reference is new
on every call.
→ The SDK will say in the error message and README: "check `trustCore.listMilestones(reference)` and your
wallet before retrying; a PENDING milestone does **not** prove it wasn't paid". Please fix this on the
backend with a deterministic credit reference, like TrustVault already uses.

**Q14. Payment/collection lookup.**
`GET /api/v1/transaction/{id}` resolves `{id}` as **either the merchant's `reference` or the returned
transaction ID**, scoped to the authenticated merchant (`DeveloperHandler.java:190-199`).
→ `transactions.retrieve(referenceOrId)`. Please confirm that accepting both is intended and public.

**Q15. `banks.resolveAccount` (`POST /account/bank/validate`) treated as a read.**
It has no side effects apart from a cache. → **Recommend:** retry it like a GET.

**Q16. Connection errors before the request was sent.**
DNS failures, connection refused and TLS handshake errors are provably "not sent".
→ **Recommend:** retry these for **every** endpoint, including authorize, release, refund and resend-code,
because the server never saw the request. Timeouts and resets after sending raise `outcomeUnknown`.

**Q17. `outcomeUnknown` scope.**
→ **Recommend:** set `outcomeUnknown = true` on **any** non-GET whose response was not received (timeout,
reset, 502, 503 or 504 from the gateway) and was not retried. Do not set it on a well-formed 5xx JSON
envelope **except** for the known codes where state is ambiguous:
- TrustVault release returns **400** with a slug code when the credit outcome is unknown (M4);
- TrustCore complete/refund returns 500 with the claim still held (M20).
These get `outcomeUnknown = true` regardless of status, matched on code (listed in DESIGN §7.3). Matching on
codes is fragile (M12), so please give them stable codes on the backend.

**Q18. Retry budget and backoff.**
→ **Recommend:** `maxRetries` = 2 (3 attempts in total). Backoff is `min(8s, 0.5s × 2^n)` with full jitter.
On 429 the SDK waits for `Retry-After` (in seconds, capped by a configurable `maxRetryAfter` of 60s), then
retries. If `Retry-After` is longer than the cap, it raises `RateLimitError` with `retryAfter` and does not
sleep.

---

## D. Errors

**Q19. Login `invalid_credentials`.**
The code returns type `validation_error` (the Getting Started guide agrees; the Errors guide says
`authentication_error`, M16).
→ **Recommend:** login failures **always** raise `AuthenticationError`, whatever the type: `invalid_credentials`,
`invalid_authorization`, and `your_business_not_permitted_to_use_this_service`.

**Q20. Codes that disagree with the docs.**
- Generic error: the docs say `server_error`, the code returns `internal_error` (M13).
- Payout code errors use type `payment_error` (M15).
- Most codes are slugs of the English message (M12).
→ **Recommend:** map classes by `type` first and HTTP status second, as you specified, and never by message.
Expose the raw `code`. Publish constants only for codes that are both documented **and** emitted.

**Q21. Repeated `payouts.authorize` with the right code.**
The docs say it returns the payout. The code returns `payout_not_awaiting_authorization` (M14).
→ **Recommend:** the SDK does **not** auto-retry authorize. On `payout_not_awaiting_authorization` the
error includes a hint to call `payouts.retrieve(id)`. Should the SDK fetch and return the payout itself?
I lean no, so that it stays explicit.

---

## E. Webhooks

**Q22. Dedupe key.**
- Default: `event + ":" + reference`, plus `":" + milestoneId` for milestone events.
- Payout pages say `event + id` (M39). Both are unique per payout.
→ **Recommend:** use `reference` for payouts as well, so there is a single rule.
- **`trustcore.milestone.failed` collision (M23):** a milestone that fails, is retried and fails again sends
  two events with the same key, so the second is dropped. → **Recommend:** for `*.failed` events, append
  `timestamp`. The downside is that a redelivery of the same failure is then not deduped. The alternative
  is to document the limitation. Which do you prefer?

**Q23. Timestamp tolerance.**
Every webhook body has `timestamp`, but it is inside the signed body and not in a header, and retries reuse
the same body.
→ **Recommend:** an optional `tolerance` setting, **off by default**, checked after signature verification.
Turning it on means legitimate retries more than N minutes later are rejected.

**Q24. `metadata` arrives as a JSON string on TrustCore/TrustVault (API responses and webhooks), not an object (M17).**
→ **Recommend:** the SDK normalises it. If `metadata` is a string that parses as a JSON object, it becomes
that object; otherwise it is left unchanged. Typed as `Record<string, unknown> | null`. Please also fix the backend.

---

## F. Naming and packaging

**Q25. Method names** (camelCase shown; each language uses its own convention):
- `trustCore`: `create`, `retrieve`, `list`, `listForCustomer`, `complete`, `refund`, `listMilestones`, `releaseMilestone`
- `trustVault`: `create`, `retrieve`, `list`, `requestReleaseCode`, `release`, `requestMilestoneReleaseCode`, `releaseMilestone`
- `payouts`: `create`, `retrieve`, `list`, `authorize`, `resendCode`, `getWallet` (`GET /account/payout-wallet`)
- `subWallets`: `create`, `list`, `retrieve(reference)` (sends `recordId=`)
- `banks`: `list`, `resolveAccount`
- `payoutAccounts`: `list`, `add(customerId, …)`, `update(customerId, …)`, `remove(customerId)`
→ **Recommend: approve.**

**Q26. LICENSE.** MIT, Apache-2.0, or proprietary? → **Recommend MIT** (the norm for payment SDKs, and the simplest for developers).

**Q27. Go module path.** What is `<OUR_ORG>` in `github.com/<OUR_ORG>/paypetal-go`?
Java group `africa.paypetal`: do you control the `paypetal.africa` domain? Maven Central needs that, or `io.github.<org>`.

**Q28. Package names.** Before Phase 4, please confirm you own or can claim:
npm `paypetal`, PyPI `paypetal`, Packagist `paypetal/paypetal-php`, Maven `africa.paypetal:paypetal-java`.
I have not checked availability; that would mean an external request, and I'll do it only if you ask.

**Q29. Token store key.** `paypetal:token:v1:{environment}:{sha256(baseUrl)[:12]}:{appId}`. It never contains
the secret. A cached token is discarded if login fails with that appId.
Note: after a secret-key rotation, existing tokens remain valid until they expire (7 days, M9). The README will
tell developers to clear the store when they rotate keys.
→ **Recommend: approve.**

---

## G. Things I could not verify (read-only constraints)

**Q30.** I did not open `application.properties` or any env/config files. So these are **unknown** to me:
- payout fee, stamp duty and min/max amounts;
- whether Spring's `forward-headers-strategy` is set, which decides whether login rate limiting sees the real
  client IP or the nginx IP (M11);
- JWT and credential-cache TTL overrides.
The SDK does not hard-code any of these. Please confirm the M11 setting.

**Q31.** The backend fixes in MISMATCHES P0 (M1–M11). Do you want the SDK to ship before they are fixed?
The SDK works around M1, M2 and M4 as described above. M3 (TrustVault release-code brute force),
M7 (unauthenticated cross-merchant `/pay/verify`) and M10 (`/internal/**` permitAll) are backend security
issues the SDK cannot mitigate.

---

## DECISIONS (2026-12-23)

The user replied: "Approve all and for Q4 Use NGN".

- Every recommendation above is approved as written, including Q0 (production = the code read), MIT (Q26),
  no sandbox resource in 0.1.0 (Q5), `trustCore` naming (Q3), and the `*.failed` dedupe key with `timestamp` (Q22).
- **Q4 → B:** `currency` is typed `"NGN"` only. Any other value raises `ValidationError` client-side.
  For convenience, `currency` is optional in the SDK and is always sent as `"NGN"`.
- Still open, not blocking: Q28 (package name ownership) and Q8's sub-question about emitting an event on EXPIRED.
- **Q27 Maven (2026-12-23):** the user controls `paypetal.africa`. Java group ID and package root are
  `africa.paypetal` (artifact `africa.paypetal:paypetal-java`). Before the first release, someone with DNS
  access must add the TXT record Maven Central gives when the namespace is registered.
- **Q27 Go (2026-12-23):** the GitHub org is `PayPetal`. The module path is `github.com/PayPetal/paypetal-go`
  (package `paypetal`). Go module paths are case-sensitive, so imports must use exactly this casing.
