# Changelog

All notable changes to this package are documented here. This project follows
[Semantic Versioning](https://semver.org/).

## 0.1.0 (unreleased)

First release.

- `PayPetalClient` covering every public PayPetal API endpoint:
  - customers, payments, collections, transactions, banks, sub-wallets;
  - payouts, payout accounts;
  - TrustCore and TrustVault escrow.
- Automatic login, token caching, renewal 1 hour before expiry, and one re-login on `401`.
- Pluggable token store, including `PsrSimpleCacheTokenStore` for any PSR-16 cache (strongly recommended under PHP-FPM).
- Safe retries:
  - idempotent creates retry with a pinned reference (generated if omitted);
  - money-moving confirmations are never retried and report `isOutcomeUnknown()`.
- Exact money handling: amounts are decimal strings in requests and responses; floats are rejected.
- Typed exceptions mapped from the API's `type`, with error code, param, reference, outcome-unknown flag and `getRetryAfter()`.
- Webhook verification (HMAC-SHA256, constant-time, multiple secrets for rotation), typed events and a dedupe-key helper.
- Pages with auto-paging generators for every list endpoint.
- Built-in cURL transport, or any PSR-18 client; PSR-3 logging.
- Credentials and codes are hidden from dumps, logs and stack traces (`#[\SensitiveParameter]`).
