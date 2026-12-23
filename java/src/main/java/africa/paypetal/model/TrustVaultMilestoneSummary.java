package africa.paypetal.model;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/** A TrustVaultMilestoneSummary object. */
public class TrustVaultMilestoneSummary extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("amount", "description", "milestoneId", "milestoneType", "status", "value");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public TrustVaultMilestoneSummary(Map<String, ?> data) {
    super(data);
  }

  /** The {@code milestoneId} field. */
  public String getMilestoneId() {
    return getString("milestoneId");
  }

  /** The {@code description} field. */
  public String getDescription() {
    return getString("description");
  }

  /** The {@code milestoneType} field. */
  public String getMilestoneType() {
    return getString("milestoneType");
  }

  /** The {@code value} field. */
  public BigDecimal getValue() {
    return getDecimal("value");
  }

  /** The {@code amount} field. */
  public BigDecimal getAmount() {
    return getDecimal("amount");
  }

  /** The {@code status} field. */
  public String getStatus() {
    return getString("status");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
