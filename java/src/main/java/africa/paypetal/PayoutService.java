package africa.paypetal;

import africa.paypetal.model.Payout;
import africa.paypetal.model.PayoutWallet;
import africa.paypetal.param.ListParams;
import africa.paypetal.param.PayoutCreateParams;
import java.util.Map;
import java.util.regex.Pattern;

/** Payouts to bank accounts: {@code client.payouts()}. */
public final class PayoutService extends Service {
  static final Pattern PAYOUT_REFERENCE = Pattern.compile("^[A-Za-z0-9_.-]{1,64}$");
  static final Pattern SOURCE_ID = Pattern.compile("^[A-Za-z0-9-]{1,64}$");

  PayoutService(Requester r) {
    super(r);
  }

  /**
   * Sends money to a bank account. Safe to retry: the same {@code reference} returns the original
   * payout and never pays twice, so the SDK retries timeouts and server errors with the reference it
   * pinned. If {@code getAuthorizationRequired()} is true, pass the 6-digit code sent to the business
   * owner to {@link #authorize}.
   */
  public Payout create(PayoutCreateParams params) {
    return createWithResponse(params).getData();
  }

  /** {@link #create} with the HTTP response metadata. */
  public ApiResponse<Payout> createWithResponse(PayoutCreateParams params) {
    String ref;
    if (params.getReference() == null) {
      ref = Validate.generateReference();
    } else {
      ref =
          Validate.pattern(
              Validate.required(params.getReference(), "reference"),
              PAYOUT_REFERENCE,
              "reference",
              "reference must be up to 64 characters: letters, digits, \"-\", \"_\" or \".\".",
              params.getReference());
    }
    Map<String, Object> body = body();
    body.put(
        "sourceId",
        Validate.pattern(
            Validate.required(params.getSourceId(), "sourceId", ref),
            SOURCE_ID,
            "sourceId",
            "sourceId must be your payout wallet id or a sub-wallet id.",
            ref));
    body.put("amount", Validate.amount(params.getAmount(), "amount", ref));
    body.put("bankCode", Validate.bankCode(params.getBankCode(), ref));
    body.put("accountNumber", Validate.accountNumber(params.getAccountNumber(), ref));
    body.put("reference", ref);
    String desc = params.getDescription();
    if (desc != null) {
      if (desc.codePointCount(0, desc.length()) > 100) {
        throw Validate.fail("description", "description must be at most 100 characters.", ref);
      }
      body.put("description", desc);
    }
    return call(
        RequestSpec.of("POST", "/api/v1/payouts", RequestSpec.Policy.IDEMPOTENT)
            .body(body)
            .reference(ref)
            .checkHint("payouts().list(), or retry payouts().create with the same reference")
            .build(),
        object(Payout::new));
  }

  /** Retrieves a payout. */
  public Payout retrieve(String id) {
    return retrieveWithResponse(id).getData();
  }

  /** {@link #retrieve} with the HTTP response metadata. */
  public ApiResponse<Payout> retrieveWithResponse(String id) {
    return call(
        RequestSpec.of("GET", "/api/v1/payouts/" + Validate.path(id, "id"), RequestSpec.Policy.READ).build(),
        object(Payout::new));
  }

  /** The first page of payouts. */
  public Page<Payout> list() {
    return list(null);
  }

  /** A page of payouts. */
  public Page<Payout> list(ListParams params) {
    return listWithResponse(params).getData();
  }

  /** {@link #list(ListParams)} with the HTTP response metadata of the first page. */
  public ApiResponse<Page<Payout>> listWithResponse(ListParams params) {
    return list("/api/v1/payouts", Payout::new, params);
  }

  /**
   * Authorizes a payout with the 6-digit code. Never retried automatically: on an outcome-unknown
   * error, call {@link #retrieve} to see whether it moved past {@code AWAITING_AUTHORIZATION}.
   */
  public Payout authorize(String id, String code) {
    return authorizeWithResponse(id, code).getData();
  }

  /** {@link #authorize} with the HTTP response metadata. */
  public ApiResponse<Payout> authorizeWithResponse(String id, String code) {
    String path = "/api/v1/payouts/" + Validate.path(id, "id") + "/authorize";
    Map<String, Object> body = body();
    body.put("code", Validate.code(code));
    return call(
        RequestSpec.of("POST", path, RequestSpec.Policy.UNSAFE)
            .body(body)
            .checkHint("payouts().retrieve(id)")
            .build(),
        object(Payout::new));
  }

  /** Sends a new authorization code. Never retried automatically. */
  public Payout resendCode(String id) {
    return resendCodeWithResponse(id).getData();
  }

  /** {@link #resendCode} with the HTTP response metadata. */
  public ApiResponse<Payout> resendCodeWithResponse(String id) {
    return call(
        RequestSpec.of("POST", "/api/v1/payouts/" + Validate.path(id, "id") + "/resend-code", RequestSpec.Policy.UNSAFE)
            .checkHint("payouts().retrieve(id)")
            .build(),
        object(Payout::new));
  }

  /** Your payout wallet. Its id is a valid {@code sourceId}. */
  public PayoutWallet getWallet() {
    return getWalletWithResponse().getData();
  }

  /** {@link #getWallet} with the HTTP response metadata. */
  public ApiResponse<PayoutWallet> getWalletWithResponse() {
    return call(
        RequestSpec.of("GET", "/api/v1/account/payout-wallet", RequestSpec.Policy.READ).build(),
        object(PayoutWallet::new));
  }
}
