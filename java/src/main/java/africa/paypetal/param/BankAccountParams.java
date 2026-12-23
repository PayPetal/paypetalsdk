package africa.paypetal.param;

/** A Nigerian bank account: for {@code banks().resolveAccount} and {@code payoutAccounts().add/update}. Build with {@link #builder()}; validated when the call is made. */
public final class BankAccountParams {
  private final String accountNumber;
  private final String bankCode;

  private BankAccountParams(Builder b) {
    this.accountNumber = b.accountNumber;
    this.bankCode = b.bankCode;
  }

  /** A new builder. */
  public static Builder builder() {
    return new Builder();
  }

  /** The 10-digit NUBAN account number. Required. */
  public String getAccountNumber() {
    return accountNumber;
  }

  /** The bank code (3 to 6 digits) from {@code banks().list()}. Required. */
  public String getBankCode() {
    return bankCode;
  }

  @Override
  public String toString() {
    return "BankAccountParams{...}";
  }

  /** Builds {@link BankAccountParams}. */
  public static final class Builder {
    private String accountNumber;
    private String bankCode;

    private Builder() {}

    /** The 10-digit NUBAN account number. Required. */
    public Builder accountNumber(String accountNumber) {
      this.accountNumber = accountNumber;
      return this;
    }

    /** The bank code (3 to 6 digits) from {@code banks().list()}. Required. */
    public Builder bankCode(String bankCode) {
      this.bankCode = bankCode;
      return this;
    }

    /** The parameters. */
    public BankAccountParams build() {
      return new BankAccountParams(this);
    }
  }
}
