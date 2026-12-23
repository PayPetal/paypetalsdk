package africa.paypetal;

import africa.paypetal.model.Collection;
import africa.paypetal.param.CollectionCreateParams;
import java.util.Map;

/** Bank-transfer collections: {@code client.collections()}. */
public final class CollectionService extends Service {
  CollectionService(Requester r) {
    super(r);
  }

  /** Opens a one-time virtual account for a bank transfer. Safe to retry while it is pending. */
  public Collection create(CollectionCreateParams params) {
    return createWithResponse(params).getData();
  }

  /** {@link #create} with the HTTP response metadata. */
  public ApiResponse<Collection> createWithResponse(CollectionCreateParams params) {
    String ref = PaymentService.checkoutReference(params.getReference());
    Map<String, Object> body = body();
    body.put("reference", ref);
    body.put("amount", Validate.amount(params.getAmount(), "amount", ref));
    body.put("currency", Validate.currency(params.getCurrency(), ref));
    body.put("description", Validate.required(params.getDescription(), "description", ref));
    if (params.getDestinationAccountId() != null) {
      body.put("destinationAccountId", params.getDestinationAccountId());
    }
    if (params.getMetadata() != null) {
      body.put("metadata", params.getMetadata());
    }
    return call(
        RequestSpec.of("POST", "/api/v1/collect/initiate", RequestSpec.Policy.IDEMPOTENT)
            .body(body)
            .reference(ref)
            .checkHint("transactions().retrieve(reference)")
            .build(),
        objectWith(Collection::new, "reference", ref));
  }
}
