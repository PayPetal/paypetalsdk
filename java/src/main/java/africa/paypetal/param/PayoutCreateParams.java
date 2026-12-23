package africa.paypetal.param;

import java.math.BigDecimal;

/** Parameters for {@code payouts().create}. Build with {@link #builder()}; validated when the call is made. */
public final class PayoutCreateParams {
  private final String sourceId;
  private final Object amount;
  private final String bankCode;
  private final String accountNumber;
  private final String description;
  private final String reference;

  private PayoutCreateParams(Builder b) {
    this.sourceId = b.sourceId;
    this.amount = b.amount;
    this.bankCode = b.bankCode;
    this.accountNumber = b.accountNumber;
    this.description = b.description;
    this.reference = b.reference;
  }

  /** A new builder. */
  public static Builder builder() {
    return new Builder();
  }

  /** Your payout wallet id ({@code payouts().getWallet()}) or a sub-wallet id. Required. */
  public String getSourceId() {
    return sourceId;
  }

  /** The amount as given: a {@code String} or a {@code BigDecimal}; {@code null} if not set. */
  public Object getAmount() {
    return amount;
  }

  /** The destination bank code. Required. */
  public String getBankCode() {
    return bankCode;
  }

  /** The destination 10-digit account number. Required. */
  public String getAccountNumber() {
    return accountNumber;
  }

  /** Up to 100 characters. */
  public String getDescription() {
    return description;
  }

  /** Your unique reference, up to 64 characters of letters, digits, {@code -}, {@code _} or {@code .}. Generated if omitted. Reusing it never pays twice. */
  public String getReference() {
    return reference;
  }

  @Override
  public String toString() {
    return "PayoutCreateParams{...}";
  }

  /** Builds {@link PayoutCreateParams}. */
  public static final class Builder {
    private String sourceId;
    private Object amount;
    private String bankCode;
    private String accountNumber;
    private String description;
    private String reference;

    private Builder() {}

    /** Your payout wallet id ({@code payouts().getWallet()}) or a sub-wallet id. Required. */
    public Builder sourceId(String sourceId) {
      this.sourceId = sourceId;
      return this;
    }

    /** The amount in naira, such as {@code "15000.00"}. Required. A decimal string with up to 2 decimal places. */
    public Builder amount(String amount) {
      this.amount = amount;
      return this;
    }

    /** The amount in naira, such as {@code "15000.00"}. Required. At most 2 decimal places. */
    public Builder amount(BigDecimal amount) {
      this.amount = amount;
      return this;
    }

    /** The destination bank code. Required. */
    public Builder bankCode(String bankCode) {
      this.bankCode = bankCode;
      return this;
    }

    /** The destination 10-digit account number. Required. */
    public Builder accountNumber(String accountNumber) {
      this.accountNumber = accountNumber;
      return this;
    }

    /** Up to 100 characters. */
    public Builder description(String description) {
      this.description = description;
      return this;
    }

    /** Your unique reference, up to 64 characters of letters, digits, {@code -}, {@code _} or {@code .}. Generated if omitted. Reusing it never pays twice. */
    public Builder reference(String reference) {
      this.reference = reference;
      return this;
    }

    /** The parameters. */
    public PayoutCreateParams build() {
      return new PayoutCreateParams(this);
    }
  }
}
