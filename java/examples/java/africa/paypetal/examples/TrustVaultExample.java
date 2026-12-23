package africa.paypetal.examples;

import africa.paypetal.PayPetalClient;
import africa.paypetal.model.TrustVaultAgreementCreated;
import africa.paypetal.model.TrustVaultRelease;
import africa.paypetal.param.MilestoneParams;
import africa.paypetal.param.TrustVaultCreateParams;

/** Creates a milestone TrustVault agreement and releases the first milestone with the customer's code. */
public final class TrustVaultExample {
  private TrustVaultExample() {}

  public static TrustVaultRelease run(PayPetalClient client, String customerId, String codeFromCustomer) {
    TrustVaultAgreementCreated created =
        client
            .trustVault()
            .create(
                TrustVaultCreateParams.builder()
                    .customerId(customerId)
                    .amount("20000.00")
                    .type("MILESTONE")
                    .feePayer("SENDER")
                    .description("Website build")
                    .redirectUrl("https://shop.example/escrow/return")
                    .milestoneType("amount")
                    .addMilestone(MilestoneParams.of("8000.00", "Design"))
                    .addMilestone(MilestoneParams.of("12000.00", "Build"))
                    .build());
    String reference = created.getAgreement().getReference();
    System.out.println("Customer pays at " + created.getPaymentInfo().getPaymentUrl());

    String milestoneId = created.getAgreement().getMilestones().get(0).getId();
    client.trustVault().requestMilestoneReleaseCode(reference, milestoneId);
    // ... the customer gives you the code they received ...
    TrustVaultRelease release = client.trustVault().releaseMilestone(reference, milestoneId, codeFromCustomer);
    System.out.println("Released " + release.getReleasedNow() + "; remaining " + release.getRemainingAmount());
    return release;
  }
}
