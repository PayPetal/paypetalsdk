package africa.paypetal.exception;

import java.util.Map;

/** Login failed or the access token was rejected. Check the app id, secret key and environment. */
public class AuthenticationException extends PayPetalException {
  private static final long serialVersionUID = 1L;

  /** Creates the exception. The SDK creates these; you may create them in your own tests. */
  public AuthenticationException(
      String message,
      Integer httpStatus,
      String type,
      String code,
      String param,
      String reference,
      boolean outcomeUnknown,
      Map<String, String> headers,
      Object raw) {
    super(message, httpStatus, type, code, param, reference, outcomeUnknown, headers, raw);
  }

  /** Creates an exception with only a message and a code. */
  public AuthenticationException(String message, String code) {
    this(message, null, null, code, null, null, false, null, null);
  }
}
