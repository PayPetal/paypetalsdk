package africa.paypetal.model;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The result of a TrustVault release. */
public class TrustVaultRelease extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("amount", "idempotencyKey", "milestoneId", "milestones", "reference", "releasedAmount", "releasedNow", "remainingAmount", "status");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public TrustVaultRelease(Map<String, ?> data) {
    super(data);
  }

  /** The {@code reference} field. */
  public String getReference() {
    return getString("reference");
  }

  /** The {@code idempotencyKey} field. */
  public String getIdempotencyKey() {
    return getString("idempotencyKey");
  }

  /** The {@code status} field. */
  public String getStatus() {
    return getString("status");
  }

  /** The {@code amount} field. */
  public BigDecimal getAmount() {
    return getDecimal("amount");
  }

  /** The {@code releasedNow} field. */
  public BigDecimal getReleasedNow() {
    return getDecimal("releasedNow");
  }

  /** The {@code releasedAmount} field. */
  public BigDecimal getReleasedAmount() {
    return getDecimal("releasedAmount");
  }

  /** The {@code remainingAmount} field. */
  public BigDecimal getRemainingAmount() {
    return getDecimal("remainingAmount");
  }

  /** The {@code milestoneId} field. */
  public String getMilestoneId() {
    return getString("milestoneId");
  }

  /** The {@code milestones} field. */
  public List<TrustVaultMilestone> getMilestones() {
    return getList("milestones", TrustVaultMilestone::new);
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
