# PayPetal PHP SDK

The official server-side PHP SDK for the [PayPetal API](https://paypetal.readme.io). Use it for payment links,
bank-transfer collections, payouts, TrustCore and TrustVault escrow, and webhooks.

> **Server-side only.** Your secret key moves money. Never ship it to a browser, a mobile app or any client,
> and never commit it to source control.

- PHP 8.2 or later. PSR-4 autoloading, PSR-18 HTTP clients, PSR-16 token caching, PSR-3 logging.
- No runtime dependencies beyond the PSR interfaces. Uses ext-curl by default, or any PSR-18 client you pass.
- Handles login, token caching and renewal automatically.
- Retries only when it is safe to do so, and never double-pays (see [Errors and retries](#errors-and-retries)).
- Money is kept as exact decimal strings, never floats.

## Install

```sh
composer require paypetal/paypetal-php
```

## 5-minute quickstart

1. In your PayPetal dashboard's developer section (Admin or Developer role):
   - create your **secret key** and copy it: it's shown only once;
   - copy your **webhook secret**, if you receive webhooks;
   - create an application and copy its **App ID**.

   Sandbox and production are separate accounts with separate keys, so start with sandbox.
2. Put them in the environment (or your framework's `.env`):

   ```sh
   PAYPETAL_APP_ID=your_app_id
   PAYPETAL_SECRET_KEY=your_secret_key
   ```

3. Create a payment link:

   ```php
   use PayPetal\PayPetalClient;

   $paypetal = new PayPetalClient(['environment' => 'sandbox']);

   $link = $paypetal->payments->create([
       'amount' => '2500.00',                         // naira, as a string
       'description' => 'Order #1001',
       'redirectUrl' => 'https://shop.example.com/orders/1001',
   ]);

   echo $link->paymentUrl;                            // send your customer here
   echo $link->reference;                             // store this with your order
   ```

4. Check the result with `$paypetal->transactions->retrieve($link->reference)`. Better still, listen for the
   `payment.completed` [webhook](#webhooks).

`environment` is **required**: `'sandbox'` (`https://sandbox.paypetalhq.xyz`) or `'production'`
(`https://connect.paypetal.co`). There is no default, so you never move real money by accident.

## Authentication and PHP-FPM

You never call the login endpoint yourself. The SDK:

- logs in on the first request, then caches the access token;
- renews the token 1 hour before it expires (tokens last up to 7 days);
- on a `401`, logs in again once and replays the request once.

```php
$paypetal = new PayPetalClient([
    'environment' => 'production',
    'appId' => $_ENV['PAYPETAL_APP_ID'],         // defaults to PAYPETAL_APP_ID
    'secretKey' => $_ENV['PAYPETAL_SECRET_KEY'], // defaults to PAYPETAL_SECRET_KEY
]);
```

### Use a shared token store under PHP-FPM

Under PHP-FPM (and mod_php), every request starts with empty memory. With the default in-memory store, **every
web request logs in again**. That is slow, and it quickly hits PayPetal's login rate limit. Give the client a
shared token store, so all workers share one token. For example, with
[Predis](https://github.com/predis/predis):

```php
use PayPetal\TokenStore\StoredToken;
use PayPetal\TokenStore\TokenStore;
use Predis\Client as Redis;

final class RedisTokenStore implements TokenStore
{
    public function __construct(private readonly Redis $redis)
    {
    }

    public function get(string $key): ?StoredToken
    {
        $v = $this->redis->get($key);
        if ($v === null) {
            return null;
        }
        $d = json_decode($v, true, flags: JSON_THROW_ON_ERROR);

        return new StoredToken($d['t'], (float) $d['e']);
    }

    public function set(string $key, StoredToken $token, int $ttlSeconds): void
    {
        $v = json_encode(['t' => $token->accessToken(), 'e' => $token->expiresAt], JSON_THROW_ON_ERROR);
        $this->redis->set($key, $v, 'EX', $ttlSeconds);
    }

    public function delete(string $key): void
    {
        $this->redis->del($key);
    }
}

$paypetal = new PayPetalClient([
    'environment' => 'production',
    'tokenStore' => new RedisTokenStore(new Redis($_ENV['REDIS_URL'])),
]);
```

The phpredis extension works the same way: call `set($key, $v, ['ex' => $ttlSeconds])`, and `get()` returns
`false` on a miss.

[Redis](https://redis.io) keeps one token that every process and server can share. It holds access tokens, so
require authentication (a password or ACL user), use TLS (`rediss://`) when it is not on the same host, and never
expose it to the internet.

Any [PSR-16](https://www.php-fig.org/psr/psr-16/) cache works too, through `PsrSimpleCacheTokenStore`:

```php
use PayPetal\TokenStore\PsrSimpleCacheTokenStore;

$paypetal = new PayPetalClient([
    'environment' => 'production',
    'tokenStore' => new PsrSimpleCacheTokenStore($psr16Cache),   // Memcached, APCu, database...
]);
```

- Laravel's cache implements PSR-16, so pass `Cache::store()`. See
  [`examples/Laravel/PayPetalServiceProvider.php`](examples/Laravel/PayPetalServiceProvider.php).
- In Symfony, wrap a cache pool in `Symfony\Component\Cache\Psr16Cache`.
- Store keys contain the environment and app ID, never your secret key. The cached value is the access token, so
  use a cache only your servers can read.

Long-running processes (queue workers, RoadRunner, Swoole, FrankenPHP worker mode) keep memory between jobs, so
the default store is fine there. If you pass a PSR-3 `logger` and no `tokenStore` under FPM, the SDK logs a
warning.

Implement `PayPetal\TokenStore\TokenStore` (`get`, `set`, `delete`) to use any other storage.

**Rotating your secret key:**
1. Reset it in the dashboard. The old key stops working at once, and tokens issued with it are cancelled within
   seconds.
2. Deploy the new key.
3. Clear the token store.

Webhooks aren't affected: they're signed with your webhook secret (see [Webhooks](#webhooks)).

## Payment links and collections

```php
// Hosted checkout link
$link = $paypetal->payments->create([
    'amount' => '2500.00',
    'description' => 'Order #1001',
    'redirectUrl' => 'https://shop.example.com/return',
    'reference' => 'order-1001-attempt-1',   // optional: 14 to 64 chars; generated if omitted
    'metadata' => ['orderId' => '1001'],
]);

// One-time virtual account for a bank transfer
$collection = $paypetal->collections->create([
    'amount' => '5000',
    'description' => 'Invoice 7',
    'destinationAccountId' => 'lagos-store-01',   // optional: one of your sub-wallet references
]);
echo $collection->account->account->accountNumber, ' ', $collection->account->account->bank;

$txn = $paypetal->transactions->retrieve($collection->reference);
```

Sending the same `reference` again returns the same link or account instead of creating a new one, so it is safe to
retry.

Parameter names are exactly the API's own (`redirectUrl`, not `redirect_url`). An unknown key throws a
`ValidationException`, so a typo can never be silently dropped.

## Payouts with an authorization code

```php
$wallet = $paypetal->payouts->getWallet();                      // $wallet->id is a valid sourceId
$account = $paypetal->banks->resolveAccount(['accountNumber' => '0123456789', 'bankCode' => '000013']);

$payout = $paypetal->payouts->create([
    'sourceId' => $wallet->id,
    'amount' => '15000.00',
    'bankCode' => $account->bankCode,
    'accountNumber' => $account->accountNumber,
    'description' => 'Vendor settlement',
    'reference' => 'settlement-2027-01-04-vendor-9',  // save it before calling; reuse it to retry safely
]);

if ($payout->status === 'AWAITING_AUTHORIZATION') {
    // PayPetal sent a 6-digit code to the business owner.
    $done = $paypetal->payouts->authorize($payout->id, $codeFromOwner);
    echo $done->status; // PROCESSING, then SUCCESSFUL or FAILED (via webhook)
}
```

- `$paypetal->payouts->resendCode($id)` sends a new code.
- An expired payout ends in `EXPIRED`, and **no webhook is sent** for that. Use `payouts->retrieve($id)` to see it.
- Bank codes are 3 to 6 digits; use `banks->list()` to get them.

See [`examples/payout.php`](examples/payout.php) for the full flow, including what to do when the outcome is
unknown.

## TrustVault escrow

The customer pays into escrow. Each release needs a code that PayPetal sends to the customer.

```php
$customer = $paypetal->customers->create(['fullname' => 'Ada Example', 'email' => 'ada@example.com', 'phoneNumber' => '+2348000000001']);

$created = $paypetal->trustVault->create([
    'customerId' => $customer->customerId,
    'amount' => '20000',
    'type' => 'ONETIME',          // or 'MILESTONE' with 'milestone' => ['milestoneType' => 'amount', 'milestones' => [...]]
    'feePayer' => 'SENDER',
    'description' => 'Apartment deposit',
    'redirectUrl' => 'https://shop.example.com/escrow/done',
]);
echo $created->paymentInfo->paymentUrl;             // customer pays here

// When the agreement is PAID and the customer agrees to release:
$paypetal->trustVault->requestReleaseCode($created->agreement->reference);
$release = $paypetal->trustVault->release($created->agreement->reference, $codeFromCustomer);
// Milestones: requestMilestoneReleaseCode($reference, $milestoneId) / releaseMilestone($reference, $milestoneId, $code)
```

### TrustCore escrow

TrustCore is merchant-controlled escrow between two of your customers, or funded from one of your sub-wallets.

```php
$tc = $paypetal->trustCore->create([
    'initiator' => $buyer->customerId,        // or a sub-wallet id (debited immediately)
    'counterparty' => $seller->customerId,
    'amount' => '50000',
    'description' => 'Laptop',
    'redirectUrl' => 'https://shop.example.com/return',
    'milestone' => ['milestones' => [
        ['amount' => '25000', 'description' => 'Shipped'],
        ['amount' => '25000', 'description' => 'Delivered'],
    ]],
]);
$paypetal->trustCore->releaseMilestone($tc->referenceId, $milestoneId);
// or, without milestones: trustCore->complete($reference) / trustCore->refund($reference)
```

PayPetal enforces a minimum escrow amount.

## Other resources

| Resource | Methods |
|---|---|
| `customers` | `create`, `retrieve`, `update`, `delete`, `list` |
| `payments` | `create` |
| `collections` | `create` |
| `transactions` | `retrieve($referenceOrTransactionId)` |
| `banks` | `list`, `resolveAccount` |
| `subWallets` | `create`, `retrieve($reference)`, `list` |
| `payouts` | `create`, `retrieve`, `list`, `authorize`, `resendCode`, `getWallet` |
| `payoutAccounts` | `list`, `add($customerId, [...])`, `update($customerId, [...])`, `remove($customerId)` |
| `trustCore` | `create`, `retrieve`, `list`, `listForCustomer`, `complete`, `refund`, `listMilestones`, `releaseMilestone` |
| `trustVault` | `create`, `retrieve`, `list`, `requestReleaseCode`, `release`, `requestMilestoneReleaseCode`, `releaseMilestone` |
| `webhooks` | `constructEvent`, `verifySignature`, `dedupeKey` |

Results are read-only objects (`PayPetal\Model\Payout` and so on):

- read fields as properties (`$payout->totalDebit`) or array keys (`$payout['totalDebit']`); an absent field reads
  as `null`;
- fields added to the API after this release are still readable;
- `raw()` returns the data as received, `toArray()` returns plain arrays, and `json_encode` works.

Your IDE and PHPStan know every field's type.

### Pagination

```php
$page = $paypetal->payouts->list(['page' => 1, 'size' => 50]);   // one page
$page->data; $page->totalPages; $page->hasNextPage(); $page->getNextPage();

foreach ($paypetal->payouts->list(['size' => 100])->autoPagingIterator() as $payout) {   // every page
    // ...
}
```

`foreach ($page as $item)` walks that page only. Lists are newest-first. Auto-paging skips duplicates that shift
between pages, and items created while you iterate may be missed.

### Money

- **Requests:** amounts are strings with up to 2 decimals (`'2500'`, `'2500.50'`). PHP 8.4's `BcMath\Number` is
  also accepted. Floats and ints are rejected, so rounding can never change an amount.
- **Responses:** every amount is a string with the exact digits PayPetal sent (`'2537.50'`). Use bcmath
  (`bcadd`, `BcMath\Number`) or a decimal library for arithmetic, never `(float)`. Counts and page numbers are `int`.
- **Currency:** always NGN.

### Status and headers

```php
$res = $paypetal->customers->withResponse()->retrieve($customerId);
$res->data; $res->status; $res->headers['x-ratelimit-remaining'];

$paypetal->lastResponse()?->headers;   // metadata of the last successful call
```

## Webhooks

PayPetal signs every webhook with your **webhook secret**. The `X-PayPetal-Signature` header is the lower-case hex
HMAC-SHA256 of the **raw** request body. Verify the signature before you trust anything in the body, and pass the
exact bytes you received. If you parse the JSON and re-encode it, verification fails.

The webhook secret is in your dashboard, next to your secret key. Set `PAYPETAL_WEBHOOK_SECRET`, or pass
`webhookSecret` to the client.
It's a separate value from your secret key. Older accounts used one key for both: there, the dashboard shows that
key as your webhook secret until you reset either one.

### Laravel

```php
// routes/api.php
Route::post('/webhooks/paypetal', PayPetalWebhookController::class);

// app/Http/Controllers/PayPetalWebhookController.php
public function __invoke(Request $request, PayPetalClient $paypetal): Response
{
    try {
        $event = $paypetal->webhooks->constructEvent($request->getContent(), $request->headers->get('X-PayPetal-Signature'));
    } catch (SignatureVerificationException) {
        return response('invalid signature', 400);
    }
    if (!Cache::add('paypetal:webhook:' . $paypetal->webhooks->dedupeKey($event), true, now()->addDays(7))) {
        return response('duplicate', 200);
    }
    ProcessPayPetalEvent::dispatch($event->eventName, $event->data->toArray());   // respond quickly
    return response('ok', 200);
}
```

Routes in `routes/api.php` skip CSRF verification. If you use `routes/web.php`, exclude the path from CSRF.
Complete, tested versions:
- [`examples/Laravel/PayPetalWebhookController.php`](examples/Laravel/PayPetalWebhookController.php);
- [`examples/Laravel/PayPetalServiceProvider.php`](examples/Laravel/PayPetalServiceProvider.php).

### Plain PHP

```php
use PayPetal\Model\PaymentCompletedEvent;
use PayPetal\Model\PayoutEvent;

$raw = file_get_contents('php://input');            // never $_POST or re-encoded JSON
try {
    $event = $paypetal->webhooks->constructEvent($raw, $_SERVER['HTTP_X_PAYPETAL_SIGNATURE'] ?? null);
} catch (\PayPetal\Exception\SignatureVerificationException) {
    http_response_code(400);
    exit;
}

$data = $event->data;                               // typed by event
if ($data instanceof PaymentCompletedEvent) {
    // $data->reference, $data->amount
} elseif ($data instanceof PayoutEvent) {
    // $event->type is payout.successful or payout.failed; $data->failureCode
} elseif ($event->type === 'unknown') {
    // $event->eventName: an event newer than this SDK
}
```

See [`examples/webhook.php`](examples/webhook.php).

### Notes

- **Rotation:** webhooks are signed with the new secret as soon as you reset it. Redeliveries are too. Accept both
  secrets while you switch, as in `constructEvent($raw, $sig, [$newSecret, $oldSecret])`.
  `PayPetal\Webhook\Webhook::constructEvent($raw, $sig, $secret)` works without a client.
- **Duplicates:** a delivery can be repeated. De-duplicate on `webhooks->dedupeKey($event)`, which is
  `event:reference`, plus `milestoneId` for milestone events.
- **Retries:** if you don't answer with a 2xx within 15 seconds, PayPetal resends the event up to 5 times over about 4 hours.
- **Replay window:** `constructEvent($raw, $sig, toleranceSeconds: 300)` rejects old events. It is off by default
  because redeliveries reuse the original timestamp.

## Errors and retries

Every error is a `PayPetal\Exception\PayPetalException`, with these methods:

- `getHttpStatus()`, `getType()`, `getErrorCode()`, `getParam()`, `getMessage()`
- `getReference()`: the idempotency reference for this call, whether you supplied it or the SDK generated it
- `isOutcomeUnknown()`
- `getHeaders()`

| Class | When |
|---|---|
| `ValidationException` | A field is invalid (also thrown locally, before sending). |
| `NotFoundException` | The object or endpoint doesn't exist. |
| `ConflictException` | The request conflicts with the current state, such as a duplicate. |
| `PaymentException` | A payment rule failed (insufficient balance, expired code, …). |
| `AuthenticationException` | Bad credentials, or the token was rejected twice. |
| `RateLimitException` | Too many requests. `getRetryAfter()` is in seconds. |
| `InvalidRequestException` | The request is not valid in this state. |
| `ServerException` | PayPetal had a problem (5xx) or returned an unreadable response. |
| `ConnectionException` | No response: DNS, connection, TLS, timeout. |
| `SignatureVerificationException` | A webhook signature or payload was invalid. |

Branch on `getErrorCode()` or on the class, never on the message.

**What the SDK retries.** The default is `'maxRetries' => 2`, with exponential backoff and jitter.

- **Always retried:** `429` (after `Retry-After`, up to `maxRetryAfter`, default 60 s); connections that never
  reached PayPetal; one `401` after re-login.
- **Reads** (`retrieve`, `list`, `banks->resolveAccount`): also retried on timeouts and 5xx.
- **Creates that are idempotent on a reference:** `payouts->create`, `payments->create`, `collections->create`,
  `trustVault->create`, and `trustCore->create` with a customer initiator. These are also retried on timeouts and
  5xx, **with the same reference**. If you don't pass one, the SDK generates it and returns it on the result
  (`reference` / `referenceId`) and on any error.
- **Never retried after a timeout or 5xx:**
  - `payouts->authorize` and `resendCode`;
  - TrustCore `complete`, `refund` and `releaseMilestone`;
  - every TrustVault release and code request;
  - `trustCore->create` funded from a sub-wallet, which debits immediately;
  - creating customers or sub-wallets;
  - all updates and deletes.

  These throw with **`isOutcomeUnknown()` true**. The request may have succeeded, so check the object's state (the
  message names the method to call) before you try again.

```php
use PayPetal\Exception\PayPetalException;

try {
    $paypetal->trustCore->releaseMilestone($reference, $milestoneId);
} catch (PayPetalException $e) {
    if (!$e->isOutcomeUnknown()) {
        throw $e;
    }
    // Check first: a PENDING milestone does not prove it was not paid.
    $milestones = $paypetal->trustCore->listMilestones($reference);
}
```

## Configuration

| Option | Default | |
|---|---|---|
| `environment` | — (required) | `'sandbox'` or `'production'`, or `PAYPETAL_ENVIRONMENT` |
| `appId`, `secretKey` | `PAYPETAL_APP_ID`, `PAYPETAL_SECRET_KEY` | |
| `webhookSecret` | `PAYPETAL_WEBHOOK_SECRET` | Checks webhook signatures. |
| `baseUrl` | per environment | for tests and mocks; https only, except localhost |
| `timeout` | `30` | seconds per attempt (built-in transport) |
| `maxRetries` | `2` | `0` disables retries |
| `maxRetryAfter` | `60` | longest `Retry-After` (s) to wait |
| `curlOptions` | — | extra `CURLOPT_*` options for the built-in transport, e.g. `[CURLOPT_PROXY => 'http://proxy:8080']` |
| `httpClient` | built-in cURL | any PSR-18 client, e.g. `new GuzzleHttp\Client(['timeout' => 30, 'proxy' => '...'])`. PSR-17 factories are detected for Guzzle and Symfony; otherwise pass `requestFactory` and `streamFactory`. |
| `tokenStore` | in memory | see [Authentication and PHP-FPM](#authentication-and-php-fpm) |
| `logger` | — | PSR-3 logger; debug events (method, path, status, attempt, delay). Never credentials, tokens or codes. |

Unknown option names throw a `ValidationException`.

With a PSR-18 client, set timeouts and proxies on that client. The SDK never follows redirects. With Guzzle, the
SDK can tell when a request never left your server and is safe to retry; with other clients it assumes a network
error may have reached PayPetal, which is the safe choice.

## Security

- Secrets, access tokens and authorization codes never appear in logs, exception messages, stack traces,
  `var_dump`, `print_r`, `var_export` or `json_encode` output. Methods that take a code mark it
  `#[\SensitiveParameter]`. Clients cannot be serialized.
- The SDK refuses plain-http base URLs (except localhost) and does not follow redirects.
- Report vulnerabilities as described in [SECURITY.md](SECURITY.md).

## License

MIT
