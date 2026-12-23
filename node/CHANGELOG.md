# Changelog

All notable changes to this package are documented here. This project follows
[Semantic Versioning](https://semver.org/).

## 0.1.0 (unreleased)

First release.

- Client for every public PayPetal API endpoint:
  - customers, payments, collections, transactions, banks, sub-wallets;
  - payouts, payout accounts;
  - TrustCore and TrustVault escrow.
- Automatic login, token caching, renewal 1 hour before expiry, a single shared login, and one re-login on `401`.
- Pluggable token store.
- Safe retries:
  - idempotent creates retry with a pinned reference (generated if omitted);
  - money-moving confirmations are never retried and report `outcomeUnknown`.
- Exact decimal money handling, with no float rounding in requests or responses.
- Typed errors mapped from the API's `type`, with `code`, `param`, `reference`, `outcomeUnknown` and `retryAfter`.
- Webhook verification (HMAC-SHA256, constant-time, multiple secrets for rotation), typed events and a dedupe-key helper.
- Auto-paging iterators for every list endpoint.
- ESM and CommonJS builds with TypeScript types; no runtime dependencies.
