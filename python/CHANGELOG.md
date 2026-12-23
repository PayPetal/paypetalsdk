# Changelog

All notable changes to this package are documented here. This project follows
[Semantic Versioning](https://semver.org/).

## 0.1.0 (unreleased)

First release.

- Sync (`PayPetal`) and async (`AsyncPayPetal`) clients for every public PayPetal API endpoint:
  - customers, payments, collections, transactions, banks, sub-wallets;
  - payouts, payout accounts;
  - TrustCore and TrustVault escrow.
- Automatic login, token caching, renewal 1 hour before expiry, a single shared login across threads or tasks,
  and one re-login on `401`.
- Pluggable token store (sync or async methods).
- Safe retries:
  - idempotent creates retry with a pinned reference (generated if omitted);
  - money-moving confirmations are never retried and report `outcome_unknown`.
- Exact money handling: amounts are `decimal.Decimal` in responses; `float` amounts are rejected in requests.
- Typed errors mapped from the API's `type`, with `code`, `param`, `reference`, `outcome_unknown` and `retry_after`.
- Webhook verification (HMAC-SHA256, constant-time, multiple secrets for rotation), typed events and a dedupe-key
  helper.
- Pages with auto-paging iterators for every list endpoint.
- Fully typed (`py.typed`); one runtime dependency (`httpx`).
