package africa.paypetal.model;

import java.util.Map;
import java.util.Set;

/** The bank account a payout is sent to. */
public class PayoutDestination extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("accountName", "accountNumber", "bankCode", "bankName");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public PayoutDestination(Map<String, ?> data) {
    super(data);
  }

  /** The {@code bankCode} field. */
  public String getBankCode() {
    return getString("bankCode");
  }

  /** The {@code bankName} field. */
  public String getBankName() {
    return getString("bankName");
  }

  /** The {@code accountNumber} field. */
  public String getAccountNumber() {
    return getString("accountNumber");
  }

  /** The {@code accountName} field. */
  public String getAccountName() {
    return getString("accountName");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
