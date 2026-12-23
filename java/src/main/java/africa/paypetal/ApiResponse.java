package africa.paypetal;

import java.util.Map;

/**
 * A result together with its HTTP response metadata. Returned by the {@code ...WithResponse} methods.
 *
 * @param <T> the result type
 */
public final class ApiResponse<T> {
  private final T data;
  private final int statusCode;
  private final Map<String, String> headers;
  private final String responseCode;
  private final String message;

  ApiResponse(T data, int statusCode, Map<String, String> headers, String responseCode, String message) {
    this.data = data;
    this.statusCode = statusCode;
    this.headers = headers;
    this.responseCode = responseCode;
    this.message = message;
  }

  <U> ApiResponse<U> withData(U newData) {
    return new ApiResponse<>(newData, statusCode, headers, responseCode, message);
  }

  /** The result. */
  public T getData() {
    return data;
  }

  /** The HTTP status code. */
  public int getStatusCode() {
    return statusCode;
  }

  /** Response headers with lower-case names (read-only). */
  public Map<String, String> getHeaders() {
    return headers;
  }

  /** PayPetal's {@code responseCode}, or {@code null}. */
  public String getResponseCode() {
    return responseCode;
  }

  /** PayPetal's {@code message}, or {@code null}. */
  public String getMessage() {
    return message;
  }

  @Override
  public String toString() {
    return "ApiResponse(statusCode=" + statusCode + ", data=" + data + ")";
  }
}
