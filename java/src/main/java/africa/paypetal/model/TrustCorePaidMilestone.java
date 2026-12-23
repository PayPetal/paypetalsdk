package africa.paypetal.model;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/** A milestone in a {@code trustcore.payment.paid} webhook. */
public class TrustCorePaidMilestone extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("amount", "createdAt", "description", "milestoneId", "sequence", "status");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public TrustCorePaidMilestone(Map<String, ?> data) {
    super(data);
  }

  /** The {@code milestoneId} field. */
  public String getMilestoneId() {
    return getString("milestoneId");
  }

  /** The {@code sequence} field. */
  public Integer getSequence() {
    return getInteger("sequence");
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

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
