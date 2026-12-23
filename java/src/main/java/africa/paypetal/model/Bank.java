package africa.paypetal.model;

import java.util.Map;
import java.util.Set;

/** A supported bank and its code. */
public class Bank extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("code", "logoUrl", "name");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public Bank(Map<String, ?> data) {
    super(data);
  }

  /** The {@code name} field. */
  public String getName() {
    return getString("name");
  }

  /** The {@code code} field. */
  public String getCode() {
    return getString("code");
  }

  /** The {@code logoUrl} field. */
  public String getLogoUrl() {
    return getString("logoUrl");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
