// Code generated from the PayPetal API reference types. DO NOT EDIT by hand.

package paypetal

// Customer is a customer of your business.
type Customer struct {
	CustomerID  string `json:"customerId"`
	Fullname    string `json:"fullname"`
	Email       string `json:"email"`
	PhoneNumber string `json:"phoneNumber"`
	CreatedAt   string `json:"createdAt"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// PaymentDetails is the transaction behind a payment link.
type PaymentDetails struct {
	BusinessID    string         `json:"businessId"`
	TransactionID string         `json:"transactionId"`
	Reference     string         `json:"reference"`
	Currency      string         `json:"currency"`
	Amount        string         `json:"amount"`      // exact decimal
	Fee           string         `json:"fee"`         // exact decimal
	TotalAmount   string         `json:"totalAmount"` // exact decimal
	Status        string         `json:"status"`
	Description   string         `json:"description"`
	RedirectURL   string         `json:"redirectUrl"`
	Metadata      map[string]any `json:"metadata"`
	Payer         string         `json:"payer"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// PaymentLink is a checkout link from Payments.Create.
type PaymentLink struct {
	// Send your customer here to pay.
	PaymentURL string          `json:"paymentUrl"`
	Data       *PaymentDetails `json:"data"`
	// The reference used for this call (yours, or the one the SDK generated).
	Reference string `json:"reference"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// VirtualAccount is a one-time bank account the payer transfers to.
type VirtualAccount struct {
	Reference     string `json:"reference"`
	Currency      string `json:"currency"`
	Amount        string `json:"amount"` // exact decimal
	Description   string `json:"description"`
	AccountName   string `json:"accountName"`
	AccountNumber string `json:"accountNumber"`
	Bank          string `json:"bank"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// CollectionAccount is where a collection is paid.
type CollectionAccount struct {
	DestinationAccountID string          `json:"destinationAccountId"`
	Destination          bool            `json:"destination"`
	Account              *VirtualAccount `json:"account"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// CollectionDetails is the transaction behind a collection.
type CollectionDetails struct {
	TransactionID string         `json:"transactionId"`
	Reference     string         `json:"reference"`
	Currency      string         `json:"currency"`
	Amount        string         `json:"amount"`      // exact decimal
	Fee           string         `json:"fee"`         // exact decimal
	TotalAmount   string         `json:"totalAmount"` // exact decimal
	Status        string         `json:"status"`
	Description   string         `json:"description"`
	Metadata      map[string]any `json:"metadata"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// Collection is a one-time virtual account from Collections.Create.
type Collection struct {
	Account *CollectionAccount `json:"account"`
	Data    *CollectionDetails `json:"data"`
	// The reference used for this call.
	Reference string `json:"reference"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// Transaction is a payment or collection.
type Transaction struct {
	TransactionID string         `json:"transactionId"`
	Reference     string         `json:"reference"`
	Currency      string         `json:"currency"`
	Amount        string         `json:"amount"`      // exact decimal
	Fee           string         `json:"fee"`         // exact decimal
	OtherFee      string         `json:"otherFee"`    // exact decimal
	TotalAmount   string         `json:"totalAmount"` // exact decimal
	Status        string         `json:"status"`
	Completed     string         `json:"completed"`
	Payer         string         `json:"payer"`
	OperationType string         `json:"operationType"`
	PaymentMethod string         `json:"paymentMethod"`
	PaymentType   string         `json:"paymentType"`
	Description   string         `json:"description"`
	Metadata      map[string]any `json:"metadata"`
	CreatedAt     string         `json:"createdAt"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// Bank is a supported bank and its code.
type Bank struct {
	Name    string `json:"name"`
	Code    string `json:"code"`
	LogoURL string `json:"logoUrl"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// BankAccountResolution is the account name behind a bank account number.
type BankAccountResolution struct {
	AccountName   string `json:"accountName"`
	AccountNumber string `json:"accountNumber"`
	BankCode      string `json:"bankCode"`
	BankName      string `json:"bankName"`
	BankLogo      string `json:"bankLogo"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// SubWallet is a sub-wallet of your business.
type SubWallet struct {
	ID             string `json:"id"`
	RecordID       string `json:"recordId"`
	Name           string `json:"name"`
	Currency       string `json:"currency"`
	AccountBalance string `json:"accountBalance"` // exact decimal
	BankName       string `json:"bankName"`
	AccountNumber  string `json:"accountNumber"`
	AccountName    string `json:"accountName"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// PayoutDestination is the bank account a payout is sent to.
type PayoutDestination struct {
	BankCode      string `json:"bankCode"`
	BankName      string `json:"bankName"`
	AccountNumber string `json:"accountNumber"`
	AccountName   string `json:"accountName"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// Payout is a payout to a bank account. Status is AWAITING_AUTHORIZATION, PROCESSING, SUCCESSFUL, FAILED or EXPIRED.
type Payout struct {
	ID        string `json:"id"`
	Reference string `json:"reference"`
	// AWAITING_AUTHORIZATION, PROCESSING, SUCCESSFUL, FAILED or EXPIRED.
	Status                     string             `json:"status"`
	SourceType                 string             `json:"sourceType"`
	SourceID                   string             `json:"sourceId"`
	Amount                     string             `json:"amount"`     // exact decimal
	Fee                        string             `json:"fee"`        // exact decimal
	StampDuty                  string             `json:"stampDuty"`  // exact decimal
	TotalDebit                 string             `json:"totalDebit"` // exact decimal
	Currency                   string             `json:"currency"`
	Destination                *PayoutDestination `json:"destination"`
	Description                string             `json:"description"`
	AuthorizationRequired      bool               `json:"authorizationRequired"`
	AuthorizationCodeExpiresAt string             `json:"authorizationCodeExpiresAt"`
	Refunded                   bool               `json:"refunded"`
	FailureCode                string             `json:"failureCode"`
	FailureReason              string             `json:"failureReason"`
	CreatedAt                  string             `json:"createdAt"`
	AuthorizedAt               string             `json:"authorizedAt"`
	CompletedAt                string             `json:"completedAt"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// PayoutWallet is your payout wallet. Its ID is a valid payout SourceID.
type PayoutWallet struct {
	ID       string `json:"id"`
	Balance  string `json:"balance"` // exact decimal
	Currency string `json:"currency"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// PayoutAccount is a customer's payout bank account.
type PayoutAccount struct {
	AccountName   string    `json:"accountName"`
	AccountNumber string    `json:"accountNumber"`
	BankName      string    `json:"bankName"`
	BankCode      string    `json:"bankCode"`
	Customer      *Customer `json:"customer"`
	CreatedAt     string    `json:"createdAt"`
	UpdatedAt     string    `json:"updatedAt"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// TrustCoreMilestone is a TrustCore milestone.
type TrustCoreMilestone struct {
	ID          string `json:"id"`
	Description string `json:"description"`
	Amount      string `json:"amount"` // exact decimal
	Sequence    int    `json:"sequence"`
	Status      string `json:"status"`
	CreatedAt   string `json:"createdAt"`
	UpdatedAt   string `json:"updatedAt"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// TrustCoreAgreement is a TrustCore escrow agreement.
type TrustCoreAgreement struct {
	Reference            string                `json:"reference"`
	TransactionID        string                `json:"transactionId"`
	Currency             string                `json:"currency"`
	Amount               string                `json:"amount"`               // exact decimal
	MerchantChargeAmount string                `json:"merchantChargeAmount"` // exact decimal
	Description          string                `json:"description"`
	PayerCustomer        *Customer             `json:"payerCustomer"`
	ReceiverCustomer     *Customer             `json:"receiverCustomer"`
	Status               string                `json:"status"`
	FeePayer             string                `json:"feePayer"`
	Metadata             map[string]any        `json:"metadata"`
	RedirectURL          string                `json:"redirectUrl"`
	PayoutStatus         string                `json:"payoutStatus"`
	RefundStatus         string                `json:"refundStatus"`
	Milestones           []*TrustCoreMilestone `json:"milestones"`
	CreatedAt            string                `json:"createdAt"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// TrustCoreDisbursement is a TrustCore agreement after Complete or Refund.
type TrustCoreDisbursement struct {
	TrustCoreAgreement
	PayoutAmount           string `json:"payoutAmount"`           // exact decimal
	RefundAmount           string `json:"refundAmount"`           // exact decimal
	MerchantChargeRefunded string `json:"merchantChargeRefunded"` // exact decimal
}

// TrustCoreAgreementCreated is the result of TrustCore.Create.
type TrustCoreAgreementCreated struct {
	// Checkout link for a customer-funded agreement; empty when funded from a sub-wallet.
	PaymentURL string       `json:"paymentUrl"`
	Data       *Transaction `json:"data"`
	// The reference used for this call.
	ReferenceID string `json:"referenceId"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// TrustCoreMilestoneRelease is the result of releasing a TrustCore milestone.
type TrustCoreMilestoneRelease struct {
	Milestone          *TrustCoreMilestone `json:"milestone"`
	AgreementCompleted bool                `json:"agreementCompleted"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// TrustVaultMilestone is a TrustVault milestone.
type TrustVaultMilestone struct {
	ID            string `json:"id"`
	MilestoneType string `json:"milestoneType"`
	Description   string `json:"description"`
	Amount        string `json:"amount"` // exact decimal
	Status        string `json:"status"`
	CreatedAt     string `json:"createdAt"`
	UpdatedAt     string `json:"updatedAt"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// TrustVaultAgreement is a TrustVault agreement.
type TrustVaultAgreement struct {
	IdempotencyKey string                 `json:"idempotencyKey"`
	Reference      string                 `json:"reference"`
	Currency       string                 `json:"currency"`
	Amount         string                 `json:"amount"` // exact decimal
	Fee            string                 `json:"fee"`    // exact decimal
	Description    string                 `json:"description"`
	Type           string                 `json:"type"`
	FeePayer       string                 `json:"feePayer"`
	Status         string                 `json:"status"`
	Customer       *Customer              `json:"customer"`
	RedirectURL    string                 `json:"redirectUrl"`
	Assigned       bool                   `json:"assigned"`
	Milestones     []*TrustVaultMilestone `json:"milestones"`
	Metadata       map[string]any         `json:"metadata"`
	ReleasedAmount string                 `json:"releasedAmount"` // exact decimal
	CreatedAt      string                 `json:"createdAt"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// TrustVaultPaymentInfo is how the customer funds a TrustVault agreement.
type TrustVaultPaymentInfo struct {
	PaymentURL  string `json:"paymentUrl"`
	Currency    string `json:"currency"`
	Amount      string `json:"amount"`      // exact decimal
	Fee         string `json:"fee"`         // exact decimal
	TotalAmount string `json:"totalAmount"` // exact decimal
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// TrustVaultAgreementCreated is the result of TrustVault.Create.
type TrustVaultAgreementCreated struct {
	PaymentInfo *TrustVaultPaymentInfo `json:"paymentInfo"`
	Agreement   *TrustVaultAgreement   `json:"agreement"`
	// The reference used for this call.
	ReferenceID string `json:"referenceId"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// TrustVaultReleaseCode is the result of requesting a TrustVault release code.
type TrustVaultReleaseCode struct {
	Message       string `json:"message"`
	ReleaseAmount string `json:"releaseAmount"` // exact decimal
	MilestoneID   string `json:"milestoneId"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// TrustVaultRelease is the result of a TrustVault release.
type TrustVaultRelease struct {
	Reference       string                 `json:"reference"`
	IdempotencyKey  string                 `json:"idempotencyKey"`
	Status          string                 `json:"status"`
	Amount          string                 `json:"amount"`          // exact decimal
	ReleasedNow     string                 `json:"releasedNow"`     // exact decimal
	ReleasedAmount  string                 `json:"releasedAmount"`  // exact decimal
	RemainingAmount string                 `json:"remainingAmount"` // exact decimal
	MilestoneID     string                 `json:"milestoneId"`
	Milestones      []*TrustVaultMilestone `json:"milestones"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}
