package paypetal

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"math"
	"math/rand/v2"
	"net/http"
	"strconv"
	"strings"
	"time"
	"unicode/utf8"

	"github.com/PayPetal/paypetal-go/internal/jsonx"
)

const loginPath = "/api/auth/login"

// clock is time, sleeping and jitter, injectable for tests.
type clock interface {
	Now() time.Time
	Sleep(ctx context.Context, d time.Duration) error
	Random() float64
}

type systemClock struct{}

func (systemClock) Now() time.Time { return time.Now() }

func (systemClock) Sleep(ctx context.Context, d time.Duration) error {
	if d <= 0 {
		return ctx.Err()
	}
	t := time.NewTimer(d)
	defer t.Stop()
	select {
	case <-t.C:
		return nil
	case <-ctx.Done():
		return ctx.Err()
	}
}

func (systemClock) Random() float64 { return rand.Float64() }

// policy is how a call may be retried after a timeout, a reset or a 5xx. Whatever the policy, 429s
// (after Retry-After), requests that provably never reached the server, and one 401 after re-login are
// retried: none of them can have taken effect.
type policy int

const (
	policyRead       policy = iota + 1 // no side effects: always retried
	policyIdempotent                   // the server deduplicates on the pinned reference: retried
	policyUnsafe                       // never retried; the error is flagged outcome-unknown
)

type requestSpec struct {
	method              string
	path                string
	policy              policy
	query               [][2]string
	body                any
	reference           string
	outcomeUnknownCodes []string
	outcomeUnknownOn5xx bool
	checkHint           string
	noAuth              bool
}

type engineConfig struct {
	baseURL       string
	timeout       time.Duration
	maxRetries    int
	maxRetryAfter time.Duration
	userAgent     string
	clock         clock
	logger        *slog.Logger
	secrets       func() []string
}

type requester struct {
	cfg       *engineConfig
	transport transport
	tokens    *tokenManager // nil for the login requester
}

// apiResult is a successful response.
type apiResult struct {
	data         any
	status       int
	headers      map[string]string
	responseCode string
	message      string
}

func (r *requester) request(ctx context.Context, spec *requestSpec) (*apiResult, error) {
	if ctx == nil {
		ctx = context.Background()
	}
	var body []byte
	if spec.body != nil {
		b, err := jsonx.Encode(spec.body)
		if err != nil {
			if errors.Is(err, jsonx.ErrBadText) {
				return nil, validationError("", "The request contains text that is not valid UTF-8.",
					spec.reference, "invalid_encoding")
			}
			return nil, validationError("metadata",
				"metadata values must be strings, numbers, booleans, nil, slices or maps with string keys.",
				spec.reference, "invalid_parameter")
		}
		body = b
	}
	retries := 0
	reauthed := false
	lastMayHaveRun := false
	for {
		if ctx.Err() != nil {
			return nil, r.callerDoneError(spec, ctx, lastMayHaveRun)
		}
		var token *StoredToken
		if !spec.noAuth {
			if r.tokens == nil {
				panic("paypetal: login requester cannot send authenticated requests")
			}
			t, err := r.tokens.get(ctx, spec.reference)
			if err != nil {
				var pe *Error
				if errors.As(err, &pe) {
					return nil, pe
				}
				return nil, r.callerDoneError(spec, ctx, false)
			}
			token = t
		}
		res, fail := r.transport.send(ctx, spec.method, r.url(spec), r.headers(token, body != nil), body,
			r.cfg.timeout)
		if fail != nil {
			if fail.kind == callerDone {
				return nil, r.callerDoneError(spec, ctx, fail.mayHaveRun)
			}
			mayHaveRun := fail.kind != notSent
			if (!mayHaveRun || spec.policy != policyUnsafe) && retries < r.cfg.maxRetries {
				delay := r.backoff(retries)
				r.log(ctx, "retry", spec, slog.Int("attempt", retries+1), slog.Duration("delay", delay),
					slog.String("reason", fail.kind.String()))
				retries++
				lastMayHaveRun = mayHaveRun
				if err := r.cfg.clock.Sleep(ctx, delay); err != nil {
					return nil, r.callerDoneError(spec, ctx, lastMayHaveRun)
				}
				continue
			}
			return nil, r.connectionError(spec, fail.kind, mayHaveRun && spec.policy != policyRead)
		}
		r.log(ctx, "response", spec, slog.Int("status", res.status))

		if res.status == http.StatusUnauthorized && !spec.noAuth && token != nil && !reauthed {
			reauthed = true
			r.tokens.invalidate(ctx, token)
			r.log(ctx, "relogin", spec)
			continue
		}

		if res.status == http.StatusTooManyRequests {
			ra, ok := parseRetryAfter(res.headers["retry-after"], r.cfg.clock.Now())
			if retries < r.cfg.maxRetries && (!ok || time.Duration(ra)*time.Second <= r.cfg.maxRetryAfter) {
				delay := r.backoff(retries)
				if ok {
					delay = time.Duration(ra) * time.Second
				}
				r.log(ctx, "retry", spec, slog.Int("attempt", retries+1), slog.Duration("delay", delay),
					slog.String("reason", "rate_limited"))
				retries++
				lastMayHaveRun = false
				if err := r.cfg.clock.Sleep(ctx, delay); err != nil {
					return nil, r.callerDoneError(spec, ctx, false)
				}
				continue
			}
			return nil, r.apiError(spec, res, false)
		}

		if ok := success(res); ok != nil {
			return ok, nil
		}
		gatewayOrServer := res.status >= 500 || (res.status >= 200 && res.status < 300)
		if gatewayOrServer && spec.policy != policyUnsafe && retries < r.cfg.maxRetries && res.status != 501 {
			delay := r.backoff(retries)
			r.log(ctx, "retry", spec, slog.Int("attempt", retries+1), slog.Duration("delay", delay),
				slog.String("reason", "http_"+strconv.Itoa(res.status)))
			retries++
			lastMayHaveRun = true
			if err := r.cfg.clock.Sleep(ctx, delay); err != nil {
				return nil, r.callerDoneError(spec, ctx, true)
			}
			continue
		}
		return nil, r.apiError(spec, res, gatewayOrServer && spec.policy != policyRead)
	}
}

func (k failureKind) String() string {
	switch k {
	case notSent:
		return "not_sent"
	case timedOut:
		return "timeout"
	case callerDone:
		return "caller_done"
	default:
		return "reset"
	}
}

func (r *requester) backoff(retry int) time.Duration {
	ceiling := math.Min(8, 0.5*math.Pow(2, float64(retry)))
	return time.Duration(math.Round(r.cfg.clock.Random()*ceiling*1000)) * time.Millisecond
}

func (r *requester) url(spec *requestSpec) string {
	var b strings.Builder
	b.WriteString(r.cfg.baseURL)
	b.WriteString(spec.path)
	for i, kv := range spec.query {
		if i == 0 {
			b.WriteByte('?')
		} else {
			b.WriteByte('&')
		}
		b.WriteString(escape(kv[0]))
		b.WriteByte('=')
		b.WriteString(escape(kv[1]))
	}
	return b.String()
}

func (r *requester) headers(token *StoredToken, hasBody bool) map[string]string {
	h := map[string]string{"Accept": "application/json", "User-Agent": r.cfg.userAgent}
	if hasBody {
		h["Content-Type"] = "application/json"
	}
	if token != nil {
		h["Authorization"] = "Bearer " + token.AccessToken
	}
	return h
}

func (r *requester) log(ctx context.Context, event string, spec *requestSpec, attrs ...slog.Attr) {
	if r.cfg.logger == nil || !r.cfg.logger.Enabled(ctx, slog.LevelDebug) {
		return
	}
	all := append([]slog.Attr{slog.String("method", spec.method), slog.String("path", spec.path)}, attrs...)
	r.cfg.logger.LogAttrs(ctx, slog.LevelDebug, "paypetal "+event, all...)
}

func parseRetryAfter(v string, now time.Time) (int64, bool) {
	v = strings.TrimSpace(v)
	if v == "" {
		return 0, false
	}
	if strings.Trim(v, "0123456789") == "" {
		n, err := strconv.ParseInt(v, 10, 64)
		if err != nil {
			return math.MaxInt32, true
		}
		return n, true
	}
	t, err := http.ParseTime(v)
	if err != nil {
		return 0, false
	}
	return max(0, int64(math.Ceil(t.Sub(now).Seconds()))), true
}

func parseBody(b []byte) (any, bool) {
	if len(b) == 0 {
		return nil, false
	}
	v, err := jsonx.Parse(b)
	if err != nil {
		return nil, false
	}
	switch v.(type) {
	case map[string]any, []any:
		return v, true
	}
	return nil, false
}

func success(res *transportResponse) *apiResult {
	if res.status < 200 || res.status >= 300 {
		return nil
	}
	v, ok := parseBody(res.body)
	env, isMap := v.(map[string]any)
	if !ok || !isMap || env["status"] != "success" {
		return nil
	}
	rc, _ := env["responseCode"].(string)
	msg, _ := env["message"].(string)
	return &apiResult{data: jsonx.NormalizeMetadata(env["responseData"]), status: res.status,
		headers: res.headers, responseCode: rc, message: msg}
}

func outcomeMessage(base string, spec *requestSpec) string {
	hint := " Check its state before retrying."
	if spec.checkHint != "" {
		hint = " Check its state with " + spec.checkHint + " before retrying."
	}
	return base + " The request may have succeeded." + hint
}

func (r *requester) connectionError(spec *requestSpec, kind failureKind, outcomeUnknown bool) *Error {
	var base, code string
	switch kind {
	case notSent:
		base, code = "Could not connect to PayPetal (the request was not sent).", "connection_failed"
	case timedOut:
		base, code = "Timed out waiting for PayPetal to respond.", "timeout"
	default:
		base, code = "The connection to PayPetal failed before a response was received.", "connection_reset"
	}
	if outcomeUnknown {
		base = outcomeMessage(base, spec)
	}
	return &Error{Kind: KindConnection, Code: code, Message: r.scrub(base), Reference: spec.reference,
		OutcomeUnknown: outcomeUnknown}
}

// callerDoneError: the caller's context ended. Never retried.
func (r *requester) callerDoneError(spec *requestSpec, ctx context.Context, mayHaveRun bool) *Error {
	outcomeUnknown := mayHaveRun && spec.policy != policyRead && spec.method != http.MethodGet
	code, base := "canceled", "The request was cancelled before PayPetal responded."
	if errors.Is(ctx.Err(), context.DeadlineExceeded) {
		code, base = "timeout", "The context deadline passed before PayPetal responded."
	}
	if outcomeUnknown {
		base = outcomeMessage(base, spec)
	}
	return &Error{Kind: KindConnection, Code: code, Message: r.scrub(base), Reference: spec.reference,
		OutcomeUnknown: outcomeUnknown}
}

func (r *requester) apiError(spec *requestSpec, res *transportResponse, ambiguous bool) *Error {
	parsed, ok := parseBody(res.body)
	env, _ := parsed.(map[string]any)
	data, _ := env["responseData"].(map[string]any)
	str := func(m map[string]any, k string) string { s, _ := m[k].(string); return s }
	errType := str(data, "type")
	code := str(data, "code")
	if !ok {
		code = "non_json_response"
	}
	param := str(data, "param")
	status := res.status
	message := str(data, "message")
	if message == "" {
		message = str(env, "message")
	}
	if message == "" {
		if ok {
			message = fmt.Sprintf("PayPetal returned HTTP %d.", status)
		} else {
			message = fmt.Sprintf("PayPetal returned HTTP %d with a non-JSON body.", status)
		}
	}
	special := (code != "" && contains(spec.outcomeUnknownCodes, code)) || (spec.outcomeUnknownOn5xx && status >= 500)
	outcomeUnknown := spec.method != http.MethodGet && (ambiguous || special)
	if outcomeUnknown {
		message = outcomeMessage(message, spec)
	}
	kind := kindFor(errType, status)
	if spec.noAuth && spec.path == loginPath && status != 429 && status < 500 {
		kind = KindAuthentication
	}
	if !ok && status < 500 && status != 429 && status != 401 && status != 404 {
		kind = KindServer
	}
	var raw any
	if ok {
		if data != nil {
			raw = r.scrubDeep(data)
		}
	} else {
		text := res.body
		if len(text) > 500 {
			text = text[:500]
		}
		raw = r.scrub(strings.ToValidUTF8(string(text), "�"))
	}
	e := &Error{Kind: kind, HTTPStatus: status, Type: errType, Code: code, Param: param,
		Message: r.scrub(message), Reference: spec.reference, OutcomeUnknown: outcomeUnknown,
		Headers: res.headers, Raw: raw}
	if kind == KindRateLimit {
		if ra, ok := parseRetryAfter(res.headers["retry-after"], r.cfg.clock.Now()); ok {
			n := int(min(ra, math.MaxInt32))
			e.RetryAfter = &n
		}
	}
	return e
}

func contains(list []string, s string) bool {
	for _, x := range list {
		if x == s {
			return true
		}
	}
	return false
}

func kindFor(errType string, status int) Kind {
	switch {
	case status == 429:
		return KindRateLimit
	case status == 401:
		return KindAuthentication
	}
	switch errType {
	case "validation_error":
		return KindValidation
	case "resource_not_found", "not_found_error":
		return KindNotFound
	case "conflict_error":
		return KindConflict
	case "payment_error":
		return KindPayment
	case "authentication_error":
		return KindAuthentication
	case "rate_limit_error":
		return KindRateLimit
	case "invalid_request_error":
		return KindInvalidRequest
	case "server_error", "api_error":
		return KindServer
	}
	switch {
	case status == 404:
		return KindNotFound
	case status == 409:
		return KindConflict
	case status == 403:
		return KindAuthentication
	case status >= 500:
		return KindServer
	case status >= 400:
		return KindInvalidRequest
	}
	return KindServer
}

func (r *requester) scrub(s string) string {
	for _, secret := range r.cfg.secrets() {
		if utf8.RuneCountInString(secret) >= 4 {
			s = strings.ReplaceAll(s, secret, "[REDACTED]")
		}
	}
	return s
}

func (r *requester) scrubDeep(v any) any {
	switch x := v.(type) {
	case string:
		return r.scrub(x)
	case []any:
		out := make([]any, len(x))
		for i, e := range x {
			out[i] = r.scrubDeep(e)
		}
		return out
	case map[string]any:
		out := make(map[string]any, len(x))
		for k, e := range x {
			out[r.scrub(k)] = r.scrubDeep(e)
		}
		return out
	}
	return v
}
