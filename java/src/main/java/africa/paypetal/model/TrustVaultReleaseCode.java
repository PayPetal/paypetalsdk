package africa.paypetal.model;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/** The result of requesting a TrustVault release code. */
public class TrustVaultReleaseCode extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("message", "milestoneId", "releaseAmount");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public TrustVaultReleaseCode(Map<String, ?> data) {
    super(data);
  }

  /** The {@code message} field. */
  public String getMessage() {
    return getString("message");
  }

  /** The {@code releaseAmount} field. */
  public BigDecimal getReleaseAmount() {
    return getDecimal("releaseAmount");
  }

  /** The {@code milestoneId} field. */
  public String getMilestoneId() {
    return getString("milestoneId");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
