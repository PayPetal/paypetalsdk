package africa.paypetal;

import africa.paypetal.model.TrustVaultAgreement;
import africa.paypetal.model.TrustVaultAgreementCreated;
import africa.paypetal.model.TrustVaultRelease;
import africa.paypetal.model.TrustVaultReleaseCode;
import africa.paypetal.param.ListParams;
import africa.paypetal.param.TrustVaultCreateParams;
import java.util.Map;
import java.util.Set;

/** TrustVault escrow: {@code client.trustVault()}. */
public final class TrustVaultService extends Service {
  /** The release is being confirmed; funds may have moved. */
  static final Set<String> RELEASE_UNCONFIRMED =
      Set.of("the_release_is_being_confirmed_contact_support_if_it_doesn_t_reflect_shortly");

  TrustVaultService(Requester r) {
    super(r);
  }

  /**
   * Creates a TrustVault agreement. Safe to retry: the same {@code referenceId} returns the same
   * agreement.
   */
  public TrustVaultAgreementCreated create(TrustVaultCreateParams params) {
    return createWithResponse(params).getData();
  }

  /** {@link #create} with the HTTP response metadata. */
  public ApiResponse<TrustVaultAgreementCreated> createWithResponse(TrustVaultCreateParams params) {
    String ref =
        params.getReferenceId() == null
            ? Validate.generateReference()
            : Validate.required(params.getReferenceId(), "referenceId");
    Map<String, Object> body = body();
    body.put("referenceId", ref);
    body.put("customerId", Validate.required(params.getCustomerId(), "customerId", ref));
    body.put("currency", Validate.currency(params.getCurrency(), ref));
    body.put("amount", Validate.amount(params.getAmount(), "amount", ref));
    body.put("type", Validate.required(params.getType(), "type", ref));
    body.put("feePayer", Validate.required(params.getFeePayer(), "feePayer", ref));
    body.put("description", Validate.required(params.getDescription(), "description", ref));
    body.put("redirectUrl", Validate.url(params.getRedirectUrl(), "redirectUrl", ref));
    if (params.getMilestones() != null || params.getMilestoneType() != null) {
      Map<String, Object> m = body();
      m.put("milestoneType", Validate.required(params.getMilestoneType(), "milestone.milestoneType", ref));
      m.put("milestones", Validate.milestones(params.getMilestones(), "milestone.milestones", ref));
      body.put("milestone", m);
    }
    if (params.getMetadata() != null) {
      body.put("metadata", params.getMetadata());
    }
    return call(
        RequestSpec.of("POST", "/api/v1/escrow/trustvault/agreement", RequestSpec.Policy.IDEMPOTENT)
            .body(body)
            .reference(ref)
            .checkHint("trustVault().retrieve(referenceId)")
            .build(),
        objectWith(TrustVaultAgreementCreated::new, "referenceId", ref));
  }

  /** Retrieves an agreement by its {@code reference} or your {@code referenceId}. */
  public TrustVaultAgreement retrieve(String reference) {
    return retrieveWithResponse(reference).getData();
  }

  /** {@link #retrieve} with the HTTP response metadata. */
  public ApiResponse<TrustVaultAgreement> retrieveWithResponse(String reference) {
    return call(
        RequestSpec.of("GET", agreement(reference), RequestSpec.Policy.READ).build(),
        object(TrustVaultAgreement::new));
  }

  /** The first page of agreements. */
  public Page<TrustVaultAgreement> list() {
    return list(null);
  }

  /** A page of agreements. */
  public Page<TrustVaultAgreement> list(ListParams params) {
    return listWithResponse(params).getData();
  }

  /** {@link #list(ListParams)} with the HTTP response metadata of the first page. */
  public ApiResponse<Page<TrustVaultAgreement>> listWithResponse(ListParams params) {
    return list("/api/v1/escrow/trustvault/agreements", TrustVaultAgreement::new, params);
  }

  /** Sends the customer a code to approve releasing the whole agreement. Never retried automatically. */
  public TrustVaultReleaseCode requestReleaseCode(String reference) {
    return requestReleaseCodeWithResponse(reference).getData();
  }

  /** {@link #requestReleaseCode} with the HTTP response metadata. */
  public ApiResponse<TrustVaultReleaseCode> requestReleaseCodeWithResponse(String reference) {
    return call(
        RequestSpec.of("PUT", agreement(reference) + "/release/auth", RequestSpec.Policy.UNSAFE)
            .reference(reference)
            .checkHint("with the customer whether a code arrived")
            .build(),
        object(TrustVaultReleaseCode::new));
  }

  /** Releases the agreement with the customer's code. Never retried automatically. */
  public TrustVaultRelease release(String reference, String code) {
    return releaseWithResponse(reference, code).getData();
  }

  /** {@link #release} with the HTTP response metadata. */
  public ApiResponse<TrustVaultRelease> releaseWithResponse(String reference, String code) {
    String path = agreement(reference) + "/release";
    return releaseCall(path, reference, code);
  }

  /** Sends the customer a code to approve releasing one milestone. Never retried automatically. */
  public TrustVaultReleaseCode requestMilestoneReleaseCode(String reference, String milestoneId) {
    return requestMilestoneReleaseCodeWithResponse(reference, milestoneId).getData();
  }

  /** {@link #requestMilestoneReleaseCode} with the HTTP response metadata. */
  public ApiResponse<TrustVaultReleaseCode> requestMilestoneReleaseCodeWithResponse(
      String reference, String milestoneId) {
    String path = milestone(reference, milestoneId) + "/release/auth";
    return call(
        RequestSpec.of("PUT", path, RequestSpec.Policy.UNSAFE)
            .reference(reference)
            .checkHint("with the customer whether a code arrived")
            .build(),
        object(TrustVaultReleaseCode::new));
  }

  /** Releases one milestone with the customer's code. Never retried automatically. */
  public TrustVaultRelease releaseMilestone(String reference, String milestoneId, String code) {
    return releaseMilestoneWithResponse(reference, milestoneId, code).getData();
  }

  /** {@link #releaseMilestone} with the HTTP response metadata. */
  public ApiResponse<TrustVaultRelease> releaseMilestoneWithResponse(
      String reference, String milestoneId, String code) {
    String path = milestone(reference, milestoneId) + "/release";
    return releaseCall(path, reference, code);
  }

  private ApiResponse<TrustVaultRelease> releaseCall(String path, String reference, String code) {
    Map<String, Object> body = body();
    body.put("code", Validate.code(code));
    return call(
        RequestSpec.of("PUT", path, RequestSpec.Policy.UNSAFE)
            .body(body)
            .reference(reference)
            .outcomeUnknownCodes(RELEASE_UNCONFIRMED)
            .checkHint("trustVault().retrieve(reference)")
            .build(),
        object(TrustVaultRelease::new));
  }

  private static String agreement(String reference) {
    return "/api/v1/escrow/trustvault/agreement/" + Validate.path(reference, "reference");
  }

  private static String milestone(String reference, String milestoneId) {
    return agreement(reference) + "/milestones/" + Validate.path(milestoneId, "milestoneId");
  }
}
