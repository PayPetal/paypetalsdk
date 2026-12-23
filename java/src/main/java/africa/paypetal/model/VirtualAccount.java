package africa.paypetal.model;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;

/** A one-time bank account the payer transfers to. */
public class VirtualAccount extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("accountName", "accountNumber", "amount", "bank", "currency", "description", "reference");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public VirtualAccount(Map<String, ?> data) {
    super(data);
  }

  /** The {@code reference} field. */
  public String getReference() {
    return getString("reference");
  }

  /** The {@code currency} field. */
  public String getCurrency() {
    return getString("currency");
  }

  /** The {@code amount} field. */
  public BigDecimal getAmount() {
    return getDecimal("amount");
  }

  /** The {@code description} field. */
  public String getDescription() {
    return getString("description");
  }

  /** The {@code accountName} field. */
  public String getAccountName() {
    return getString("accountName");
  }

  /** The {@code accountNumber} field. */
  public String getAccountNumber() {
    return getString("accountNumber");
  }

  /** The {@code bank} field. */
  public String getBank() {
    return getString("bank");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
