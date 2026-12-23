package paypetal

import (
	"context"
	"iter"
	"regexp"
)

// customerIDPattern: customer ids are "cust_" + 14 lowercase letters or digits. Any other initiator is
// a sub-wallet, which is debited at creation and must not be retried automatically.
var customerIDPattern = regexp.MustCompile(`^cust_[a-z0-9]{14}$`)

// trustCoreReleaseUnconfirmed: the server could not confirm a wallet credit; the milestone may have been paid.
var trustCoreReleaseUnconfirmed = []string{"wallet_credit_failed"}

// trustVaultReleaseUnconfirmed: the release is being confirmed; funds may have moved.
var trustVaultReleaseUnconfirmed = []string{"the_release_is_being_confirmed_contact_support_if_it_doesn_t_reflect_shortly"}

func referenceID(given string) string {
	if given == "" {
		return generateReference()
	}
	return given
}

// TrustCoreService manages TrustCore escrow: client.TrustCore.
type TrustCoreService struct{ service }

// Create creates a TrustCore escrow agreement.
//
//   - Customer initiator (cust_...): returns a payment URL. It is safe to retry, so the SDK retries
//     with the pinned ReferenceID.
//   - Sub-wallet initiator: the sub-wallet is debited immediately. A lost response is not retried (a
//     retry could debit twice); you get an outcome-unknown error and should call Retrieve first.
func (s *TrustCoreService) Create(ctx context.Context, params *TrustCoreCreateParams,
	opts ...CallOption) (*TrustCoreAgreementCreated, error) {
	if params == nil {
		params = &TrustCoreCreateParams{}
	}
	ref := referenceID(params.ReferenceID)
	var err error
	body := map[string]any{"referenceId": ref}
	if body["initiator"], err = required(params.Initiator, "initiator", ref); err != nil {
		return nil, err
	}
	if body["counterparty"], err = required(params.Counterparty, "counterparty", ref); err != nil {
		return nil, err
	}
	if body["currency"], err = checkCurrency(params.Currency, ref); err != nil {
		return nil, err
	}
	if body["amount"], err = checkAmount(params.Amount, "amount", ref); err != nil {
		return nil, err
	}
	if body["description"], err = required(params.Description, "description", ref); err != nil {
		return nil, err
	}
	if body["redirectUrl"], err = checkURL(params.RedirectURL, "redirectUrl", ref); err != nil {
		return nil, err
	}
	if c := params.MerchantCharge; c != "" {
		if c == "0" {
			body["merchantCharge"] = "0"
		} else if body["merchantCharge"], err = checkAmount(c, "merchantCharge", ref); err != nil {
			return nil, err
		}
	}
	if params.Milestones != nil {
		ms, err := checkMilestones(params.Milestones, "milestone.milestones", ref)
		if err != nil {
			return nil, err
		}
		body["milestone"] = map[string]any{"milestones": ms}
	}
	if params.Metadata != nil {
		body["metadata"] = params.Metadata
	}
	pol := policyUnsafe
	if customerIDPattern.MatchString(params.Initiator) {
		pol = policyIdempotent
	}
	return objectWith[TrustCoreAgreementCreated](ctx, s.service, &requestSpec{method: "POST",
		path: "/api/v1/escrow/trustcores", policy: pol, body: body, reference: ref,
		checkHint: "client.TrustCore.Retrieve(referenceId) and your sub-wallet balance"}, "referenceId", ref, opts)
}

func trustCorePath(reference string) (string, error) {
	seg, err := pathSegment(reference, "reference")
	return "/api/v1/escrow/trustcore/" + seg, err
}

// Retrieve gets an agreement.
func (s *TrustCoreService) Retrieve(ctx context.Context, reference string, opts ...CallOption) (*TrustCoreAgreement, error) {
	path, err := trustCorePath(reference)
	if err != nil {
		return nil, err
	}
	return object[TrustCoreAgreement](ctx, s.service, &requestSpec{method: "GET", path: path, policy: policyRead}, opts)
}

// List returns a page of all your TrustCore agreements. params may be nil.
func (s *TrustCoreService) List(ctx context.Context, params *ListParams, opts ...CallOption) (*Page[TrustCoreAgreement], error) {
	return list[TrustCoreAgreement](ctx, s.service, "/api/v1/escrow/trustcores/all", params, nil, opts)
}

// ListAutoPaging yields every TrustCore agreement.
func (s *TrustCoreService) ListAutoPaging(ctx context.Context, params *ListParams) iter.Seq2[*TrustCoreAgreement, error] {
	return autoPage(ctx, func() (*Page[TrustCoreAgreement], error) { return s.List(ctx, params) })
}

// ListForCustomer returns a page of one customer's TrustCore agreements. params may be nil.
func (s *TrustCoreService) ListForCustomer(ctx context.Context, customerID string, params *ListParams,
	opts ...CallOption) (*Page[TrustCoreAgreement], error) {
	id, err := required(customerID, "customerId", "")
	if err != nil {
		return nil, err
	}
	return list[TrustCoreAgreement](ctx, s.service, "/api/v1/escrow/trustcores", params,
		[][2]string{{"customerId", id}}, opts)
}

// ListForCustomerAutoPaging yields every TrustCore agreement of one customer.
func (s *TrustCoreService) ListForCustomerAutoPaging(ctx context.Context, customerID string,
	params *ListParams) iter.Seq2[*TrustCoreAgreement, error] {
	return autoPage(ctx, func() (*Page[TrustCoreAgreement], error) { return s.ListForCustomer(ctx, customerID, params) })
}

// Complete pays the escrowed funds to the counterparty. It is never retried automatically: on an
// outcome-unknown error, check PayoutStatus with Retrieve.
func (s *TrustCoreService) Complete(ctx context.Context, reference string, opts ...CallOption) (*TrustCoreDisbursement, error) {
	return s.disburse(ctx, reference, "complete", "client.TrustCore.Retrieve(reference) (payoutStatus)", opts)
}

// Refund refunds the escrowed funds to the initiator. It is never retried automatically: on an
// outcome-unknown error, check RefundStatus with Retrieve.
func (s *TrustCoreService) Refund(ctx context.Context, reference string, opts ...CallOption) (*TrustCoreDisbursement, error) {
	return s.disburse(ctx, reference, "refund", "client.TrustCore.Retrieve(reference) (refundStatus)", opts)
}

func (s *TrustCoreService) disburse(ctx context.Context, reference, action, hint string,
	opts []CallOption) (*TrustCoreDisbursement, error) {
	path, err := trustCorePath(reference)
	if err != nil {
		return nil, err
	}
	return object[TrustCoreDisbursement](ctx, s.service, &requestSpec{method: "PUT", path: path + "/" + action,
		policy: policyUnsafe, reference: reference, outcomeUnknownOn5xx: true, checkHint: hint}, opts)
}

// ListMilestones returns the milestones of an agreement.
func (s *TrustCoreService) ListMilestones(ctx context.Context, reference string, opts ...CallOption) ([]*TrustCoreMilestone, error) {
	path, err := trustCorePath(reference)
	if err != nil {
		return nil, err
	}
	return listOf[TrustCoreMilestone](ctx, s.service, &requestSpec{method: "GET", path: path + "/milestones",
		policy: policyRead}, opts)
}

// ReleaseMilestone releases one milestone. It is never retried automatically. On an outcome-unknown
// error, do not release again until you have confirmed the payment did not land: a PENDING milestone
// does not prove it was not paid.
func (s *TrustCoreService) ReleaseMilestone(ctx context.Context, reference, milestoneID string,
	opts ...CallOption) (*TrustCoreMilestoneRelease, error) {
	path, err := trustCorePath(reference)
	if err != nil {
		return nil, err
	}
	ms, err := pathSegment(milestoneID, "milestoneId")
	if err != nil {
		return nil, err
	}
	return object[TrustCoreMilestoneRelease](ctx, s.service, &requestSpec{method: "PUT",
		path: path + "/milestones/" + ms + "/release", policy: policyUnsafe, reference: reference,
		outcomeUnknownCodes: trustCoreReleaseUnconfirmed,
		checkHint: "client.TrustCore.ListMilestones(reference) and the receiver's account " +
			"(a PENDING milestone does not prove it was not paid)"}, opts)
}

// TrustVaultService manages TrustVault escrow: client.TrustVault.
type TrustVaultService struct{ service }

// Create creates a TrustVault agreement. It is safe to retry: the same ReferenceID returns the same agreement.
func (s *TrustVaultService) Create(ctx context.Context, params *TrustVaultCreateParams,
	opts ...CallOption) (*TrustVaultAgreementCreated, error) {
	if params == nil {
		params = &TrustVaultCreateParams{}
	}
	ref := referenceID(params.ReferenceID)
	var err error
	body := map[string]any{"referenceId": ref}
	if body["customerId"], err = required(params.CustomerID, "customerId", ref); err != nil {
		return nil, err
	}
	if body["currency"], err = checkCurrency(params.Currency, ref); err != nil {
		return nil, err
	}
	if body["amount"], err = checkAmount(params.Amount, "amount", ref); err != nil {
		return nil, err
	}
	if body["type"], err = required(params.Type, "type", ref); err != nil {
		return nil, err
	}
	if body["feePayer"], err = required(params.FeePayer, "feePayer", ref); err != nil {
		return nil, err
	}
	if body["description"], err = required(params.Description, "description", ref); err != nil {
		return nil, err
	}
	if body["redirectUrl"], err = checkURL(params.RedirectURL, "redirectUrl", ref); err != nil {
		return nil, err
	}
	if params.Milestones != nil || params.MilestoneType != "" {
		mt, err := required(params.MilestoneType, "milestone.milestoneType", ref)
		if err != nil {
			return nil, err
		}
		ms, err := checkMilestones(params.Milestones, "milestone.milestones", ref)
		if err != nil {
			return nil, err
		}
		body["milestone"] = map[string]any{"milestoneType": mt, "milestones": ms}
	}
	if params.Metadata != nil {
		body["metadata"] = params.Metadata
	}
	return objectWith[TrustVaultAgreementCreated](ctx, s.service, &requestSpec{method: "POST",
		path: "/api/v1/escrow/trustvault/agreement", policy: policyIdempotent, body: body, reference: ref,
		checkHint: "client.TrustVault.Retrieve(referenceId)"}, "referenceId", ref, opts)
}

func trustVaultPath(reference string) (string, error) {
	seg, err := pathSegment(reference, "reference")
	return "/api/v1/escrow/trustvault/agreement/" + seg, err
}

func trustVaultMilestonePath(reference, milestoneID string) (string, error) {
	path, err := trustVaultPath(reference)
	if err != nil {
		return "", err
	}
	ms, err := pathSegment(milestoneID, "milestoneId")
	return path + "/milestones/" + ms, err
}

// Retrieve gets an agreement by its reference or your referenceId.
func (s *TrustVaultService) Retrieve(ctx context.Context, reference string, opts ...CallOption) (*TrustVaultAgreement, error) {
	path, err := trustVaultPath(reference)
	if err != nil {
		return nil, err
	}
	return object[TrustVaultAgreement](ctx, s.service, &requestSpec{method: "GET", path: path, policy: policyRead}, opts)
}

// List returns a page of agreements. params may be nil.
func (s *TrustVaultService) List(ctx context.Context, params *ListParams, opts ...CallOption) (*Page[TrustVaultAgreement], error) {
	return list[TrustVaultAgreement](ctx, s.service, "/api/v1/escrow/trustvault/agreements", params, nil, opts)
}

// ListAutoPaging yields every agreement.
func (s *TrustVaultService) ListAutoPaging(ctx context.Context, params *ListParams) iter.Seq2[*TrustVaultAgreement, error] {
	return autoPage(ctx, func() (*Page[TrustVaultAgreement], error) { return s.List(ctx, params) })
}

// RequestReleaseCode sends the customer a code to approve releasing the whole agreement. It is never
// retried automatically.
func (s *TrustVaultService) RequestReleaseCode(ctx context.Context, reference string,
	opts ...CallOption) (*TrustVaultReleaseCode, error) {
	path, err := trustVaultPath(reference)
	if err != nil {
		return nil, err
	}
	return s.requestCode(ctx, path+"/release/auth", reference, opts)
}

// RequestMilestoneReleaseCode sends the customer a code to approve releasing one milestone. It is
// never retried automatically.
func (s *TrustVaultService) RequestMilestoneReleaseCode(ctx context.Context, reference, milestoneID string,
	opts ...CallOption) (*TrustVaultReleaseCode, error) {
	path, err := trustVaultMilestonePath(reference, milestoneID)
	if err != nil {
		return nil, err
	}
	return s.requestCode(ctx, path+"/release/auth", reference, opts)
}

func (s *TrustVaultService) requestCode(ctx context.Context, path, reference string,
	opts []CallOption) (*TrustVaultReleaseCode, error) {
	return object[TrustVaultReleaseCode](ctx, s.service, &requestSpec{method: "PUT", path: path,
		policy: policyUnsafe, reference: reference, checkHint: "with the customer whether a code arrived"}, opts)
}

// Release releases the agreement with the customer's code. It is never retried automatically.
func (s *TrustVaultService) Release(ctx context.Context, reference, code string, opts ...CallOption) (*TrustVaultRelease, error) {
	path, err := trustVaultPath(reference)
	if err != nil {
		return nil, err
	}
	return s.release(ctx, path+"/release", reference, code, opts)
}

// ReleaseMilestone releases one milestone with the customer's code. It is never retried automatically.
func (s *TrustVaultService) ReleaseMilestone(ctx context.Context, reference, milestoneID, code string,
	opts ...CallOption) (*TrustVaultRelease, error) {
	path, err := trustVaultMilestonePath(reference, milestoneID)
	if err != nil {
		return nil, err
	}
	return s.release(ctx, path+"/release", reference, code, opts)
}

func (s *TrustVaultService) release(ctx context.Context, path, reference, code string,
	opts []CallOption) (*TrustVaultRelease, error) {
	c, err := checkCode(code)
	if err != nil {
		return nil, err
	}
	return object[TrustVaultRelease](ctx, s.service, &requestSpec{method: "PUT", path: path, policy: policyUnsafe,
		body: map[string]any{"code": c}, reference: reference, outcomeUnknownCodes: trustVaultReleaseUnconfirmed,
		checkHint: "client.TrustVault.Retrieve(reference)"}, opts)
}
