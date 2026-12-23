// Code generated from the PayPetal API reference types. DO NOT EDIT by hand.

package webhook

import paypetal "github.com/PayPetal/paypetal-go"

// Payload is the fields every webhook payload has. Event-specific types embed it; unknown events use it directly.
type Payload struct {
	Timestamp  string `json:"timestamp"`
	Event      string `json:"event"`
	BusinessID string `json:"businessId"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	Raw map[string]any `json:"-"`
}

// PaymentCompletedEvent is the payload of payment.completed.
type PaymentCompletedEvent struct {
	Payload
	Reference      string         `json:"reference"`
	TransactionID  string         `json:"transactionId"`
	Currency       string         `json:"currency"`
	Amount         string         `json:"amount"`         // exact decimal
	Fee            string         `json:"fee"`            // exact decimal
	MerchantCharge string         `json:"merchantCharge"` // exact decimal
	TotalAmount    string         `json:"totalAmount"`    // exact decimal
	Status         string         `json:"status"`
	PaymentMethod  string         `json:"paymentMethod"`
	OperationType  string         `json:"operationType"`
	Description    string         `json:"description"`
	Payer          string         `json:"payer"`
	RedirectURL    string         `json:"redirectUrl"`
	Metadata       map[string]any `json:"metadata"`
	CreatedAt      string         `json:"createdAt"`
}

// TrustCorePaidMilestone is a milestone in a trustcore.payment.paid webhook.
type TrustCorePaidMilestone struct {
	MilestoneID string `json:"milestoneId"`
	Sequence    int    `json:"sequence"`
	Description string `json:"description"`
	Amount      string `json:"amount"` // exact decimal
	Status      string `json:"status"`
	CreatedAt   string `json:"createdAt"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// TrustCoreEvent is the payload of trustcore.payment.paid, trustcore.payment.completed and trustcore.payment.refund.
type TrustCoreEvent struct {
	Payload
	Reference     string `json:"reference"`
	TransactionID string `json:"transactionId"`
	Currency      string `json:"currency"`
	Amount        string `json:"amount"` // exact decimal
	Status        string `json:"status"`
	PaymentType   string `json:"paymentType"`
	// Initiator is set when the initiator is a customer; InitiatorID when it is a sub-wallet id.
	Initiator              *paypetal.Customer        `json:"initiator"`
	InitiatorID            string                    `json:"-"` // set from initiator when it is a string
	Counterparty           *paypetal.Customer        `json:"counterparty"`
	Metadata               map[string]any            `json:"metadata"`
	Description            string                    `json:"description"`
	MerchantChargeAmount   string                    `json:"merchantChargeAmount"` // exact decimal
	FeePayer               string                    `json:"feePayer"`
	RedirectURL            string                    `json:"redirectUrl"`
	CreatedAt              string                    `json:"createdAt"`
	HasMilestones          bool                      `json:"hasMilestones"`
	Milestones             []*TrustCorePaidMilestone `json:"milestones"`
	RefundAmount           string                    `json:"refundAmount"`           // exact decimal
	MerchantChargeRefunded string                    `json:"merchantChargeRefunded"` // exact decimal
}

// TrustCoreMilestoneEvent is the payload of trustcore.milestone.released and trustcore.milestone.failed. milestone_id is top-level.
type TrustCoreMilestoneEvent struct {
	TrustCoreEvent
	AgreementStatus      string `json:"agreementStatus"`
	MilestoneID          string `json:"milestoneId"`
	MilestoneDescription string `json:"milestoneDescription"`
	MilestoneAmount      string `json:"milestoneAmount"` // exact decimal
	MilestoneSequence    int    `json:"milestoneSequence"`
	FailureReason        string `json:"failureReason"`
}

// TrustVaultMilestoneSummary is a milestone in a TrustVault webhook.
type TrustVaultMilestoneSummary struct {
	MilestoneID   string `json:"milestoneId"`
	Description   string `json:"description"`
	MilestoneType string `json:"milestoneType"`
	Value         string `json:"value"`  // exact decimal
	Amount        string `json:"amount"` // exact decimal
	Status        string `json:"status"`
	// Raw holds every field as sent, including ones this SDK version does not know.
	// Numbers are exact decimal strings (int64 for counters and sequence numbers).
	Raw map[string]any `json:"-"`
}

// TrustVaultEvent is the payload of trustvault.milestone.released (with milestone) and trustvault.payment.completed (with
// milestones).
type TrustVaultEvent struct {
	Payload
	Reference       string                        `json:"reference"`
	IdempotencyKey  string                        `json:"idempotencyKey"`
	Type            string                        `json:"type"`
	Currency        string                        `json:"currency"`
	Amount          string                        `json:"amount"`          // exact decimal
	ReleasedNow     string                        `json:"releasedNow"`     // exact decimal
	ReleasedAmount  string                        `json:"releasedAmount"`  // exact decimal
	RemainingAmount string                        `json:"remainingAmount"` // exact decimal
	AgreementStatus string                        `json:"agreementStatus"`
	Description     string                        `json:"description"`
	CustomerID      string                        `json:"customerId"`
	Metadata        map[string]any                `json:"metadata"`
	ReleasedAt      string                        `json:"releasedAt"`
	Milestone       *TrustVaultMilestoneSummary   `json:"milestone"`
	Milestones      []*TrustVaultMilestoneSummary `json:"milestones"`
}

// PayoutEvent is the payload of payout.successful and payout.failed. (An expired payout sends no webhook.)
type PayoutEvent struct {
	Payload
	ID                    string                      `json:"id"`
	Reference             string                      `json:"reference"`
	Status                string                      `json:"status"`
	SourceType            string                      `json:"sourceType"`
	SourceID              string                      `json:"sourceId"`
	Amount                string                      `json:"amount"`     // exact decimal
	Fee                   string                      `json:"fee"`        // exact decimal
	StampDuty             string                      `json:"stampDuty"`  // exact decimal
	TotalDebit            string                      `json:"totalDebit"` // exact decimal
	Currency              string                      `json:"currency"`
	Destination           *paypetal.PayoutDestination `json:"destination"`
	Description           string                      `json:"description"`
	AuthorizationRequired bool                        `json:"authorizationRequired"`
	Refunded              bool                        `json:"refunded"`
	FailureCode           string                      `json:"failureCode"`
	FailureReason         string                      `json:"failureReason"`
	CreatedAt             string                      `json:"createdAt"`
	AuthorizedAt          string                      `json:"authorizedAt"`
	CompletedAt           string                      `json:"completedAt"`
}
