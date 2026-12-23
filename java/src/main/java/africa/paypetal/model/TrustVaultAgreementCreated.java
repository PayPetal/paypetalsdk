package africa.paypetal.model;

import java.util.Map;
import java.util.Set;

/** The result of {@code trustVault().create}. */
public class TrustVaultAgreementCreated extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("agreement", "paymentInfo", "referenceId");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public TrustVaultAgreementCreated(Map<String, ?> data) {
    super(data);
  }

  /** The {@code paymentInfo} field. */
  public TrustVaultPaymentInfo getPaymentInfo() {
    return getObject("paymentInfo", TrustVaultPaymentInfo::new);
  }

  /** The {@code agreement} field. */
  public TrustVaultAgreement getAgreement() {
    return getObject("agreement", TrustVaultAgreement::new);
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
