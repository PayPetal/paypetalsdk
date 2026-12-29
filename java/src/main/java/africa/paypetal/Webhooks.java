package africa.paypetal;

import java.time.Clock;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

/** Webhook helpers bound to a client's webhook secret: {@code client.webhooks()}. See {@link Webhook}. */
public final class Webhooks {
  private final Supplier<String> defaultSecret;

  Webhooks(Supplier<String> defaultSecret) {
    this.defaultSecret = defaultSecret;
  }

  private List<String> secrets() {
    String s = defaultSecret.get();
    return s == null ? Collections.emptyList() : Collections.singletonList(s);
  }

  /** Verifies with the client's webhook secret, then parses the event. */
  public WebhookEvent constructEvent(byte[] rawBody, String signature) {
    return Webhook.constructEvent(rawBody, signature, secrets(), null, null);
  }

  /** Verifies against any of {@code secrets} (for key rotation), then parses the event. */
  public WebhookEvent constructEvent(byte[] rawBody, String signature, List<String> secrets) {
    return Webhook.constructEvent(rawBody, signature, secrets, null, null);
  }

  /** See {@link Webhook#constructEvent(byte[], String, List, Duration, Clock)}. */
  public WebhookEvent constructEvent(
      byte[] rawBody, String signature, List<String> secrets, Duration tolerance, Clock clock) {
    return Webhook.constructEvent(rawBody, signature, secrets, tolerance, clock);
  }

  /** True if the signature matches under the client's webhook secret. */
  public boolean verifySignature(byte[] rawBody, String signature) {
    return Webhook.verifySignature(rawBody, signature, secrets());
  }

  /** See {@link Webhook#dedupeKey(WebhookEvent)}. */
  public String dedupeKey(WebhookEvent event) {
    return Webhook.dedupeKey(event);
  }

  @Override
  public String toString() {
    return "Webhooks()";
  }
}
