package africa.paypetal.examples.spring;

import africa.paypetal.PayPetalClient;
import africa.paypetal.Webhook;
import africa.paypetal.WebhookEvent;
import africa.paypetal.exception.SignatureVerificationException;
import africa.paypetal.model.PayoutEvent;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Receives PayPetal webhooks. Take the body as {@code byte[]}: a parsed or re-serialised body will not
 * verify.
 */
@RestController
public class PayPetalWebhookController {
  private final PayPetalClient client;

  public PayPetalWebhookController(PayPetalClient client) {
    this.client = client;
  }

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
    // Store event.dedupeKey() with a unique constraint and skip events you have already handled.
    if (event.getData() instanceof PayoutEvent) {
      PayoutEvent payout = (PayoutEvent) event.getData();
      // update your records from payout.getReference() and payout.getStatus()
      payout.getStatus();
    }
    return ResponseEntity.ok().build();
  }
}
