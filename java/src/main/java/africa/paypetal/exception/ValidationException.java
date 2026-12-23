package africa.paypetal.exception;

import java.util.Map;

/** A field is missing or invalid. Also thrown locally, before anything is sent. */
public class ValidationException extends PayPetalException {
  private static final long serialVersionUID = 1L;

  /** Creates the exception. The SDK creates these; you may create them in your own tests. */
  public ValidationException(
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
  public ValidationException(String message, String code) {
    this(message, null, null, code, null, null, false, null, null);
  }
}
