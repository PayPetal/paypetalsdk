package paypetal

import (
	"context"
	"regexp"
)

var checkoutReferencePattern = regexp.MustCompile(`^[A-Za-z0-9_.-]{14,64}$`)

func checkoutReference(given string) (string, error) {
	if given == "" {
		return generateReference(), nil
	}
	return matching(given, checkoutReferencePattern, "reference",
		`reference must be 14 to 64 characters: letters, digits, "-", "_" or ".".`, given)
}

// PaymentService creates payment links: client.Payments.
type PaymentService struct{ service }

// Create creates a payment link. It is safe to retry: the same Reference returns the same link, so the
// SDK retries timeouts and server errors with the reference it pinned (generated if empty).
func (s *PaymentService) Create(ctx context.Context, params *PaymentCreateParams, opts ...CallOption) (*PaymentLink, error) {
	if params == nil {
		params = &PaymentCreateParams{}
	}
	ref, err := checkoutReference(params.Reference)
	if err != nil {
		return nil, err
	}
	body := map[string]any{"reference": ref}
	if body["amount"], err = checkAmount(params.Amount, "amount", ref); err != nil {
		return nil, err
	}
	if body["currency"], err = checkCurrency(params.Currency, ref); err != nil {
		return nil, err
	}
	if body["description"], err = required(params.Description, "description", ref); err != nil {
		return nil, err
	}
	if body["redirectUrl"], err = checkURL(params.RedirectURL, "redirectUrl", ref); err != nil {
		return nil, err
	}
	if params.Metadata != nil {
		body["metadata"] = params.Metadata
	}
	return objectWith[PaymentLink](ctx, s.service, &requestSpec{method: "POST", path: "/api/v1/pay/initiate",
		policy: policyIdempotent, body: body, reference: ref, checkHint: "client.Transactions.Retrieve(reference)"},
		"reference", ref, opts)
}

// CollectionService opens bank-transfer collections: client.Collections.
type CollectionService struct{ service }

// Create opens a one-time virtual account for a bank transfer. It is safe to retry while pending.
func (s *CollectionService) Create(ctx context.Context, params *CollectionCreateParams, opts ...CallOption) (*Collection, error) {
	if params == nil {
		params = &CollectionCreateParams{}
	}
	ref, err := checkoutReference(params.Reference)
	if err != nil {
		return nil, err
	}
	body := map[string]any{"reference": ref}
	if body["amount"], err = checkAmount(params.Amount, "amount", ref); err != nil {
		return nil, err
	}
	if body["currency"], err = checkCurrency(params.Currency, ref); err != nil {
		return nil, err
	}
	if body["description"], err = required(params.Description, "description", ref); err != nil {
		return nil, err
	}
	if params.DestinationAccountID != "" {
		body["destinationAccountId"] = params.DestinationAccountID
	}
	if params.Metadata != nil {
		body["metadata"] = params.Metadata
	}
	return objectWith[Collection](ctx, s.service, &requestSpec{method: "POST", path: "/api/v1/collect/initiate",
		policy: policyIdempotent, body: body, reference: ref, checkHint: "client.Transactions.Retrieve(reference)"},
		"reference", ref, opts)
}

// TransactionService looks up payments and collections: client.Transactions.
type TransactionService struct{ service }

// Retrieve gets a payment or collection by your reference or PayPetal's transactionId.
func (s *TransactionService) Retrieve(ctx context.Context, referenceOrTransactionID string,
	opts ...CallOption) (*Transaction, error) {
	id, err := pathSegment(referenceOrTransactionID, "referenceOrTransactionId")
	if err != nil {
		return nil, err
	}
	return object[Transaction](ctx, s.service, &requestSpec{method: "GET", path: "/api/v1/transaction/" + id,
		policy: policyRead}, opts)
}

// BankService lists banks and resolves accounts: client.Banks.
type BankService struct{ service }

// List returns the supported banks and their codes.
func (s *BankService) List(ctx context.Context, opts ...CallOption) ([]*Bank, error) {
	return listOf[Bank](ctx, s.service, &requestSpec{method: "GET", path: "/api/v1/account/banks",
		policy: policyRead}, opts)
}

// ResolveAccount looks up the account name. It has no side effects, so it is retried like a read.
func (s *BankService) ResolveAccount(ctx context.Context, params *BankAccountParams,
	opts ...CallOption) (*BankAccountResolution, error) {
	body, err := bankAccountBody(params, "")
	if err != nil {
		return nil, err
	}
	return object[BankAccountResolution](ctx, s.service, &requestSpec{method: "POST",
		path: "/api/v1/account/bank/validate", policy: policyRead, body: body}, opts)
}

func bankAccountBody(params *BankAccountParams, reference string) (map[string]any, error) {
	if params == nil {
		params = &BankAccountParams{}
	}
	an, err := checkAccountNumber(params.AccountNumber, reference)
	if err != nil {
		return nil, err
	}
	bc, err := checkBankCode(params.BankCode, reference)
	if err != nil {
		return nil, err
	}
	return map[string]any{"accountNumber": an, "bankCode": bc}, nil
}
