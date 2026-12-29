# PayPetal Java SDK

The official server-side Java SDK for the [PayPetal API](https://paypetal.readme.io). Use it for payment links,
bank-transfer collections, payouts, TrustCore and TrustVault escrow, and webhooks.

> **Server-side only.** Your secret key moves money. Never ship it to a browser, a mobile app or any client,
> and never commit it to source control.

- Java 11 or later. Thread-safe, synchronous client.
- One runtime dependency: [`jackson-core`](https://github.com/FasterXML/jackson-core) (streaming JSON only, no
  data binding).
- Handles login, token caching and renewal automatically.
- Retries only when it is safe to do so, and never double-pays (see [Errors and retries](#errors-and-retries)).
- Money is `java.math.BigDecimal`, never `double`.

## Install

Maven:

```xml
<dependency>
  <groupId>africa.paypetal</groupId>
  <artifactId>paypetal-java</artifactId>
  <version>0.1.0</version>
</dependency>
```

Gradle:

```kotlin
implementation("africa.paypetal:paypetal-java:0.1.0")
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

   ```java
   import africa.paypetal.Environment;
   import africa.paypetal.PayPetalClient;
   import africa.paypetal.model.PaymentLink;
   import africa.paypetal.param.PaymentCreateParams;

   PayPetalClient client = PayPetalClient.builder()
       .environment(Environment.SANDBOX)
       .appId(System.getenv("PAYPETAL_APP_ID"))
       .secretKey(System.getenv("PAYPETAL_SECRET_KEY"))
       .build();

   PaymentLink link = client.payments().create(PaymentCreateParams.builder()
       .amount("2500.00")
       .description("Order 1001")
       .redirectUrl("https://shop.example/return")
       .build());

   System.out.println(link.getPaymentUrl()); // send your customer here
   System.out.println(link.getReference());  // store this
   ```

4. When the customer has paid, you receive a `payment.completed` [webhook](#webhooks). You can also check at any
   time:

   ```java
   Transaction txn = client.transactions().retrieve(link.getReference());
   ```

There is **no default environment**: you must choose `SANDBOX` or `PRODUCTION`, so you never move real money by
accident.

## Authentication

You never call the login endpoint yourself. The SDK:

- logs in on the first request, then caches the access token;
- renews the token 1 hour before it expires (tokens last up to 7 days);
- shares a single login between concurrent threads;
- on a `401`, logs in again once and replays the request once.

`appId`, `secretKey` and the environment fall back to `PAYPETAL_APP_ID`, `PAYPETAL_SECRET_KEY` and
`PAYPETAL_ENVIRONMENT` when you don't set them on the builder.

Create **one client per app ID** at startup and reuse it. The client is thread-safe. Login is rate limited, so
creating a new client for every request logs in every time. In Spring, make it a singleton `@Bean` (see
[`examples/spring`](examples/spring)).

**Several JVMs or servers?** Share the token through a `TokenStore`, so each process doesn't log in on its
own. Store keys contain the environment and app ID, never your secret. Implementations must be thread-safe. For
example, with [Jedis](https://github.com/redis/jedis):

```java
import java.time.Instant;
import redis.clients.jedis.JedisPooled;
import redis.clients.jedis.params.SetParams;

public final class RedisTokenStore implements TokenStore {
  private final JedisPooled redis;

  public RedisTokenStore(JedisPooled redis) { this.redis = redis; }

  // Stored as "<expiresAtMillis>:<token>".
  @Override public StoredToken get(String key) {
    String v = redis.get(key);
    if (v == null) return null;
    int i = v.indexOf(':');
    return new StoredToken(v.substring(i + 1), Instant.ofEpochMilli(Long.parseLong(v.substring(0, i))));
  }

  @Override public void set(String key, StoredToken token, long ttlSeconds) {
    redis.set(key, token.getExpiresAt().toEpochMilli() + ":" + token.getAccessToken(),
        SetParams.setParams().ex(ttlSeconds));
  }

  @Override public void delete(String key) { redis.del(key); }
}

JedisPooled redis = new JedisPooled(System.getenv("REDIS_URL"));
PayPetalClient client = PayPetalClient.builder()
    .environment(Environment.PRODUCTION)
    .tokenStore(new RedisTokenStore(redis))
    .build();
```

In Spring with Spring Data Redis, implement the same three methods over a `StringRedisTemplate`.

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

```java
// Hosted checkout link
PaymentLink link = client.payments().create(PaymentCreateParams.builder()
    .amount("2500.00")
    .description("Order 1001")
    .redirectUrl("https://shop.example/return")
    .reference("order-1001-attempt-1")   // optional: 14-64 chars, generated if omitted
    .metadata(Map.of("orderId", "1001")) // optional
    .build());

// One-time virtual account for a bank transfer
Collection col = client.collections().create(CollectionCreateParams.builder()
    .amount("5000.00")
    .description("Invoice 77")
    .build());
VirtualAccount acct = col.getAccount().getAccount();
System.out.println(acct.getBank() + " " + acct.getAccountNumber() + " " + acct.getAccountName());
```

Both are safe to retry: the same `reference` returns the same link or account.

## Payouts with an authorization code

```java
String walletId = client.payouts().getWallet().getId(); // or a sub-wallet id

Payout payout = client.payouts().create(PayoutCreateParams.builder()
    .sourceId(walletId)
    .amount(new BigDecimal("15000.00"))   // or .amount("15000.00")
    .bankCode("000013")
    .accountNumber("0123456789")
    .description("Vendor payout")
    .reference("vendor-payout-2027-01-04-01") // your unique id; store it first
    .build());

if (Boolean.TRUE.equals(payout.getAuthorizationRequired())) {
  // A 6-digit code was sent to the business owner.
  payout = client.payouts().authorize(payout.getId(), "123456");
}
System.out.println(payout.getStatus()); // PROCESSING, then SUCCESSFUL or FAILED (by webhook)
```

`payouts().create` is idempotent on `reference`: retrying with the same reference returns the original payout and
never pays twice. Use `client.banks().resolveAccount(...)` to show the account name before paying, and
`payouts().resendCode(id)` if the code expired.

## TrustVault escrow

```java
TrustVaultAgreementCreated created = client.trustVault().create(TrustVaultCreateParams.builder()
    .customerId("cust_...")
    .amount("20000.00")
    .type("MILESTONE")              // or "ONETIME"
    .feePayer("SENDER")             // or "RECEIVER"
    .description("Website build")
    .redirectUrl("https://shop.example/escrow/return")
    .milestoneType("amount")        // or "percentage"
    .addMilestone(MilestoneParams.of("8000.00", "Design"))
    .addMilestone(MilestoneParams.of("12000.00", "Build"))
    .build());
String reference = created.getAgreement().getReference();
// The customer pays at created.getPaymentInfo().getPaymentUrl()

// When the agreement is PAID and the customer agrees to release:
client.trustVault().requestReleaseCode(reference);              // the customer receives a code
client.trustVault().release(reference, codeFromCustomer);
// Milestones: requestMilestoneReleaseCode(reference, milestoneId) / releaseMilestone(reference, milestoneId, code)
```

### TrustCore escrow

```java
TrustCoreAgreementCreated tc = client.trustCore().create(TrustCoreCreateParams.builder()
    .initiator("cust_...")          // the payer: a customer id, or a sub-wallet id (debited at once)
    .counterparty("cust_...")       // the receiver
    .amount("50000.00")
    .description("Equipment purchase")
    .redirectUrl("https://shop.example/escrow/return")
    .addMilestone(MilestoneParams.of("25000.00", "Half"))
    .addMilestone(MilestoneParams.of("25000.00", "Rest"))
    .build());

List<TrustCoreMilestone> milestones = client.trustCore().listMilestones(tc.getReferenceId());
client.trustCore().releaseMilestone(tc.getReferenceId(), milestones.get(0).getId());
// or, without milestones: trustCore().complete(reference) / trustCore().refund(reference)
```

## Other resources

| Resource | Methods |
|---|---|
| `customers()` | `create`, `retrieve`, `update`, `delete`, `list` |
| `transactions()` | `retrieve(referenceOrTransactionId)` |
| `banks()` | `list`, `resolveAccount` |
| `subWallets()` | `create`, `retrieve(reference)`, `list` |
| `payoutAccounts()` | `add`, `update`, `remove`, `list` |
| `payouts()` | `create`, `retrieve`, `list`, `authorize`, `resendCode`, `getWallet` |
| `trustCore()` | `create`, `retrieve`, `list`, `listForCustomer`, `listMilestones`, `complete`, `refund`, `releaseMilestone` |
| `trustVault()` | `create`, `retrieve`, `list`, `requestReleaseCode`, `release`, `requestMilestoneReleaseCode`, `releaseMilestone` |

### Pagination

`list` returns a `Page`. Pages are 1-based.

```java
Page<Payout> page = client.payouts().list(ListParams.builder().size(50).build());
page.getData();          // this page's items
page.hasNextPage();
page.getNextPage();      // null on the last page

for (Customer c : client.customers().list(ListParams.builder().size(50).build()).autoPagingIterable()) {
  // every customer, fetching pages as needed
}
```

Lists are newest-first, so items can move between pages while you iterate. The auto-paging iterator skips
duplicates; items created during the walk may be missed.

### Money

Amounts in responses are `BigDecimal`, exactly as PayPetal sent them. Pass amounts as strings (`"2500.00"`) or
`BigDecimal`, with at most 2 decimal places. Only NGN is supported; `currency` is optional.

### Response objects

Getters follow the API's field names (`payout.getTotalDebit()`). Status fields are plain strings, so a new status
never breaks your code. Fields this SDK version doesn't know are kept: use `getAdditionalProperties()`, `get("field")`
or `toMap()`. Objects are read-only.

### Status and headers

Every method has a `...WithResponse` variant that returns an `ApiResponse` with the result, the HTTP status and the
headers:

```java
ApiResponse<Customer> res = client.customers().retrieveWithResponse("cust_...");
res.getData();
res.getStatusCode();
res.getHeaders().get("x-request-id");
```

## Webhooks

PayPetal signs each webhook with your **webhook secret**. The `X-PayPetal-Signature` header is the hex HMAC-SHA256 of
the raw request body. Verify the **exact raw bytes**: a parsed and re-serialised body will not match.

The webhook secret is in your dashboard, next to your secret key. Set `PAYPETAL_WEBHOOK_SECRET`, or pass
`webhookSecret` to the client.
It's a separate value from your secret key. Older accounts used one key for both: there, the dashboard shows that
key as your webhook secret until you reset either one.

### Spring Boot

```java
@RestController
public class PayPetalWebhookController {
  private final PayPetalClient client;

  public PayPetalWebhookController(PayPetalClient client) { this.client = client; }

  @PostMapping("/webhooks/paypetal")
  public ResponseEntity<Void> receive(
      @RequestBody byte[] rawBody,
      @RequestHeader(value = Webhook.SIGNATURE_HEADER, required = false) String signature) {
    WebhookEvent event;
    try {
      event = client.webhooks().constructEvent(rawBody, signature);
    } catch (SignatureVerificationException e) {
      return ResponseEntity.badRequest().build();
    }
    if (alreadyProcessed(event.dedupeKey())) {
      return ResponseEntity.ok().build();
    }
    if (event.getData() instanceof PayoutEvent) {
      PayoutEvent payout = (PayoutEvent) event.getData();
      // update your records from payout.getReference() and payout.getStatus()
    } else if (event.getData() instanceof PaymentCompletedEvent) {
      PaymentCompletedEvent payment = (PaymentCompletedEvent) event.getData();
      // fulfil the order for payment.getReference()
    }
    return ResponseEntity.ok().build();
  }
}
```

The full example, with the client `@Bean`, is in [`examples/spring`](examples/spring).

### Without a framework

`Webhook.constructEvent(rawBody, signature, webhookSecret)` works without a client. See
[`examples/java/.../WebhookServer.java`](examples/java/africa/paypetal/examples/WebhookServer.java) for an endpoint
built on the JDK's `HttpServer`.

| Event (`event.getType()`) | `event.getData()` |
|---|---|
| `payment.completed` | `PaymentCompletedEvent` |
| `trustcore.payment.paid`, `.completed`, `.refund` | `TrustCoreEvent` |
| `trustcore.milestone.released`, `.failed` | `TrustCoreMilestoneEvent` |
| `trustvault.milestone.released`, `trustvault.payment.completed` | `TrustVaultEvent` |
| `payout.successful`, `payout.failed` | `PayoutEvent` |
| anything newer than this SDK | `"unknown"`, with `getEventName()` and a plain `WebhookPayload` |

### Notes

- **Rotation:** webhooks are signed with the new secret as soon as you reset it. Redeliveries are too. Accept both
  secrets while you switch, as in
  `Webhook.constructEvent(raw, sig, List.of(newSecret, oldSecret))`.
- **Duplicates:** a delivery can be repeated. De-duplicate on `event.dedupeKey()`, which is `event:reference`,
  plus `milestoneId` for milestone events.
- **Retries:** if you don't answer with a 2xx within 15 seconds, PayPetal resends the event up to 5 times over about 4 hours.
- **Replay window:** `Webhook.constructEvent(raw, sig, secrets, Duration.ofMinutes(5), null)` rejects old events. It
  is off by default because redeliveries reuse the original timestamp.

## Errors and retries

Every exception is an unchecked `PayPetalException` with:

- `getHttpStatus()`, `getType()`, `getCode()`, `getParam()`, `getMessage()`
- `getReference()`: the idempotency reference for this call, whether you supplied it or the SDK generated it
- `isOutcomeUnknown()`
- `getHeaders()` and `getRaw()` (the error body, for debugging)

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
| `ConnectionException` | No response: DNS, connection, TLS, timeout, reset, or the thread was interrupted (code `interrupted`; the interrupt flag is kept). |
| `SignatureVerificationException` | A webhook signature or payload was invalid. |

All are in `africa.paypetal.exception`. Branch on `getCode()` or on the class, never on the message.

**What the SDK retries.** The default is `maxRetries(2)`, with exponential backoff and jitter.

- **Always retried:** `429` (after `Retry-After`, up to `maxRetryAfter`, default 60 s); connections that never
  reached PayPetal; one `401` after re-login.
- **Reads** (`retrieve`, `list`, `banks().resolveAccount`): also retried on timeouts and 5xx.
- **Creates that are idempotent on a reference:** `payouts().create`, `payments().create`, `collections().create`,
  `trustVault().create`, and `trustCore().create` with a customer initiator. These are also retried on timeouts
  and 5xx, **with the same reference**. If you don't pass one, the SDK generates it and returns it on the result
  (`getReference()` / `getReferenceId()`) and on any exception.
- **Never retried after a timeout or 5xx:**
  - `payouts().authorize` and `resendCode`;
  - TrustCore `complete`, `refund` and `releaseMilestone`;
  - every TrustVault release and code request;
  - `trustCore().create` funded from a sub-wallet, which debits immediately;
  - creating customers or sub-wallets;
  - all updates and deletes.

  These throw with **`isOutcomeUnknown() == true`**. The request may have succeeded, so check the object's state
  (the message names the method to call) before you try again.

```java
try {
  client.trustCore().releaseMilestone(reference, milestoneId);
} catch (PayPetalException e) {
  if (!e.isOutcomeUnknown()) {
    throw e;
  }
  // Check first: a PENDING milestone does not prove it was not paid.
  List<TrustCoreMilestone> milestones = client.trustCore().listMilestones(reference);
}
```

## Configuration

| Builder method | Default | |
|---|---|---|
| `environment` | — (required) | `Environment.SANDBOX` / `PRODUCTION`, `"sandbox"` / `"production"`, or `PAYPETAL_ENVIRONMENT` |
| `appId`, `secretKey` | `PAYPETAL_APP_ID`, `PAYPETAL_SECRET_KEY` | |
| `webhookSecret` | `PAYPETAL_WEBHOOK_SECRET` | Checks webhook signatures. |
| `baseUrl` | per environment | for tests and mocks; https only, except localhost |
| `timeout` | 30 s | per attempt; also the connect timeout of the default HTTP client |
| `maxRetries` | `2` | `0` disables retries |
| `maxRetryAfter` | 60 s | longest `Retry-After` to wait |
| `httpClient` | a new `java.net.http.HttpClient` | your own client, for a proxy, custom TLS or executor, e.g. `HttpClient.newBuilder().proxy(ProxySelector.of(addr)).build()`. It must not follow redirects (the default `Redirect.NEVER`). |
| `tokenStore` | in-memory | see [Authentication](#authentication) |
| `userAgentSuffix` | — | appended to the `User-Agent` header |

**Logging.** The SDK logs retry and response events (method, path, status, attempt, delay) at `DEBUG` through
`System.Logger` under the name `africa.paypetal`. By default that goes to `java.util.logging` (level `FINE`); add
`slf4j-jdk-platform-logging` to route it to SLF4J. Credentials, tokens and codes are never logged.

## Security

- Secrets, access tokens and authorization codes never appear in logs, exception messages, stack traces or
  `toString()`. Exceptions never carry a cause (the underlying HTTP exception holds the request, which holds the
  token). The client is not `Serializable`.
- The SDK refuses plain-http base URLs (except localhost) and does not follow redirects.
- Report vulnerabilities as described in [SECURITY.md](SECURITY.md).

## Development

```sh
./mvnw verify                   # compile with -Werror, unit and fixture tests, javadoc
./mvnw spotbugs:check           # after compile
java scripts/SyncFixtures.java  # copy the shared fixtures from ../spec/fixtures
./mvnw test -Plive              # sandbox tests; needs PAYPETAL_SANDBOX_APP_ID and PAYPETAL_SANDBOX_SECRET_KEY
```

The Maven wrapper checks the Maven download against a pinned SHA-256, which needs `unzip` on the path.

## License

MIT
