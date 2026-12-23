package africa.paypetal.model;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** {@code trustcore.payment.paid}, {@code trustcore.payment.completed} and {@code trustcore.payment.refund}. */
public class TrustCoreEvent extends WebhookPayload {
  private static final Set<String> FIELDS =
      Set.of("amount", "businessId", "counterparty", "createdAt", "currency", "description", "event", "feePayer", "hasMilestones", "initiator", "merchantChargeAmount", "merchantChargeRefunded", "metadata", "milestones", "paymentType", "redirectUrl", "reference", "refundAmount", "status", "timestamp", "transactionId");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public TrustCoreEvent(Map<String, ?> data) {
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

  /** The {@code status} field. */
  public String getStatus() {
    return getString("status");
  }

  /** The {@code paymentType} field. */
  public String getPaymentType() {
    return getString("paymentType");
  }

  /** The initiator when it is a customer; {@code null} when it is a sub-wallet id (see {@link #getInitiatorId()}). */
  public Customer getInitiator() {
    return getObject("initiator", Customer::new);
  }

  /** The initiator's id when the API sent it as a plain string (a sub-wallet), else {@code null}. */
  public String getInitiatorId() {
    return getString("initiator");
  }

  /** The {@code counterparty} field. */
  public Customer getCounterparty() {
    return getObject("counterparty", Customer::new);
  }

  /** The {@code metadata} field. */
  public Map<String, Object> getMetadata() {
    return getMap("metadata");
  }

  /** The {@code description} field. */
  public String getDescription() {
    return getString("description");
  }

  /** The {@code merchantChargeAmount} field. */
  public BigDecimal getMerchantChargeAmount() {
    return getDecimal("merchantChargeAmount");
  }

  /** The {@code feePayer} field. */
  public String getFeePayer() {
    return getString("feePayer");
  }

  /** The {@code redirectUrl} field. */
  public String getRedirectUrl() {
    return getString("redirectUrl");
  }

  /** The {@code createdAt} field. */
  public String getCreatedAt() {
    return getString("createdAt");
  }

  /** The {@code hasMilestones} field. */
  public Boolean getHasMilestones() {
    return getBoolean("hasMilestones");
  }

  /** The {@code milestones} field. */
  public List<TrustCorePaidMilestone> getMilestones() {
    return getList("milestones", TrustCorePaidMilestone::new);
  }

  /** The {@code refundAmount} field. */
  public BigDecimal getRefundAmount() {
    return getDecimal("refundAmount");
  }

  /** The {@code merchantChargeRefunded} field. */
  public BigDecimal getMerchantChargeRefunded() {
    return getDecimal("merchantChargeRefunded");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
