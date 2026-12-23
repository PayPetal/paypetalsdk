package africa.paypetal.model;

import java.util.Map;
import java.util.Set;

/** The account name behind a bank account number. */
public class BankAccountResolution extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("accountName", "accountNumber", "bankCode", "bankLogo", "bankName");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public BankAccountResolution(Map<String, ?> data) {
    super(data);
  }

  /** The {@code accountName} field. */
  public String getAccountName() {
    return getString("accountName");
  }

  /** The {@code accountNumber} field. */
  public String getAccountNumber() {
    return getString("accountNumber");
  }

  /** The {@code bankCode} field. */
  public String getBankCode() {
    return getString("bankCode");
  }

  /** The {@code bankName} field. */
  public String getBankName() {
    return getString("bankName");
  }

  /** The {@code bankLogo} field. */
  public String getBankLogo() {
    return getString("bankLogo");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
