// Package webhook verifies, parses and de-duplicates PayPetal webhooks.
//
// PayPetal signs every webhook with your webhook secret: the X-PayPetal-Signature header is the lower-case
// hex HMAC-SHA256 of the raw request body. Always verify the exact bytes you received, before any JSON
// parsing.
package webhook

import (
	"crypto/hmac"
	"crypto/sha256"
	"encoding/hex"
	"fmt"
	"strings"
	"time"

	paypetal "github.com/PayPetal/paypetal-go"
	"github.com/PayPetal/paypetal-go/internal/jsonx"
)

// SignatureHeader is the header that carries the signature.
const SignatureHeader = "X-PayPetal-Signature"

// Event names this SDK version knows.
const (
	PaymentCompleted            = "payment.completed"
	TrustCorePaymentPaid        = "trustcore.payment.paid"
	TrustCorePaymentCompleted   = "trustcore.payment.completed"
	TrustCorePaymentRefund      = "trustcore.payment.refund"
	TrustCoreMilestoneReleased  = "trustcore.milestone.released"
	TrustCoreMilestoneFailed    = "trustcore.milestone.failed"
	TrustVaultMilestoneReleased = "trustvault.milestone.released"
	TrustVaultPaymentCompleted  = "trustvault.payment.completed"
	PayoutSuccessful            = "payout.successful"
	PayoutFailed                = "payout.failed"
	// Unknown is the Type of events this SDK version does not know.
	Unknown = "unknown"
)

// KnownEventTypes lists every event name this SDK version knows.
var KnownEventTypes = []string{PaymentCompleted, TrustCorePaymentPaid, TrustCorePaymentCompleted,
	TrustCorePaymentRefund, TrustCoreMilestoneReleased, TrustCoreMilestoneFailed, TrustVaultMilestoneReleased,
	TrustVaultPaymentCompleted, PayoutSuccessful, PayoutFailed}

// Event is a verified webhook.
type Event struct {
	// Type is the event name for known events, or Unknown.
	Type string
	// EventName is the event name as sent, also for unknown events.
	EventName string
	// Data is *PaymentCompletedEvent, *TrustCoreEvent, *TrustCoreMilestoneEvent, *TrustVaultEvent,
	// *PayoutEvent, or *Payload for unknown events.
	Data any
	// Raw is the whole payload. Numbers are exact decimal strings (int64 for counters).
	Raw map[string]any
}

// Options are optional checks for ConstructEventWithOptions.
type Options struct {
	// Tolerance, if positive, rejects events whose timestamp is further than this from Now. Off by
	// default because PayPetal redelivers the original body (and timestamp) when it retries.
	Tolerance time.Duration
	// Now is the current time for Tolerance. Default time.Now.
	Now func() time.Time
}

func fail(message, code string) *paypetal.Error {
	return &paypetal.Error{Kind: paypetal.KindSignatureVerification, Code: code, Message: message}
}

func parseSignature(signature string) ([]byte, error) {
	v := strings.ToLower(strings.TrimSpace(signature))
	if v == "" {
		return nil, fail("Missing X-PayPetal-Signature header.", "missing_signature")
	}
	b, err := hex.DecodeString(v)
	if err != nil || len(b) != sha256.Size {
		return nil, fail("X-PayPetal-Signature is not a SHA-256 hex digest.", "invalid_signature_format")
	}
	return b, nil
}

func matches(body, given []byte, secrets []string) (bool, error) {
	any := false
	ok := false
	for _, s := range secrets {
		if s == "" {
			continue
		}
		any = true
		m := hmac.New(sha256.New, []byte(s))
		m.Write(body)
		// Constant time; every secret is checked.
		if hmac.Equal(m.Sum(nil), given) {
			ok = true
		}
	}
	if !any {
		return false, fail("Pass your webhook secret (or several secrets during rotation).", "missing_secret")
	}
	return ok, nil
}

// VerifySignature reports whether signature is the HMAC-SHA256 of rawBody under any of secrets.
func VerifySignature(rawBody []byte, signature string, secrets []string) bool {
	if rawBody == nil {
		return false
	}
	given, err := parseSignature(signature)
	if err != nil {
		return false
	}
	ok, err := matches(rawBody, given, secrets)
	return err == nil && ok
}

// ConstructEvent verifies the signature against any of secrets (more than one during key rotation),
// then parses the event. rawBody must be the exact request body. Failures are *paypetal.Error of
// KindSignatureVerification.
func ConstructEvent(rawBody []byte, signature string, secrets []string) (*Event, error) {
	return ConstructEventWithOptions(rawBody, signature, secrets, Options{})
}

// ConstructEventWithOptions is ConstructEvent with optional checks.
func ConstructEventWithOptions(rawBody []byte, signature string, secrets []string, opts Options) (*Event, error) {
	if rawBody == nil {
		return nil, fail("Webhook body must be the raw request body bytes, exactly as received.", "raw_body_required")
	}
	given, err := parseSignature(signature)
	if err != nil {
		return nil, err
	}
	ok, err := matches(rawBody, given, secrets)
	if err != nil {
		return nil, err
	}
	if !ok {
		return nil, fail("Webhook signature does not match. Check that you use the raw body and the right webhook secret.",
			"signature_mismatch")
	}
	parsed, err := jsonx.Parse(rawBody)
	if err != nil {
		return nil, fail("Webhook body is not valid JSON.", "invalid_payload")
	}
	data, isMap := jsonx.NormalizeMetadata(parsed).(map[string]any)
	if !isMap {
		return nil, fail("Webhook body is not a JSON object.", "invalid_payload")
	}
	if opts.Tolerance > 0 {
		now := time.Now
		if opts.Now != nil {
			now = opts.Now
		}
		stamp, ok := jsonx.ParseTimestamp(data["timestamp"])
		if d := now().Sub(stamp); !ok || d > opts.Tolerance || d < -opts.Tolerance {
			return nil, fail("Webhook timestamp is outside the allowed tolerance.", "timestamp_outside_tolerance")
		}
	}
	name, _ := data["event"].(string)
	ev := &Event{Type: name, EventName: name, Raw: data}
	switch name {
	case PaymentCompleted:
		ev.Data = into(&PaymentCompletedEvent{}, data)
	case TrustCorePaymentPaid, TrustCorePaymentCompleted, TrustCorePaymentRefund:
		e := into(&TrustCoreEvent{}, data)
		e.InitiatorID, _ = data["initiator"].(string)
		ev.Data = e
	case TrustCoreMilestoneReleased, TrustCoreMilestoneFailed:
		e := into(&TrustCoreMilestoneEvent{}, data)
		e.InitiatorID, _ = data["initiator"].(string)
		ev.Data = e
	case TrustVaultMilestoneReleased, TrustVaultPaymentCompleted:
		ev.Data = into(&TrustVaultEvent{}, data)
	case PayoutSuccessful, PayoutFailed:
		ev.Data = into(&PayoutEvent{}, data)
	default:
		ev.Type = Unknown
		ev.Data = into(&Payload{}, data)
	}
	return ev, nil
}

func into[T any](dst *T, data map[string]any) *T {
	jsonx.Into(dst, data)
	return dst
}

// DedupeKey is a key for de-duplicating deliveries: "event:reference", plus ":milestoneId" for
// milestone events. Failure events also include their timestamp, so a milestone that fails twice is
// not dropped (a redelivery of the same failure is then not de-duplicated).
func DedupeKey(ev *Event) string {
	d := ev.Raw
	name := ev.EventName
	if name == "" {
		name = ev.Type
	}
	parts := []string{name}
	if ref, ok := d["reference"].(string); ok {
		parts = append(parts, ref)
	} else {
		switch id := d["id"].(type) {
		case nil:
			parts = append(parts, "")
		case bool:
			if id {
				parts = append(parts, "true")
			} else {
				parts = append(parts, "")
			}
		case string:
			parts = append(parts, id)
		default:
			parts = append(parts, fmt.Sprint(id))
		}
	}
	if strings.Contains(name, ".milestone.") {
		mid, ok := d["milestoneId"].(string)
		if !ok {
			if nested, isMap := d["milestone"].(map[string]any); isMap {
				mid, _ = nested["milestoneId"].(string)
			}
		}
		parts = append(parts, mid)
	}
	ts, tsIsString := d["timestamp"].(string)
	if strings.HasSuffix(name, ".failed") || (parts[1] == "" && tsIsString) {
		parts = append(parts, ts)
	}
	return strings.Join(parts, ":")
}
