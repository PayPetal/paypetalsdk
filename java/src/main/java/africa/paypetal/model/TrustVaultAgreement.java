package africa.paypetal.model;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A TrustVault agreement. */
public class TrustVaultAgreement extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("amount", "assigned", "createdAt", "currency", "customer", "description", "fee", "feePayer", "idempotencyKey", "metadata", "milestones", "redirectUrl", "reference", "releasedAmount", "status", "type");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public TrustVaultAgreement(Map<String, ?> data) {
    super(data);
  }

  /** The {@code idempotencyKey} field. */
  public String getIdempotencyKey() {
    return getString("idempotencyKey");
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

  /** The {@code description} field. */
  public String getDescription() {
    return getString("description");
  }

  /** The {@code type} field. */
  public String getType() {
    return getString("type");
  }

  /** The {@code feePayer} field. */
  public String getFeePayer() {
    return getString("feePayer");
  }

  /** The {@code status} field. */
  public String getStatus() {
    return getString("status");
  }

  /** The {@code customer} field. */
  public Customer getCustomer() {
    return getObject("customer", Customer::new);
  }

  /** The {@code redirectUrl} field. */
  public String getRedirectUrl() {
    return getString("redirectUrl");
  }

  /** The {@code assigned} field. */
  public Boolean getAssigned() {
    return getBoolean("assigned");
  }

  /** The {@code milestones} field. */
  public List<TrustVaultMilestone> getMilestones() {
    return getList("milestones", TrustVaultMilestone::new);
  }

  /** The {@code metadata} field. */
  public Map<String, Object> getMetadata() {
    return getMap("metadata");
  }

  /** The {@code releasedAmount} field. */
  public BigDecimal getReleasedAmount() {
    return getDecimal("releasedAmount");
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
