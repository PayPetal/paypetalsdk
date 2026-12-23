package africa.paypetal.model;

import java.util.Map;
import java.util.Set;

/** A customer's payout bank account. */
public class PayoutAccount extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("accountName", "accountNumber", "bankCode", "bankName", "createdAt", "customer", "updatedAt");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public PayoutAccount(Map<String, ?> data) {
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

  /** The {@code bankName} field. */
  public String getBankName() {
    return getString("bankName");
  }

  /** The {@code bankCode} field. */
  public String getBankCode() {
    return getString("bankCode");
  }

  /** The {@code customer} field. */
  public Customer getCustomer() {
    return getObject("customer", Customer::new);
  }

  /** The {@code createdAt} field. */
  public String getCreatedAt() {
    return getString("createdAt");
  }

  /** The {@code updatedAt} field. */
  public String getUpdatedAt() {
    return getString("updatedAt");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
