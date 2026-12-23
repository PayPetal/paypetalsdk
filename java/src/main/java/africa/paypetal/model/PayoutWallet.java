package africa.paypetal.model;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/** Your payout wallet. Its id is a valid payout {@code sourceId}. */
public class PayoutWallet extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("balance", "currency", "id");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public PayoutWallet(Map<String, ?> data) {
    super(data);
  }

  /** The {@code id} field. */
  public String getId() {
    return getString("id");
  }

  /** The {@code balance} field. */
  public BigDecimal getBalance() {
    return getDecimal("balance");
  }

  /** The {@code currency} field. */
  public String getCurrency() {
    return getString("currency");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
