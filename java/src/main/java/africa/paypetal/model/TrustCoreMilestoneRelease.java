package africa.paypetal.model;

import java.util.Map;
import java.util.Set;

/** The result of releasing a TrustCore milestone. */
public class TrustCoreMilestoneRelease extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("agreementCompleted", "milestone");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public TrustCoreMilestoneRelease(Map<String, ?> data) {
    super(data);
  }

  /** The {@code milestone} field. */
  public TrustCoreMilestone getMilestone() {
    return getObject("milestone", TrustCoreMilestone::new);
  }

  /** The {@code agreementCompleted} field. */
  public Boolean getAgreementCompleted() {
    return getBoolean("agreementCompleted");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
