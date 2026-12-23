package africa.paypetal.param;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Parameters for {@code payments().create}. Build with {@link #builder()}; validated when the call is made. */
public final class PaymentCreateParams {
  private final Object amount;
  private final String description;
  private final String redirectUrl;
  private final String currency;
  private final String reference;
  private final Map<String, Object> metadata;

  private PaymentCreateParams(Builder b) {
    this.amount = b.amount;
    this.description = b.description;
    this.redirectUrl = b.redirectUrl;
    this.currency = b.currency;
    this.reference = b.reference;
    this.metadata = b.metadata;
  }

  /** A new builder. */
  public static Builder builder() {
    return new Builder();
  }

  /** The amount as given: a {@code String} or a {@code BigDecimal}; {@code null} if not set. */
  public Object getAmount() {
    return amount;
  }

  /** Shown to the payer. Required. */
  public String getDescription() {
    return description;
  }

  /** Where the payer returns after paying: an absolute http(s) URL. Required. */
  public String getRedirectUrl() {
    return redirectUrl;
  }

  /** Optional; only NGN is supported. */
  public String getCurrency() {
    return currency;
  }

  /** Your unique reference, 14 to 64 characters of letters, digits, {@code -}, {@code _} or {@code .}. Generated if omitted. Reusing it returns the same link. */
  public String getReference() {
    return reference;
  }

  /** Your own data, returned with the transaction and in webhooks. */
  public Map<String, Object> getMetadata() {
    return metadata;
  }

  @Override
  public String toString() {
    return "PaymentCreateParams{...}";
  }

  /** Builds {@link PaymentCreateParams}. */
  public static final class Builder {
    private Object amount;
    private String description;
    private String redirectUrl;
    private String currency;
    private String reference;
    private Map<String, Object> metadata;

    private Builder() {}

    /** The amount in naira, such as {@code "2500.00"}. Required. A decimal string with up to 2 decimal places. */
    public Builder amount(String amount) {
      this.amount = amount;
      return this;
    }

    /** The amount in naira, such as {@code "2500.00"}. Required. At most 2 decimal places. */
    public Builder amount(BigDecimal amount) {
      this.amount = amount;
      return this;
    }

    /** Shown to the payer. Required. */
    public Builder description(String description) {
      this.description = description;
      return this;
    }

    /** Where the payer returns after paying: an absolute http(s) URL. Required. */
    public Builder redirectUrl(String redirectUrl) {
      this.redirectUrl = redirectUrl;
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

    /** Your unique reference, 14 to 64 characters of letters, digits, {@code -}, {@code _} or {@code .}. Generated if omitted. Reusing it returns the same link. */
    public Builder reference(String reference) {
      this.reference = reference;
      return this;
    }

    /** Your own data, returned with the transaction and in webhooks. Values may be strings, numbers, booleans, null, lists or maps. */
    public Builder metadata(Map<String, ?> metadata) {
      this.metadata = metadata == null ? null : Collections.unmodifiableMap(new LinkedHashMap<String, Object>(metadata));
      return this;
    }

    /** The parameters. */
    public PaymentCreateParams build() {
      return new PaymentCreateParams(this);
    }
  }
}
