package africa.paypetal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import africa.paypetal.exception.NotFoundException;
import africa.paypetal.model.PaymentLink;
import africa.paypetal.param.ListParams;
import africa.paypetal.param.PaymentCreateParams;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/**
 * Calls the real SANDBOX. Runs only with {@code ./mvnw test -Plive} and both
 * PAYPETAL_SANDBOX_APP_ID and PAYPETAL_SANDBOX_SECRET_KEY set; never touches production.
 */
@Tag("live")
class LiveSandboxTest {
  PayPetalClient client;

  @BeforeEach
  void setUp() {
    String appId = System.getenv("PAYPETAL_SANDBOX_APP_ID");
    String secret = System.getenv("PAYPETAL_SANDBOX_SECRET_KEY");
    assumeTrue(appId != null && !appId.isEmpty() && secret != null && !secret.isEmpty(),
        "sandbox credentials not set");
    client = PayPetalClient.builder()
        .environment(Environment.SANDBOX)
        .appId(appId)
        .secretKey(secret)
        .env(k -> null)
        .build();
    assertEquals("https://sandbox.paypetalhq.xyz", client.getBaseUrl());
  }

  @Test
  void loginAndReadPayoutWallet() {
    assertNotNull(client.payouts().getWallet().getId());
  }

  @Test
  void listCustomers() {
    assertNotNull(client.customers().list(ListParams.builder().size(5).build()).getData());
  }

  @Test
  void createPaymentLinkIsIdempotent() {
    String ref = Validate.generateReference();
    PaymentCreateParams p = PaymentCreateParams.builder()
        .amount("100.00").description("SDK live test").redirectUrl("https://example.com/return")
        .reference(ref).build();
    PaymentLink a = client.payments().create(p);
    PaymentLink b = client.payments().create(p);
    assertEquals(a.getPaymentUrl(), b.getPaymentUrl());
    assertEquals(ref, client.transactions().retrieve(ref).getReference());
  }

  @Test
  void unknownPayoutIsNotFound() {
    Executable call = () -> client.payouts().retrieve("po_does_not_exist_sdk_test");
    org.junit.jupiter.api.Assertions.assertThrows(NotFoundException.class, call);
  }
}
