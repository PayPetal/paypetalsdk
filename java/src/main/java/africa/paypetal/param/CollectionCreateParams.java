package africa.paypetal.param;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Parameters for {@code collections().create}. Build with {@link #builder()}; validated when the call is made. */
public final class CollectionCreateParams {
  private final Object amount;
  private final String description;
  private final String currency;
  private final String destinationAccountId;
  private final String reference;
  private final Map<String, Object> metadata;

  private CollectionCreateParams(Builder b) {
    this.amount = b.amount;
    this.description = b.description;
    this.currency = b.currency;
    this.destinationAccountId = b.destinationAccountId;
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

  /** Required. */
  public String getDescription() {
    return description;
  }

  /** Optional; only NGN is supported. */
  public String getCurrency() {
    return currency;
  }

  /** A sub-wallet to credit instead of your main wallet. */
  public String getDestinationAccountId() {
    return destinationAccountId;
  }

  /** Your unique reference, 14 to 64 characters of letters, digits, {@code -}, {@code _} or {@code .}. Generated if omitted. */
  public String getReference() {
    return reference;
  }

  /** Your own data, returned with the transaction and in webhooks. */
  public Map<String, Object> getMetadata() {
    return metadata;
  }

  @Override
  public String toString() {
    return "CollectionCreateParams{...}";
  }

  /** Builds {@link CollectionCreateParams}. */
  public static final class Builder {
    private Object amount;
    private String description;
    private String currency;
    private String destinationAccountId;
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

    /** Required. */
    public Builder description(String description) {
      this.description = description;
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

    /** A sub-wallet to credit instead of your main wallet. */
    public Builder destinationAccountId(String destinationAccountId) {
      this.destinationAccountId = destinationAccountId;
      return this;
    }

    /** Your unique reference, 14 to 64 characters of letters, digits, {@code -}, {@code _} or {@code .}. Generated if omitted. */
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
    public CollectionCreateParams build() {
      return new CollectionCreateParams(this);
    }
  }
}
