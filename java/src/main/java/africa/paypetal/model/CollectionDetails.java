package africa.paypetal.model;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/** The transaction behind a collection. */
public class CollectionDetails extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("amount", "currency", "description", "fee", "metadata", "reference", "status", "totalAmount", "transactionId");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public CollectionDetails(Map<String, ?> data) {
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

  /** The {@code metadata} field. */
  public Map<String, Object> getMetadata() {
    return getMap("metadata");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
