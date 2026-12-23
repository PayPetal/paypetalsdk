// Payout with an authorization code, handling an unknown outcome safely.
//
//	PAYPETAL_APP_ID=... PAYPETAL_SECRET_KEY=... go run ./examples/payout
package main

import (
	"bufio"
	"context"
	"errors"
	"fmt"
	"log"
	"os"
	"strings"
	"time"

	paypetal "github.com/PayPetal/paypetal-go"
)

func main() {
	client, err := paypetal.NewClient(paypetal.Config{Environment: paypetal.Sandbox})
	if err != nil {
		log.Fatal(err)
	}
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Minute)
	defer cancel()

	wallet, err := client.Payouts.GetWallet(ctx)
	if err != nil {
		log.Fatal(err)
	}
	account, err := client.Banks.ResolveAccount(ctx, &paypetal.BankAccountParams{AccountNumber: "0123456789", BankCode: "000013"})
	if err != nil {
		log.Fatal(err)
	}
	fmt.Println("paying", account.AccountName)

	// Store the reference before calling: the same reference never pays twice.
	reference := fmt.Sprintf("vendor-payout-%d", time.Now().Unix())
	payout, err := client.Payouts.Create(ctx, &paypetal.PayoutCreateParams{
		SourceID:      wallet.ID,
		Amount:        "1500.00",
		BankCode:      "000013",
		AccountNumber: "0123456789",
		Description:   "Vendor payout",
		Reference:     reference,
	})
	if err != nil {
		log.Fatal(err)
	}

	if payout.AuthorizationRequired {
		id := payout.ID
		fmt.Print("6-digit code sent to the business owner: ")
		code, _ := bufio.NewReader(os.Stdin).ReadString('\n')
		payout, err = client.Payouts.Authorize(ctx, id, strings.TrimSpace(code))
		var pe *paypetal.Error
		if errors.As(err, &pe) && pe.OutcomeUnknown {
			// The authorization may have gone through: check the payout before trying again.
			payout, err = client.Payouts.Retrieve(ctx, id)
		}
		if err != nil {
			log.Fatal(err)
		}
	}
	fmt.Println(payout.Reference, payout.Status) // PROCESSING, then SUCCESSFUL or FAILED by webhook
}
