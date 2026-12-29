package africa.paypetal;

import africa.paypetal.exception.AuthenticationException;
import africa.paypetal.exception.ValidationException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * The PayPetal API client. <b>Server-side only</b>: it holds your secret key.
 *
 * <p>Create one per app id and reuse it (it is thread-safe and caches the access token):
 *
 * <pre>{@code
 * PayPetalClient client = PayPetalClient.builder()
 *     .environment(Environment.SANDBOX)
 *     .appId(System.getenv("PAYPETAL_APP_ID"))
 *     .secretKey(System.getenv("PAYPETAL_SECRET_KEY"))
 *     .build();
 * }</pre>
 */
public final class PayPetalClient {
  private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]", "::1");

  private final Environment environment;
  private final String baseUrl;
  private final String appId;
  private final Secret secretKey;
  private final Secret webhookSecret;

  private final CustomerService customers;
  private final PaymentService payments;
  private final CollectionService collections;
  private final TransactionService transactions;
  private final BankService banks;
  private final SubWalletService subWallets;
  private final PayoutService payouts;
  private final PayoutAccountService payoutAccounts;
  private final TrustCoreService trustCore;
  private final TrustVaultService trustVault;
  private final Webhooks webhooks;
  private final String tokenStoreKey;

  /** Holds a secret; never shown by {@code toString}. */
  private static final class Secret {
    private final String value;

    Secret(String value) {
      this.value = value;
    }

    @Override
    public String toString() {
      return "[REDACTED]";
    }
  }

  private PayPetalClient(Builder b) {
    Function<String, String> env = b.env;
    Environment e = b.environment;
    if (e == null) {
      String name = b.environmentName != null ? b.environmentName : envValue(env, "PAYPETAL_ENVIRONMENT");
      e = Environment.fromId(name);
      if (e == null) {
        throw configError(
            "environment is required: pass Environment.SANDBOX or Environment.PRODUCTION (or set "
                + "PAYPETAL_ENVIRONMENT to sandbox or production).",
            "environment");
      }
    }
    this.environment = e;
    this.baseUrl = checkBaseUrl(b.baseUrl != null ? b.baseUrl : e.baseUrl());
    this.appId = b.appId != null ? b.appId : envValue(env, "PAYPETAL_APP_ID");
    this.secretKey = new Secret(b.secretKey != null ? b.secretKey : envValue(env, "PAYPETAL_SECRET_KEY"));
    this.webhookSecret =
        new Secret(
            b.webhookSecret != null ? b.webhookSecret : envValue(env, "PAYPETAL_WEBHOOK_SECRET"));
    if (b.timeout.isNegative() || b.timeout.isZero()) {
      throw configError("timeout must be positive.", "timeout");
    }
    if (b.maxRetries < 0 || b.maxRetries > 10) {
      throw configError("maxRetries must be from 0 to 10.", "maxRetries");
    }
    if (b.maxRetryAfter.isNegative()) {
      throw configError("maxRetryAfter must not be negative.", "maxRetryAfter");
    }
    String suffix = b.userAgentSuffix == null ? "" : b.userAgentSuffix;
    for (int i = 0; i < suffix.length(); i++) {
      char c = suffix.charAt(i);
      if (c < 0x20 || c > 0x7e) {
        throw configError("userAgentSuffix must be printable ASCII.", "userAgentSuffix");
      }
    }
    String userAgent =
        "paypetal-java/" + Version.VERSION + " java/" + System.getProperty("java.version")
            + (suffix.isEmpty() ? "" : " " + suffix);
    this.tokenStoreKey = tokenStoreKey(e.id(), baseUrl, appId == null ? "" : appId);

    Transport transport =
        b.transport != null
            ? b.transport
            : new JdkTransport(b.httpClient != null ? b.httpClient : JdkTransport.defaultClient(b.timeout));
    Requester.Config cfg =
        new Requester.Config(
            baseUrl,
            b.timeout,
            b.maxRetries,
            b.maxRetryAfter.toMillis() / 1000.0,
            userAgent,
            b.clock,
            this::secrets);
    Requester loginRequester = new Requester(cfg, transport, null);
    TokenStore store = b.tokenStore != null ? b.tokenStore : new MemoryTokenStore();
    TokenManager tokens =
        new TokenManager(store, tokenStoreKey, b.clock, ref -> login(loginRequester, ref));
    Requester requester = new Requester(cfg, transport, tokens);

    this.customers = new CustomerService(requester);
    this.payments = new PaymentService(requester);
    this.collections = new CollectionService(requester);
    this.transactions = new TransactionService(requester);
    this.banks = new BankService(requester);
    this.subWallets = new SubWalletService(requester);
    this.payouts = new PayoutService(requester);
    this.payoutAccounts = new PayoutAccountService(requester);
    this.trustCore = new TrustCoreService(requester);
    this.trustVault = new TrustVaultService(requester);
    this.webhooks = new Webhooks(() -> webhookSecret.value);
  }

  private static String envValue(Function<String, String> env, String name) {
    String v = env.apply(name);
    return v == null || v.isBlank() ? null : v.strip();
  }

  private static ValidationException configError(String message, String param) {
    return new ValidationException(
        message, null, "validation_error", "invalid_configuration", param, null, false, null, null);
  }

  private static String checkBaseUrl(String raw) {
    String url = raw;
    while (url.endsWith("/")) {
      url = url.substring(0, url.length() - 1);
    }
    URI u;
    try {
      u = new URI(url);
    } catch (URISyntaxException ex) {
      throw configError("baseUrl must be an absolute URL.", "baseUrl");
    }
    if (u.getScheme() == null || u.getRawAuthority() == null || u.getHost() == null) {
      throw configError("baseUrl must be an absolute URL.", "baseUrl");
    }
    String scheme = u.getScheme().toLowerCase(java.util.Locale.ROOT);
    boolean local = LOCAL_HOSTS.contains(u.getHost().toLowerCase(java.util.Locale.ROOT));
    if (!"https".equals(scheme) && !("http".equals(scheme) && local)) {
      throw configError("baseUrl must use https (http is allowed only for localhost).", "baseUrl");
    }
    if (u.getRawUserInfo() != null || u.getRawQuery() != null || u.getRawFragment() != null) {
      throw configError(
          "baseUrl must not contain credentials, a query string or a fragment.", "baseUrl");
    }
    return url;
  }

  private List<String> secrets() {
    List<String> out = new ArrayList<>();
    if (secretKey.value != null) {
      out.add(secretKey.value);
      if (appId != null) {
        out.add(loginPayload(appId, secretKey.value));
      }
    }
    if (webhookSecret.value != null) {
      out.add(webhookSecret.value);
    }
    return out;
  }

  /** {@code base64("secretKey:appId")}, standard alphabet, padded. */
  static String loginPayload(String appId, String secretKey) {
    return Base64.getEncoder()
        .encodeToString((secretKey + ":" + appId).getBytes(StandardCharsets.UTF_8));
  }

  /** {@code paypetal:token:v1:{environment}:{sha256(baseUrl)[:12]}:{appId}}. */
  static String tokenStoreKey(String environment, String baseUrl, String appId) {
    try {
      byte[] h = MessageDigest.getInstance("SHA-256").digest(baseUrl.getBytes(StandardCharsets.UTF_8));
      StringBuilder hex = new StringBuilder();
      for (int i = 0; i < 6; i++) {
        hex.append(String.format("%02x", h[i]));
      }
      return "paypetal:token:v1:" + environment + ":" + hex + ":" + appId;
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is unavailable");
    }
  }

  private TokenManager.LoginResult login(Requester requester, String reference) {
    if (appId == null || appId.isEmpty() || secretKey.value == null || secretKey.value.isEmpty()) {
      throw new AuthenticationException(
          "Missing credentials: set appId and secretKey on the builder, or PAYPETAL_APP_ID and "
              + "PAYPETAL_SECRET_KEY.",
          null, null, "missing_credentials", null, reference, false, null, null);
    }
    Map<String, Object> body = new java.util.LinkedHashMap<>();
    body.put("base64Hashed", loginPayload(appId, secretKey.value));
    ApiResponse<Object> res =
        requester.request(
            RequestSpec.of("POST", Requester.LOGIN_PATH, RequestSpec.Policy.READ)
                .body(body)
                .reference(reference)
                .noAuth()
                .build());
    Object data = res.getData();
    Object token = data instanceof Map ? ((Map<?, ?>) data).get("accessToken") : null;
    if (!(token instanceof String) || ((String) token).isEmpty()) {
      throw new AuthenticationException(
          "Login succeeded but no access token was returned.",
          res.getStatusCode(), null, "invalid_login_response", null, reference, false, null, null);
    }
    return new TokenManager.LoginResult((String) token, ((Map<?, ?>) data).get("expireAt"));
  }

  /** A new builder. */
  public static Builder builder() {
    return new Builder();
  }

  /** The environment. */
  public Environment getEnvironment() {
    return environment;
  }

  /** The API base URL. */
  public String getBaseUrl() {
    return baseUrl;
  }

  /** The app id. */
  public String getAppId() {
    return appId;
  }

  /** The key under which access tokens are cached in the {@link TokenStore}. */
  public String getTokenStoreKey() {
    return tokenStoreKey;
  }

  /** Customers. */
  public CustomerService customers() {
    return customers;
  }

  /** Payment links. */
  public PaymentService payments() {
    return payments;
  }

  /** Bank-transfer collections. */
  public CollectionService collections() {
    return collections;
  }

  /** Payments and collections by reference. */
  public TransactionService transactions() {
    return transactions;
  }

  /** Banks and account-name lookup. */
  public BankService banks() {
    return banks;
  }

  /** Sub-wallets. */
  public SubWalletService subWallets() {
    return subWallets;
  }

  /** Payouts to bank accounts. */
  public PayoutService payouts() {
    return payouts;
  }

  /** Customers' payout bank accounts. */
  public PayoutAccountService payoutAccounts() {
    return payoutAccounts;
  }

  /** TrustCore escrow. */
  public TrustCoreService trustCore() {
    return trustCore;
  }

  /** TrustVault escrow. */
  public TrustVaultService trustVault() {
    return trustVault;
  }

  /** Webhook verification with this client's webhook secret. */
  public Webhooks webhooks() {
    return webhooks;
  }

  @Override
  public String toString() {
    return "PayPetalClient(environment=" + environment.id() + ", appId=" + appId + ")";
  }

  /** Builds a {@link PayPetalClient}. */
  public static final class Builder {
    private Environment environment;
    private String environmentName;
    private String appId;
    private String secretKey;
    private String webhookSecret;
    private String baseUrl;
    private Duration timeout = Duration.ofSeconds(30);
    private int maxRetries = 2;
    private Duration maxRetryAfter = Duration.ofSeconds(60);
    private HttpClient httpClient;
    private TokenStore tokenStore;
    private String userAgentSuffix;
    private Transport transport;
    private SdkClock clock = SdkClock.SYSTEM;
    private Function<String, String> env = System::getenv;

    private Builder() {}

    /** Required (or set {@code PAYPETAL_ENVIRONMENT}). */
    public Builder environment(Environment environment) {
      this.environment = environment;
      this.environmentName = null;
      return this;
    }

    /** {@code "sandbox"} or {@code "production"}, for configuration files. */
    public Builder environment(String environment) {
      this.environment = null;
      this.environmentName = environment;
      return this;
    }

    /** Your app id. Defaults to {@code PAYPETAL_APP_ID}. */
    public Builder appId(String appId) {
      this.appId = appId;
      return this;
    }

    /** Your secret key. Defaults to {@code PAYPETAL_SECRET_KEY}. Server-side only. */
    public Builder secretKey(String secretKey) {
      this.secretKey = secretKey;
      return this;
    }

    /**
     * Checks webhook signatures. Not your secret key. Defaults to {@code PAYPETAL_WEBHOOK_SECRET}.
     */
    public Builder webhookSecret(String webhookSecret) {
      this.webhookSecret = webhookSecret;
      return this;
    }

    /** Overrides the API host (tests, mocks). https only, except localhost. */
    public Builder baseUrl(String baseUrl) {
      this.baseUrl = baseUrl;
      return this;
    }

    /** Time limit per attempt (default 30 seconds). Also the connect timeout of the default client. */
    public Builder timeout(Duration timeout) {
      this.timeout = java.util.Objects.requireNonNull(timeout, "timeout");
      return this;
    }

    /** Automatic retries for safe failures (default 2; 0 disables). */
    public Builder maxRetries(int maxRetries) {
      this.maxRetries = maxRetries;
      return this;
    }

    /** The longest {@code Retry-After} to wait on a 429 before throwing (default 60 seconds). */
    public Builder maxRetryAfter(Duration maxRetryAfter) {
      this.maxRetryAfter = java.util.Objects.requireNonNull(maxRetryAfter, "maxRetryAfter");
      return this;
    }

    /**
     * Your own {@link HttpClient} (proxy, TLS, executor). It must not follow redirects. The request
     * timeout is still set per request.
     */
    public Builder httpClient(HttpClient httpClient) {
      this.httpClient = httpClient;
      return this;
    }

    /** Where to cache access tokens (default: in memory, per client). */
    public Builder tokenStore(TokenStore tokenStore) {
      this.tokenStore = tokenStore;
      return this;
    }

    /** Appended to the User-Agent header, such as {@code "myapp/1.2"}. */
    public Builder userAgentSuffix(String userAgentSuffix) {
      this.userAgentSuffix = userAgentSuffix;
      return this;
    }

    Builder transport(Transport transport) {
      this.transport = transport;
      return this;
    }

    Builder clock(SdkClock clock) {
      this.clock = clock;
      return this;
    }

    Builder env(Function<String, String> env) {
      this.env = env;
      return this;
    }

    /**
     * Builds the client.
     *
     * @throws ValidationException if the configuration is invalid (code {@code invalid_configuration})
     */
    public PayPetalClient build() {
      return new PayPetalClient(this);
    }

    @Override
    public String toString() {
      return "PayPetalClient.Builder(...)";
    }
  }
}
