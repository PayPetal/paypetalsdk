package africa.paypetal;

import java.util.concurrent.ConcurrentHashMap;

/** In-process {@link TokenStore} (the default). Thread-safe. */
public final class MemoryTokenStore implements TokenStore {
  private final ConcurrentHashMap<String, StoredToken> data = new ConcurrentHashMap<>();

  /** An empty store. */
  public MemoryTokenStore() {}

  @Override
  public StoredToken get(String key) {
    return data.get(key);
  }

  @Override
  public void set(String key, StoredToken token, long ttlSeconds) {
    data.put(key, token);
  }

  @Override
  public void delete(String key) {
    data.remove(key);
  }

  @Override
  public String toString() {
    return "MemoryTokenStore(size=" + data.size() + ")";
  }
}
