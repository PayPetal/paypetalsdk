package africa.paypetal.model;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** {@code trustvault.milestone.released} (with {@code milestone}) and {@code trustvault.payment.completed} (with
 * {@code milestones}). */
public class TrustVaultEvent extends WebhookPayload {
  private static final Set<String> FIELDS =
      Set.of("agreementStatus", "amount", "businessId", "currency", "customerId", "description", "event", "idempotencyKey", "metadata", "milestone", "milestones", "reference", "releasedAmount", "releasedAt", "releasedNow", "remainingAmount", "timestamp", "type");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public TrustVaultEvent(Map<String, ?> data) {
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

  /** The {@code type} field. */
  public String getType() {
    return getString("type");
  }

  /** The {@code currency} field. */
  public String getCurrency() {
    return getString("currency");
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

  /** The {@code agreementStatus} field. */
  public String getAgreementStatus() {
    return getString("agreementStatus");
  }

  /** The {@code description} field. */
  public String getDescription() {
    return getString("description");
  }

  /** The {@code customerId} field. */
  public String getCustomerId() {
    return getString("customerId");
  }

  /** The {@code metadata} field. */
  public Map<String, Object> getMetadata() {
    return getMap("metadata");
  }

  /** The {@code releasedAt} field. */
  public String getReleasedAt() {
    return getString("releasedAt");
  }

  /** The {@code milestone} field. */
  public TrustVaultMilestoneSummary getMilestone() {
    return getObject("milestone", TrustVaultMilestoneSummary::new);
  }

  /** The {@code milestones} field. */
  public List<TrustVaultMilestoneSummary> getMilestones() {
    return getList("milestones", TrustVaultMilestoneSummary::new);
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
