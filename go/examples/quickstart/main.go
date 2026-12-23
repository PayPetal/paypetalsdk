// Quickstart: create a sandbox payment link.
//
//	PAYPETAL_APP_ID=... PAYPETAL_SECRET_KEY=... go run ./examples/quickstart
package main

import (
	"context"
	"fmt"
	"log"
	"time"

	paypetal "github.com/PayPetal/paypetal-go"
)

func main() {
	// AppID and SecretKey come from PAYPETAL_APP_ID and PAYPETAL_SECRET_KEY.
	client, err := paypetal.NewClient(paypetal.Config{Environment: paypetal.Sandbox})
	if err != nil {
		log.Fatal(err)
	}
	ctx, cancel := context.WithTimeout(context.Background(), time.Minute)
	defer cancel()

	link, err := client.Payments.Create(ctx, &paypetal.PaymentCreateParams{
		Amount:      "2500.00",
		Description: "Order 1001",
		RedirectURL: "https://shop.example/return",
	})
	if err != nil {
		log.Fatal(err)
	}
	fmt.Println("pay at:", link.PaymentURL)
	fmt.Println("reference:", link.Reference)

	txn, err := client.Transactions.Retrieve(ctx, link.Reference)
	if err != nil {
		log.Fatal(err)
	}
	fmt.Println("status:", txn.Status)
}
