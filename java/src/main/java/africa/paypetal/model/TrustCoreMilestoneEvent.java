package africa.paypetal.model;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/** {@code trustcore.milestone.released} and {@code trustcore.milestone.failed}. {@code milestone_id} is top-level. */
public class TrustCoreMilestoneEvent extends TrustCoreEvent {
  private static final Set<String> FIELDS =
      Set.of("agreementStatus", "amount", "businessId", "counterparty", "createdAt", "currency", "description", "event", "failureReason", "feePayer", "hasMilestones", "initiator", "merchantChargeAmount", "merchantChargeRefunded", "metadata", "milestoneAmount", "milestoneDescription", "milestoneId", "milestoneSequence", "milestones", "paymentType", "redirectUrl", "reference", "refundAmount", "status", "timestamp", "transactionId");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public TrustCoreMilestoneEvent(Map<String, ?> data) {
    super(data);
  }

  /** The {@code agreementStatus} field. */
  public String getAgreementStatus() {
    return getString("agreementStatus");
  }

  /** The {@code milestoneId} field. */
  public String getMilestoneId() {
    return getString("milestoneId");
  }

  /** The {@code milestoneDescription} field. */
  public String getMilestoneDescription() {
    return getString("milestoneDescription");
  }

  /** The {@code milestoneAmount} field. */
  public BigDecimal getMilestoneAmount() {
    return getDecimal("milestoneAmount");
  }

  /** The {@code milestoneSequence} field. */
  public Integer getMilestoneSequence() {
    return getInteger("milestoneSequence");
  }

  /** The {@code failureReason} field. */
  public String getFailureReason() {
    return getString("failureReason");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
