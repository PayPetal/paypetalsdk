// TrustVault escrow with milestones.
//
//	PAYPETAL_APP_ID=... PAYPETAL_SECRET_KEY=... CUSTOMER_ID=cust_... go run ./examples/trustvault
package main

import (
	"context"
	"fmt"
	"log"
	"os"
	"time"

	paypetal "github.com/PayPetal/paypetal-go"
)

func main() {
	client, err := paypetal.NewClient(paypetal.Config{Environment: paypetal.Sandbox})
	if err != nil {
		log.Fatal(err)
	}
	ctx, cancel := context.WithTimeout(context.Background(), time.Minute)
	defer cancel()

	created, err := client.TrustVault.Create(ctx, &paypetal.TrustVaultCreateParams{
		CustomerID:    os.Getenv("CUSTOMER_ID"),
		Amount:        "20000.00",
		Type:          "MILESTONE",
		FeePayer:      "SENDER",
		Description:   "Website build",
		RedirectURL:   "https://shop.example/escrow/return",
		MilestoneType: "amount",
		Milestones: []paypetal.MilestoneParams{
			{Amount: "8000.00", Description: paypetal.String("Design")},
			{Amount: "12000.00", Description: paypetal.String("Build")},
		},
	})
	if err != nil {
		log.Fatal(err)
	}
	fmt.Println("customer pays at:", created.PaymentInfo.PaymentURL)
	fmt.Println("agreement:", created.Agreement.Reference)

	// Later, when the agreement is PAID and the customer agrees to release a milestone:
	//   client.TrustVault.RequestMilestoneReleaseCode(ctx, reference, milestoneID)
	//   client.TrustVault.ReleaseMilestone(ctx, reference, milestoneID, codeFromCustomer)
}
