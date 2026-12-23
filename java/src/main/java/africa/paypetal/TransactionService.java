package africa.paypetal;

import africa.paypetal.model.Transaction;

/** Payments and collections by reference: {@code client.transactions()}. */
public final class TransactionService extends Service {
  TransactionService(Requester r) {
    super(r);
  }

  /** Retrieves a payment or collection by your {@code reference} or PayPetal's {@code transactionId}. */
  public Transaction retrieve(String referenceOrTransactionId) {
    return retrieveWithResponse(referenceOrTransactionId).getData();
  }

  /** {@link #retrieve} with the HTTP response metadata. */
  public ApiResponse<Transaction> retrieveWithResponse(String referenceOrTransactionId) {
    return call(
        RequestSpec.of(
                "GET",
                "/api/v1/transaction/" + Validate.path(referenceOrTransactionId, "referenceOrTransactionId"),
                RequestSpec.Policy.READ)
            .build(),
        object(Transaction::new));
  }
}
