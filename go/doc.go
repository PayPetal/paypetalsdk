// Package paypetal is the official server-side Go SDK for the PayPetal API: payment links, bank-transfer
// collections, payouts, TrustCore and TrustVault escrow. Webhooks are in the webhook subpackage.
//
// Server-side only: your secret key moves money. Never ship it to a browser, a mobile app or any client.
//
//	client, err := paypetal.NewClient(paypetal.Config{
//		Environment: paypetal.Sandbox,
//		AppID:       os.Getenv("PAYPETAL_APP_ID"),
//		SecretKey:   os.Getenv("PAYPETAL_SECRET_KEY"),
//	})
//	if err != nil {
//		log.Fatal(err)
//	}
//	link, err := client.Payments.Create(ctx, &paypetal.PaymentCreateParams{
//		Amount:      "2500.00",
//		Description: "Order 1001",
//		RedirectURL: "https://shop.example/return",
//	})
//
// Every error the SDK returns is a *Error. Use errors.Is with the Err* sentinels, or errors.As to read
// its fields. When OutcomeUnknown is true, the request may have succeeded: check the object's state
// before trying again.
package paypetal
