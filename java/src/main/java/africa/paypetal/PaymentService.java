package africa.paypetal;

import africa.paypetal.model.PaymentLink;
import africa.paypetal.param.PaymentCreateParams;
import java.util.Map;
import java.util.regex.Pattern;

/** Payment links: {@code client.payments()}. */
public final class PaymentService extends Service {
  static final Pattern CHECKOUT_REFERENCE = Pattern.compile("^[A-Za-z0-9_.-]{14,64}$");

  PaymentService(Requester r) {
    super(r);
  }

  static String checkoutReference(String given) {
    if (given == null) {
      return Validate.generateReference();
    }
    String ref = Validate.required(given, "reference");
    return Validate.pattern(
        ref,
        CHECKOUT_REFERENCE,
        "reference",
        "reference must be 14 to 64 characters: letters, digits, \"-\", \"_\" or \".\".",
        ref);
  }

  /**
   * Creates a payment link. Safe to retry: the same {@code reference} returns the same link, so the SDK
   * retries timeouts and server errors with the reference it pinned (generated if you omit it).
   */
  public PaymentLink create(PaymentCreateParams params) {
    return createWithResponse(params).getData();
  }

  /** {@link #create} with the HTTP response metadata. */
  public ApiResponse<PaymentLink> createWithResponse(PaymentCreateParams params) {
    String ref = checkoutReference(params.getReference());
    Map<String, Object> body = body();
    body.put("reference", ref);
    body.put("amount", Validate.amount(params.getAmount(), "amount", ref));
    body.put("currency", Validate.currency(params.getCurrency(), ref));
    body.put("description", Validate.required(params.getDescription(), "description", ref));
    body.put("redirectUrl", Validate.url(params.getRedirectUrl(), "redirectUrl", ref));
    if (params.getMetadata() != null) {
      body.put("metadata", params.getMetadata());
    }
    return call(
        RequestSpec.of("POST", "/api/v1/pay/initiate", RequestSpec.Policy.IDEMPOTENT)
            .body(body)
            .reference(ref)
            .checkHint("transactions().retrieve(reference)")
            .build(),
        objectWith(PaymentLink::new, "reference", ref));
  }
}
