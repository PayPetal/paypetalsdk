package africa.paypetal.exception;

import java.util.Map;

/** The request conflicts with the current state, such as a duplicate. */
public class ConflictException extends PayPetalException {
  private static final long serialVersionUID = 1L;

  /** Creates the exception. The SDK creates these; you may create them in your own tests. */
  public ConflictException(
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
  public ConflictException(String message, String code) {
    this(message, null, null, code, null, null, false, null, null);
  }
}
