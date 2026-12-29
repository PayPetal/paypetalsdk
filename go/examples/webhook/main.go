// A webhook endpoint with net/http.
//
//	PAYPETAL_WEBHOOK_SECRET=... go run ./examples/webhook
package main

import (
	"errors"
	"io"
	"log"
	"net/http"
	"os"
	"sync"

	paypetal "github.com/PayPetal/paypetal-go"
	"github.com/PayPetal/paypetal-go/webhook"
)

func main() {
	http.Handle("/webhooks/paypetal", Handler([]string{os.Getenv("PAYPETAL_WEBHOOK_SECRET")}))
	log.Println("listening on :8080")
	log.Fatal(http.ListenAndServe(":8080", nil))
}

// Handler verifies, de-duplicates and handles PayPetal webhooks. During rotation, pass both secrets.
func Handler(secrets []string) http.Handler {
	var mu sync.Mutex
	seen := map[string]bool{} // use your database in production
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost {
			w.WriteHeader(http.StatusMethodNotAllowed)
			return
		}
		// Verify the exact bytes received: a parsed and re-encoded body will not match.
		body, err := io.ReadAll(io.LimitReader(r.Body, 1<<20))
		if err != nil {
			w.WriteHeader(http.StatusBadRequest)
			return
		}
		event, err := webhook.ConstructEvent(body, r.Header.Get(webhook.SignatureHeader), secrets)
		if err != nil {
			if errors.Is(err, paypetal.ErrSignatureVerification) {
				w.WriteHeader(http.StatusBadRequest)
				return
			}
			w.WriteHeader(http.StatusInternalServerError)
			return
		}
		key := webhook.DedupeKey(event)
		mu.Lock()
		dup := seen[key]
		seen[key] = true
		mu.Unlock()
		if dup {
			w.WriteHeader(http.StatusOK)
			return
		}
		switch data := event.Data.(type) {
		case *webhook.PaymentCompletedEvent:
			log.Printf("payment %s: %s %s", data.Reference, data.Amount, data.Status)
		case *webhook.PayoutEvent:
			log.Printf("payout %s: %s", data.Reference, data.Status)
		case *webhook.TrustCoreMilestoneEvent:
			log.Printf("trustcore %s milestone %s", data.Reference, data.MilestoneID)
		case *webhook.TrustCoreEvent:
			log.Printf("trustcore %s: %s", data.Reference, data.Status)
		case *webhook.TrustVaultEvent:
			log.Printf("trustvault %s: %s", data.Reference, data.AgreementStatus)
		default:
			log.Printf("unhandled event %s", event.EventName)
		}
		w.WriteHeader(http.StatusOK)
	})
}
