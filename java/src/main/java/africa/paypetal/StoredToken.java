package africa.paypetal;

import java.time.Instant;
import java.util.Objects;

/** A cached access token. Its {@link #toString()} never shows the token. */
public final class StoredToken {
  private final String accessToken;
  private final Instant expiresAt;

  /** Creates a token entry, for {@link TokenStore} implementations that deserialise one. */
  public StoredToken(String accessToken, Instant expiresAt) {
    this.accessToken = Objects.requireNonNull(accessToken, "accessToken");
    this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt");
  }

  /** The bearer token. Treat it as a secret. */
  public String getAccessToken() {
    return accessToken;
  }

  /** When the token must no longer be used. */
  public Instant getExpiresAt() {
    return expiresAt;
  }

  @Override
  public String toString() {
    return "StoredToken(accessToken=[REDACTED], expiresAt=" + expiresAt + ")";
  }
}
