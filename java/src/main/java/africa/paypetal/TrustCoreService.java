package africa.paypetal;

import africa.paypetal.model.TrustCoreAgreement;
import africa.paypetal.model.TrustCoreAgreementCreated;
import africa.paypetal.model.TrustCoreDisbursement;
import africa.paypetal.model.TrustCoreMilestone;
import africa.paypetal.model.TrustCoreMilestoneRelease;
import africa.paypetal.param.ListParams;
import africa.paypetal.param.TrustCoreCreateParams;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** TrustCore escrow: {@code client.trustCore()}. */
public final class TrustCoreService extends Service {
  /**
   * Customer ids are "cust_" + 14 lowercase letters or digits. Any other initiator is a sub-wallet,
   * which is debited at creation and must not be retried automatically.
   */
  static final Pattern CUSTOMER_ID = Pattern.compile("^cust_[a-z0-9]{14}$");

  /** The server could not confirm a wallet credit; the milestone may have been paid. */
  static final Set<String> RELEASE_UNCONFIRMED = Set.of("wallet_credit_failed");

  TrustCoreService(Requester r) {
    super(r);
  }

  /**
   * Creates a TrustCore escrow agreement.
   *
   * <ul>
   *   <li>Customer initiator ({@code cust_...}): returns a payment URL; safe to retry, so the SDK
   *       retries with the pinned {@code referenceId}.
   *   <li>Sub-wallet initiator: the sub-wallet is debited immediately. A lost response is <b>not</b>
   *       retried (a retry could debit twice); you get an outcome-unknown error and should call {@link
   *       #retrieve} first.
   * </ul>
   */
  public TrustCoreAgreementCreated create(TrustCoreCreateParams params) {
    return createWithResponse(params).getData();
  }

  /** {@link #create} with the HTTP response metadata. */
  public ApiResponse<TrustCoreAgreementCreated> createWithResponse(TrustCoreCreateParams params) {
    String ref =
        params.getReferenceId() == null
            ? Validate.generateReference()
            : Validate.required(params.getReferenceId(), "referenceId");
    String init = Validate.required(params.getInitiator(), "initiator", ref);
    Map<String, Object> body = body();
    body.put("referenceId", ref);
    body.put("initiator", init);
    body.put("counterparty", Validate.required(params.getCounterparty(), "counterparty", ref));
    body.put("currency", Validate.currency(params.getCurrency(), ref));
    body.put("amount", Validate.amount(params.getAmount(), "amount", ref));
    body.put("description", Validate.required(params.getDescription(), "description", ref));
    body.put("redirectUrl", Validate.url(params.getRedirectUrl(), "redirectUrl", ref));
    Object charge = params.getMerchantCharge();
    if (charge != null) {
      boolean zero =
          "0".equals(charge) || (charge instanceof BigDecimal && ((BigDecimal) charge).signum() == 0);
      body.put("merchantCharge", zero ? "0" : Validate.amount(charge, "merchantCharge", ref));
    }
    if (params.getMilestones() != null) {
      Map<String, Object> m = body();
      m.put("milestones", Validate.milestones(params.getMilestones(), "milestone.milestones", ref));
      body.put("milestone", m);
    }
    if (params.getMetadata() != null) {
      body.put("metadata", params.getMetadata());
    }
    RequestSpec.Policy policy =
        CUSTOMER_ID.matcher(init).matches() ? RequestSpec.Policy.IDEMPOTENT : RequestSpec.Policy.UNSAFE;
    return call(
        RequestSpec.of("POST", "/api/v1/escrow/trustcores", policy)
            .body(body)
            .reference(ref)
            .checkHint("trustCore().retrieve(referenceId) and your sub-wallet balance")
            .build(),
        objectWith(TrustCoreAgreementCreated::new, "referenceId", ref));
  }

  /** Retrieves an agreement. */
  public TrustCoreAgreement retrieve(String reference) {
    return retrieveWithResponse(reference).getData();
  }

  /** {@link #retrieve} with the HTTP response metadata. */
  public ApiResponse<TrustCoreAgreement> retrieveWithResponse(String reference) {
    return call(
        RequestSpec.of("GET", agreement(reference), RequestSpec.Policy.READ).build(),
        object(TrustCoreAgreement::new));
  }

  /** The first page of all your TrustCore agreements. */
  public Page<TrustCoreAgreement> list() {
    return list(null);
  }

  /** A page of all your TrustCore agreements. */
  public Page<TrustCoreAgreement> list(ListParams params) {
    return listWithResponse(params).getData();
  }

  /** {@link #list(ListParams)} with the HTTP response metadata of the first page. */
  public ApiResponse<Page<TrustCoreAgreement>> listWithResponse(ListParams params) {
    return list("/api/v1/escrow/trustcores/all", TrustCoreAgreement::new, params);
  }

  /** The first page of one customer's TrustCore agreements. */
  public Page<TrustCoreAgreement> listForCustomer(String customerId) {
    return listForCustomer(customerId, null);
  }

  /** A page of one customer's TrustCore agreements. */
  public Page<TrustCoreAgreement> listForCustomer(String customerId, ListParams params) {
    return listForCustomerWithResponse(customerId, params).getData();
  }

  /** {@link #listForCustomer(String, ListParams)} with the HTTP response metadata. */
  public ApiResponse<Page<TrustCoreAgreement>> listForCustomerWithResponse(
      String customerId, ListParams params) {
    Map<String, Object> extra = body();
    extra.put("customerId", Validate.required(customerId, "customerId"));
    return list("/api/v1/escrow/trustcores", TrustCoreAgreement::new, params, extra);
  }

  /**
   * Pays the escrowed funds to the counterparty. Never retried automatically: on an outcome-unknown
   * error, check {@code getPayoutStatus()} with {@link #retrieve}.
   */
  public TrustCoreDisbursement complete(String reference) {
    return completeWithResponse(reference).getData();
  }

  /** {@link #complete} with the HTTP response metadata. */
  public ApiResponse<TrustCoreDisbursement> completeWithResponse(String reference) {
    return disburse(reference, "complete", "trustCore().retrieve(reference) (payoutStatus)");
  }

  /**
   * Refunds the escrowed funds to the initiator. Never retried automatically: on an outcome-unknown
   * error, check {@code getRefundStatus()} with {@link #retrieve}.
   */
  public TrustCoreDisbursement refund(String reference) {
    return refundWithResponse(reference).getData();
  }

  /** {@link #refund} with the HTTP response metadata. */
  public ApiResponse<TrustCoreDisbursement> refundWithResponse(String reference) {
    return disburse(reference, "refund", "trustCore().retrieve(reference) (refundStatus)");
  }

  private ApiResponse<TrustCoreDisbursement> disburse(String reference, String action, String hint) {
    return call(
        RequestSpec.of("PUT", agreement(reference) + "/" + action, RequestSpec.Policy.UNSAFE)
            .reference(reference)
            .outcomeUnknownOn5xx()
            .checkHint(hint)
            .build(),
        object(TrustCoreDisbursement::new));
  }

  /** The milestones of an agreement. */
  public List<TrustCoreMilestone> listMilestones(String reference) {
    return listMilestonesWithResponse(reference).getData();
  }

  /** {@link #listMilestones} with the HTTP response metadata. */
  public ApiResponse<List<TrustCoreMilestone>> listMilestonesWithResponse(String reference) {
    return call(
        RequestSpec.of("GET", agreement(reference) + "/milestones", RequestSpec.Policy.READ).build(),
        listOf(TrustCoreMilestone::new));
  }

  /**
   * Releases one milestone. Never retried automatically. On an outcome-unknown error, do not release
   * again until you have confirmed the payment did not land: a {@code PENDING} milestone does not prove
   * it was not paid.
   */
  public TrustCoreMilestoneRelease releaseMilestone(String reference, String milestoneId) {
    return releaseMilestoneWithResponse(reference, milestoneId).getData();
  }

  /** {@link #releaseMilestone} with the HTTP response metadata. */
  public ApiResponse<TrustCoreMilestoneRelease> releaseMilestoneWithResponse(
      String reference, String milestoneId) {
    String path =
        agreement(reference) + "/milestones/" + Validate.path(milestoneId, "milestoneId") + "/release";
    return call(
        RequestSpec.of("PUT", path, RequestSpec.Policy.UNSAFE)
            .reference(reference)
            .outcomeUnknownCodes(RELEASE_UNCONFIRMED)
            .checkHint(
                "trustCore().listMilestones(reference) and the receiver's account "
                    + "(a PENDING milestone does not prove it was not paid)")
            .build(),
        object(TrustCoreMilestoneRelease::new));
  }

  private static String agreement(String reference) {
    return "/api/v1/escrow/trustcore/" + Validate.path(reference, "reference");
  }
}
