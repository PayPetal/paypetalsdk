package africa.paypetal.exception;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Base class of every exception the SDK throws. It is unchecked.
 *
 * <p>The class is chosen from the API's {@code type} field, then from the HTTP status, and never from
 * the message. Branch on {@link #getCode()}; show {@link #getMessage()} to people.
 *
 * <p>When {@link #isOutcomeUnknown()} is true the request may have taken effect even though it failed.
 * Check the object's state (the message says how) before you retry.
 *
 * <p>These exceptions never carry a cause: the underlying HTTP exception holds the request, and the
 * request holds your access token.
 */
public class PayPetalException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  private final Integer httpStatus;
  private final String type;
  private final String code;
  private final String param;
  private final String reference;
  private final boolean outcomeUnknown;
  private final transient Map<String, String> headers;
  private final transient Object raw;

  /** Creates the exception. The SDK creates these; you may create them in your own tests. */
  public PayPetalException(
      String message,
      Integer httpStatus,
      String type,
      String code,
      String param,
      String reference,
      boolean outcomeUnknown,
      Map<String, String> headers,
      Object raw) {
    super(message, null, false, true);
    this.httpStatus = httpStatus;
    this.type = type;
    this.code = code;
    this.param = param;
    this.reference = reference;
    this.outcomeUnknown = outcomeUnknown;
    Map<String, String> h = new LinkedHashMap<>();
    if (headers != null) {
      headers.forEach((k, v) -> h.put(k.toLowerCase(Locale.ROOT), v));
    }
    this.headers = Collections.unmodifiableMap(h);
    this.raw = freeze(raw);
  }

  /** HTTP status of the response, or {@code null} when no response was received. */
  public Integer getHttpStatus() {
    return httpStatus;
  }

  /** Error class reported by the API, such as {@code validation_error}. */
  public String getType() {
    return type;
  }

  /** Machine-readable error code, such as {@code insufficient_balance}. Branch on this. */
  public String getCode() {
    return code;
  }

  /** The request field the error refers to, when known. */
  public String getParam() {
    return param;
  }

  /** The idempotency reference the call used (yours or generated). Reuse it to retry safely. */
  public String getReference() {
    return reference;
  }

  /** True when the request may have taken effect although it failed. Check its state first. */
  public boolean isOutcomeUnknown() {
    return outcomeUnknown;
  }

  /** Response headers with lower-case names; empty when no response was received. */
  public Map<String, String> getHeaders() {
    return headers == null ? Collections.emptyMap() : headers;
  }

  /**
   * The error {@code responseData} (or an excerpt of an unreadable body), for debugging. Never
   * contains your credentials. A read-only {@code Map}, {@code List}, {@code String} or {@code null}.
   */
  public Object getRaw() {
    return raw;
  }

  @Override
  public synchronized Throwable initCause(Throwable cause) {
    throw new IllegalStateException("PayPetal exceptions do not carry a cause.");
  }

  @Override
  public String toString() {
    return getClass().getName()
        + ": "
        + getMessage()
        + " (httpStatus="
        + httpStatus
        + ", type="
        + type
        + ", code="
        + code
        + ", param="
        + param
        + ", reference="
        + reference
        + ", outcomeUnknown="
        + outcomeUnknown
        + ")";
  }

  @SuppressWarnings("unchecked")
  private static Object freeze(Object value) {
    if (value instanceof Map) {
      Map<String, Object> out = new LinkedHashMap<>();
      ((Map<String, Object>) value).forEach((k, v) -> out.put(k, freeze(v)));
      return Collections.unmodifiableMap(out);
    }
    if (value instanceof List) {
      List<Object> out = new ArrayList<>();
      for (Object v : (List<Object>) value) {
        out.add(freeze(v));
      }
      return Collections.unmodifiableList(out);
    }
    return value;
  }
}
