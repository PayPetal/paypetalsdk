package africa.paypetal.model;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/** A payout to a bank account. {@code status} is AWAITING_AUTHORIZATION, PROCESSING, SUCCESSFUL, FAILED or EXPIRED. */
public class Payout extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("amount", "authorizationCodeExpiresAt", "authorizationRequired", "authorizedAt", "completedAt", "createdAt", "currency", "description", "destination", "failureCode", "failureReason", "fee", "id", "reference", "refunded", "sourceId", "sourceType", "stampDuty", "status", "totalDebit");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public Payout(Map<String, ?> data) {
    super(data);
  }

  /** The {@code id} field. */
  public String getId() {
    return getString("id");
  }

  /** The {@code reference} field. */
  public String getReference() {
    return getString("reference");
  }

  /** AWAITING_AUTHORIZATION, PROCESSING, SUCCESSFUL, FAILED or EXPIRED. */
  public String getStatus() {
    return getString("status");
  }

  /** The {@code sourceType} field. */
  public String getSourceType() {
    return getString("sourceType");
  }

  /** The {@code sourceId} field. */
  public String getSourceId() {
    return getString("sourceId");
  }

  /** The {@code amount} field. */
  public BigDecimal getAmount() {
    return getDecimal("amount");
  }

  /** The {@code fee} field. */
  public BigDecimal getFee() {
    return getDecimal("fee");
  }

  /** The {@code stampDuty} field. */
  public BigDecimal getStampDuty() {
    return getDecimal("stampDuty");
  }

  /** The {@code totalDebit} field. */
  public BigDecimal getTotalDebit() {
    return getDecimal("totalDebit");
  }

  /** The {@code currency} field. */
  public String getCurrency() {
    return getString("currency");
  }

  /** The {@code destination} field. */
  public PayoutDestination getDestination() {
    return getObject("destination", PayoutDestination::new);
  }

  /** The {@code description} field. */
  public String getDescription() {
    return getString("description");
  }

  /** The {@code authorizationRequired} field. */
  public Boolean getAuthorizationRequired() {
    return getBoolean("authorizationRequired");
  }

  /** The {@code authorizationCodeExpiresAt} field. */
  public String getAuthorizationCodeExpiresAt() {
    return getString("authorizationCodeExpiresAt");
  }

  /** The {@code refunded} field. */
  public Boolean getRefunded() {
    return getBoolean("refunded");
  }

  /** The {@code failureCode} field. */
  public String getFailureCode() {
    return getString("failureCode");
  }

  /** The {@code failureReason} field. */
  public String getFailureReason() {
    return getString("failureReason");
  }

  /** The {@code createdAt} field. */
  public String getCreatedAt() {
    return getString("createdAt");
  }

  /** The {@code authorizedAt} field. */
  public String getAuthorizedAt() {
    return getString("authorizedAt");
  }

  /** The {@code completedAt} field. */
  public String getCompletedAt() {
    return getString("completedAt");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
