# PayPetal Node.js SDK

The official server-side SDK for the [PayPetal API](https://paypetal.readme.io). Use it for payment links, bank-transfer
collections, payouts, TrustCore and TrustVault escrow, and webhooks.

> **Server-side only.** Your secret key moves money. Never ship it to a browser, a mobile app or any client
> bundle, and never commit it to source control.

- Node.js 22 or later. ESM and CommonJS. Full TypeScript types.
- Zero runtime dependencies.
- Handles login, token caching and renewal automatically.
- Retries only when it is safe to do so, and never double-pays (see [Retries](#errors-and-retries)).
- Money values are exact decimal strings, with no float rounding.

## Install

```sh
npm install paypetal
```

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

   ```ts
   import { PayPetal } from 'paypetal'; // or: const { PayPetal } = require('paypetal');

   const paypetal = new PayPetal({ environment: 'sandbox' });

   const link = await paypetal.payments.create({
     amount: '2500.00',                  // naira, as a string
     description: 'Order #1001',
     redirectUrl: 'https://shop.example.com/orders/1001',
   });

   console.log(link.paymentUrl);         // send your customer here
   console.log(link.reference);          // store this with your order
   ```

4. Check the result with `paypetal.transactions.retrieve(link.reference)`, or better, listen for the
   `payment.completed` [webhook](#webhooks).

`environment` is **required**: `'sandbox'` (`https://sandbox.paypetalhq.xyz`) or `'production'`
(`https://connect.paypetal.co`). There is no default, so you never move real money by accident.

## Authentication

You never call the login endpoint yourself. The SDK:

- logs in on the first request, then caches the access token;
- renews the token 1 hour before it expires (tokens last up to 7 days);
- shares a single login between concurrent requests;
- on a `401`, logs in again once and replays the request once.

```ts
const paypetal = new PayPetal({
  environment: 'production',
  appId: process.env.PAYPETAL_APP_ID,          // defaults to PAYPETAL_APP_ID
  secretKey: process.env.PAYPETAL_SECRET_KEY,  // defaults to PAYPETAL_SECRET_KEY
});
```

Create **one client per app ID** and reuse it. Login is rate limited, so creating a new client for every
request logs in every time.

**Several processes** (PM2, `node:cluster`, several containers on one host)? Share the token with a
`tokenStore`, so each process doesn't log in on its own. Store keys contain the environment and appId, never your
secret. Methods may be sync or async. For example, with [node-redis](https://www.npmjs.com/package/redis):

```ts
import { createClient } from 'redis';
import { PayPetal, type StoredToken, type TokenStore } from 'paypetal';

const redis = await createClient({ url: process.env.REDIS_URL }).connect();

const redisStore: TokenStore = {
  get: async (key) => {
    const v = await redis.get(key);
    return v ? (JSON.parse(v) as StoredToken) : null;
  },
  set: async (key, token, ttlSeconds) => { await redis.set(key, JSON.stringify(token), { EX: ttlSeconds }); },
  delete: async (key) => { await redis.del(key); },
};
const paypetal = new PayPetal({ environment: 'production', tokenStore: redisStore });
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

```ts
// Hosted checkout link
const link = await paypetal.payments.create({
  amount: '2500.00',
  description: 'Order #1001',
  redirectUrl: 'https://shop.example.com/return',
  reference: 'order-1001-attempt-1',   // optional: 14 to 64 chars; generated if omitted
  metadata: { orderId: '1001' },
});

// One-time virtual account for a bank transfer
const collection = await paypetal.collections.create({
  amount: '5000',
  description: 'Invoice 7',
  destinationAccountId: 'lagos-store-01',   // optional: one of your sub-wallet references
});
console.log(collection.account.account.accountNumber, collection.account.account.bank);

const txn = await paypetal.transactions.retrieve(collection.reference);
```

Sending the same `reference` again returns the same link or account instead of creating a new one, so it is
safe to retry.

## Payouts with an authorization code

```ts
const wallet = await paypetal.payouts.getWallet();                 // wallet.id is a valid sourceId
const account = await paypetal.banks.resolveAccount({ accountNumber: '0123456789', bankCode: '000013' });

const payout = await paypetal.payouts.create({
  sourceId: wallet.id,
  amount: '15000.00',
  bankCode: account.bankCode,
  accountNumber: account.accountNumber,
  description: 'Vendor settlement',
  reference: 'settlement-2027-01-04-vendor-9',  // save it before calling; reuse it to retry safely
});

if (payout.status === 'AWAITING_AUTHORIZATION') {
  // PayPetal sent a 6-digit code to the business owner.
  const done = await paypetal.payouts.authorize(payout.id, codeFromOwner);
  console.log(done.status); // PROCESSING, then SUCCESSFUL or FAILED (via webhook)
}
```

- `payouts.resendCode(id)` sends a new code.
- An expired payout ends in `EXPIRED`, and **no webhook is sent** for that. Use `payouts.retrieve(id)` to see it.
- Bank codes are 3 to 6 digits; use `banks.list()` to get them.

## TrustVault escrow

The customer pays into escrow. Each release needs a code that PayPetal sends to the customer.

```ts
const customer = await paypetal.customers.create({ fullname: 'Ada Example', email: 'ada@example.com', phoneNumber: '+2348000000001' });

const created = await paypetal.trustVault.create({
  customerId: customer.customerId,
  amount: '20000',
  type: 'ONETIME',            // or 'MILESTONE' with milestone: { milestoneType: 'amount' | 'percentage', milestones: [...] }
  feePayer: 'SENDER',
  description: 'Apartment deposit',
  redirectUrl: 'https://shop.example.com/escrow/done',
});
console.log(created.paymentInfo.paymentUrl);        // customer pays here

// When the agreement is PAID and the customer agrees to release:
await paypetal.trustVault.requestReleaseCode(created.agreement.reference);
const release = await paypetal.trustVault.release(created.agreement.reference, codeFromCustomer);
// Milestones: requestMilestoneReleaseCode(reference, milestoneId) / releaseMilestone(reference, milestoneId, code)
```

### TrustCore escrow

TrustCore is merchant-controlled escrow between two of your customers, or funded from one of your sub-wallets.

```ts
const tc = await paypetal.trustCore.create({
  initiator: buyer.customerId,         // or a sub-wallet id (debited immediately)
  counterparty: seller.customerId,
  amount: '50000',
  description: 'Laptop',
  redirectUrl: 'https://shop.example.com/return',
  milestone: { milestones: [{ amount: '25000', description: 'Shipped' }, { amount: '25000', description: 'Delivered' }] },
});
await paypetal.trustCore.releaseMilestone(tc.referenceId, milestoneId);
// or, without milestones: trustCore.complete(reference) / trustCore.refund(reference)
```

The minimum escrow amount is enforced by PayPetal.

## Other resources

| Resource | Methods |
|---|---|
| `customers` | `create`, `retrieve`, `update`, `delete`, `list` |
| `payments` | `create` |
| `collections` | `create` |
| `transactions` | `retrieve(referenceOrTransactionId)` |
| `banks` | `list`, `resolveAccount` |
| `subWallets` | `create`, `retrieve(reference)`, `list` |
| `payouts` | `create`, `retrieve`, `list`, `authorize`, `resendCode`, `getWallet` |
| `payoutAccounts` | `list`, `add(customerId, …)`, `update(customerId, …)`, `remove(customerId)` |
| `trustCore` | `create`, `retrieve`, `list`, `listForCustomer`, `complete`, `refund`, `listMilestones`, `releaseMilestone` |
| `trustVault` | `create`, `retrieve`, `list`, `requestReleaseCode`, `release`, `requestMilestoneReleaseCode`, `releaseMilestone` |
| `webhooks` | `constructEvent`, `verifySignature`, `dedupeKey` |

### Pagination

```ts
const page = await paypetal.payouts.list({ page: 1, size: 50 });     // one page
page.data; page.totalPages; page.hasNextPage(); await page.getNextPage();

for await (const payout of paypetal.payouts.list({ size: 100 })) {   // every page
  // ...
}
```

Lists are newest-first. Auto-paging skips duplicates that shift between pages; items created while you
iterate may be missed.

### Money

- **Requests:** amounts are strings with up to 2 decimals (`'2500'`, `'2500.50'`). JS numbers are rejected
  so that float rounding can never change an amount.
- **Responses:** amounts are exact decimal strings (`'2537.5'`). Use a decimal library (for example
  `big.js`) for arithmetic, never `parseFloat`.
- **Currency:** always NGN.

### Status and headers

```ts
const { data, response } = await paypetal.customers.retrieve(id).withResponse();
response.status; response.headers['x-ratelimit-remaining'];
```

## Webhooks

PayPetal signs every webhook with your **webhook secret**. The `X-PayPetal-Signature` header is the lowercase
hex HMAC-SHA256 of the **raw** request body. Verify it before you trust anything in the body, and pass the
exact bytes you received. If you parse the JSON and re-serialise it, verification fails.

The webhook secret is in your dashboard, next to your secret key. Set `PAYPETAL_WEBHOOK_SECRET`, or pass
`webhookSecret` to the client.
It's a separate value from your secret key. Older accounts used one key for both: there, the dashboard shows that
key as your webhook secret until you reset either one.

### Express

```ts
import express from 'express';

app.post('/webhooks/paypetal', express.raw({ type: 'application/json' }), (req, res) => {
  let event;
  try {
    event = paypetal.webhooks.constructEvent(req.body, req.header('x-paypetal-signature'));
  } catch {
    return res.status(400).send('invalid signature');
  }
  if (alreadyProcessed(paypetal.webhooks.dedupeKey(event))) return res.sendStatus(200);

  switch (event.type) {
    case 'payment.completed':     /* event.data.reference, event.data.amount */ break;
    case 'payout.successful':
    case 'payout.failed':         /* event.data.failureCode */ break;
    case 'trustcore.milestone.released': /* event.data.milestoneId */ break;
    case 'unknown':               /* event.eventName: an event newer than this SDK */ break;
  }
  res.sendStatus(200);  // respond quickly; do slow work in a queue
});
```

Register the raw-body route **before** any global `express.json()` middleware.

### Next.js (App Router)

```ts
// app/api/webhooks/paypetal/route.ts
export async function POST(req: Request) {
  const raw = await req.text();
  try {
    const event = paypetal.webhooks.constructEvent(raw, req.headers.get('x-paypetal-signature'));
    // handle event...
    return new Response('ok');
  } catch {
    return new Response('invalid signature', { status: 400 });
  }
}
```

### Plain `node:http`

See [`examples/webhook-server.ts`](examples/webhook-server.ts).

### Notes

- **Rotation:** webhooks are signed with the new secret as soon as you reset it. Redeliveries are too. Accept both
  secrets while you switch, as in
  `constructEvent(raw, sig, [newSecret, oldSecret])`. You can use the standalone
  `constructEvent` export without a client.
- **Duplicates:** a delivery can be repeated. De-duplicate on `webhooks.dedupeKey(event)`, which is
  `event:reference`, plus `milestoneId` for milestone events.
- **Retries:** if you don't answer with a 2xx within 15 seconds, PayPetal resends the event up to 5 times over about 4 hours.
- **Replay window:** `constructEvent(raw, sig, key, { toleranceSeconds: 300 })` rejects old events. It is off
  by default because redeliveries reuse the original timestamp.

## Errors and retries

Every error is a `PayPetalError` with these fields:

- `httpStatus`, `type`, `code`, `param`, `message`
- `reference`: the idempotency reference for this call, whether you supplied it or the SDK generated it
- `outcomeUnknown`

| Class | When |
|---|---|
| `ValidationError` | A field is invalid (also raised locally, before sending). |
| `NotFoundError` | The object or endpoint doesn't exist. |
| `ConflictError` | The request conflicts with the current state, such as a duplicate. |
| `PaymentError` | A payment rule failed (insufficient balance, expired code, …). |
| `AuthenticationError` | Bad credentials, or the token was rejected twice. |
| `RateLimitError` | Too many requests. `retryAfter` is in seconds. |
| `InvalidRequestError` | The request is not valid in this state. |
| `ServerError` | PayPetal had a problem (5xx) or returned an unreadable response. |
| `ConnectionError` | No response: DNS, connection, TLS, timeout. |

Branch on `code` or on the class, never on `message`.

**What the SDK retries.** The default is `maxRetries: 2`, with exponential backoff and jitter.

- **Always retried:** `429` (after `Retry-After`, up to `maxRetryAfter`, default 60 s); connections that
  never reached PayPetal; one `401` after re-login.
- **Reads** (`retrieve`, `list`, `banks.resolveAccount`): also retried on timeouts and 5xx.
- **Creates that are idempotent on a reference:** `payouts.create`, `payments.create`,
  `collections.create`, `trustVault.create`, and `trustCore.create` with a customer initiator. These are
  also retried on timeouts and 5xx, **with the same reference**. If you don't pass one, the SDK generates it
  and returns it on the result (`reference` / `referenceId`) and on any error.
- **Never retried after a timeout or 5xx:**
  - `payouts.authorize` and `resendCode`;
  - TrustCore `complete`, `refund` and `releaseMilestone`;
  - every TrustVault release and code request;
  - `trustCore.create` funded from a sub-wallet, which debits immediately;
  - creating customers or sub-wallets;
  - all updates and deletes.

  These raise an error with **`outcomeUnknown: true`**. The request may have succeeded, so check the
  object's state (the error message names the method to call) before you try again.

```ts
try {
  await paypetal.trustCore.releaseMilestone(reference, milestoneId);
} catch (err) {
  if (err instanceof PayPetalError && err.outcomeUnknown) {
    // Check first: a PENDING milestone does not prove it was not paid.
    const milestones = await paypetal.trustCore.listMilestones(reference);
  }
}
```

## Configuration

| Option | Default | |
|---|---|---|
| `environment` | — (required) | `'sandbox'` or `'production'`, or `PAYPETAL_ENVIRONMENT` |
| `appId`, `secretKey` | `PAYPETAL_APP_ID`, `PAYPETAL_SECRET_KEY` | |
| `webhookSecret` | `PAYPETAL_WEBHOOK_SECRET` | Checks webhook signatures. |
| `baseUrl` | per environment | for tests and mocks; https only, except localhost |
| `timeout` | `30000` | ms per attempt |
| `maxRetries` | `2` | `0` disables retries |
| `maxRetryAfter` | `60` | longest `Retry-After` (s) to wait |
| `fetch` | global `fetch` | custom fetch (instrumentation, tests) |
| `dispatcher` | — | undici `Dispatcher`, e.g. `new ProxyAgent('http://proxy:8080')` |
| `tokenStore` | in-memory | see [Authentication](#authentication) |
| `logger` | — | receives `{event, method, path, status, attempt, delayMs}`; never credentials, tokens or codes |

## Security

- Secrets, access tokens and authorization codes never appear in logs, errors or `console.log(client)`.
- The SDK refuses plain-http base URLs (except localhost) and does not follow redirects.
- Report vulnerabilities as described in [SECURITY.md](SECURITY.md).

## License

MIT
