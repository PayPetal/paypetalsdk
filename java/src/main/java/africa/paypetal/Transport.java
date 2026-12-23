package africa.paypetal;

import java.time.Duration;
import java.util.Map;

/** Sends one HTTP request. Implementations must not follow redirects. */
interface Transport {
  /**
   * @throws TransportFailure when no complete response was received
   * @throws InterruptedException when the calling thread was interrupted
   */
  TransportResponse send(
      String method, String url, Map<String, String> headers, byte[] body, Duration timeout)
      throws TransportFailure, InterruptedException;

  /** A complete response. Header names are lower-case. */
  final class TransportResponse {
    final int status;
    final Map<String, String> headers;
    final String body;

    TransportResponse(int status, Map<String, String> headers, String body) {
      this.status = status;
      this.headers = headers;
      this.body = body;
    }

    @Override
    public String toString() {
      return "TransportResponse(status=" + status + ")";
    }
  }

  /** Whether a failed request may have reached the server. */
  enum FailureKind {
    /** Provably never reached the server: DNS, connection refused, TLS handshake. */
    NOT_SENT,
    /** No response in time; the server may have processed it. */
    TIMEOUT,
    /** The connection broke; the server may have processed it. */
    RESET
  }

  /** A transport failure. Carries no message, cause or stack trace, so nothing can leak through it. */
  final class TransportFailure extends Exception {
    private static final long serialVersionUID = 1L;
    final FailureKind kind;

    TransportFailure(FailureKind kind) {
      super(null, null, false, false);
      this.kind = kind;
    }
  }
}
