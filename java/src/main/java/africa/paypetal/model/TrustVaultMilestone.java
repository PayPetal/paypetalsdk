package africa.paypetal.model;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/** A TrustVault milestone. */
public class TrustVaultMilestone extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("amount", "createdAt", "description", "id", "milestoneType", "status", "updatedAt");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public TrustVaultMilestone(Map<String, ?> data) {
    super(data);
  }

  /** The {@code id} field. */
  public String getId() {
    return getString("id");
  }

  /** The {@code milestoneType} field. */
  public String getMilestoneType() {
    return getString("milestoneType");
  }

  /** The {@code description} field. */
  public String getDescription() {
    return getString("description");
  }

  /** The {@code amount} field. */
  public BigDecimal getAmount() {
    return getDecimal("amount");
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
