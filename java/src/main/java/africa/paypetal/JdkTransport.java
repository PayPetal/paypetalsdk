package africa.paypetal;

import java.io.IOException;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.net.ssl.SSLHandshakeException;

/** {@link Transport} over {@link java.net.http.HttpClient}. */
final class JdkTransport implements Transport {
  private final HttpClient http;

  JdkTransport(HttpClient http) {
    this.http = http;
  }

  static HttpClient defaultClient(Duration connectTimeout) {
    return HttpClient.newBuilder()
        .connectTimeout(connectTimeout)
        .followRedirects(HttpClient.Redirect.NEVER)
        .version(HttpClient.Version.HTTP_1_1)
        .build();
  }

  @Override
  public TransportResponse send(
      String method, String url, Map<String, String> headers, byte[] body, Duration timeout)
      throws TransportFailure, InterruptedException {
    HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url)).timeout(timeout);
    headers.forEach(b::header);
    b.method(
        method,
        body == null
            ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofByteArray(body));
    HttpResponse<byte[]> res;
    FailureKind failure = null;
    res = null;
    try {
      res = http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
    } catch (IOException e) {
      failure = classify(e);
    }
    // Thrown outside the catch block and without a cause: the JDK exception may reference the request,
    // which carries the Authorization header.
    if (res == null) {
      throw new TransportFailure(failure == null ? FailureKind.RESET : failure);
    }
    Map<String, String> h = new LinkedHashMap<>();
    for (Map.Entry<String, List<String>> e : res.headers().map().entrySet()) {
      h.put(e.getKey().toLowerCase(Locale.ROOT), String.join(", ", e.getValue()));
    }
    byte[] bytes = res.body();
    return new TransportResponse(
        res.statusCode(), h, bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8));
  }

  /** Decides whether the request may have reached the server. */
  static FailureKind classify(Throwable e) {
    if (e instanceof HttpConnectTimeoutException) {
      return FailureKind.NOT_SENT;
    }
    if (e instanceof HttpTimeoutException) {
      return FailureKind.TIMEOUT;
    }
    for (Throwable t = e; t != null; t = t.getCause() == t ? null : t.getCause()) {
      if (t instanceof ConnectException
          || t instanceof UnknownHostException
          || t instanceof NoRouteToHostException
          || t instanceof UnresolvedAddressException
          || t instanceof SSLHandshakeException) {
        return FailureKind.NOT_SENT;
      }
    }
    return FailureKind.RESET;
  }
}
