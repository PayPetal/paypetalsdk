package africa.paypetal;

/** A PayPetal environment. There is no default, so you never move real money by accident. */
public enum Environment {
  /** Test mode: no real money moves. */
  SANDBOX("sandbox", "https://sandbox.paypetalhq.xyz"),
  /** Live mode: real money. */
  PRODUCTION("production", "https://connect.paypetal.co");

  private final String id;
  private final String baseUrl;

  Environment(String id, String baseUrl) {
    this.id = id;
    this.baseUrl = baseUrl;
  }

  /** {@code "sandbox"} or {@code "production"}. */
  public String id() {
    return id;
  }

  /** The API host for this environment. */
  public String baseUrl() {
    return baseUrl;
  }

  /** The environment named {@code id} ({@code "sandbox"} or {@code "production"}), or {@code null}. */
  public static Environment fromId(String id) {
    for (Environment e : values()) {
      if (e.id.equals(id)) {
        return e;
      }
    }
    return null;
  }
}
