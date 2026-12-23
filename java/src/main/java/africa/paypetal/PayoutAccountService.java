package africa.paypetal;

import africa.paypetal.model.PayoutAccount;
import africa.paypetal.param.BankAccountParams;
import africa.paypetal.param.ListParams;
import java.util.Map;

/** Customers' payout bank accounts: {@code client.payoutAccounts()}. */
public final class PayoutAccountService extends Service {
  PayoutAccountService(Requester r) {
    super(r);
  }

  /** The first page of payout accounts. */
  public Page<PayoutAccount> list() {
    return list(null);
  }

  /** A page of payout accounts. */
  public Page<PayoutAccount> list(ListParams params) {
    return listWithResponse(params).getData();
  }

  /** {@link #list(ListParams)} with the HTTP response metadata of the first page. */
  public ApiResponse<Page<PayoutAccount>> listWithResponse(ListParams params) {
    return list("/api/v1/escrow/payout-accounts", PayoutAccount::new, params);
  }

  /** Adds a customer's payout bank account. Not retried automatically. */
  public PayoutAccount add(String customerId, BankAccountParams params) {
    return addWithResponse(customerId, params).getData();
  }

  /** {@link #add} with the HTTP response metadata. */
  public ApiResponse<PayoutAccount> addWithResponse(String customerId, BankAccountParams params) {
    return write("POST", customerId, params);
  }

  /** Replaces a customer's payout bank account. Not retried automatically. */
  public PayoutAccount update(String customerId, BankAccountParams params) {
    return updateWithResponse(customerId, params).getData();
  }

  /** {@link #update} with the HTTP response metadata. */
  public ApiResponse<PayoutAccount> updateWithResponse(String customerId, BankAccountParams params) {
    return write("PUT", customerId, params);
  }

  private ApiResponse<PayoutAccount> write(String method, String customerId, BankAccountParams params) {
    String path = "/api/v1/escrow/payout-accounts/" + Validate.path(customerId, "customerId");
    Map<String, Object> body = body();
    body.put("accountNumber", Validate.accountNumber(params.getAccountNumber(), null));
    body.put("bankCode", Validate.bankCode(params.getBankCode(), null));
    return call(
        RequestSpec.of(method, path, RequestSpec.Policy.UNSAFE)
            .body(body)
            .checkHint("payoutAccounts().list()")
            .build(),
        object(PayoutAccount::new));
  }

  /** Removes a customer's payout bank account. Returns PayPetal's confirmation message. */
  public String remove(String customerId) {
    return removeWithResponse(customerId).getData();
  }

  /** {@link #remove} with the HTTP response metadata. */
  public ApiResponse<String> removeWithResponse(String customerId) {
    return call(
        RequestSpec.of(
                "DELETE",
                "/api/v1/escrow/payout-accounts/" + Validate.path(customerId, "customerId"),
                RequestSpec.Policy.UNSAFE)
            .checkHint("payoutAccounts().list()")
            .build(),
        string());
  }
}
