package africa.paypetal.model;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A TrustCore escrow agreement. */
public class TrustCoreAgreement extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("amount", "createdAt", "currency", "description", "feePayer", "merchantChargeAmount", "metadata", "milestones", "payerCustomer", "payoutStatus", "receiverCustomer", "redirectUrl", "reference", "refundStatus", "status", "transactionId");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public TrustCoreAgreement(Map<String, ?> data) {
    super(data);
  }

  /** The {@code reference} field. */
  public String getReference() {
    return getString("reference");
  }

  /** The {@code transactionId} field. */
  public String getTransactionId() {
    return getString("transactionId");
  }

  /** The {@code currency} field. */
  public String getCurrency() {
    return getString("currency");
  }

  /** The {@code amount} field. */
  public BigDecimal getAmount() {
    return getDecimal("amount");
  }

  /** The {@code merchantChargeAmount} field. */
  public BigDecimal getMerchantChargeAmount() {
    return getDecimal("merchantChargeAmount");
  }

  /** The {@code description} field. */
  public String getDescription() {
    return getString("description");
  }

  /** The {@code payerCustomer} field. */
  public Customer getPayerCustomer() {
    return getObject("payerCustomer", Customer::new);
  }

  /** The {@code receiverCustomer} field. */
  public Customer getReceiverCustomer() {
    return getObject("receiverCustomer", Customer::new);
  }

  /** The {@code status} field. */
  public String getStatus() {
    return getString("status");
  }

  /** The {@code feePayer} field. */
  public String getFeePayer() {
    return getString("feePayer");
  }

  /** The {@code metadata} field. */
  public Map<String, Object> getMetadata() {
    return getMap("metadata");
  }

  /** The {@code redirectUrl} field. */
  public String getRedirectUrl() {
    return getString("redirectUrl");
  }

  /** The {@code payoutStatus} field. */
  public String getPayoutStatus() {
    return getString("payoutStatus");
  }

  /** The {@code refundStatus} field. */
  public String getRefundStatus() {
    return getString("refundStatus");
  }

  /** The {@code milestones} field. */
  public List<TrustCoreMilestone> getMilestones() {
    return getList("milestones", TrustCoreMilestone::new);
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
