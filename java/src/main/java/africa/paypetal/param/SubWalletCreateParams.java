package africa.paypetal.param;

/** Parameters for {@code subWallets().create}. Build with {@link #builder()}; validated when the call is made. */
public final class SubWalletCreateParams {
  private final String name;
  private final String reference;
  private final String currency;

  private SubWalletCreateParams(Builder b) {
    this.name = b.name;
    this.reference = b.reference;
    this.currency = b.currency;
  }

  /** A new builder. */
  public static Builder builder() {
    return new Builder();
  }

  /** Required. */
  public String getName() {
    return name;
  }

  /** Your unique reference for the sub-wallet. Required. */
  public String getReference() {
    return reference;
  }

  /** Optional; only NGN is supported. */
  public String getCurrency() {
    return currency;
  }

  @Override
  public String toString() {
    return "SubWalletCreateParams{...}";
  }

  /** Builds {@link SubWalletCreateParams}. */
  public static final class Builder {
    private String name;
    private String reference;
    private String currency;

    private Builder() {}

    /** Required. */
    public Builder name(String name) {
      this.name = name;
      return this;
    }

    /** Your unique reference for the sub-wallet. Required. */
    public Builder reference(String reference) {
      this.reference = reference;
      return this;
    }

    /** Optional; only NGN is supported. */
    public Builder currency(Currency currency) {
      this.currency = currency == null ? null : currency.name();
      return this;
    }

    /** Optional; only NGN is supported. */
    public Builder currency(String currency) {
      this.currency = currency;
      return this;
    }

    /** The parameters. */
    public SubWalletCreateParams build() {
      return new SubWalletCreateParams(this);
    }
  }
}
