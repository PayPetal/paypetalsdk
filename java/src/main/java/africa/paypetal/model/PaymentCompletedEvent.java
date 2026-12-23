package africa.paypetal.model;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/** A PaymentCompletedEvent object. */
public class PaymentCompletedEvent extends WebhookPayload {
  private static final Set<String> FIELDS =
      Set.of("amount", "businessId", "createdAt", "currency", "description", "event", "fee", "merchantCharge", "metadata", "operationType", "payer", "paymentMethod", "redirectUrl", "reference", "status", "timestamp", "totalAmount", "transactionId");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public PaymentCompletedEvent(Map<String, ?> data) {
    super(data);
  }

  /** The {@code reference} field. */
  public String getReference() {
    return getString("reference");
  }

  /** The {@code transactionId} field. */
  public String getTransactionId() {
    return getString("transactionId");
  }

  /** The {@code currency} field. */
  public String getCurrency() {
    return getString("currency");
  }

  /** The {@code amount} field. */
  public BigDecimal getAmount() {
    return getDecimal("amount");
  }

  /** The {@code fee} field. */
  public BigDecimal getFee() {
    return getDecimal("fee");
  }

  /** The {@code merchantCharge} field. */
  public BigDecimal getMerchantCharge() {
    return getDecimal("merchantCharge");
  }

  /** The {@code totalAmount} field. */
  public BigDecimal getTotalAmount() {
    return getDecimal("totalAmount");
  }

  /** The {@code status} field. */
  public String getStatus() {
    return getString("status");
  }

  /** The {@code paymentMethod} field. */
  public String getPaymentMethod() {
    return getString("paymentMethod");
  }

  /** The {@code operationType} field. */
  public String getOperationType() {
    return getString("operationType");
  }

  /** The {@code description} field. */
  public String getDescription() {
    return getString("description");
  }

  /** The {@code payer} field. */
  public String getPayer() {
    return getString("payer");
  }

  /** The {@code redirectUrl} field. */
  public String getRedirectUrl() {
    return getString("redirectUrl");
  }

  /** The {@code metadata} field. */
  public Map<String, Object> getMetadata() {
    return getMap("metadata");
  }

  /** The {@code createdAt} field. */
  public String getCreatedAt() {
    return getString("createdAt");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
