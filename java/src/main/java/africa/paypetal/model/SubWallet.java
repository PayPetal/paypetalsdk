package africa.paypetal.model;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/** A sub-wallet of your business. */
public class SubWallet extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("accountBalance", "accountName", "accountNumber", "bankName", "currency", "id", "name", "recordId");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public SubWallet(Map<String, ?> data) {
    super(data);
  }

  /** The {@code id} field. */
  public String getId() {
    return getString("id");
  }

  /** The {@code recordId} field. */
  public String getRecordId() {
    return getString("recordId");
  }

  /** The {@code name} field. */
  public String getName() {
    return getString("name");
  }

  /** The {@code currency} field. */
  public String getCurrency() {
    return getString("currency");
  }

  /** The {@code accountBalance} field. */
  public BigDecimal getAccountBalance() {
    return getDecimal("accountBalance");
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
