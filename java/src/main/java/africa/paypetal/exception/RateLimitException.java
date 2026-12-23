package africa.paypetal.exception;

import java.util.Map;

/** Too many requests (HTTP 429). {@link #getRetryAfter()} is in seconds. */
public class RateLimitException extends PayPetalException {
  private static final long serialVersionUID = 1L;

  private final Integer retryAfter;

  /** Creates the exception. The SDK creates these; you may create them in your own tests. */
  public RateLimitException(
      String message,
      Integer httpStatus,
      String type,
      String code,
      String param,
      String reference,
      boolean outcomeUnknown,
      Map<String, String> headers,
      Object raw,
      Integer retryAfter) {
    super(message, httpStatus, type, code, param, reference, outcomeUnknown, headers, raw);
    this.retryAfter = retryAfter;
  }

  /** Seconds to wait before retrying, from the {@code Retry-After} header; {@code null} if absent. */
  public Integer getRetryAfter() {
    return retryAfter;
  }
}
