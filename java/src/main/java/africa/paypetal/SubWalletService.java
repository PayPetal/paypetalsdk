package africa.paypetal;

import africa.paypetal.model.SubWallet;
import africa.paypetal.param.ListParams;
import africa.paypetal.param.SubWalletCreateParams;
import java.util.Map;

/** Sub-wallets: {@code client.subWallets()}. */
public final class SubWalletService extends Service {
  SubWalletService(Requester r) {
    super(r);
  }

  /**
   * Creates a sub-wallet. Not retried automatically: on an outcome-unknown error, call {@link
   * #retrieve(String)} with your reference before trying again.
   */
  public SubWallet create(SubWalletCreateParams params) {
    return createWithResponse(params).getData();
  }

  /** {@link #create} with the HTTP response metadata. */
  public ApiResponse<SubWallet> createWithResponse(SubWalletCreateParams params) {
    String ref = Validate.required(params.getReference(), "reference");
    Map<String, Object> body = body();
    body.put("name", Validate.required(params.getName(), "name", ref));
    body.put("currency", Validate.currency(params.getCurrency(), ref));
    body.put("reference", ref);
    return call(
        RequestSpec.of("POST", "/api/v1/account/subwallet/create", RequestSpec.Policy.UNSAFE)
            .body(body)
            .reference(ref)
            .checkHint("subWallets().retrieve(reference)")
            .build(),
        object(SubWallet::new));
  }

  /** Retrieves a sub-wallet by the reference you gave it (case-insensitive). */
  public SubWallet retrieve(String reference) {
    return retrieveWithResponse(reference).getData();
  }

  /** {@link #retrieve} with the HTTP response metadata. */
  public ApiResponse<SubWallet> retrieveWithResponse(String reference) {
    return call(
        RequestSpec.of("GET", "/api/v1/account/subwallet", RequestSpec.Policy.READ)
            .query("recordId", Validate.required(reference, "reference"))
            .build(),
        object(SubWallet::new));
  }

  /** The first page of sub-wallets. */
  public Page<SubWallet> list() {
    return list(null);
  }

  /** A page of sub-wallets. */
  public Page<SubWallet> list(ListParams params) {
    return listWithResponse(params).getData();
  }

  /** {@link #list(ListParams)} with the HTTP response metadata of the first page. */
  public ApiResponse<Page<SubWallet>> listWithResponse(ListParams params) {
    return list("/api/v1/account/subwallets", SubWallet::new, params);
  }
}
