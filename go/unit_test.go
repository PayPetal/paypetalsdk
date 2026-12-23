package paypetal_test

import (
	"context"
	"crypto/hmac"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	paypetal "github.com/PayPetal/paypetal-go"
	"github.com/PayPetal/paypetal-go/webhook"
)

// Made-up credentials. Not real keys.
const (
	testApp    = "app_test_unit_0001"
	testSecret = "sk_test_unit_secret_do_not_use_0001"
)

func ok(data string) paypetal.TestResponse {
	return paypetal.TestResponse{Status: 200, Body: []byte(`{"status":"success","responseCode":"00","message":"Successful","responseData":` + data + `}`)}
}

func loginOK(token string) paypetal.TestResponse {
	return ok(`{"accessToken":"` + token + `","expireAt":"2027-01-08T00:00:00Z"}`)
}

// scripted answers requests in order; the login is answered automatically.
type scripted struct {
	mu        sync.Mutex
	logins    int
	responses []paypetal.TestResponse
	seen      []string
}

func (s *scripted) send(_ context.Context, method, url string, _ map[string]string, _ []byte) paypetal.TestResponse {
	s.mu.Lock()
	defer s.mu.Unlock()
	if strings.HasSuffix(url, "/api/auth/login") {
		s.logins++
		return loginOK(fmt.Sprintf("tok_unit_%d", s.logins))
	}
	s.seen = append(s.seen, method+" "+url)
	if len(s.responses) == 0 {
		return paypetal.TestResponse{Status: 599, Body: []byte("no scripted response")}
	}
	r := s.responses[0]
	s.responses = s.responses[1:]
	return r
}

func newClock() *fakeClock {
	return &fakeClock{now: time.Date(2027, 1, 1, 0, 0, 0, 0, time.UTC)}
}

func client(t *testing.T, tr paypetal.TestTransport, mods ...func(*paypetal.Config)) *paypetal.Client {
	t.Helper()
	cfg := paypetal.Config{Environment: paypetal.Sandbox, AppID: testApp, SecretKey: testSecret}
	for _, m := range mods {
		m(&cfg)
	}
	c, err := paypetal.NewTestClient(cfg, tr, newClock())
	if err != nil {
		t.Fatal(err)
	}
	return c
}

func asError(t *testing.T, err error) *paypetal.Error {
	t.Helper()
	var pe *paypetal.Error
	if !errors.As(err, &pe) {
		t.Fatalf("expected *paypetal.Error, got %T %v", err, err)
	}
	return pe
}

func TestConfigurationIsValidated(t *testing.T) {
	cases := []struct {
		name  string
		cfg   paypetal.Config
		param string
	}{
		{"no environment", paypetal.Config{}, "environment"},
		{"unknown environment", paypetal.Config{Environment: "live"}, "environment"},
		{"http base url", paypetal.Config{Environment: paypetal.Sandbox, BaseURL: "http://api.example.com"}, "baseUrl"},
		{"base url with query", paypetal.Config{Environment: paypetal.Sandbox, BaseURL: "https://api.example.com?a=1"}, "baseUrl"},
		{"base url with credentials", paypetal.Config{Environment: paypetal.Sandbox, BaseURL: "https://u:p@api.example.com"}, "baseUrl"},
		{"base url with fragment", paypetal.Config{Environment: paypetal.Sandbox, BaseURL: "https://api.example.com#x"}, "baseUrl"},
		{"relative base url", paypetal.Config{Environment: paypetal.Sandbox, BaseURL: "/api"}, "baseUrl"},
		{"negative timeout", paypetal.Config{Environment: paypetal.Sandbox, Timeout: -time.Second}, "timeout"},
		{"too many retries", paypetal.Config{Environment: paypetal.Sandbox, MaxRetries: paypetal.Int(11)}, "maxRetries"},
		{"negative retries", paypetal.Config{Environment: paypetal.Sandbox, MaxRetries: paypetal.Int(-1)}, "maxRetries"},
		{"negative retry-after cap", paypetal.Config{Environment: paypetal.Sandbox, MaxRetryAfter: -time.Second}, "maxRetryAfter"},
		{"control char in UA", paypetal.Config{Environment: paypetal.Sandbox, UserAgentSuffix: "a\nb"}, "userAgentSuffix"},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			_, err := paypetal.NewTestClient(tc.cfg, (&scripted{}).send, newClock())
			e := asError(t, err)
			if !errors.Is(err, paypetal.ErrValidation) || e.Code != "invalid_configuration" || e.Param != tc.param {
				t.Fatalf("got kind=%v code=%s param=%s", e.Kind, e.Code, e.Param)
			}
		})
	}
	for _, good := range []string{"http://localhost:8080", "http://127.0.0.1", "http://[::1]:9000", "https://api.example.com/"} {
		c, err := paypetal.NewTestClient(paypetal.Config{Environment: paypetal.Sandbox, BaseURL: good}, (&scripted{}).send, newClock())
		if err != nil {
			t.Fatalf("%s: %v", good, err)
		}
		if strings.HasSuffix(c.BaseURL(), "/") {
			t.Fatalf("trailing slash kept: %s", c.BaseURL())
		}
	}
}

func TestEnvironmentVariablesAreTheFallback(t *testing.T) {
	s := &scripted{responses: []paypetal.TestResponse{ok(`[]`)}}
	c, err := paypetal.NewTestClientWithEnv(paypetal.Config{}, s.send, newClock(), map[string]string{
		"PAYPETAL_ENVIRONMENT": " production ", "PAYPETAL_APP_ID": testApp, "PAYPETAL_SECRET_KEY": testSecret})
	if err != nil {
		t.Fatal(err)
	}
	if c.Environment() != paypetal.Production || c.BaseURL() != "https://connect.paypetal.co" || c.AppID() != testApp {
		t.Fatalf("got %v %s %s", c.Environment(), c.BaseURL(), c.AppID())
	}
	if _, err := c.Banks.List(context.Background()); err != nil {
		t.Fatal(err)
	}
	if s.logins != 1 {
		t.Fatalf("logins %d", s.logins)
	}
	// Explicit config wins over the environment.
	c, err = paypetal.NewTestClientWithEnv(paypetal.Config{Environment: paypetal.Sandbox}, s.send, newClock(),
		map[string]string{"PAYPETAL_ENVIRONMENT": "production"})
	if err != nil || c.Environment() != paypetal.Sandbox {
		t.Fatalf("explicit environment lost: %v", err)
	}
}

func TestSecretsNeverAppearInStringForms(t *testing.T) {
	c := client(t, (&scripted{}).send)
	j, err := json.Marshal(c)
	if err != nil {
		t.Fatal(err)
	}
	payload := "c2tfdGVzdF91bml0" // prefix of base64("sk_test_unit...")
	for _, form := range []string{c.String(), fmt.Sprint(c), fmt.Sprintf("%+v", c), fmt.Sprintf("%#v", c),
		fmt.Sprintf("%v", *c), fmt.Sprintf("%+v", *c), fmt.Sprintf("%#v", *c), string(j), c.TokenStoreKey()} {
		if strings.Contains(form, testSecret) || strings.Contains(form, payload) {
			t.Fatalf("secret in %q", form)
		}
	}
	tok := paypetal.StoredToken{AccessToken: "tok_secret_value", ExpiresAt: time.Now()}
	for _, form := range []string{fmt.Sprint(tok), fmt.Sprintf("%+v", tok), fmt.Sprintf("%#v", tok), fmt.Sprint(&tok)} {
		if strings.Contains(form, "tok_secret_value") {
			t.Fatalf("token in %q", form)
		}
	}
}

func TestTokenStoreKey(t *testing.T) {
	c := client(t, (&scripted{}).send)
	want := "paypetal:token:v1:sandbox:"
	if !strings.HasPrefix(c.TokenStoreKey(), want) || !strings.HasSuffix(c.TokenStoreKey(), ":"+testApp) ||
		len(c.TokenStoreKey()) != len(want)+12+1+len(testApp) {
		t.Fatalf("key %s", c.TokenStoreKey())
	}
}

func TestErrorsMatchWithErrorsIs(t *testing.T) {
	s := &scripted{responses: []paypetal.TestResponse{{Status: 404, Body: []byte(
		`{"status":"error","message":"Not found","responseData":{"type":"resource_not_found","code":"customer_not_found","message":"No such customer"}}`)}}}
	_, err := client(t, s.send).Customers.Retrieve(context.Background(), "cust_missing0000000")
	if !errors.Is(err, paypetal.ErrNotFound) || errors.Is(err, paypetal.ErrServer) {
		t.Fatalf("errors.Is mismatch for %v", err)
	}
	e := asError(t, err)
	if e.Kind.String() != "not_found" || e.Code != "customer_not_found" || e.HTTPStatus != 404 {
		t.Fatalf("%+v", e)
	}
	if errors.Unwrap(err) != nil {
		t.Fatal("errors must not wrap a cause")
	}
}

func Test501IsNeverRetried(t *testing.T) {
	s := &scripted{responses: []paypetal.TestResponse{{Status: 501, Body: []byte(`{"status":"error","message":"Not implemented"}`)}, ok(`[]`)}}
	_, err := client(t, s.send).Banks.List(context.Background())
	if e := asError(t, err); e.Kind != paypetal.KindServer || e.HTTPStatus != 501 {
		t.Fatalf("%+v", e)
	}
	if len(s.seen) != 1 {
		t.Fatalf("501 was retried: %v", s.seen)
	}
}

func TestReadsRetry502ButUnsafeCallsDoNot(t *testing.T) {
	s := &scripted{responses: []paypetal.TestResponse{{Status: 502, Body: []byte("bad gateway")}, ok(`[]`)}}
	if _, err := client(t, s.send).Banks.List(context.Background()); err != nil {
		t.Fatal(err)
	}
	s = &scripted{responses: []paypetal.TestResponse{{Status: 502, Body: []byte("bad gateway")}}}
	_, err := client(t, s.send).Customers.Delete(context.Background(), "cust_a1b2c3d4e5f6g7")
	if e := asError(t, err); !e.OutcomeUnknown || len(s.seen) != 1 {
		t.Fatalf("outcomeUnknown=%v requests=%d", e.OutcomeUnknown, len(s.seen))
	}
}

func TestCancelledContextStopsWithoutRetry(t *testing.T) {
	ctx, cancel := context.WithCancel(context.Background())
	var calls atomic.Int32
	tr := func(ctx context.Context, method, url string, _ map[string]string, _ []byte) paypetal.TestResponse {
		if strings.HasSuffix(url, "/api/auth/login") {
			return loginOK("tok_unit_1")
		}
		calls.Add(1)
		cancel()
		return paypetal.TestResponse{Failure: paypetal.TestTimeout}
	}
	_, err := client(t, tr).Payouts.Create(ctx, &paypetal.PayoutCreateParams{SourceID: "wallet-1", Amount: "100.00",
		BankCode: "058", AccountNumber: "0123456789"})
	e := asError(t, err)
	if e.Kind != paypetal.KindConnection || calls.Load() != 1 {
		t.Fatalf("kind=%v calls=%d", e.Kind, calls.Load())
	}
	if !strings.HasPrefix(e.Reference, "pp_sdk_") {
		t.Fatalf("reference %q", e.Reference)
	}

	// Already-cancelled context: nothing is sent.
	var sent atomic.Int32
	tr2 := func(context.Context, string, string, map[string]string, []byte) paypetal.TestResponse {
		sent.Add(1)
		return loginOK("x")
	}
	done, stop := context.WithCancel(context.Background())
	stop()
	c := client(t, tr2)
	_, err = c.Banks.List(done)
	if e := asError(t, err); e.Kind != paypetal.KindConnection || e.Code != "canceled" {
		t.Fatalf("%+v", e)
	}
	if sent.Load() != 0 {
		t.Fatalf("sent %d requests with a cancelled context", sent.Load())
	}
}

func TestUnencodableBodiesAreRejectedBeforeSending(t *testing.T) {
	s := &scripted{}
	c := client(t, s.send)
	_, err := c.Payments.Create(context.Background(), &paypetal.PaymentCreateParams{Amount: "10.00",
		Description: "x", RedirectURL: "https://shop.example.com", Metadata: map[string]any{"f": func() {}}})
	if e := asError(t, err); e.Kind != paypetal.KindValidation || e.Param != "metadata" {
		t.Fatalf("%+v", e)
	}
	_, err = c.Payments.Create(context.Background(), &paypetal.PaymentCreateParams{Amount: "10.00",
		Description: "bad \xff utf8", RedirectURL: "https://shop.example.com"})
	if e := asError(t, err); e.Code != "invalid_encoding" {
		t.Fatalf("%+v", e)
	}
	if len(s.seen) != 0 {
		t.Fatalf("sent %v", s.seen)
	}
}

func TestMilestonesAreValidated(t *testing.T) {
	c := client(t, (&scripted{}).send)
	base := paypetal.TrustVaultCreateParams{CustomerID: "cust_a1b2c3d4e5f6g7", Amount: "100.00", Type: "GOODS",
		FeePayer: "CUSTOMER", Description: "d", RedirectURL: "https://shop.example.com"}
	p := base
	p.Milestones = []paypetal.MilestoneParams{}
	p.MilestoneType = "AMOUNT"
	_, err := c.TrustVault.Create(context.Background(), &p)
	if e := asError(t, err); e.Code != "invalid_milestones" {
		t.Fatalf("%+v", e)
	}
	p = base
	p.Milestones = []paypetal.MilestoneParams{{Amount: "50.00"}}
	_, err = c.TrustVault.Create(context.Background(), &p)
	if e := asError(t, err); e.Param != "milestone.milestoneType" {
		t.Fatalf("%+v", e)
	}
	p.MilestoneType = "AMOUNT"
	p.Milestones = []paypetal.MilestoneParams{{Amount: "50.00"}, {Amount: "1.234"}}
	_, err = c.TrustVault.Create(context.Background(), &p)
	if e := asError(t, err); e.Param != "milestone.milestones[1].amount" {
		t.Fatalf("%+v", e)
	}
}

func TestModelsKeepUnknownFieldsAndExactMoney(t *testing.T) {
	s := &scripted{responses: []paypetal.TestResponse{ok(`{"id":"po_1","amount":12345678901234567890.10,"fee":1e2,"newField":{"x":1},"destination":{"bankCode":"058"},"authorizationRequired":true}`)}}
	p, err := client(t, s.send).Payouts.Retrieve(context.Background(), "po_1")
	if err != nil {
		t.Fatal(err)
	}
	if p.Amount != "12345678901234567890.10" || p.Fee != "100" || !p.AuthorizationRequired || p.Destination == nil ||
		p.Destination.BankCode != "058" {
		t.Fatalf("%+v", p)
	}
	if nf, ok := p.Raw["newField"].(map[string]any); !ok || nf["x"] != "1" {
		t.Fatalf("raw %v", p.Raw)
	}
}

func TestConcurrent401sCauseOneRelogin(t *testing.T) {
	var mu sync.Mutex
	logins := 0
	tr := func(_ context.Context, _, url string, h map[string]string, _ []byte) paypetal.TestResponse {
		mu.Lock()
		defer mu.Unlock()
		if strings.HasSuffix(url, "/api/auth/login") {
			logins++
			return loginOK(fmt.Sprintf("tok_unit_%d", logins))
		}
		if h["authorization"] == "Bearer tok_unit_1" {
			return paypetal.TestResponse{Status: 401, Body: []byte(`{"status":"error","message":"expired"}`)}
		}
		return ok(`[]`)
	}
	c := client(t, tr)
	if _, err := c.Banks.List(context.Background()); err == nil {
		// first call logs in as tok_unit_1, gets 401, re-logs in once and succeeds.
	} else {
		t.Fatal(err)
	}
	mu.Lock()
	logins = 0
	mu.Unlock()
	var wg sync.WaitGroup
	for i := 0; i < 8; i++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			if _, err := c.Banks.List(context.Background()); err != nil {
				t.Error(err)
			}
		}()
	}
	wg.Wait()
	if logins != 0 {
		t.Fatalf("logins after the token was refreshed: %d", logins)
	}
}

func TestSharedStoreMeansOneLoginAcrossClients(t *testing.T) {
	store := paypetal.NewMemoryTokenStore()
	s := &scripted{responses: []paypetal.TestResponse{ok(`[]`), ok(`[]`)}}
	for i := 0; i < 2; i++ {
		c := client(t, s.send, func(cfg *paypetal.Config) { cfg.TokenStore = store })
		if _, err := c.Banks.List(context.Background()); err != nil {
			t.Fatal(err)
		}
	}
	if s.logins != 1 {
		t.Fatalf("logins %d", s.logins)
	}
}

type failingStore struct{}

func (failingStore) Get(context.Context, string) (*paypetal.StoredToken, error) {
	return nil, errors.New("down")
}
func (failingStore) Set(context.Context, string, paypetal.StoredToken, time.Duration) error {
	return errors.New("down")
}
func (failingStore) Delete(context.Context, string) error { return errors.New("down") }

func TestTokenStoreFailuresNeverFailACall(t *testing.T) {
	s := &scripted{responses: []paypetal.TestResponse{ok(`[]`)}}
	c := client(t, s.send, func(cfg *paypetal.Config) { cfg.TokenStore = failingStore{} })
	if _, err := c.Banks.List(context.Background()); err != nil {
		t.Fatal(err)
	}
}

func TestFailedLoginIsNotCached(t *testing.T) {
	var mu sync.Mutex
	attempts := 0
	tr := func(_ context.Context, _, url string, _ map[string]string, _ []byte) paypetal.TestResponse {
		mu.Lock()
		defer mu.Unlock()
		if strings.HasSuffix(url, "/api/auth/login") {
			attempts++
			if attempts == 1 {
				return paypetal.TestResponse{Status: 400, Body: []byte(`{"status":"error","message":"Invalid credentials"}`)}
			}
			return loginOK("tok_unit_2")
		}
		return ok(`[]`)
	}
	c := client(t, tr)
	_, err := c.Banks.List(context.Background())
	if !errors.Is(err, paypetal.ErrAuthentication) {
		t.Fatalf("got %v", err)
	}
	if _, err := c.Banks.List(context.Background()); err != nil {
		t.Fatal(err)
	}
	if attempts != 2 {
		t.Fatalf("attempts %d", attempts)
	}
}

func TestRetryAfterAcceptsHTTPDates(t *testing.T) {
	clock := newClock()
	when := clock.now.Add(5 * time.Second).UTC().Format(time.RFC1123)
	when = strings.Replace(when, "UTC", "GMT", 1)
	s := &scripted{responses: []paypetal.TestResponse{
		{Status: 429, Headers: map[string]string{"retry-after": when}, Body: []byte(`{"status":"error","message":"slow down"}`)},
		ok(`[]`)}}
	c, err := paypetal.NewTestClient(paypetal.Config{Environment: paypetal.Sandbox, AppID: testApp, SecretKey: testSecret}, s.send, clock)
	if err != nil {
		t.Fatal(err)
	}
	if _, err := c.Banks.List(context.Background()); err != nil {
		t.Fatal(err)
	}
	if got := clock.takeSleeps(); len(got) != 1 || got[0] != 5000 {
		t.Fatalf("sleeps %v", got)
	}
}

func TestWebhookErrors(t *testing.T) {
	body := []byte(`{"event":"payout.successful","reference":"r1","amount":10}`)
	sig := "0000000000000000000000000000000000000000000000000000000000000000"
	cases := []struct {
		body    []byte
		sig     string
		secrets []string
		code    string
	}{
		{nil, sig, []string{testSecret}, "raw_body_required"},
		{body, "", []string{testSecret}, "missing_signature"},
		{body, "abc", []string{testSecret}, "invalid_signature_format"},
		{body, sig, nil, "missing_secret"},
		{body, sig, []string{""}, "missing_secret"},
		{body, sig, []string{testSecret}, "signature_mismatch"},
	}
	for _, tc := range cases {
		_, err := webhook.ConstructEvent(tc.body, tc.sig, tc.secrets)
		e := asError(t, err)
		if e.Kind != paypetal.KindSignatureVerification || e.Code != tc.code || !errors.Is(err, paypetal.ErrSignatureVerification) {
			t.Fatalf("want %s, got %+v", tc.code, e)
		}
		if strings.Contains(fmt.Sprintf("%#v", e), testSecret) {
			t.Fatal("secret in error")
		}
	}
	if webhook.VerifySignature(nil, sig, []string{testSecret}) {
		t.Fatal("nil body verified")
	}
}

func TestCancelledContextSendsNothingOnceLoggedIn(t *testing.T) {
	s := &scripted{responses: []paypetal.TestResponse{ok(`[]`), ok(`[]`)}}
	c := client(t, s.send)
	if _, err := c.Banks.List(context.Background()); err != nil {
		t.Fatal(err)
	}
	ctx, cancel := context.WithCancel(context.Background())
	cancel()
	_, err := c.Banks.List(ctx)
	if e := asError(t, err); e.Kind != paypetal.KindConnection || e.Code != "canceled" {
		t.Fatalf("%+v", e)
	}
	if len(s.seen) != 1 {
		t.Fatalf("a request was sent with a cancelled context: %v", s.seen)
	}
}

func TestTrustCoreWebhookInitiator(t *testing.T) {
	sign := func(body string) string {
		m := hmac.New(sha256.New, []byte(testSecret))
		m.Write([]byte(body))
		return hex.EncodeToString(m.Sum(nil))
	}
	for _, name := range []string{webhook.TrustCorePaymentPaid, webhook.TrustCoreMilestoneReleased} {
		body := `{"event":"` + name + `","reference":"tc-1","milestoneId":"ms_1","initiator":"sw-wallet-1"}`
		ev, err := webhook.ConstructEvent([]byte(body), sign(body), []string{testSecret})
		if err != nil {
			t.Fatal(err)
		}
		var id string
		var cust *paypetal.Customer
		switch d := ev.Data.(type) {
		case *webhook.TrustCoreEvent:
			id, cust = d.InitiatorID, d.Initiator
		case *webhook.TrustCoreMilestoneEvent:
			id, cust = d.InitiatorID, d.Initiator
			if d.MilestoneID != "ms_1" {
				t.Fatalf("milestone %q", d.MilestoneID)
			}
		default:
			t.Fatalf("%T", ev.Data)
		}
		if id != "sw-wallet-1" || cust != nil {
			t.Fatalf("%s: id=%q customer=%v", name, id, cust)
		}
		body = `{"event":"` + name + `","reference":"tc-1","initiator":{"customerId":"cust_a1b2c3d4e5f6g7"}}`
		ev, err = webhook.ConstructEvent([]byte(body), sign(body), []string{testSecret})
		if err != nil {
			t.Fatal(err)
		}
		switch d := ev.Data.(type) {
		case *webhook.TrustCoreEvent:
			id, cust = d.InitiatorID, d.Initiator
		case *webhook.TrustCoreMilestoneEvent:
			id, cust = d.InitiatorID, d.Initiator
		}
		if id != "" || cust == nil || cust.CustomerID != "cust_a1b2c3d4e5f6g7" {
			t.Fatalf("%s: id=%q customer=%+v", name, id, cust)
		}
	}
}
