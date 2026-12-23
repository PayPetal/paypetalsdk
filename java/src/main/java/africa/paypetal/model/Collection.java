package africa.paypetal.model;

import java.util.Map;
import java.util.Set;

/** A one-time virtual account from {@code collections().create}. */
public class Collection extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("account", "data", "reference");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public Collection(Map<String, ?> data) {
    super(data);
  }

  /** The {@code account} field. */
  public CollectionAccount getAccount() {
    return getObject("account", CollectionAccount::new);
  }

  /** The {@code data} field. */
  public CollectionDetails getData() {
    return getObject("data", CollectionDetails::new);
  }

  /** The reference used for this call. */
  public String getReference() {
    return getString("reference");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
