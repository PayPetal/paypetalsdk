package africa.paypetal.model;

import java.util.Map;
import java.util.Set;

/** Where a collection is paid. */
public class CollectionAccount extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("account", "destination", "destinationAccountId");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public CollectionAccount(Map<String, ?> data) {
    super(data);
  }

  /** The {@code destinationAccountId} field. */
  public String getDestinationAccountId() {
    return getString("destinationAccountId");
  }

  /** The {@code destination} field. */
  public Boolean getDestination() {
    return getBoolean("destination");
  }

  /** The {@code account} field. */
  public VirtualAccount getAccount() {
    return getObject("account", VirtualAccount::new);
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
