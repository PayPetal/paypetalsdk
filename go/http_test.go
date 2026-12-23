package paypetal_test

import (
	"bufio"
	"context"
	"errors"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"strconv"
	"strings"
	"sync/atomic"
	"testing"
	"time"

	paypetal "github.com/PayPetal/paypetal-go"
)

// These tests use the real HTTP transport against local servers.

const loginBody = `{"status":"success","responseCode":"00","message":"Successful","responseData":{"accessToken":"tok_http_1","expireAt":"2099-01-01T00:00:00Z"}}`

func realClient(t *testing.T, base string, mods ...func(*paypetal.Config)) *paypetal.Client {
	t.Helper()
	cfg := paypetal.Config{Environment: paypetal.Sandbox, BaseURL: base, AppID: testApp, SecretKey: testSecret,
		Timeout: 300 * time.Millisecond, MaxRetries: paypetal.Int(1)}
	for _, m := range mods {
		m(&cfg)
	}
	c, err := paypetal.NewClient(cfg)
	if err != nil {
		t.Fatal(err)
	}
	return c
}

func TestHTTPLoginThenCallWithExactMoneyAndHeaders(t *testing.T) {
	var gotAuth, gotUA, gotCT, gotBody atomic.Value
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		b, _ := io.ReadAll(r.Body)
		if r.URL.Path == "/api/auth/login" {
			_, _ = io.WriteString(w, loginBody)
			return
		}
		gotAuth.Store(r.Header.Get("Authorization"))
		gotUA.Store(r.Header.Get("User-Agent"))
		gotCT.Store(r.Header.Get("Content-Type"))
		gotBody.Store(string(b))
		w.Header().Set("X-Request-Id", "req_1")
		_, _ = io.WriteString(w, `{"status":"success","responseCode":"00","message":"ok","responseData":{"id":"po_1","reference":"ref-1","amount":1500.50,"fee":10.75,"status":"PENDING"}}`)
	}))
	defer srv.Close()
	var res paypetal.Response
	p, err := realClient(t, srv.URL, func(c *paypetal.Config) { c.UserAgentSuffix = "shop/1.0" }).Payouts.Create(
		context.Background(), &paypetal.PayoutCreateParams{SourceID: "wallet-1", Amount: "1500.50", BankCode: "058",
			AccountNumber: "0123456789", Reference: "ref-1"}, paypetal.CaptureResponse(&res))
	if err != nil {
		t.Fatal(err)
	}
	if p.Amount != "1500.50" || p.Fee != "10.75" || res.StatusCode != 200 || res.Headers["x-request-id"] != "req_1" {
		t.Fatalf("%+v %+v", p, res)
	}
	if gotAuth.Load() != "Bearer tok_http_1" || gotCT.Load() != "application/json" ||
		!strings.HasPrefix(gotUA.Load().(string), "paypetal-go/"+paypetal.Version+" go") ||
		!strings.HasSuffix(gotUA.Load().(string), " shop/1.0") {
		t.Fatalf("headers: %v %v %v", gotAuth.Load(), gotCT.Load(), gotUA.Load())
	}
	if !strings.Contains(gotBody.Load().(string), `"amount":"1500.50"`) {
		t.Fatalf("body %v", gotBody.Load())
	}
}

func TestHTTPTimeoutOnAnUnsafeCallIsOutcomeUnknownAndNotRetried(t *testing.T) {
	var calls atomic.Int32
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path == "/api/auth/login" {
			_, _ = io.WriteString(w, loginBody)
			return
		}
		calls.Add(1)
		select {
		case <-time.After(2 * time.Second):
		case <-r.Context().Done():
		}
	}))
	defer srv.Close()
	_, err := realClient(t, srv.URL).Customers.Create(context.Background(), &paypetal.CustomerCreateParams{
		Fullname: "Ada Test", Email: "ada@example.com", PhoneNumber: "+2348000000001"})
	e := asError(t, err)
	if e.Kind != paypetal.KindConnection || e.Code != "timeout" || !e.OutcomeUnknown || calls.Load() != 1 {
		t.Fatalf("%+v calls=%d", e, calls.Load())
	}
	if !strings.Contains(e.Message, "client.Customers.List") {
		t.Fatalf("no check hint: %s", e.Message)
	}
}

func TestHTTPContextDeadlineIsHonoured(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path == "/api/auth/login" {
			_, _ = io.WriteString(w, loginBody)
			return
		}
		select {
		case <-time.After(2 * time.Second):
		case <-r.Context().Done():
		}
	}))
	defer srv.Close()
	ctx, cancel := context.WithTimeout(context.Background(), 100*time.Millisecond)
	defer cancel()
	start := time.Now()
	_, err := realClient(t, srv.URL, func(c *paypetal.Config) { c.Timeout = 5 * time.Second }).Banks.List(ctx)
	e := asError(t, err)
	if e.Code != "timeout" || e.OutcomeUnknown || time.Since(start) > time.Second {
		t.Fatalf("%+v after %v", e, time.Since(start))
	}
}

func TestHTTPConnectionRefusedIsNotSentAndRetried(t *testing.T) {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	addr := ln.Addr().String()
	_ = ln.Close()
	_, err = realClient(t, "http://"+addr).Customers.Delete(context.Background(), "cust_a1b2c3d4e5f6g7")
	e := asError(t, err)
	if e.Kind != paypetal.KindConnection || e.Code != "connection_failed" || e.OutcomeUnknown {
		t.Fatalf("%+v", e)
	}
}

func TestHTTPResetAfterTheRequestIsOutcomeUnknownForUnsafeCalls(t *testing.T) {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer ln.Close()
	var requests atomic.Int32
	go func() {
		for {
			conn, err := ln.Accept()
			if err != nil {
				return
			}
			go func(conn net.Conn) {
				defer conn.Close()
				br := bufio.NewReader(conn)
				for {
					req, err := http.ReadRequest(br)
					if err != nil {
						return
					}
					_, _ = io.Copy(io.Discard, req.Body)
					if req.URL.Path == "/api/auth/login" {
						_, _ = io.WriteString(conn, "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "+
							strconv.Itoa(len(loginBody))+"\r\n\r\n"+loginBody)
						continue
					}
					requests.Add(1)
					if tc, ok := conn.(*net.TCPConn); ok {
						_ = tc.SetLinger(0) // RST instead of FIN
					}
					return
				}
			}(conn)
		}
	}()
	_, err = realClient(t, "http://"+ln.Addr().String()).Payouts.Authorize(context.Background(), "po_1", "123456")
	e := asError(t, err)
	if e.Kind != paypetal.KindConnection || !e.OutcomeUnknown || requests.Load() != 1 {
		t.Fatalf("%+v requests=%d", e, requests.Load())
	}
	if e.Code != "connection_reset" && e.Code != "timeout" {
		t.Fatalf("code %s", e.Code)
	}
	if strings.Contains(e.Message, "123456") {
		t.Fatal("code leaked")
	}
}

func TestHTTPRedirectsAreNotFollowed(t *testing.T) {
	var followed atomic.Int32
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch {
		case r.URL.Path == "/r/api/auth/login":
			http.Redirect(w, r, "/elsewhere", http.StatusFound)
		default:
			followed.Add(1)
			_, _ = io.WriteString(w, loginBody)
		}
	}))
	defer srv.Close()
	_, err := realClient(t, srv.URL+"/r").Banks.List(context.Background())
	e := asError(t, err)
	if e.HTTPStatus != 302 || followed.Load() != 0 {
		t.Fatalf("%+v followed=%d", e, followed.Load())
	}
	if !errors.Is(err, paypetal.ErrAuthentication) && !errors.Is(err, paypetal.ErrServer) {
		t.Fatalf("kind %v", e.Kind)
	}
}

func TestHTTPCallerHTTPClientIsNotModified(t *testing.T) {
	hc := &http.Client{Timeout: time.Hour}
	_ = realClient(t, "https://api.example.com", func(c *paypetal.Config) { c.HTTPClient = hc })
	if hc.Timeout != time.Hour || hc.CheckRedirect != nil {
		t.Fatal("the caller's http.Client was modified")
	}
}
