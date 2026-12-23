package africa.paypetal.model;

import java.util.Map;
import java.util.Set;

/** The payload of a webhook. Event-specific classes extend it; unknown events use it directly. */
public class WebhookPayload extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("businessId", "event", "timestamp");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public WebhookPayload(Map<String, ?> data) {
    super(data);
  }

  /** The {@code timestamp} field. */
  public String getTimestamp() {
    return getString("timestamp");
  }

  /** The {@code event} field. */
  public String getEvent() {
    return getString("event");
  }

  /** The {@code businessId} field. */
  public String getBusinessId() {
    return getString("businessId");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
