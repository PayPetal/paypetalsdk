package africa.paypetal.model;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/** A TrustCore milestone. */
public class TrustCoreMilestone extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("amount", "createdAt", "description", "id", "sequence", "status", "updatedAt");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public TrustCoreMilestone(Map<String, ?> data) {
    super(data);
  }

  /** The {@code id} field. */
  public String getId() {
    return getString("id");
  }

  /** The {@code description} field. */
  public String getDescription() {
    return getString("description");
  }

  /** The {@code amount} field. */
  public BigDecimal getAmount() {
    return getDecimal("amount");
  }

  /** The {@code sequence} field. */
  public Integer getSequence() {
    return getInteger("sequence");
  }

  /** The {@code status} field. */
  public String getStatus() {
    return getString("status");
  }

  /** The {@code createdAt} field. */
  public String getCreatedAt() {
    return getString("createdAt");
  }

  /** The {@code updatedAt} field. */
  public String getUpdatedAt() {
    return getString("updatedAt");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
