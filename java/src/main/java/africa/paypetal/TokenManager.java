package africa.paypetal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.temporal.ChronoField;
import java.time.temporal.TemporalAccessor;

/** Access-token cache with a single shared login (single-flight). Thread-safe. */
final class TokenManager {
  static final long RENEW_BEFORE_MS = 3_600_000L;
  static final long MAX_LIFETIME_MS = 7L * 24 * 3_600_000L;

  /** Logs in and returns the token and the raw {@code expireAt}. */
  interface Login {
    LoginResult login(String reference);
  }

  static final class LoginResult {
    final String accessToken;
    final Object expireAt;

    LoginResult(String accessToken, Object expireAt) {
      this.accessToken = accessToken;
      this.expireAt = expireAt;
    }

    @Override
    public String toString() {
      return "LoginResult([REDACTED])";
    }
  }

  private static final DateTimeFormatter ISO =
      new DateTimeFormatterBuilder()
          .parseCaseInsensitive()
          .append(DateTimeFormatter.ISO_LOCAL_DATE)
          .optionalStart()
          .appendLiteral('T')
          .optionalEnd()
          .optionalStart()
          .appendLiteral(' ')
          .optionalEnd()
          .append(DateTimeFormatter.ISO_LOCAL_TIME)
          .optionalStart()
          .appendOffset("+HH:MM", "Z")
          .optionalEnd()
          .optionalStart()
          .appendOffset("+HHMM", "Z")
          .optionalEnd()
          .toFormatter();

  private final TokenStore store;
  private final String key;
  private final SdkClock clock;
  private final Login login;
  private final Object lock = new Object();
  private volatile StoredToken memo;

  TokenManager(TokenStore store, String key, SdkClock clock, Login login) {
    this.store = store;
    this.key = key;
    this.clock = clock;
    this.login = login;
  }

  private boolean usable(StoredToken t) {
    return t != null
        && !t.getAccessToken().isEmpty()
        && clock.nowMillis() < t.getExpiresAt().toEpochMilli() - RENEW_BEFORE_MS;
  }

  StoredToken getToken(String reference) {
    StoredToken m = memo;
    if (usable(m)) {
      return m;
    }
    synchronized (lock) {
      m = memo;
      if (usable(m)) {
        return m;
      }
      StoredToken cached = store.get(key);
      if (usable(cached)) {
        memo = cached;
        return cached;
      }
      long started = clock.nowMillis();
      LoginResult r = login.login(reference);
      StoredToken token =
          new StoredToken(r.accessToken, Instant.ofEpochMilli(resolveExpiry(started, r.expireAt)));
      long ttl = (token.getExpiresAt().toEpochMilli() - RENEW_BEFORE_MS - clock.nowMillis()) / 1000;
      if (ttl > 0) {
        store.set(key, token, ttl);
      }
      memo = token;
      return token;
    }
  }

  void invalidate(StoredToken failed) {
    synchronized (lock) {
      StoredToken m = memo;
      if (m != null && !same(m.getAccessToken(), failed.getAccessToken())) {
        return;
      }
      memo = null;
      StoredToken cached = store.get(key);
      if (cached == null || same(cached.getAccessToken(), failed.getAccessToken())) {
        store.delete(key);
      }
    }
  }

  private static boolean same(String a, String b) {
    return MessageDigest.isEqual(
        a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
  }

  static long resolveExpiry(long startedMillis, Object expireAt) {
    Long parsed = parseExpireAt(expireAt);
    if (parsed == null) {
      // Unreadable expiry: usable for this call, renewed on the next.
      return startedMillis + RENEW_BEFORE_MS + 60_000L;
    }
    return Math.min(parsed, startedMillis + MAX_LIFETIME_MS);
  }

  /** Epoch millis of an ISO-8601 timestamp with a time zone, or {@code null}. */
  static Long parseExpireAt(Object value) {
    if (!(value instanceof String) || ((String) value).length() < 16) {
      return null;
    }
    try {
      TemporalAccessor t = ISO.parse(((String) value).strip());
      if (!t.isSupported(ChronoField.OFFSET_SECONDS)) {
        return null;
      }
      return Instant.from(java.time.OffsetDateTime.from(t)).toEpochMilli();
    } catch (RuntimeException e) {
      return null;
    }
  }
}
