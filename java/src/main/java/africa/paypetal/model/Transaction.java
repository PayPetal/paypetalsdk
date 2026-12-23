package africa.paypetal.model;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/** A payment or collection. */
public class Transaction extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("amount", "completed", "createdAt", "currency", "description", "fee", "metadata", "operationType", "otherFee", "payer", "paymentMethod", "paymentType", "reference", "status", "totalAmount", "transactionId");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public Transaction(Map<String, ?> data) {
    super(data);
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

  /** The {@code otherFee} field. */
  public BigDecimal getOtherFee() {
    return getDecimal("otherFee");
  }

  /** The {@code totalAmount} field. */
  public BigDecimal getTotalAmount() {
    return getDecimal("totalAmount");
  }

  /** The {@code status} field. */
  public String getStatus() {
    return getString("status");
  }

  /** The {@code completed} field. */
  public String getCompleted() {
    return getString("completed");
  }

  /** The {@code payer} field. */
  public String getPayer() {
    return getString("payer");
  }

  /** The {@code operationType} field. */
  public String getOperationType() {
    return getString("operationType");
  }

  /** The {@code paymentMethod} field. */
  public String getPaymentMethod() {
    return getString("paymentMethod");
  }

  /** The {@code paymentType} field. */
  public String getPaymentType() {
    return getString("paymentType");
  }

  /** The {@code description} field. */
  public String getDescription() {
    return getString("description");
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
