package paypetal

import (
	"errors"
	"fmt"
)

// Kind classifies an Error. It is chosen from the API's type field, then from the HTTP status, never
// from the message.
type Kind int

const (
	// KindValidation: a field is missing or invalid. Also returned locally, before anything is sent.
	KindValidation Kind = iota + 1
	// KindNotFound: the object or endpoint does not exist (HTTP 404).
	KindNotFound
	// KindConflict: the request conflicts with the current state, such as a duplicate.
	KindConflict
	// KindPayment: a payment rule rejected the request (insufficient balance, expired code, ...).
	KindPayment
	// KindAuthentication: login failed or the access token was rejected.
	KindAuthentication
	// KindRateLimit: too many requests (HTTP 429). See Error.RetryAfter.
	KindRateLimit
	// KindInvalidRequest: the request is not valid in this context (wrong method, wrong state).
	KindInvalidRequest
	// KindServer: PayPetal returned a server error (5xx) or a response the SDK could not read.
	KindServer
	// KindConnection: no response was received: DNS, connection, TLS, timeout, reset or cancellation.
	KindConnection
	// KindSignatureVerification: a webhook signature did not match, or the payload was malformed.
	KindSignatureVerification
)

var kindNames = map[Kind]string{
	KindValidation:            "validation",
	KindNotFound:              "not_found",
	KindConflict:              "conflict",
	KindPayment:               "payment",
	KindAuthentication:        "authentication",
	KindRateLimit:             "rate_limit",
	KindInvalidRequest:        "invalid_request",
	KindServer:                "server",
	KindConnection:            "connection",
	KindSignatureVerification: "signature_verification",
}

// String returns the kind's name, such as "not_found".
func (k Kind) String() string {
	if n, ok := kindNames[k]; ok {
		return n
	}
	return fmt.Sprintf("Kind(%d)", int(k))
}

// Sentinels for errors.Is: errors.Is(err, paypetal.ErrNotFound).
var (
	ErrValidation            = errors.New("paypetal: validation error")
	ErrNotFound              = errors.New("paypetal: not found")
	ErrConflict              = errors.New("paypetal: conflict")
	ErrPayment               = errors.New("paypetal: payment error")
	ErrAuthentication        = errors.New("paypetal: authentication error")
	ErrRateLimit             = errors.New("paypetal: rate limited")
	ErrInvalidRequest        = errors.New("paypetal: invalid request")
	ErrServer                = errors.New("paypetal: server error")
	ErrConnection            = errors.New("paypetal: connection error")
	ErrSignatureVerification = errors.New("paypetal: webhook signature verification failed")
)

var kindSentinels = map[Kind]error{
	KindValidation:            ErrValidation,
	KindNotFound:              ErrNotFound,
	KindConflict:              ErrConflict,
	KindPayment:               ErrPayment,
	KindAuthentication:        ErrAuthentication,
	KindRateLimit:             ErrRateLimit,
	KindInvalidRequest:        ErrInvalidRequest,
	KindServer:                ErrServer,
	KindConnection:            ErrConnection,
	KindSignatureVerification: ErrSignatureVerification,
}

// Error is every error the SDK returns. Use errors.As to read it:
//
//	var pe *paypetal.Error
//	if errors.As(err, &pe) && pe.OutcomeUnknown { /* check the object's state first */ }
//
// Branch on Code or Kind; show Message to people. An Error never wraps the underlying HTTP error,
// which holds the request and so your access token.
type Error struct {
	Kind Kind
	// HTTPStatus of the response, or 0 when no response was received.
	HTTPStatus int
	// Type is the error class reported by the API, such as "validation_error".
	Type string
	// Code is a machine-readable error code, such as "insufficient_balance". Branch on this.
	Code string
	// Param is the request field the error refers to, when known.
	Param string
	// Message is a human-readable description. It never contains credentials.
	Message string
	// Reference is the idempotency reference the call used (yours or generated). Reuse it to retry.
	Reference string
	// OutcomeUnknown is true when the request may have taken effect although it failed. Check the
	// object's state (Message says how) before you retry.
	OutcomeUnknown bool
	// RetryAfter is the Retry-After header in seconds for rate-limit errors, or nil.
	RetryAfter *int
	// Headers are the response headers with lower-case names; nil when no response was received.
	Headers map[string]string
	// Raw is the error responseData (or an excerpt of an unreadable body), for debugging. It never
	// contains your credentials.
	Raw any
}

func (e *Error) Error() string { return e.Message }

// Is reports whether target is the sentinel for this error's Kind, such as ErrNotFound.
func (e *Error) Is(target error) bool {
	return target != nil && kindSentinels[e.Kind] == target
}

func validationError(param, message, reference, code string) *Error {
	return &Error{Kind: KindValidation, Type: "validation_error", Code: code, Param: param,
		Message: message, Reference: reference}
}

func invalidParam(param, message, reference string) *Error {
	return validationError(param, message, reference, "invalid_parameter")
}
