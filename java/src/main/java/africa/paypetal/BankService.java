package africa.paypetal;

import africa.paypetal.model.Bank;
import africa.paypetal.model.BankAccountResolution;
import africa.paypetal.param.BankAccountParams;
import java.util.List;
import java.util.Map;

/** Banks: {@code client.banks()}. */
public final class BankService extends Service {
  BankService(Requester r) {
    super(r);
  }

  /** Supported banks and their codes. */
  public List<Bank> list() {
    return listWithResponse().getData();
  }

  /** {@link #list} with the HTTP response metadata. */
  public ApiResponse<List<Bank>> listWithResponse() {
    return call(RequestSpec.of("GET", "/api/v1/account/banks", RequestSpec.Policy.READ).build(), listOf(Bank::new));
  }

  /** Looks up the account name. Has no side effects, so it is retried like a read. */
  public BankAccountResolution resolveAccount(BankAccountParams params) {
    return resolveAccountWithResponse(params).getData();
  }

  /** {@link #resolveAccount} with the HTTP response metadata. */
  public ApiResponse<BankAccountResolution> resolveAccountWithResponse(BankAccountParams params) {
    Map<String, Object> body = body();
    body.put("accountNumber", Validate.accountNumber(params.getAccountNumber(), null));
    body.put("bankCode", Validate.bankCode(params.getBankCode(), null));
    return call(
        RequestSpec.of("POST", "/api/v1/account/bank/validate", RequestSpec.Policy.READ).body(body).build(),
        object(BankAccountResolution::new));
  }
}
