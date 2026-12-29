package africa.paypetal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import africa.paypetal.examples.PayoutExample;
import africa.paypetal.examples.Quickstart;
import africa.paypetal.examples.TrustVaultExample;
import africa.paypetal.examples.WebhookServer;
import africa.paypetal.model.Payout;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

/** Runs the examples against a scripted transport. */
class ExamplesTest {
  static final String SECRET = "sk_test_example_secret";

  static String ok(String data) {
    return "{\"status\":\"success\",\"responseData\":" + data + "}";
  }

  static final String PAYOUT_AWAITING =
      ok("{\"id\":\"po_1\",\"reference\":\"order-1\",\"status\":\"AWAITING_AUTHORIZATION\","
          + "\"amount\":15000,\"totalDebit\":15050,\"authorizationRequired\":true}");
  static final String PAYOUT_PROCESSING =
      ok("{\"id\":\"po_1\",\"reference\":\"order-1\",\"status\":\"PROCESSING\",\"amount\":15000,"
          + "\"totalDebit\":15050,\"authorizationRequired\":true}");

  static PayPetalClient client(Map<String, Object> routes) {
    return UnitTest.builder(new UnitTest.Scripted(a -> {
      Object r = routes.get(a[0] + " " + a[1].replaceFirst("\\?.*", ""));
      if (r instanceof Transport.FailureKind) {
        return r;
      }
      return r == null
          ? new Object[] {404, "{\"status\":\"error\",\"responseData\":{\"type\":\"resource_not_found\"}}"}
          : new Object[] {200, r};
    })).build();
  }

  @Test
  void quickstart() {
    PayPetalClient c = client(Map.of(
        "POST /api/v1/pay/initiate", ok("{\"paymentUrl\":\"https://checkout.example/p/1\",\"data\":{}}"),
        "GET /api/v1/customer/all", ok("{\"content\":[{\"customerId\":\"cust_1\",\"fullname\":\"Ada\"}],"
            + "\"totalPages\":1,\"totalElements\":1}")));
    assertEquals("https://checkout.example/p/1", Quickstart.run(c));
  }

  @Test
  void payout() {
    PayPetalClient c = client(Map.of(
        "GET /api/v1/account/payout-wallet", ok("{\"id\":\"pw-1\",\"balance\":100000}"),
        "POST /api/v1/payouts", PAYOUT_AWAITING,
        "POST /api/v1/payouts/po_1/authorize", PAYOUT_PROCESSING));
    Payout p = PayoutExample.run(c, "order-1", "123456");
    assertEquals("PROCESSING", p.getStatus());
    assertEquals(new BigDecimal("15050"), p.getTotalDebit());
  }

  @Test
  void payoutWithUnknownAuthorizationOutcomeChecksFirst() {
    AtomicInteger retrieves = new AtomicInteger();
    PayPetalClient c = UnitTest.builder(new UnitTest.Scripted(a -> {
      switch (a[0] + " " + a[1]) {
        case "GET /api/v1/account/payout-wallet":
          return new Object[] {200, ok("{\"id\":\"pw-1\"}")};
        case "POST /api/v1/payouts":
          return new Object[] {200, PAYOUT_AWAITING};
        case "POST /api/v1/payouts/po_1/authorize":
          return Transport.FailureKind.TIMEOUT;
        case "GET /api/v1/payouts/po_1":
          retrieves.incrementAndGet();
          return new Object[] {200, PAYOUT_PROCESSING};
        default:
          return new Object[] {404, "{}"};
      }
    })).build();
    assertEquals("PROCESSING", PayoutExample.run(c, "order-1", "123456").getStatus());
    assertEquals(1, retrieves.get());
  }

  @Test
  void trustVault() {
    PayPetalClient c = client(Map.of(
        "POST /api/v1/escrow/trustvault/agreement",
        ok("{\"paymentInfo\":{\"paymentUrl\":\"https://checkout.example/tv\"},"
            + "\"agreement\":{\"reference\":\"TV1\",\"milestones\":[{\"id\":\"ms_1\",\"amount\":8000}]}}"),
        "PUT /api/v1/escrow/trustvault/agreement/TV1/milestones/ms_1/release/auth", ok("{\"message\":\"sent\"}"),
        "PUT /api/v1/escrow/trustvault/agreement/TV1/milestones/ms_1/release",
        ok("{\"reference\":\"TV1\",\"releasedNow\":8000,\"remainingAmount\":12000}")));
    assertEquals(new BigDecimal("12000"), TrustVaultExample.run(c, "cust_1", "654321").getRemainingAmount());
  }

  static String sign(String body) throws Exception {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    StringBuilder hex = new StringBuilder();
    for (byte b : mac.doFinal(body.getBytes(StandardCharsets.UTF_8))) {
      hex.append(String.format("%02x", b));
    }
    return hex.toString();
  }

  @Test
  void webhookServer() throws Exception {
    String body = "{\"event\":\"payout.successful\",\"reference\":\"order-1\",\"status\":\"SUCCESSFUL\","
        + "\"amount\":15000}";
    WebhookServer s = new WebhookServer(List.of("sk_test_example_new_key", SECRET));
    byte[] raw = body.getBytes(StandardCharsets.UTF_8);
    assertEquals(200, s.receive(raw, sign(body)));
    assertEquals(200, s.receive(raw, sign(body)), "redelivery acknowledged");
    assertEquals(400, s.receive(raw, "0".repeat(64)));
    assertEquals(400, s.receive(raw, null));
  }

  @Test
  void springControllerWhenAvailable() throws Exception {
    Class<?> cls;
    try {
      cls = Class.forName("africa.paypetal.examples.spring.PayPetalWebhookController");
    } catch (ClassNotFoundException e) {
      return; // Java 11: the Spring examples are not compiled
    }
    PayPetalClient c = UnitTest.builder(new UnitTest.Scripted(a -> null)).webhookSecret(SECRET).build();
    Object controller = cls.getConstructor(PayPetalClient.class).newInstance(c);
    String body = "{\"event\":\"payout.failed\",\"reference\":\"order-1\",\"status\":\"FAILED\"}";
    java.lang.reflect.Method receive = cls.getMethod("receive", byte[].class, String.class);
    Object good = receive.invoke(controller, body.getBytes(StandardCharsets.UTF_8), sign(body));
    Object bad = receive.invoke(controller, body.getBytes(StandardCharsets.UTF_8), sign(body + " "));
    assertTrue(good.toString().contains("200"), good.toString());
    assertTrue(bad.toString().contains("400"), bad.toString());
  }
}
