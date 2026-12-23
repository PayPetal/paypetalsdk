package paypetal

// NGN is the only supported currency. Currency fields may be left empty, which means NGN.
const NGN = "NGN"

// Int returns a pointer to v, for optional integer parameters such as ListParams.Page.
func Int(v int) *int { return &v }

// String returns a pointer to v, for optional string parameters.
func String(v string) *string { return &v }

// ListParams selects a page. Pages are 1-based. Nil fields use the API defaults.
type ListParams struct {
	Page *int
	Size *int
}

// CustomerCreateParams creates a customer. All fields are required.
type CustomerCreateParams struct {
	Fullname    string
	Email       string
	PhoneNumber string
}

// CustomerUpdateParams changes only the fields that are not nil. At least one is required.
type CustomerUpdateParams struct {
	Fullname    *string
	Email       *string
	PhoneNumber *string
}

// PaymentCreateParams creates a payment link.
type PaymentCreateParams struct {
	// Reference is your unique reference (14 to 64 of A-Z a-z 0-9 _ . -). Generated if empty; the
	// same reference returns the same link, which makes retries safe.
	Reference string
	// Amount is a decimal string with up to 2 places, such as "2500.00".
	Amount      string
	Currency    string // optional; "NGN"
	Description string
	RedirectURL string
	Metadata    map[string]any
}

// CollectionCreateParams opens a one-time virtual account for a bank transfer.
type CollectionCreateParams struct {
	// Reference is your unique reference (14 to 64 of A-Z a-z 0-9 _ . -). Generated if empty.
	Reference            string
	Amount               string // decimal string, such as "2500.00"
	Currency             string // optional; "NGN"
	Description          string
	DestinationAccountID string // optional
	Metadata             map[string]any
}

// BankAccountParams identifies a Nigerian bank account.
type BankAccountParams struct {
	AccountNumber string // 10 digits
	BankCode      string // 3 to 6 digits
}

// SubWalletCreateParams creates a sub-wallet.
type SubWalletCreateParams struct {
	Name      string
	Reference string // required; your unique reference
	Currency  string // optional; "NGN"
}

// PayoutCreateParams sends money to a bank account.
type PayoutCreateParams struct {
	// SourceID is your payout wallet id or a sub-wallet id.
	SourceID      string
	Amount        string // decimal string, such as "2500.00"
	BankCode      string
	AccountNumber string
	// Reference is up to 64 of A-Z a-z 0-9 _ . -. Generated if empty; the same reference never pays twice.
	Reference   string
	Description string // optional; at most 100 characters
}

// MilestoneParams is one milestone of an escrow agreement.
type MilestoneParams struct {
	Amount      string // decimal string
	Description *string
}

// TrustCoreCreateParams creates a TrustCore escrow agreement.
type TrustCoreCreateParams struct {
	ReferenceID  string // generated if empty
	Initiator    string // a customer id (cust_...) or a sub-wallet id
	Counterparty string
	Currency     string // optional; "NGN"
	Amount       string // decimal string
	Description  string
	RedirectURL  string
	// MerchantCharge is optional: a decimal string, or "0". Empty means not sent.
	MerchantCharge string
	// Milestones is optional. Nil means none; an empty non-nil slice is rejected.
	Milestones []MilestoneParams
	Metadata   map[string]any
}

// TrustVaultCreateParams creates a TrustVault agreement.
type TrustVaultCreateParams struct {
	ReferenceID string // generated if empty
	CustomerID  string
	Currency    string // optional; "NGN"
	Amount      string // decimal string
	Type        string
	FeePayer    string
	Description string
	RedirectURL string
	// MilestoneType and Milestones are optional, but if either is set both are required.
	MilestoneType string
	Milestones    []MilestoneParams
	Metadata      map[string]any
}
