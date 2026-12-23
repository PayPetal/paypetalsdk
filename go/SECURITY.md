# Security policy

## Reporting a vulnerability

Please **do not** open a public issue for security problems. Email **<SECURITY_CONTACT_EMAIL>** (to be confirmed before release) with:

- a description of the issue and its impact;
- steps to reproduce, or a proof of concept;
- the SDK version and Go version.

We acknowledge reports within 2 business days and keep you informed until the issue is fixed. Please give
us a reasonable time to release a fix before any public disclosure.

## Supported versions

Security fixes are released for the latest minor version.

## Using the SDK safely

- **Server-side only.** Never expose your secret key in browsers, mobile apps or client bundles.
- Keep keys in a secret manager or environment variables, never in source control.
- Verify every webhook with `webhook.ConstructEvent` using the **raw** request body before acting on it.
- The SDK never logs credentials, tokens or authorization codes. If you add your own logging around it,
  don't log request bodies for `Authorize` or `Release` calls.
