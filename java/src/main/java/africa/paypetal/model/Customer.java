package africa.paypetal.model;

import java.util.Map;
import java.util.Set;

/** A customer of your business. */
public class Customer extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("createdAt", "customerId", "email", "fullname", "phoneNumber");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public Customer(Map<String, ?> data) {
    super(data);
  }

  /** The {@code customerId} field. */
  public String getCustomerId() {
    return getString("customerId");
  }

  /** The {@code fullname} field. */
  public String getFullname() {
    return getString("fullname");
  }

  /** The {@code email} field. */
  public String getEmail() {
    return getString("email");
  }

  /** The {@code phoneNumber} field. */
  public String getPhoneNumber() {
    return getString("phoneNumber");
  }

  /** The {@code createdAt} field. */
  public String getCreatedAt() {
    return getString("createdAt");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
