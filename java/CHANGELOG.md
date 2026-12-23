# Changelog

All notable changes to this package are documented here. This project follows
[Semantic Versioning](https://semver.org/).

## 0.1.0 (unreleased)

First release.

- A thread-safe client (`PayPetalClient`) for every public PayPetal API endpoint:
  - customers, payments, collections, transactions, banks, sub-wallets;
  - payouts, payout accounts;
  - TrustCore and TrustVault escrow.
- Builders for every request (`africa.paypetal.param`), and `...WithResponse` variants that expose the HTTP status
  and headers.
- Automatic login, token caching, renewal 1 hour before expiry, a single shared login across threads, and one
  re-login on `401`.
- Pluggable `TokenStore` for sharing tokens between instances.
- Safe retries:
  - idempotent creates retry with a pinned reference (generated if omitted);
  - money-moving confirmations are never retried and report `isOutcomeUnknown()`.
- Exact money handling: amounts are `BigDecimal` in responses; requests take decimal strings or `BigDecimal`.
- Typed exceptions mapped from the API's `type`, with `getCode()`, `getParam()`, `getReference()`,
  `isOutcomeUnknown()` and `getRetryAfter()`. Exceptions never carry a cause.
- Webhook verification (HMAC-SHA256, constant-time, multiple secrets for rotation), typed events and a dedupe-key
  helper.
- Pages with auto-paging iterables for every list endpoint.
- Java 11+; one runtime dependency (`jackson-core`).
