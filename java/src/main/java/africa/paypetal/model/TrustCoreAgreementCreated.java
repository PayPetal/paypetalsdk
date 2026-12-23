package africa.paypetal.model;

import java.util.Map;
import java.util.Set;

/** The result of {@code trustCore().create}. */
public class TrustCoreAgreementCreated extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("data", "paymentUrl", "referenceId");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public TrustCoreAgreementCreated(Map<String, ?> data) {
    super(data);
  }

  /** Checkout link for a customer-funded agreement; {@code None} when funded from a sub-wallet. */
  public String getPaymentUrl() {
    return getString("paymentUrl");
  }

  /** The {@code data} field. */
  public Transaction getData() {
    return getObject("data", Transaction::new);
  }

  /** The reference used for this call. */
  public String getReferenceId() {
    return getString("referenceId");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
