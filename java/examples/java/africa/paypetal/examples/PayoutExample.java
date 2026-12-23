package africa.paypetal.examples;

import africa.paypetal.PayPetalClient;
import africa.paypetal.exception.PayPetalException;
import africa.paypetal.exception.ConnectionException;
import africa.paypetal.exception.ServerException;
import africa.paypetal.model.Payout;
import africa.paypetal.param.PayoutCreateParams;
import java.math.BigDecimal;

/** Sends a payout, authorizes it, and handles an unknown outcome safely. */
public final class PayoutExample {
  private PayoutExample() {}

  /** {@code reference} is your own unique id for this payout: store it before calling. */
  public static Payout run(PayPetalClient client, String reference, String code) {
    String walletId = client.payouts().getWallet().getId();
    PayoutCreateParams params =
        PayoutCreateParams.builder()
            .sourceId(walletId)
            .amount(new BigDecimal("15000.00"))
            .bankCode("000013")
            .accountNumber("0123456789")
            .description("Vendor payout")
            .reference(reference)
            .build();
    Payout payout;
    try {
      payout = client.payouts().create(params);
    } catch (ConnectionException | ServerException e) {
      // The SDK already retried. Payout creation is idempotent: trying again later with the same
      // reference returns the original payout and never pays twice.
      payout = client.payouts().create(params);
    }

    if (Boolean.TRUE.equals(payout.getAuthorizationRequired())) {
      try {
        payout = client.payouts().authorize(payout.getId(), code);
      } catch (PayPetalException e) {
        if (!e.isOutcomeUnknown()) {
          throw e;
        }
        // Authorization is never retried automatically. Check before doing anything else.
        payout = client.payouts().retrieve(payout.getId());
      }
    }
    System.out.println("Payout " + payout.getId() + " is " + payout.getStatus()
        + "; total debit " + payout.getTotalDebit());
    return payout;
  }
}
