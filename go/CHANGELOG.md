# Changelog

All notable changes to this module are documented here. This project follows
[Semantic Versioning](https://semver.org/).

## v0.1.0 (unreleased)

First release.

- A concurrency-safe client (`paypetal.NewClient`) for every public PayPetal API endpoint:
  - customers, payments, collections, transactions, banks, sub-wallets;
  - payouts, payout accounts;
  - TrustCore and TrustVault escrow.
- Every call takes a `context.Context`. `paypetal.CaptureResponse` exposes the HTTP status and headers.
- Automatic login, token caching, renewal 1 hour before expiry, a single shared login across goroutines, and one
  re-login on `401`.
- Pluggable `TokenStore` for sharing tokens between instances.
- Safe retries:
  - idempotent creates retry with a pinned reference (generated if omitted);
  - money-moving confirmations are never retried and report `OutcomeUnknown`.
- Exact money handling: amounts are decimal strings in requests and responses, never `float64`.
- One error type, `*paypetal.Error`, with a `Kind` mapped from the API's `type`, `errors.Is` sentinels, `Code`,
  `Param`, `Reference`, `OutcomeUnknown` and `RetryAfter`.
- Webhook verification (HMAC-SHA256, constant-time, multiple secrets for rotation), typed events and a dedupe-key
  helper in the `webhook` package.
- Pages with range-over-func auto-paging (`ListAutoPaging`, `Page.All`) for every list endpoint.
- Go 1.23+; standard library only.
