package africa.paypetal.examples;

import africa.paypetal.Environment;
import africa.paypetal.PayPetalClient;
import africa.paypetal.model.Customer;
import africa.paypetal.model.PaymentLink;
import africa.paypetal.param.Currency;
import africa.paypetal.param.ListParams;
import africa.paypetal.param.PaymentCreateParams;

/** Creates a payment link and lists customers. Run with PAYPETAL_APP_ID and PAYPETAL_SECRET_KEY set. */
public final class Quickstart {
  private Quickstart() {}

  public static void main(String[] args) {
    PayPetalClient client =
        PayPetalClient.builder()
            .environment(Environment.SANDBOX)
            .appId(System.getenv("PAYPETAL_APP_ID"))
            .secretKey(System.getenv("PAYPETAL_SECRET_KEY"))
            .build();
    run(client);
  }

  /** Returns the checkout URL. */
  public static String run(PayPetalClient client) {
    PaymentLink link =
        client
            .payments()
            .create(
                PaymentCreateParams.builder()
                    .amount("2500.00")
                    .currency(Currency.NGN)
                    .description("Order 1001")
                    .redirectUrl("https://shop.example/return")
                    .build());
    System.out.println("Send the customer to " + link.getPaymentUrl());
    System.out.println("Reference (store it): " + link.getReference());

    for (Customer c : client.customers().list(ListParams.builder().size(50).build()).autoPagingIterable()) {
      System.out.println(c.getCustomerId() + " " + c.getFullname());
    }
    return link.getPaymentUrl();
  }
}
