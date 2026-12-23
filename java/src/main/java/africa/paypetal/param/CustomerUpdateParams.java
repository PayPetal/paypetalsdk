package africa.paypetal.param;

/** Parameters for {@code customers().update}. Only the fields you set are changed. Build with {@link #builder()}; validated when the call is made. */
public final class CustomerUpdateParams {
  private final String fullname;
  private final String email;
  private final String phoneNumber;

  private CustomerUpdateParams(Builder b) {
    this.fullname = b.fullname;
    this.email = b.email;
    this.phoneNumber = b.phoneNumber;
  }

  /** A new builder. */
  public static Builder builder() {
    return new Builder();
  }

  /** New full name. */
  public String getFullname() {
    return fullname;
  }

  /** New email address. */
  public String getEmail() {
    return email;
  }

  /** New phone number. */
  public String getPhoneNumber() {
    return phoneNumber;
  }

  @Override
  public String toString() {
    return "CustomerUpdateParams{...}";
  }

  /** Builds {@link CustomerUpdateParams}. */
  public static final class Builder {
    private String fullname;
    private String email;
    private String phoneNumber;

    private Builder() {}

    /** New full name. */
    public Builder fullname(String fullname) {
      this.fullname = fullname;
      return this;
    }

    /** New email address. */
    public Builder email(String email) {
      this.email = email;
      return this;
    }

    /** New phone number. */
    public Builder phoneNumber(String phoneNumber) {
      this.phoneNumber = phoneNumber;
      return this;
    }

    /** The parameters. */
    public CustomerUpdateParams build() {
      return new CustomerUpdateParams(this);
    }
  }
}
