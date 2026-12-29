package africa.paypetal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import africa.paypetal.exception.AuthenticationException;
import africa.paypetal.exception.ConnectionException;
import africa.paypetal.exception.PayPetalException;
import africa.paypetal.exception.SignatureVerificationException;
import africa.paypetal.exception.ValidationException;
import africa.paypetal.model.Payout;
import africa.paypetal.param.CustomerCreateParams;
import africa.paypetal.param.MilestoneParams;
import africa.paypetal.param.PaymentCreateParams;
import africa.paypetal.param.PayoutCreateParams;
import africa.paypetal.param.TrustCoreCreateParams;
import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class UnitTest {
  static final String APP = "app_test_unit_0001";
  static final String SECRET = "sk_test_unit_secret_do_not_use";
  static final String LOGIN_OK =
      "{\"status\":\"success\",\"responseCode\":\"00\",\"message\":\"ok\",\"responseData\":"
          + "{\"accessToken\":\"tok_unit_%d\",\"expireAt\":\"2099-01-01T00:00:00Z\"}}";
  static final String WALLET_OK =
      "{\"status\":\"success\",\"responseData\":{\"id\":\"pw-1\",\"balance\":12345678901234567890.15,"
          + "\"currency\":\"NGN\"}}";

  /** A scripted transport: the handler sees method, path and Authorization. */
  static final class Scripted implements Transport {
    final Function<String[], Object> handler;
    final List<String> seen = Collections.synchronizedList(new ArrayList<>());
    final AtomicInteger logins = new AtomicInteger();

    Scripted(Function<String[], Object> handler) {
      this.handler = handler;
    }

    @Override
    public TransportResponse send(
        String method, String url, Map<String, String> headers, byte[] body, Duration timeout)
        throws TransportFailure, InterruptedException {
      String path = url.replaceFirst("^https://[^/]+", "");
      seen.add(method + " " + path);
      if (path.equals("/api/auth/login")) {
        int n = logins.incrementAndGet();
        return new TransportResponse(200, Map.of(), String.format(LOGIN_OK, n));
      }
      Object r = handler.apply(new String[] {method, path, headers.get("authorization")});
      if (r instanceof Transport.FailureKind) {
        throw new TransportFailure((Transport.FailureKind) r);
      }
      if (r instanceof InterruptedException) {
        throw (InterruptedException) r;
      }
      Object[] pair = (Object[]) r;
      return new TransportResponse((Integer) pair[0], Map.of(), (String) pair[1]);
    }
  }

  static PayPetalClient.Builder builder(Transport t) {
    return PayPetalClient.builder()
        .environment(Environment.SANDBOX)
        .appId(APP)
        .secretKey(SECRET)
        .transport(t)
        .env(k -> null)
        .clock(new FixtureRunner.FakeClock(Instant.parse("2027-01-01T00:00:00Z").toEpochMilli()));
  }

  // ------------------------------------------------------------------ configuration and secrets

  @Test
  void configurationIsValidated() {
    Transport t = new Scripted(a -> null);
    assertEquals("environment", assertThrows(ValidationException.class,
        () -> PayPetalClient.builder().env(k -> null).transport(t).build()).getParam());
    assertEquals("timeout", assertThrows(ValidationException.class,
        () -> builder(t).timeout(Duration.ZERO).build()).getParam());
    assertEquals("maxRetries", assertThrows(ValidationException.class,
        () -> builder(t).maxRetries(11).build()).getParam());
    assertEquals("baseUrl", assertThrows(ValidationException.class,
        () -> builder(t).baseUrl("https://user:pw@example.com").build()).getParam());
    assertEquals("baseUrl", assertThrows(ValidationException.class,
        () -> builder(t).baseUrl("http://example.com").build()).getParam());
    assertEquals("userAgentSuffix", assertThrows(ValidationException.class,
        () -> builder(t).userAgentSuffix("x\r\nX-Evil: 1").build()).getParam());
    assertEquals("http://localhost:8080", builder(t).baseUrl("http://localhost:8080/").build().getBaseUrl());
  }

  @Test
  void environmentVariablesAreTheFallback() {
    Map<String, String> env = Map.of(
        "PAYPETAL_ENVIRONMENT", "production", "PAYPETAL_APP_ID", APP, "PAYPETAL_SECRET_KEY", SECRET);
    PayPetalClient c = PayPetalClient.builder().env(env::get).transport(new Scripted(a -> null)).build();
    assertEquals(Environment.PRODUCTION, c.getEnvironment());
    assertEquals("https://connect.paypetal.co", c.getBaseUrl());
    assertEquals(APP, c.getAppId());
  }

  @Test
  void secretsNeverAppearInStringForms() throws Exception {
    PayPetalClient c = builder(new Scripted(a -> new Object[] {200, WALLET_OK})).build();
    c.payouts().getWallet();
    String b64 = PayPetalClient.loginPayload(APP, SECRET);
    List<String> forms = new ArrayList<>(FixtureRunner.clientForms(c));
    forms.add(PayPetalClient.builder().secretKey(SECRET).toString());
    forms.add(new StoredToken("tok_unit_1", Instant.now()).toString());
    forms.add(new TokenManager.LoginResult("tok_unit_1", null).toString());
    for (String f : forms) {
      assertFalse(f.contains(SECRET), f);
      assertFalse(f.contains(b64), f);
      assertFalse(f.contains("tok_unit_1"), f);
    }
    assertFalse(Serializable.class.isAssignableFrom(PayPetalClient.class), "the client must not be serialisable");
  }

  @Test
  void tokenStoreKeyHasNoSecret() {
    PayPetalClient c = builder(new Scripted(a -> null)).build();
    assertTrue(c.getTokenStoreKey().matches("^paypetal:token:v1:sandbox:[0-9a-f]{12}:" + APP + "$"));
  }

  // ------------------------------------------------------------------ exceptions

  @Test
  void exceptionsNeverCarryACause() throws Exception {
    PayPetalClient c = builder(new Scripted(a -> Transport.FailureKind.TIMEOUT)).maxRetries(0).build();
    ConnectionException e = assertThrows(ConnectionException.class,
        () -> c.customers().create(CustomerCreateParams.builder()
            .fullname("A").email("a@example.com").phoneNumber("0800").build()));
    assertNull(e.getCause());
    assertEquals("timeout", e.getCode());
    assertTrue(e.isOutcomeUnknown());
    assertTrue(e.getMessage().contains("customers().list()"));
    assertThrows(IllegalStateException.class, () -> e.initCause(new RuntimeException("x")));
    assertEquals(0, e.getSuppressed().length);
    // Serialisable without the transient raw/headers.
    new ObjectOutputStream(new ByteArrayOutputStream()).writeObject(e);
  }

  @Test
  void errorRawIsReadOnly() {
    PayPetalClient c = builder(new Scripted(a -> new Object[] {400,
        "{\"status\":\"error\",\"responseData\":{\"type\":\"validation_error\",\"code\":\"bad\","
            + "\"message\":\"m " + SECRET + "\",\"details\":[1]}}"})).build();
    ValidationException e = assertThrows(ValidationException.class, () -> c.payouts().retrieve("po_1"));
    assertFalse(e.getMessage().contains(SECRET));
    @SuppressWarnings("unchecked")
    Map<String, Object> raw = (Map<String, Object>) e.getRaw();
    assertFalse(String.valueOf(raw).contains(SECRET));
    assertThrows(UnsupportedOperationException.class, () -> raw.put("x", 1));
  }

  @Test
  void interruptionStopsWithoutRetry() {
    AtomicInteger calls = new AtomicInteger();
    PayPetalClient c = builder(new Scripted(a -> {
      calls.incrementAndGet();
      return new InterruptedException();
    })).build();
    ConnectionException e = assertThrows(ConnectionException.class,
        () -> c.payouts().authorize("po_1", "123456"));
    assertTrue(Thread.interrupted(), "the interrupt flag is restored");
    assertEquals("interrupted", e.getCode());
    assertTrue(e.isOutcomeUnknown());
    assertEquals(1, calls.get());
  }

  // ------------------------------------------------------------------ money and JSON

  @Test
  void bigDecimalAmountsAreAccepted() {
    List<String> bodies = new ArrayList<>();
    Transport t = new Transport() {
      @Override
      public TransportResponse send(String m, String u, Map<String, String> h, byte[] b, Duration d) {
        if (u.endsWith("/api/auth/login")) {
          return new TransportResponse(200, Map.of(), String.format(LOGIN_OK, 1));
        }
        bodies.add(new String(b, StandardCharsets.UTF_8));
        return new TransportResponse(200, Map.of(), "{\"status\":\"success\",\"responseData\":{\"id\":\"po_1\"}}");
      }
    };
    PayPetalClient c = builder(t).build();
    PayoutCreateParams.Builder p = PayoutCreateParams.builder()
        .sourceId("pw-1").bankCode("000013").accountNumber("0123456789").reference("r1");
    c.payouts().create(p.amount(new BigDecimal("15000")).build());
    c.payouts().create(p.amount(new BigDecimal("1E+3")).build());
    c.payouts().create(p.amount(new BigDecimal("10.50")).build());
    assertTrue(bodies.get(0).contains("\"amount\":\"15000\""), bodies.get(0));
    assertTrue(bodies.get(1).contains("\"amount\":\"1000\""), bodies.get(1));
    assertTrue(bodies.get(2).contains("\"amount\":\"10.50\""), bodies.get(2));
    for (String bad : new String[] {"1.005", "-1", "0.00"}) {
      ValidationException e = assertThrows(ValidationException.class,
          () -> c.payouts().create(p.amount(new BigDecimal(bad)).build()));
      assertEquals("amount", e.getParam());
      assertEquals("r1", e.getReference());
    }
    assertEquals(3, bodies.size());
  }

  @Test
  void responseMoneyIsExact() {
    PayPetalClient c = builder(new Scripted(a -> new Object[] {200, WALLET_OK})).build();
    BigDecimal balance = c.payouts().getWallet().getBalance();
    assertEquals(new BigDecimal("12345678901234567890.15"), balance);
  }

  @Test
  void jsonParsing() throws Exception {
    @SuppressWarnings("unchecked")
    Map<String, Object> m = (Map<String, Object>) Json.parse(
        "{\"totalPages\":3,\"amount\":1e2,\"sequence\":2.0,\"metadata\":\"{\\\"a\\\":1}\"}");
    assertEquals(3L, m.get("totalPages"));
    assertEquals(0, new BigDecimal("100").compareTo((BigDecimal) m.get("amount")));
    assertEquals(2L, m.get("sequence"));
    assertInstanceOf(Map.class, ((Map<?, ?>) Json.normalizeMetadata(m)).get("metadata"));
    assertThrows(Json.InvalidJson.class, () -> Json.parse("{} trailing"));
    assertThrows(Json.InvalidJson.class, () -> Json.parse("NaN"));
    assertThrows(Json.InvalidJson.class, () -> Json.parse(new byte[] {'"', (byte) 0xff, '"'}));
  }

  @Test
  void unencodableBodiesAreRejectedBeforeSending() {
    Scripted t = new Scripted(a -> new Object[] {200, "{\"status\":\"success\",\"responseData\":{}}"});
    PayPetalClient c = builder(t).build();
    PaymentCreateParams.Builder p = PaymentCreateParams.builder()
        .amount("10.00").description("d").redirectUrl("https://shop.example/r").reference("order-ref-0000000001");
    Map<String, Object> meta = new LinkedHashMap<>();
    meta.put("when", Instant.EPOCH);
    ValidationException e1 = assertThrows(ValidationException.class,
        () -> c.payments().create(p.metadata(meta).build()));
    assertEquals("metadata", e1.getParam());
    ValidationException e2 = assertThrows(ValidationException.class,
        () -> c.payments().create(p.metadata(null).description("bad \uD800 text").build()));
    assertEquals("invalid_encoding", e2.getCode());
    assertEquals(List.of(), t.seen, "nothing is sent, not even the login");
  }

  @Test
  void milestonesAreValidated() {
    PayPetalClient c = builder(new Scripted(a -> null)).build();
    TrustCoreCreateParams.Builder p = TrustCoreCreateParams.builder()
        .initiator("cust_abcdefghijklmn").counterparty("cust_bcdefghijklmno").amount("100")
        .description("d").redirectUrl("https://x.example/r");
    ValidationException e = assertThrows(ValidationException.class,
        () -> c.trustCore().create(p.milestones(List.of()).build()));
    assertEquals("invalid_milestones", e.getCode());
    ValidationException e2 = assertThrows(ValidationException.class,
        () -> c.trustCore().create(p.milestones(List.of(MilestoneParams.of("1.234"))).build()));
    assertEquals("milestone.milestones[0].amount", e2.getParam());
  }

  // ------------------------------------------------------------------ models

  @Test
  void modelsKeepUnknownFieldsAndAreReadOnly() {
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("id", "po_1");
    data.put("amount", new BigDecimal("15000.50"));
    data.put("destination", Map.of("bankCode", "000013"));
    data.put("brandNewField", "x");
    Payout p = new Payout(data);
    data.put("id", "changed");
    assertEquals("po_1", p.getId());
    assertEquals(new BigDecimal("15000.50"), p.getAmount());
    assertEquals("000013", p.getDestination().getBankCode());
    assertEquals(Map.of("brandNewField", "x"), p.getAdditionalProperties());
    assertThrows(UnsupportedOperationException.class, () -> p.toMap().put("id", "x"));
    assertNull(p.getFailureCode());
  }

  // ------------------------------------------------------------------ tokens and concurrency

  @Test
  void concurrent401sCauseOneRelogin() throws Exception {
    // The first token is rejected; every thread sees a 401, but only one re-login happens.
    CountDownLatch all = new CountDownLatch(8);
    Scripted t = new Scripted(a -> {
      if ("Bearer tok_unit_1".equals(a[2])) {
        all.countDown();
        try {
          all.await(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
        }
        return new Object[] {401, "{\"status\":\"error\",\"responseData\":{\"code\":\"expired\"}}"};
      }
      return new Object[] {200, WALLET_OK};
    });
    PayPetalClient c = builder(t).build();
    c.banks(); // no call yet
    ExecutorService pool = Executors.newFixedThreadPool(8);
    List<Future<?>> fs = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      fs.add(pool.submit(() -> c.payouts().getWallet()));
    }
    for (Future<?> f : fs) {
      f.get(10, TimeUnit.SECONDS);
    }
    pool.shutdown();
    assertEquals(2, t.logins.get(), "one login, then one re-login");
  }

  @Test
  void sharedStoreMeansOneLoginAcrossClients() {
    TokenStore store = new MemoryTokenStore();
    Scripted t = new Scripted(a -> new Object[] {200, WALLET_OK});
    builder(t).tokenStore(store).build().payouts().getWallet();
    builder(t).tokenStore(store).build().payouts().getWallet();
    assertEquals(1, t.logins.get());
  }

  @Test
  void failedLoginIsNotCached() {
    AtomicInteger loginAttempts = new AtomicInteger();
    Transport t = new Transport() {
      @Override
      public TransportResponse send(String m, String u, Map<String, String> h, byte[] b, Duration d) {
        if (u.endsWith("/api/auth/login")) {
          if (loginAttempts.incrementAndGet() == 1) {
            return new TransportResponse(400, Map.of(),
                "{\"status\":\"error\",\"responseData\":{\"code\":\"invalid_credentials\"}}");
          }
          return new TransportResponse(200, Map.of(), String.format(LOGIN_OK, 2));
        }
        return new TransportResponse(200, Map.of(), WALLET_OK);
      }
    };
    PayPetalClient c = builder(t).build();
    assertThrows(AuthenticationException.class, () -> c.payouts().getWallet());
    c.payouts().getWallet();
    assertEquals(2, loginAttempts.get());
  }

  @Test
  void loginErrorsCarryTheCallsReference() {
    PayPetalClient c = PayPetalClient.builder().environment("sandbox").env(k -> null)
        .transport(new Scripted(a -> null)).build();
    AuthenticationException e = assertThrows(AuthenticationException.class,
        () -> c.payouts().create(PayoutCreateParams.builder().sourceId("pw-1").amount("10")
            .bankCode("000013").accountNumber("0123456789").reference("my-ref-1").build()));
    assertEquals("missing_credentials", e.getCode());
    assertEquals("my-ref-1", e.getReference());
  }

  @Test
  void retryAfterAcceptsHttpDates() {
    long now = Instant.parse("2027-01-01T00:00:00Z").toEpochMilli();
    assertEquals(30L, Requester.parseRetryAfter("Fri, 01 Jan 2027 00:00:30 GMT", now));
    assertEquals(0L, Requester.parseRetryAfter("Thu, 31 Dec 2026 23:00:00 GMT", now));
    assertEquals(7L, Requester.parseRetryAfter(" 7 ", now));
    assertNull(Requester.parseRetryAfter("soon", now));
  }

  @Test
  void expireAtParsing() {
    assertEquals(Instant.parse("2027-01-11T10:00:00Z").toEpochMilli(),
        TokenManager.parseExpireAt("2027-01-11T10:00:00.000+00:00"));
    assertEquals(Instant.parse("2027-01-11T09:00:00Z").toEpochMilli(),
        TokenManager.parseExpireAt("2027-01-11 10:00:00+0100"));
    assertNull(TokenManager.parseExpireAt("2027-01-11T10:00:00"), "no time zone");
    assertNull(TokenManager.parseExpireAt(12345));
  }

  // ------------------------------------------------------------------ webhooks

  @Test
  void webhookOverloadsAndErrors() throws Exception {
    String body = "{\"event\":\"payment.completed\",\"reference\":\"r1\",\"amount\":2500.50}";
    javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
    mac.init(new javax.crypto.spec.SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    StringBuilder hex = new StringBuilder();
    for (byte b : mac.doFinal(body.getBytes(StandardCharsets.UTF_8))) {
      hex.append(String.format("%02x", b));
    }
    WebhookEvent ev = Webhook.constructEvent(body.getBytes(StandardCharsets.UTF_8), hex.toString(), SECRET);
    assertInstanceOf(africa.paypetal.model.PaymentCompletedEvent.class, ev.getData());
    assertEquals(new BigDecimal("2500.50"),
        ((africa.paypetal.model.PaymentCompletedEvent) ev.getData()).getAmount());
    assertEquals("payment.completed:r1", ev.dedupeKey());
    // The client checks with its webhook secret, never its secret key
    PayPetalClient noWebhookSecret = builder(new Scripted(a -> null)).build();
    assertEquals("missing_secret", assertThrows(SignatureVerificationException.class,
        () -> noWebhookSecret.webhooks().constructEvent(body.getBytes(StandardCharsets.UTF_8), hex.toString())).getCode());
    PayPetalClient c = builder(new Scripted(a -> null)).secretKey("sk_other").webhookSecret(SECRET).build();
    assertFalse(c.toString().contains(SECRET));
    assertEquals("payment.completed", c.webhooks().constructEvent(body.getBytes(StandardCharsets.UTF_8),
        hex.toString()).getType());
    assertEquals("raw_body_required", assertThrows(SignatureVerificationException.class,
        () -> Webhook.constructEvent((byte[]) null, hex.toString(), SECRET)).getCode());
    PayPetalException e = assertThrows(SignatureVerificationException.class,
        () -> Webhook.constructEvent(body.getBytes(StandardCharsets.UTF_8), hex.toString(), "sk_wrong_key"));
    assertFalse(e.toString().contains("sk_wrong_key"));
    assertEquals("missing_secret", assertThrows(SignatureVerificationException.class,
        () -> Webhook.constructEvent(body.getBytes(StandardCharsets.UTF_8), hex.toString(), List.of())).getCode());
  }
}
