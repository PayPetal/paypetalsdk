package africa.paypetal.param;

import java.math.BigDecimal;

/** One milestone of a TrustCore or TrustVault agreement. */
public final class MilestoneParams {
  private final Object amount;
  private final String description;

  private MilestoneParams(Object amount, String description) {
    this.amount = amount;
    this.description = description;
  }

  /** A milestone of {@code amount} (naira, or a percentage for percentage TrustVault milestones). */
  public static MilestoneParams of(String amount) {
    return new MilestoneParams(amount, null);
  }

  /** A milestone with a description. */
  public static MilestoneParams of(String amount, String description) {
    return new MilestoneParams(amount, description);
  }

  /** A milestone of {@code amount}, at most 2 decimal places. */
  public static MilestoneParams of(BigDecimal amount) {
    return new MilestoneParams(amount, null);
  }

  /** A milestone with a description. */
  public static MilestoneParams of(BigDecimal amount, String description) {
    return new MilestoneParams(amount, description);
  }

  /** The amount as given: a {@code String} or a {@code BigDecimal}. */
  public Object getAmount() {
    return amount;
  }

  /** The description, or {@code null}. */
  public String getDescription() {
    return description;
  }

  @Override
  public String toString() {
    return "MilestoneParams{amount=" + amount + ", description=" + description + "}";
  }
}
