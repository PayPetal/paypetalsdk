# PayPetal Go SDK

The official server-side Go SDK for the [PayPetal API](https://paypetal.readme.io). Use it for payment links,
bank-transfer collections, payouts, TrustCore and TrustVault escrow, and webhooks.

> **Server-side only.** Your secret key moves money. Never ship it to a browser, a mobile app or any client,
> and never commit it to source control.

- Go 1.23 or later. Standard library only: no dependencies.
- Concurrency-safe client. Every call takes a `context.Context`.
- Handles login, token caching and renewal automatically.
- Retries only when it is safe to do so, and never double-pays (see [Errors and retries](#errors-and-retries)).
- Money is an exact decimal `string`, never `float64`.

## Install

```sh
go get github.com/PayPetal/paypetal-go
```

```go
import (
	paypetal "github.com/PayPetal/paypetal-go"
	"github.com/PayPetal/paypetal-go/webhook"
)
```

The module path is case-sensitive: use `github.com/PayPetal/paypetal-go` exactly.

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

   ```go
   client, err := paypetal.NewClient(paypetal.Config{
   	Environment: paypetal.Sandbox,
   	AppID:       os.Getenv("PAYPETAL_APP_ID"),
   	SecretKey:   os.Getenv("PAYPETAL_SECRET_KEY"),
   })
   if err != nil {
   	log.Fatal(err)
   }

   link, err := client.Payments.Create(ctx, &paypetal.PaymentCreateParams{
   	Amount:      "2500.00",
   	Description: "Order 1001",
   	RedirectURL: "https://shop.example/return",
   })
   if err != nil {
   	log.Fatal(err)
   }
   fmt.Println(link.PaymentURL) // send your customer here
   fmt.Println(link.Reference)  // store this
   ```

4. When the customer has paid, you receive a `payment.completed` [webhook](#webhooks). You can also check at any
   time:

   ```go
   txn, err := client.Transactions.Retrieve(ctx, link.Reference)
   ```

There is **no default environment**: you must choose `paypetal.Sandbox` or `paypetal.Production`, so you never
move real money by accident. Runnable versions of these snippets are in [`examples`](examples).

## Authentication

You never call the login endpoint yourself. The SDK:

- logs in on the first request, then caches the access token;
- renews the token 1 hour before it expires (tokens last up to 7 days);
- shares a single login between concurrent goroutines;
- on a `401`, logs in again once and replays the request once.

`AppID`, `SecretKey` and `Environment` fall back to `PAYPETAL_APP_ID`, `PAYPETAL_SECRET_KEY` and
`PAYPETAL_ENVIRONMENT` when you leave them empty.

Create **one client per app ID** at startup and reuse it. Login is rate limited, so creating a new client for every
request logs in every time.

**Several processes or servers?** Share the token through a `TokenStore`, so each process doesn't log in on
its own. Store keys contain the environment and app ID, never your secret. Implementations must be safe for
concurrent use, and store errors never fail a call. For example, with
[go-redis](https://github.com/redis/go-redis):

```go
type RedisTokenStore struct{ rdb *redis.Client }

type cachedToken struct {
	Token     string `json:"t"`
	ExpiresMs int64  `json:"e"`
}

func (s RedisTokenStore) Get(ctx context.Context, key string) (*paypetal.StoredToken, error) {
	b, err := s.rdb.Get(ctx, key).Bytes()
	if errors.Is(err, redis.Nil) {
		return nil, nil
	}
	if err != nil {
		return nil, err
	}
	var v cachedToken
	if err := json.Unmarshal(b, &v); err != nil {
		return nil, err
	}
	return &paypetal.StoredToken{AccessToken: v.Token, ExpiresAt: time.UnixMilli(v.ExpiresMs)}, nil
}

func (s RedisTokenStore) Set(ctx context.Context, key string, t paypetal.StoredToken, ttl time.Duration) error {
	b, err := json.Marshal(cachedToken{t.AccessToken, t.ExpiresAt.UnixMilli()})
	if err != nil {
		return err
	}
	return s.rdb.Set(ctx, key, b, ttl).Err()
}

func (s RedisTokenStore) Delete(ctx context.Context, key string) error {
	return s.rdb.Del(ctx, key).Err()
}

opts, err := redis.ParseURL(os.Getenv("REDIS_URL"))
if err != nil {
	log.Fatal(err)
}
rdb := redis.NewClient(opts)
defer rdb.Close()

client, err := paypetal.NewClient(paypetal.Config{
	Environment: paypetal.Production,
	TokenStore:  RedisTokenStore{rdb},
})
```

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

```go
// Hosted checkout link
link, err := client.Payments.Create(ctx, &paypetal.PaymentCreateParams{
	Amount:      "2500.00",
	Description: "Order 1001",
	RedirectURL: "https://shop.example/return",
	Reference:   "order-1001-attempt-1",              // optional: 14-64 chars, generated if empty
	Metadata:    map[string]any{"orderId": "1001"}, // optional
})

// One-time virtual account for a bank transfer
col, err := client.Collections.Create(ctx, &paypetal.CollectionCreateParams{
	Amount:      "5000.00",
	Description: "Invoice 77",
})
acct := col.Account.Account
fmt.Println(acct.Bank, acct.AccountNumber, acct.AccountName)
```

Both are safe to retry: the same `Reference` returns the same link or account.

## Payouts with an authorization code

```go
wallet, err := client.Payouts.GetWallet(ctx) // wallet.ID, or a sub-wallet id

payout, err := client.Payouts.Create(ctx, &paypetal.PayoutCreateParams{
	SourceID:      wallet.ID,
	Amount:        "15000.00",
	BankCode:      "000013",
	AccountNumber: "0123456789",
	Description:   "Vendor payout",
	Reference:     "vendor-payout-2027-01-04-01", // your unique id; store it first
})
if err != nil {
	return err
}
if payout.AuthorizationRequired {
	// A 6-digit code was sent to the business owner.
	payout, err = client.Payouts.Authorize(ctx, payout.ID, code)
}
// payout.Status: PROCESSING, then SUCCESSFUL or FAILED (by webhook)
```

`Payouts.Create` is idempotent on `Reference`: retrying with the same reference returns the original payout and
never pays twice. Use `client.Banks.ResolveAccount` to show the account name before paying, and
`Payouts.ResendCode` if the code expired.

## TrustVault escrow

```go
created, err := client.TrustVault.Create(ctx, &paypetal.TrustVaultCreateParams{
	CustomerID:    "cust_...",
	Amount:        "20000.00",
	Type:          "MILESTONE", // or "ONETIME"
	FeePayer:      "SENDER",    // or "RECEIVER"
	Description:   "Website build",
	RedirectURL:   "https://shop.example/escrow/return",
	MilestoneType: "amount", // or "percentage"
	Milestones: []paypetal.MilestoneParams{
		{Amount: "8000.00", Description: paypetal.String("Design")},
		{Amount: "12000.00", Description: paypetal.String("Build")},
	},
})
reference := created.Agreement.Reference
// The customer pays at created.PaymentInfo.PaymentURL

// When the agreement is PAID and the customer agrees to release:
_, err = client.TrustVault.RequestReleaseCode(ctx, reference) // the customer receives a code
_, err = client.TrustVault.Release(ctx, reference, codeFromCustomer)
// Milestones: RequestMilestoneReleaseCode(ctx, reference, milestoneID) / ReleaseMilestone(ctx, reference, milestoneID, code)
```

### TrustCore escrow

```go
tc, err := client.TrustCore.Create(ctx, &paypetal.TrustCoreCreateParams{
	Initiator:    "cust_...", // the payer: a customer id, or a sub-wallet id (debited at once)
	Counterparty: "cust_...", // the receiver
	Amount:       "50000.00",
	Description:  "Equipment purchase",
	RedirectURL:  "https://shop.example/escrow/return",
	Milestones: []paypetal.MilestoneParams{
		{Amount: "25000.00", Description: paypetal.String("Half")},
		{Amount: "25000.00", Description: paypetal.String("Rest")},
	},
})

milestones, err := client.TrustCore.ListMilestones(ctx, tc.ReferenceID)
_, err = client.TrustCore.ReleaseMilestone(ctx, tc.ReferenceID, milestones[0].ID)
// or, without milestones: TrustCore.Complete(ctx, reference) / TrustCore.Refund(ctx, reference)
```

## Other resources

| Service | Methods |
|---|---|
| `Customers` | `Create`, `Retrieve`, `Update`, `Delete`, `List`, `ListAutoPaging` |
| `Transactions` | `Retrieve(ctx, referenceOrTransactionID)` |
| `Banks` | `List`, `ResolveAccount` |
| `SubWallets` | `Create`, `Retrieve(ctx, reference)`, `List`, `ListAutoPaging` |
| `PayoutAccounts` | `Add`, `Update`, `Remove`, `List`, `ListAutoPaging` |
| `Payouts` | `Create`, `Retrieve`, `List`, `ListAutoPaging`, `Authorize`, `ResendCode`, `GetWallet` |
| `TrustCore` | `Create`, `Retrieve`, `List`, `ListForCustomer`, `ListMilestones`, `Complete`, `Refund`, `ReleaseMilestone` (and `...AutoPaging` for lists) |
| `TrustVault` | `Create`, `Retrieve`, `List`, `ListAutoPaging`, `RequestReleaseCode`, `Release`, `RequestMilestoneReleaseCode`, `ReleaseMilestone` |

`CustomerUpdateParams` uses pointers, so only the fields you set are sent:
`&paypetal.CustomerUpdateParams{Email: paypetal.String("new@example.com")}`.

### Pagination

`List` returns a `*paypetal.Page[T]`. Pages are 1-based; pass `nil` for the defaults.

```go
page, err := client.Payouts.List(ctx, &paypetal.ListParams{Size: paypetal.Int(50)})
page.Data          // this page's items
page.HasNextPage()
page.NextPage(ctx) // nil, nil on the last page

for customer, err := range client.Customers.ListAutoPaging(ctx, &paypetal.ListParams{Size: paypetal.Int(50)}) {
	if err != nil {
		return err
	}
	// every customer, fetching pages as needed; break to stop
}
```

Lists are newest-first, so items can move between pages while you iterate. Auto-paging skips duplicates; items
created during the walk may be missed.

### Money

Amounts are decimal strings in both directions. Responses keep PayPetal's exact value (`"1500.50"`); parse them
with a decimal library such as `math/big.Rat` or `shopspring/decimal`, never `strconv.ParseFloat`. Requests take at
most 2 decimal places (`"2500.00"`). Only NGN is supported; `Currency` is optional.

### Response objects

Fields follow the API's names in Go style (`payout.TotalDebit`, `link.PaymentURL`). Status fields are plain strings,
so a new status never breaks your code. Every object has a `Raw map[string]any` with every field as sent, including
ones this SDK version doesn't know (numbers there are exact decimal strings).

### Status and headers

Pass `paypetal.CaptureResponse` to any call:

```go
var res paypetal.Response
customer, err := client.Customers.Retrieve(ctx, "cust_...", paypetal.CaptureResponse(&res))
res.StatusCode
res.Headers["x-request-id"] // lower-case names
```

## Webhooks

PayPetal signs each webhook with your **webhook secret**. The `X-PayPetal-Signature` header is the hex HMAC-SHA256 of
the raw request body. Verify the **exact raw bytes**: a parsed and re-encoded body will not match.

The webhook secret is in your dashboard, next to your secret key. The examples read it from `PAYPETAL_WEBHOOK_SECRET`.
It's a separate value from your secret key. Older accounts used one key for both: there, the dashboard shows that
key as your webhook secret until you reset either one.

```go
http.HandleFunc("/webhooks/paypetal", func(w http.ResponseWriter, r *http.Request) {
	body, err := io.ReadAll(io.LimitReader(r.Body, 1<<20))
	if err != nil {
		w.WriteHeader(http.StatusBadRequest)
		return
	}
	event, err := webhook.ConstructEvent(body, r.Header.Get(webhook.SignatureHeader),
		[]string{os.Getenv("PAYPETAL_WEBHOOK_SECRET")})
	if err != nil {
		w.WriteHeader(http.StatusBadRequest)
		return
	}
	if alreadyProcessed(webhook.DedupeKey(event)) {
		w.WriteHeader(http.StatusOK)
		return
	}
	switch data := event.Data.(type) {
	case *webhook.PayoutEvent:
		// update your records from data.Reference and data.Status
	case *webhook.PaymentCompletedEvent:
		// fulfil the order for data.Reference
	}
	w.WriteHeader(http.StatusOK)
})
```

The full handler, with a test, is in [`examples/webhook`](examples/webhook).

| `event.Type` | `event.Data` |
|---|---|
| `payment.completed` | `*webhook.PaymentCompletedEvent` |
| `trustcore.payment.paid`, `.completed`, `.refund` | `*webhook.TrustCoreEvent` |
| `trustcore.milestone.released`, `.failed` | `*webhook.TrustCoreMilestoneEvent` |
| `trustvault.milestone.released`, `trustvault.payment.completed` | `*webhook.TrustVaultEvent` |
| `payout.successful`, `payout.failed` | `*webhook.PayoutEvent` |
| anything newer than this SDK | `webhook.Unknown`, with `event.EventName` and a `*webhook.Payload` |

A TrustCore initiator is a customer (`data.Initiator`) or a sub-wallet id (`data.InitiatorID`).

### Notes

- **Rotation:** webhooks are signed with the new secret as soon as you reset it. Redeliveries are too. Accept both
  secrets while you switch: `[]string{newSecret, oldSecret}`.
- **Duplicates:** a delivery can be repeated. De-duplicate on `webhook.DedupeKey(event)`, which is
  `event:reference`, plus the milestone id for milestone events.
- **Retries:** if you don't answer with a 2xx within 15 seconds, PayPetal resends the event up to 5 times over about 4 hours.
- **Replay window:** `webhook.ConstructEventWithOptions(body, sig, secrets, webhook.Options{Tolerance: 5 * time.Minute})`
  rejects old events. It is off by default because redeliveries reuse the original timestamp.
- `webhook.VerifySignature(body, sig, secrets)` only checks the signature.

## Errors and retries

Every error the SDK returns is a `*paypetal.Error` with:

- `Kind`, `HTTPStatus`, `Type`, `Code`, `Param`, `Message`
- `Reference`: the idempotency reference for this call, whether you supplied it or the SDK generated it
- `OutcomeUnknown`
- `RetryAfter` (seconds, for rate limits), `Headers` and `Raw` (the error body, for debugging)

```go
customer, err := client.Customers.Retrieve(ctx, id)
if errors.Is(err, paypetal.ErrNotFound) {
	// ...
}
var pe *paypetal.Error
if errors.As(err, &pe) {
	log.Println(pe.Kind, pe.Code, pe.Message)
}
```

| `Kind` / sentinel | When |
|---|---|
| `KindValidation` / `ErrValidation` | A field is invalid (also returned locally, before sending, and by `NewClient` with code `invalid_configuration`). |
| `KindNotFound` / `ErrNotFound` | The object or endpoint doesn't exist. |
| `KindConflict` / `ErrConflict` | The request conflicts with the current state, such as a duplicate. |
| `KindPayment` / `ErrPayment` | A payment rule failed (insufficient balance, expired code, …). |
| `KindAuthentication` / `ErrAuthentication` | Bad credentials, or the token was rejected twice. |
| `KindRateLimit` / `ErrRateLimit` | Too many requests. `RetryAfter` is in seconds. |
| `KindInvalidRequest` / `ErrInvalidRequest` | The request is not valid in this state. |
| `KindServer` / `ErrServer` | PayPetal had a problem (5xx) or returned an unreadable response. |
| `KindConnection` / `ErrConnection` | No response: DNS, connection, TLS, timeout, reset, or your context ended (code `canceled` or `timeout`). |
| `KindSignatureVerification` / `ErrSignatureVerification` | A webhook signature or payload was invalid. |

Branch on `Kind` or `Code`, never on the message.

**What the SDK retries.** The default is 2 retries, with exponential backoff and jitter. Your context's deadline
or cancellation always stops it, and is never retried.

- **Always retried:** `429` (after `Retry-After`, up to `MaxRetryAfter`, default 60 s); connections that never
  reached PayPetal; one `401` after re-login.
- **Reads** (`Retrieve`, `List`, `Banks.ResolveAccount`): also retried on timeouts and 5xx.
- **Creates that are idempotent on a reference:** `Payouts.Create`, `Payments.Create`, `Collections.Create`,
  `TrustVault.Create`, and `TrustCore.Create` with a customer initiator. These are also retried on timeouts and
  5xx, **with the same reference**. If you don't pass one, the SDK generates it and returns it on the result
  (`Reference` / `ReferenceID`) and on any error.
- **Never retried after a timeout or 5xx:**
  - `Payouts.Authorize` and `ResendCode`;
  - TrustCore `Complete`, `Refund` and `ReleaseMilestone`;
  - every TrustVault release and code request;
  - `TrustCore.Create` funded from a sub-wallet, which debits immediately;
  - creating customers or sub-wallets;
  - all updates and deletes.

  These return an error with **`OutcomeUnknown == true`**. The request may have succeeded, so check the object's
  state (the message names the method to call) before you try again.

```go
_, err := client.TrustCore.ReleaseMilestone(ctx, reference, milestoneID)
var pe *paypetal.Error
if errors.As(err, &pe) && pe.OutcomeUnknown {
	// Check first: a PENDING milestone does not prove it was not paid.
	milestones, err := client.TrustCore.ListMilestones(ctx, reference)
	// ...
}
```

## Configuration

| `paypetal.Config` field | Default | |
|---|---|---|
| `Environment` | — (required) | `paypetal.Sandbox` / `paypetal.Production`, or `PAYPETAL_ENVIRONMENT` |
| `AppID`, `SecretKey` | `PAYPETAL_APP_ID`, `PAYPETAL_SECRET_KEY` | |
| `BaseURL` | per environment | for tests and mocks; https only, except localhost |
| `Timeout` | 30 s | per attempt; your context can end a call sooner |
| `MaxRetries` | `2` | `paypetal.Int(0)` disables retries |
| `MaxRetryAfter` | 60 s | longest `Retry-After` to wait |
| `HTTPClient` | a new `http.Client` | your own, for a proxy or custom TLS. The SDK uses a copy: its `Timeout` is ignored and redirects are never followed. |
| `TokenStore` | in-memory | see [Authentication](#authentication) |
| `Logger` | none | a `*slog.Logger`; see below |
| `UserAgentSuffix` | — | appended to the `User-Agent` header |

**Logging.** With a `Logger`, the SDK logs requests, responses and retries (method, path, status, attempt, delay)
at `Debug`, and token-store failures at `Warn`. Credentials, tokens and codes are never logged.

## Security

- Secrets, access tokens and authorization codes never appear in logs, error messages, or the `fmt` and JSON
  forms of the client. Errors never wrap the underlying HTTP error (which holds the request, and so the token).
- The SDK refuses plain-http base URLs (except localhost) and does not follow redirects.
- Report vulnerabilities as described in [SECURITY.md](SECURITY.md).

## Development

```sh
go vet ./...
go test -race ./...                      # unit, shared fixtures, real-HTTP and example tests
go run scripts/syncfixtures.go           # copy the shared fixtures from ../spec/fixtures
PAYPETAL_SANDBOX_APP_ID=... PAYPETAL_SANDBOX_SECRET_KEY=... go test -run TestLive -v ./   # sandbox only
```

## License

MIT
