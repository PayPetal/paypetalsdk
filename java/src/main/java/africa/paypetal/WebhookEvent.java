package africa.paypetal;

import africa.paypetal.model.WebhookPayload;

/**
 * A verified webhook.
 *
 * <p>{@link #getType()} is the event name, or {@code "unknown"} for events newer than this SDK (then
 * {@link #getEventName()} has the name). {@link #getData()} is the typed payload: test it with {@code
 * instanceof} ({@code PayoutEvent}, {@code PaymentCompletedEvent}, ...). Unknown events get a plain
 * {@link WebhookPayload}.
 */
public final class WebhookEvent {
  private final String type;
  private final String eventName;
  private final WebhookPayload data;

  WebhookEvent(String type, String eventName, WebhookPayload data) {
    this.type = type;
    this.eventName = eventName;
    this.data = data;
  }

  /** The event name, such as {@code payout.successful}, or {@code "unknown"}. */
  public String getType() {
    return type;
  }

  /** The event name as sent, even for unknown events. */
  public String getEventName() {
    return eventName;
  }

  /** The payload. */
  public WebhookPayload getData() {
    return data;
  }

  /** See {@link Webhook#dedupeKey(WebhookEvent)}. */
  public String dedupeKey() {
    return Webhook.dedupeKey(this);
  }

  @Override
  public String toString() {
    return "WebhookEvent(type=" + type + ", eventName=" + eventName + ", data=" + data + ")";
  }
}
