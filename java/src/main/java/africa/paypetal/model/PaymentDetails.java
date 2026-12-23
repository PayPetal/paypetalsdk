package africa.paypetal.model;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/** The transaction behind a payment link. */
public class PaymentDetails extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("amount", "businessId", "currency", "description", "fee", "metadata", "payer", "redirectUrl", "reference", "status", "totalAmount", "transactionId");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public PaymentDetails(Map<String, ?> data) {
    super(data);
  }

  /** The {@code businessId} field. */
  public String getBusinessId() {
    return getString("businessId");
  }

  /** The {@code transactionId} field. */
  public String getTransactionId() {
    return getString("transactionId");
  }

  /** The {@code reference} field. */
  public String getReference() {
    return getString("reference");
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

  /** The {@code totalAmount} field. */
  public BigDecimal getTotalAmount() {
    return getDecimal("totalAmount");
  }

  /** The {@code status} field. */
  public String getStatus() {
    return getString("status");
  }

  /** The {@code description} field. */
  public String getDescription() {
    return getString("description");
  }

  /** The {@code redirectUrl} field. */
  public String getRedirectUrl() {
    return getString("redirectUrl");
  }

  /** The {@code metadata} field. */
  public Map<String, Object> getMetadata() {
    return getMap("metadata");
  }

  /** The {@code payer} field. */
  public String getPayer() {
    return getString("payer");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
