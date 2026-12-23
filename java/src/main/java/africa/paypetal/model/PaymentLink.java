package africa.paypetal.model;

import java.util.Map;
import java.util.Set;

/** A checkout link from {@code payments().create}. */
public class PaymentLink extends PayPetalObject {
  private static final Set<String> FIELDS =
      Set.of("data", "paymentUrl", "reference");

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public PaymentLink(Map<String, ?> data) {
    super(data);
  }

  /** Send your customer here to pay. */
  public String getPaymentUrl() {
    return getString("paymentUrl");
  }

  /** The {@code data} field. */
  public PaymentDetails getData() {
    return getObject("data", PaymentDetails::new);
  }

  /** The reference used for this call (yours, or the one the SDK generated). */
  public String getReference() {
    return getString("reference");
  }

  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
