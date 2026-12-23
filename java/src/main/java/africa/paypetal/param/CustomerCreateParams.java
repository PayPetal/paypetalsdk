package africa.paypetal.param;

/** Parameters for {@code customers().create}. Build with {@link #builder()}; validated when the call is made. */
public final class CustomerCreateParams {
  private final String fullname;
  private final String email;
  private final String phoneNumber;

  private CustomerCreateParams(Builder b) {
    this.fullname = b.fullname;
    this.email = b.email;
    this.phoneNumber = b.phoneNumber;
  }

  /** A new builder. */
  public static Builder builder() {
    return new Builder();
  }

  /** The customer's full name. Required. */
  public String getFullname() {
    return fullname;
  }

  /** The customer's email address. Required. */
  public String getEmail() {
    return email;
  }

  /** The customer's phone number. Required. */
  public String getPhoneNumber() {
    return phoneNumber;
  }

  @Override
  public String toString() {
    return "CustomerCreateParams{...}";
  }

  /** Builds {@link CustomerCreateParams}. */
  public static final class Builder {
    private String fullname;
    private String email;
    private String phoneNumber;

    private Builder() {}

    /** The customer's full name. Required. */
    public Builder fullname(String fullname) {
      this.fullname = fullname;
      return this;
    }

    /** The customer's email address. Required. */
    public Builder email(String email) {
      this.email = email;
      return this;
    }

    /** The customer's phone number. Required. */
    public Builder phoneNumber(String phoneNumber) {
      this.phoneNumber = phoneNumber;
      return this;
    }

    /** The parameters. */
    public CustomerCreateParams build() {
      return new CustomerCreateParams(this);
    }
  }
}
