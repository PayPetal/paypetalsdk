package paypetal_test

import (
	"context"
	"crypto/rand"
	"encoding/hex"
	"errors"
	"os"
	"testing"
	"time"

	paypetal "github.com/PayPetal/paypetal-go"
)

// These tests call the real SANDBOX. They run only when PAYPETAL_SANDBOX_APP_ID and
// PAYPETAL_SANDBOX_SECRET_KEY are set, and never touch production:
//
//	go test -run TestLive -v ./

func liveClient(t *testing.T) *paypetal.Client {
	t.Helper()
	appID, secret := os.Getenv("PAYPETAL_SANDBOX_APP_ID"), os.Getenv("PAYPETAL_SANDBOX_SECRET_KEY")
	if appID == "" || secret == "" {
		t.Skip("sandbox credentials not set")
	}
	c, err := paypetal.NewClient(paypetal.Config{Environment: paypetal.Sandbox, AppID: appID, SecretKey: secret})
	if err != nil {
		t.Fatal(err)
	}
	if c.BaseURL() != "https://sandbox.paypetalhq.xyz" {
		t.Fatalf("not sandbox: %s", c.BaseURL())
	}
	return c
}

func liveCtx(t *testing.T) context.Context {
	ctx, cancel := context.WithTimeout(context.Background(), time.Minute)
	t.Cleanup(cancel)
	return ctx
}

func TestLiveLoginAndReadPayoutWallet(t *testing.T) {
	c := liveClient(t)
	w, err := c.Payouts.GetWallet(liveCtx(t))
	if err != nil || w.ID == "" {
		t.Fatalf("%v %+v", err, w)
	}
}

func TestLiveListCustomers(t *testing.T) {
	c := liveClient(t)
	if _, err := c.Customers.List(liveCtx(t), &paypetal.ListParams{Size: paypetal.Int(5)}); err != nil {
		t.Fatal(err)
	}
}

func TestLiveCreatePaymentLinkIsIdempotent(t *testing.T) {
	c := liveClient(t)
	ctx := liveCtx(t)
	b := make([]byte, 16)
	_, _ = rand.Read(b)
	p := &paypetal.PaymentCreateParams{Amount: "100.00", Description: "SDK live test",
		RedirectURL: "https://example.com/return", Reference: "pp_sdk_" + hex.EncodeToString(b)}
	a, err := c.Payments.Create(ctx, p)
	if err != nil {
		t.Fatal(err)
	}
	again, err := c.Payments.Create(ctx, p)
	if err != nil || again.PaymentURL != a.PaymentURL {
		t.Fatalf("%v %s != %s", err, again.PaymentURL, a.PaymentURL)
	}
	txn, err := c.Transactions.Retrieve(ctx, p.Reference)
	if err != nil || txn.Reference != p.Reference {
		t.Fatalf("%v %+v", err, txn)
	}
}

func TestLiveUnknownPayoutIsNotFound(t *testing.T) {
	c := liveClient(t)
	_, err := c.Payouts.Retrieve(liveCtx(t), "po_does_not_exist_sdk_test")
	if !errors.Is(err, paypetal.ErrNotFound) {
		t.Fatalf("got %v", err)
	}
}
