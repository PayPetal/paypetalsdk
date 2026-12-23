package paypetal

import (
	"context"
	"iter"
	"regexp"
	"unicode/utf8"
)

// SubWalletService manages sub-wallets: client.SubWallets.
type SubWalletService struct{ service }

// Create creates a sub-wallet. It is not retried automatically: on an outcome-unknown error, call
// Retrieve with your reference before trying again.
func (s *SubWalletService) Create(ctx context.Context, params *SubWalletCreateParams, opts ...CallOption) (*SubWallet, error) {
	if params == nil {
		params = &SubWalletCreateParams{}
	}
	ref, err := required(params.Reference, "reference", "")
	if err != nil {
		return nil, err
	}
	body := map[string]any{}
	if body["name"], err = required(params.Name, "name", ref); err != nil {
		return nil, err
	}
	if body["currency"], err = checkCurrency(params.Currency, ref); err != nil {
		return nil, err
	}
	body["reference"] = ref
	return object[SubWallet](ctx, s.service, &requestSpec{method: "POST", path: "/api/v1/account/subwallet/create",
		policy: policyUnsafe, body: body, reference: ref, checkHint: "client.SubWallets.Retrieve(reference)"}, opts)
}

// Retrieve gets a sub-wallet by the reference you gave it (case-insensitive).
func (s *SubWalletService) Retrieve(ctx context.Context, reference string, opts ...CallOption) (*SubWallet, error) {
	ref, err := required(reference, "reference", "")
	if err != nil {
		return nil, err
	}
	return object[SubWallet](ctx, s.service, &requestSpec{method: "GET", path: "/api/v1/account/subwallet",
		policy: policyRead, query: [][2]string{{"recordId", ref}}}, opts)
}

// List returns a page of sub-wallets. params may be nil.
func (s *SubWalletService) List(ctx context.Context, params *ListParams, opts ...CallOption) (*Page[SubWallet], error) {
	return list[SubWallet](ctx, s.service, "/api/v1/account/subwallets", params, nil, opts)
}

// ListAutoPaging yields every sub-wallet.
func (s *SubWalletService) ListAutoPaging(ctx context.Context, params *ListParams) iter.Seq2[*SubWallet, error] {
	return autoPage(ctx, func() (*Page[SubWallet], error) { return s.List(ctx, params) })
}

// PayoutAccountService manages customers' payout bank accounts: client.PayoutAccounts.
type PayoutAccountService struct{ service }

// List returns a page of payout accounts. params may be nil.
func (s *PayoutAccountService) List(ctx context.Context, params *ListParams, opts ...CallOption) (*Page[PayoutAccount], error) {
	return list[PayoutAccount](ctx, s.service, "/api/v1/escrow/payout-accounts", params, nil, opts)
}

// ListAutoPaging yields every payout account.
func (s *PayoutAccountService) ListAutoPaging(ctx context.Context, params *ListParams) iter.Seq2[*PayoutAccount, error] {
	return autoPage(ctx, func() (*Page[PayoutAccount], error) { return s.List(ctx, params) })
}

// Add adds a customer's payout bank account. It is not retried automatically.
func (s *PayoutAccountService) Add(ctx context.Context, customerID string, params *BankAccountParams,
	opts ...CallOption) (*PayoutAccount, error) {
	return s.write(ctx, "POST", customerID, params, opts)
}

// Update replaces a customer's payout bank account. It is not retried automatically.
func (s *PayoutAccountService) Update(ctx context.Context, customerID string, params *BankAccountParams,
	opts ...CallOption) (*PayoutAccount, error) {
	return s.write(ctx, "PUT", customerID, params, opts)
}

func (s *PayoutAccountService) write(ctx context.Context, method, customerID string, params *BankAccountParams,
	opts []CallOption) (*PayoutAccount, error) {
	id, err := pathSegment(customerID, "customerId")
	if err != nil {
		return nil, err
	}
	body, err := bankAccountBody(params, "")
	if err != nil {
		return nil, err
	}
	return object[PayoutAccount](ctx, s.service, &requestSpec{method: method,
		path: "/api/v1/escrow/payout-accounts/" + id, policy: policyUnsafe, body: body,
		checkHint: "client.PayoutAccounts.List"}, opts)
}

// Remove removes a customer's payout bank account and returns PayPetal's confirmation message.
func (s *PayoutAccountService) Remove(ctx context.Context, customerID string, opts ...CallOption) (string, error) {
	id, err := pathSegment(customerID, "customerId")
	if err != nil {
		return "", err
	}
	return message(ctx, s.service, &requestSpec{method: "DELETE", path: "/api/v1/escrow/payout-accounts/" + id,
		policy: policyUnsafe, checkHint: "client.PayoutAccounts.List"}, opts)
}

var (
	payoutReferencePattern = regexp.MustCompile(`^[A-Za-z0-9_.-]{1,64}$`)
	sourceIDPattern        = regexp.MustCompile(`^[A-Za-z0-9-]{1,64}$`)
)

// PayoutService sends money to bank accounts: client.Payouts.
type PayoutService struct{ service }

// Create sends money to a bank account. It is safe to retry: the same Reference returns the original
// payout and never pays twice, so the SDK retries timeouts and server errors with the reference it
// pinned. If AuthorizationRequired is true, pass the 6-digit code sent to the business owner to Authorize.
func (s *PayoutService) Create(ctx context.Context, params *PayoutCreateParams, opts ...CallOption) (*Payout, error) {
	if params == nil {
		params = &PayoutCreateParams{}
	}
	ref := params.Reference
	var err error
	if ref == "" {
		ref = generateReference()
	} else if _, err = matching(ref, payoutReferencePattern, "reference",
		`reference must be up to 64 characters: letters, digits, "-", "_" or ".".`, ref); err != nil {
		return nil, err
	}
	body := map[string]any{}
	if _, err = required(params.SourceID, "sourceId", ref); err != nil {
		return nil, err
	}
	if body["sourceId"], err = matching(params.SourceID, sourceIDPattern, "sourceId",
		"sourceId must be your payout wallet id or a sub-wallet id.", ref); err != nil {
		return nil, err
	}
	if body["amount"], err = checkAmount(params.Amount, "amount", ref); err != nil {
		return nil, err
	}
	if body["bankCode"], err = checkBankCode(params.BankCode, ref); err != nil {
		return nil, err
	}
	if body["accountNumber"], err = checkAccountNumber(params.AccountNumber, ref); err != nil {
		return nil, err
	}
	body["reference"] = ref
	if params.Description != "" {
		if utf8.RuneCountInString(params.Description) > 100 {
			return nil, invalidParam("description", "description must be at most 100 characters.", ref)
		}
		body["description"] = params.Description
	}
	return object[Payout](ctx, s.service, &requestSpec{method: "POST", path: "/api/v1/payouts",
		policy: policyIdempotent, body: body, reference: ref,
		checkHint: "client.Payouts.List, or retry client.Payouts.Create with the same reference"}, opts)
}

// Retrieve gets a payout.
func (s *PayoutService) Retrieve(ctx context.Context, id string, opts ...CallOption) (*Payout, error) {
	seg, err := pathSegment(id, "id")
	if err != nil {
		return nil, err
	}
	return object[Payout](ctx, s.service, &requestSpec{method: "GET", path: "/api/v1/payouts/" + seg,
		policy: policyRead}, opts)
}

// List returns a page of payouts. params may be nil.
func (s *PayoutService) List(ctx context.Context, params *ListParams, opts ...CallOption) (*Page[Payout], error) {
	return list[Payout](ctx, s.service, "/api/v1/payouts", params, nil, opts)
}

// ListAutoPaging yields every payout.
func (s *PayoutService) ListAutoPaging(ctx context.Context, params *ListParams) iter.Seq2[*Payout, error] {
	return autoPage(ctx, func() (*Page[Payout], error) { return s.List(ctx, params) })
}

// Authorize authorizes a payout with the 6-digit code. It is never retried automatically: on an
// outcome-unknown error, call Retrieve to see whether it moved past AWAITING_AUTHORIZATION.
func (s *PayoutService) Authorize(ctx context.Context, id, code string, opts ...CallOption) (*Payout, error) {
	seg, err := pathSegment(id, "id")
	if err != nil {
		return nil, err
	}
	c, err := checkCode(code)
	if err != nil {
		return nil, err
	}
	return object[Payout](ctx, s.service, &requestSpec{method: "POST", path: "/api/v1/payouts/" + seg + "/authorize",
		policy: policyUnsafe, body: map[string]any{"code": c}, checkHint: "client.Payouts.Retrieve(id)"}, opts)
}

// ResendCode sends a new authorization code. It is never retried automatically.
func (s *PayoutService) ResendCode(ctx context.Context, id string, opts ...CallOption) (*Payout, error) {
	seg, err := pathSegment(id, "id")
	if err != nil {
		return nil, err
	}
	return object[Payout](ctx, s.service, &requestSpec{method: "POST",
		path: "/api/v1/payouts/" + seg + "/resend-code", policy: policyUnsafe,
		checkHint: "client.Payouts.Retrieve(id)"}, opts)
}

// GetWallet returns your payout wallet. Its ID is a valid SourceID.
func (s *PayoutService) GetWallet(ctx context.Context, opts ...CallOption) (*PayoutWallet, error) {
	return object[PayoutWallet](ctx, s.service, &requestSpec{method: "GET", path: "/api/v1/account/payout-wallet",
		policy: policyRead}, opts)
}
