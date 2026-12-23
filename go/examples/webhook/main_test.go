package main

import (
	"crypto/hmac"
	"crypto/sha256"
	"encoding/hex"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

const secret = "sk_test_example_webhook_key_0001" // made up

func sign(body string) string {
	m := hmac.New(sha256.New, []byte(secret))
	m.Write([]byte(body))
	return hex.EncodeToString(m.Sum(nil))
}

func TestHandler(t *testing.T) {
	h := Handler([]string{"sk_test_example_new_key", secret})
	body := `{"timestamp":"2027-01-04T10:05:00Z","event":"payout.successful","reference":"r1","amount":1500.50}`
	post := func(body, sig string) int {
		req := httptest.NewRequest(http.MethodPost, "/webhooks/paypetal", strings.NewReader(body))
		if sig != "" {
			req.Header.Set("X-PayPetal-Signature", sig)
		}
		rec := httptest.NewRecorder()
		h.ServeHTTP(rec, req)
		return rec.Code
	}
	if got := post(body, sign(body)); got != 200 {
		t.Fatalf("valid: %d", got)
	}
	if got := post(body, sign(body)); got != 200 {
		t.Fatalf("duplicate: %d", got)
	}
	if got := post(body, sign(body+" ")); got != 400 {
		t.Fatalf("bad signature: %d", got)
	}
	if got := post(body, ""); got != 400 {
		t.Fatalf("missing signature: %d", got)
	}
	rec := httptest.NewRecorder()
	h.ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/webhooks/paypetal", nil))
	if rec.Code != 405 {
		t.Fatalf("GET: %d", rec.Code)
	}
}
