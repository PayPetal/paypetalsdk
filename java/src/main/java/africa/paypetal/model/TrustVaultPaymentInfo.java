package africa.paypetal.model;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/** How the customer funds a TrustVault agreement. */
public class TrustVaultPaymentInfo extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("amount", "currency", "fee", "paymentUrl", "totalAmount");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public TrustVaultPaymentInfo(Map<String, ?> data) {
    super(data);
  }

  /** The {@code paymentUrl} field. */
  public String getPaymentUrl() {
    return getString("paymentUrl");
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

  /** The {@code totalAmount} field. */
  public BigDecimal getTotalAmount() {
    return getDecimal("totalAmount");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
