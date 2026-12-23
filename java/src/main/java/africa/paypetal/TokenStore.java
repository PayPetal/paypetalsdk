package africa.paypetal;

/**
 * Where access tokens are cached. Implementations must be thread-safe.
 *
 * <p>The default, {@link MemoryTokenStore}, caches per client. Use a shared store (LyteCache, a
 * database) when many processes or servers share one app id, so they do not each log in. Keys never
 * contain your secret key; values are access tokens, so keep the store private.
 */
public interface TokenStore {
  /** The cached token for {@code key}, or {@code null}. */
  StoredToken get(String key);

  /** Caches {@code token}. {@code ttlSeconds} is how long it stays usable; it is always positive. */
  void set(String key, StoredToken token, long ttlSeconds);

  /** Removes the cached token, if any. */
  void delete(String key);
}
