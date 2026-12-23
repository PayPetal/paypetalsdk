package africa.paypetal.param;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Parameters for {@code trustVault().create}. Build with {@link #builder()}; validated when the call is made. */
public final class TrustVaultCreateParams {
  private final String customerId;
  private final Object amount;
  private final String type;
  private final String feePayer;
  private final String description;
  private final String redirectUrl;
  private final String currency;
  private final String milestoneType;
  private final List<MilestoneParams> milestones;
  private final Map<String, Object> metadata;
  private final String referenceId;

  private TrustVaultCreateParams(Builder b) {
    this.customerId = b.customerId;
    this.amount = b.amount;
    this.type = b.type;
    this.feePayer = b.feePayer;
    this.description = b.description;
    this.redirectUrl = b.redirectUrl;
    this.currency = b.currency;
    this.milestoneType = b.milestoneType;
    this.milestones = b.milestones == null ? null : Collections.unmodifiableList(new ArrayList<>(b.milestones));
    this.metadata = b.metadata;
    this.referenceId = b.referenceId;
  }

  /** A new builder. */
  public static Builder builder() {
    return new Builder();
  }

  /** The paying customer. Required. */
  public String getCustomerId() {
    return customerId;
  }

  /** The amount as given: a {@code String} or a {@code BigDecimal}; {@code null} if not set. */
  public Object getAmount() {
    return amount;
  }

  /** {@code ONETIME} or {@code MILESTONE}. Required. */
  public String getType() {
    return type;
  }

  /** {@code SENDER} or {@code RECEIVER}. Required. */
  public String getFeePayer() {
    return feePayer;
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

  /** With milestones: {@code amount} or {@code percentage}. */
  public String getMilestoneType() {
    return milestoneType;
  }

  /** The milestones, for {@code MILESTONE} agreements. */
  public List<MilestoneParams> getMilestones() {
    return milestones;
  }

  /** Your own data. */
  public Map<String, Object> getMetadata() {
    return metadata;
  }

  /** Your unique reference. Generated if omitted. Reusing it returns the same agreement. */
  public String getReferenceId() {
    return referenceId;
  }

  @Override
  public String toString() {
    return "TrustVaultCreateParams{...}";
  }

  /** Builds {@link TrustVaultCreateParams}. */
  public static final class Builder {
    private String customerId;
    private Object amount;
    private String type;
    private String feePayer;
    private String description;
    private String redirectUrl;
    private String currency;
    private String milestoneType;
    private List<MilestoneParams> milestones;
    private Map<String, Object> metadata;
    private String referenceId;

    private Builder() {}

    /** The paying customer. Required. */
    public Builder customerId(String customerId) {
      this.customerId = customerId;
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

    /** {@code ONETIME} or {@code MILESTONE}. Required. */
    public Builder type(String type) {
      this.type = type;
      return this;
    }

    /** {@code SENDER} or {@code RECEIVER}. Required. */
    public Builder feePayer(String feePayer) {
      this.feePayer = feePayer;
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

    /** With milestones: {@code amount} or {@code percentage}. */
    public Builder milestoneType(String milestoneType) {
      this.milestoneType = milestoneType;
      return this;
    }

    /** The milestones, for {@code MILESTONE} agreements. Replaces any milestones added before. */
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

    /** Your unique reference. Generated if omitted. Reusing it returns the same agreement. */
    public Builder referenceId(String referenceId) {
      this.referenceId = referenceId;
      return this;
    }

    /** The parameters. */
    public TrustVaultCreateParams build() {
      return new TrustVaultCreateParams(this);
    }
  }
}
