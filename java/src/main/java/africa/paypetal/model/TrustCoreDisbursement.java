package africa.paypetal.model;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/** A TrustCore agreement after {@code complete} or {@code refund}. */
public class TrustCoreDisbursement extends TrustCoreAgreement {
  private static final Set<String> FIELDS =
      Set.of("amount", "createdAt", "currency", "description", "feePayer", "merchantChargeAmount", "merchantChargeRefunded", "metadata", "milestones", "payerCustomer", "payoutAmount", "payoutStatus", "receiverCustomer", "redirectUrl", "reference", "refundAmount", "refundStatus", "status", "transactionId");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public TrustCoreDisbursement(Map<String, ?> data) {
    super(data);
  }

  /** The {@code payoutAmount} field. */
  public BigDecimal getPayoutAmount() {
    return getDecimal("payoutAmount");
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
