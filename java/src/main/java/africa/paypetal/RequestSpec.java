package africa.paypetal;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** One API call: what to send and how it may be retried. */
final class RequestSpec {
  /**
   * How a call may be retried after a timeout, a reset or a 5xx. Whatever the policy, 429s (after
   * Retry-After), requests that provably never reached the server, and one 401 after re-login are
   * retried: none of them can have taken effect.
   */
  enum Policy {
    /** No side effects: always retried. */
    READ,
    /** The server deduplicates on the pinned reference: retried. */
    IDEMPOTENT,
    /** Never retried; the error is flagged outcome-unknown. */
    UNSAFE
  }

  final String method;
  final String path;
  final Policy policy;
  final Map<String, String> query;
  final Object body;
  final String reference;
  final Set<String> outcomeUnknownCodes;
  final boolean outcomeUnknownOn5xx;
  final String checkHint;
  final boolean noAuth;

  private RequestSpec(Builder b) {
    this.method = b.method;
    this.path = b.path;
    this.policy = b.policy;
    this.query = Collections.unmodifiableMap(new LinkedHashMap<>(b.query));
    this.body = b.body;
    this.reference = b.reference;
    this.outcomeUnknownCodes = b.outcomeUnknownCodes;
    this.outcomeUnknownOn5xx = b.outcomeUnknownOn5xx;
    this.checkHint = b.checkHint;
    this.noAuth = b.noAuth;
  }

  static Builder of(String method, String path, Policy policy) {
    return new Builder(method, path, policy);
  }

  @Override
  public String toString() {
    return "RequestSpec(" + method + " " + path + ")";
  }

  static final class Builder {
    private final String method;
    private final String path;
    private final Policy policy;
    private final Map<String, String> query = new LinkedHashMap<>();
    private Object body;
    private String reference;
    private Set<String> outcomeUnknownCodes = Collections.emptySet();
    private boolean outcomeUnknownOn5xx;
    private String checkHint;
    private boolean noAuth;

    private Builder(String method, String path, Policy policy) {
      this.method = method;
      this.path = path;
      this.policy = policy;
    }

    Builder query(String key, Object value) {
      if (value != null) {
        query.put(key, String.valueOf(value));
      }
      return this;
    }

    Builder body(Object body) {
      this.body = body;
      return this;
    }

    Builder reference(String reference) {
      this.reference = reference;
      return this;
    }

    Builder outcomeUnknownCodes(Set<String> codes) {
      this.outcomeUnknownCodes = codes;
      return this;
    }

    Builder outcomeUnknownOn5xx() {
      this.outcomeUnknownOn5xx = true;
      return this;
    }

    Builder checkHint(String hint) {
      this.checkHint = hint;
      return this;
    }

    Builder noAuth() {
      this.noAuth = true;
      return this;
    }

    RequestSpec build() {
      return new RequestSpec(this);
    }
  }
}
