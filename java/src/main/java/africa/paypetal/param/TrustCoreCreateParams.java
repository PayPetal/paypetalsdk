package africa.paypetal.param;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Parameters for {@code trustCore().create}. Build with {@link #builder()}; validated when the call is made. */
public final class TrustCoreCreateParams {
  private final String initiator;
  private final String counterparty;
  private final Object amount;
  private final String description;
  private final String redirectUrl;
  private final String currency;
  private final Object merchantCharge;
  private final List<MilestoneParams> milestones;
  private final Map<String, Object> metadata;
  private final String referenceId;

  private TrustCoreCreateParams(Builder b) {
    this.initiator = b.initiator;
    this.counterparty = b.counterparty;
    this.amount = b.amount;
    this.description = b.description;
    this.redirectUrl = b.redirectUrl;
    this.currency = b.currency;
    this.merchantCharge = b.merchantCharge;
    this.milestones = b.milestones == null ? null : Collections.unmodifiableList(new ArrayList<>(b.milestones));
    this.metadata = b.metadata;
    this.referenceId = b.referenceId;
  }

  /** A new builder. */
  public static Builder builder() {
    return new Builder();
  }

  /** The paying customer id ({@code cust_...}) or a sub-wallet id. Required. */
  public String getInitiator() {
    return initiator;
  }

  /** The receiving customer id. Required. */
  public String getCounterparty() {
    return counterparty;
  }

  /** The amount as given: a {@code String} or a {@code BigDecimal}; {@code null} if not set. */
  public Object getAmount() {
    return amount;
  }

  /** Required. */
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

  /** The amount as given: a {@code String} or a {@code BigDecimal}; {@code null} if not set. */
  public Object getMerchantCharge() {
    return merchantCharge;
  }

  /** Split the release into milestones. */
  public List<MilestoneParams> getMilestones() {
    return milestones;
  }

  /** Your own data. */
  public Map<String, Object> getMetadata() {
    return metadata;
  }

  /** Your unique reference. Generated if omitted. */
  public String getReferenceId() {
    return referenceId;
  }

  @Override
  public String toString() {
    return "TrustCoreCreateParams{...}";
  }

  /** Builds {@link TrustCoreCreateParams}. */
  public static final class Builder {
    private String initiator;
    private String counterparty;
    private Object amount;
    private String description;
    private String redirectUrl;
    private String currency;
    private Object merchantCharge;
    private List<MilestoneParams> milestones;
    private Map<String, Object> metadata;
    private String referenceId;

    private Builder() {}

    /** The paying customer id ({@code cust_...}) or a sub-wallet id. Required. */
    public Builder initiator(String initiator) {
      this.initiator = initiator;
      return this;
    }

    /** The receiving customer id. Required. */
    public Builder counterparty(String counterparty) {
      this.counterparty = counterparty;
      return this;
    }

    /** The amount in naira. Required. A decimal string with up to 2 decimal places. */
    public Builder amount(String amount) {
      this.amount = amount;
      return this;
    }

    /** The amount in naira. Required. At most 2 decimal places. */
    public Builder amount(BigDecimal amount) {
      this.amount = amount;
      return this;
    }

    /** Required. */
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

    /** Your charge on top, in naira; {@code "0"} for none. A decimal string with up to 2 decimal places. */
    public Builder merchantCharge(String merchantCharge) {
      this.merchantCharge = merchantCharge;
      return this;
    }

    /** Your charge on top, in naira; {@code "0"} for none. At most 2 decimal places. */
    public Builder merchantCharge(BigDecimal merchantCharge) {
      this.merchantCharge = merchantCharge;
      return this;
    }

    /** Split the release into milestones. Replaces any milestones added before. */
    public Builder milestones(List<MilestoneParams> milestones) {
      this.milestones = milestones == null ? null : new ArrayList<>(milestones);
      return this;
    }

    /** Adds one milestone. */
    public Builder addMilestone(MilestoneParams milestone) {
      if (this.milestones == null) {
        this.milestones = new ArrayList<>();
      }
      this.milestones.add(milestone);
      return this;
    }

    /** Your own data. Values may be strings, numbers, booleans, null, lists or maps. */
    public Builder metadata(Map<String, ?> metadata) {
      this.metadata = metadata == null ? null : Collections.unmodifiableMap(new LinkedHashMap<String, Object>(metadata));
      return this;
    }

    /** Your unique reference. Generated if omitted. */
    public Builder referenceId(String referenceId) {
      this.referenceId = referenceId;
      return this;
    }

    /** The parameters. */
    public TrustCoreCreateParams build() {
      return new TrustCoreCreateParams(this);
    }
  }
}
