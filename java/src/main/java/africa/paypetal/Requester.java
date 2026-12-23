package africa.paypetal;

import africa.paypetal.exception.AuthenticationException;
import africa.paypetal.exception.ConflictException;
import africa.paypetal.exception.ConnectionException;
import africa.paypetal.exception.InvalidRequestException;
import africa.paypetal.exception.NotFoundException;
import africa.paypetal.exception.PayPetalException;
import africa.paypetal.exception.PaymentException;
import africa.paypetal.exception.RateLimitException;
import africa.paypetal.exception.ServerException;
import africa.paypetal.exception.ValidationException;
import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** The request engine: authentication, retries and error mapping. */
final class Requester {
  static final String LOGIN_PATH = "/api/auth/login";
  private static final double BACKOFF_BASE_S = 0.5;
  private static final double BACKOFF_CAP_S = 8.0;
  private static final System.Logger LOG = System.getLogger("africa.paypetal");

  /** Settings shared by every request of one client. */
  static final class Config {
    final String baseUrl;
    final Duration timeout;
    final int maxRetries;
    final double maxRetryAfterSeconds;
    final String userAgent;
    final SdkClock clock;
    final Supplier<List<String>> secrets;

    Config(
        String baseUrl,
        Duration timeout,
        int maxRetries,
        double maxRetryAfterSeconds,
        String userAgent,
        SdkClock clock,
        Supplier<List<String>> secrets) {
      this.baseUrl = baseUrl;
      this.timeout = timeout;
      this.maxRetries = maxRetries;
      this.maxRetryAfterSeconds = maxRetryAfterSeconds;
      this.userAgent = userAgent;
      this.clock = clock;
      this.secrets = secrets;
    }

    @Override
    public String toString() {
      return "Config(baseUrl=" + baseUrl + ")";
    }
  }

  private final Config cfg;
  private final Transport transport;
  /** Null for the login requester, which sends only unauthenticated requests. */
  private final TokenManager tokens;

  Requester(Config cfg, Transport transport, TokenManager tokens) {
    this.cfg = cfg;
    this.transport = transport;
    this.tokens = tokens;
  }

  @Override
  public String toString() {
    return "Requester(" + cfg.baseUrl + ")";
  }

  // ------------------------------------------------------------------ the loop

  ApiResponse<Object> request(RequestSpec spec) {
    byte[] body = encode(spec);
    int retries = 0;
    boolean reauthed = false;
    boolean lastMayHaveRun = false;
    while (true) {
      StoredToken token = null;
      if (!spec.noAuth) {
        if (tokens == null) {
          throw new IllegalStateException("this requester cannot send authenticated requests");
        }
        token = tokens.getToken(spec.reference);
      }
      Transport.TransportResponse res = null;
      Transport.FailureKind failure = null;
      boolean interrupted = false;
      try {
        res =
            transport.send(
                spec.method, url(spec), headers(token, body != null), body, cfg.timeout);
      } catch (Transport.TransportFailure f) {
        failure = f.kind;
      } catch (InterruptedException e) {
        interrupted = true;
      }
      if (interrupted) {
        Thread.currentThread().interrupt();
        throw interruptedError(spec, true);
      }
      if (res == null) {
        boolean mayHaveRun = failure != Transport.FailureKind.NOT_SENT;
        if ((!mayHaveRun || spec.policy != RequestSpec.Policy.UNSAFE) && retries < cfg.maxRetries) {
          long delay = backoffMillis(retries);
          log("retry", spec, "attempt=" + (retries + 1) + " delayMs=" + delay + " reason=" + reason(failure));
          retries++;
          lastMayHaveRun = mayHaveRun;
          sleep(spec, delay, lastMayHaveRun);
          continue;
        }
        throw connectionError(spec, failure, mayHaveRun && spec.policy != RequestSpec.Policy.READ);
      }
      log("response", spec, "status=" + res.status);

      if (res.status == 401 && !spec.noAuth && token != null && !reauthed) {
        reauthed = true;
        tokens.invalidate(token);
        log("relogin", spec, "");
        continue;
      }

      if (res.status == 429) {
        Long ra = parseRetryAfter(res.headers.get("retry-after"), cfg.clock.nowMillis());
        if (retries < cfg.maxRetries && (ra == null || ra <= cfg.maxRetryAfterSeconds)) {
          long delay = ra != null ? ra * 1000L : backoffMillis(retries);
          log("retry", spec, "attempt=" + (retries + 1) + " delayMs=" + delay + " reason=rate_limited");
          retries++;
          lastMayHaveRun = false;
          sleep(spec, delay, false);
          continue;
        }
        throw apiError(spec, res, false);
      }

      ApiResponse<Object> ok = success(res);
      if (ok != null) {
        return ok;
      }
      boolean gatewayOrServer = res.status >= 500 || (res.status >= 200 && res.status < 300);
      if (gatewayOrServer
          && spec.policy != RequestSpec.Policy.UNSAFE
          && retries < cfg.maxRetries
          && res.status != 501) {
        long delay = backoffMillis(retries);
        log("retry", spec, "attempt=" + (retries + 1) + " delayMs=" + delay + " reason=http_" + res.status);
        retries++;
        lastMayHaveRun = true;
        sleep(spec, delay, true);
        continue;
      }
      throw apiError(spec, res, gatewayOrServer && spec.policy != RequestSpec.Policy.READ);
    }
  }

  private void sleep(RequestSpec spec, long millis, boolean mayHaveRun) {
    try {
      cfg.clock.sleepMillis(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw interruptedError(spec, mayHaveRun);
    }
  }

  // ------------------------------------------------------------------ helpers

  private byte[] encode(RequestSpec spec) {
    if (spec.body == null) {
      return null;
    }
    boolean badText;
    try {
      return Json.write(spec.body);
    } catch (Json.Unencodable e) {
      badText = e.badText;
    }
    if (badText) {
      throw new ValidationException(
          "The request contains text that is not valid Unicode (a lone surrogate).",
          null, "validation_error", "invalid_encoding", null, spec.reference, false, null, null);
    }
    throw new ValidationException(
        "metadata values must be strings, numbers, booleans, null, lists or maps with string keys.",
        null, "validation_error", "invalid_parameter", "metadata", spec.reference, false, null, null);
  }

  long backoffMillis(int retryIndex) {
    double ceiling = Math.min(BACKOFF_CAP_S, BACKOFF_BASE_S * Math.pow(2, retryIndex));
    return Math.round(cfg.clock.random() * ceiling * 1000.0);
  }

  private String url(RequestSpec spec) {
    StringBuilder sb = new StringBuilder(cfg.baseUrl).append(spec.path);
    char sep = '?';
    for (Map.Entry<String, String> e : spec.query.entrySet()) {
      sb.append(sep).append(Validate.encode(e.getKey())).append('=').append(Validate.encode(e.getValue()));
      sep = '&';
    }
    return sb.toString();
  }

  private Map<String, String> headers(StoredToken token, boolean hasBody) {
    Map<String, String> h = new LinkedHashMap<>();
    h.put("accept", "application/json");
    h.put("user-agent", cfg.userAgent);
    if (hasBody) {
      h.put("content-type", "application/json");
    }
    if (token != null) {
      h.put("authorization", "Bearer " + token.getAccessToken());
    }
    return h;
  }

  private static String reason(Transport.FailureKind kind) {
    switch (kind) {
      case NOT_SENT:
        return "not_sent";
      case TIMEOUT:
        return "timeout";
      default:
        return "reset";
    }
  }

  private void log(String event, RequestSpec spec, String fields) {
    if (LOG.isLoggable(System.Logger.Level.DEBUG)) {
      LOG.log(System.Logger.Level.DEBUG, "paypetal " + event + " " + spec.method + " " + spec.path + " " + fields);
    }
  }

  static Long parseRetryAfter(String value, long nowMillis) {
    if (value == null) {
      return null;
    }
    String v = value.strip();
    if (!v.isEmpty() && v.chars().allMatch(c -> c >= '0' && c <= '9')) {
      try {
        return Long.parseLong(v);
      } catch (NumberFormatException e) {
        return Long.MAX_VALUE;
      }
    }
    try {
      ZonedDateTime dt = ZonedDateTime.parse(v, DateTimeFormatter.RFC_1123_DATE_TIME);
      long diff = dt.toInstant().toEpochMilli() - nowMillis;
      return Math.max(0L, (long) Math.ceil(diff / 1000.0));
    } catch (RuntimeException e) {
      return null;
    }
  }

  private static final class Parsed {
    final boolean ok;
    final Object value;

    Parsed(boolean ok, Object value) {
      this.ok = ok;
      this.value = value;
    }
  }

  private static Parsed parseBody(String text) {
    if (text == null || text.isEmpty()) {
      return new Parsed(false, null);
    }
    Object v;
    try {
      v = Json.parse(text);
    } catch (Json.InvalidJson e) {
      return new Parsed(false, null);
    }
    return new Parsed(v instanceof Map || v instanceof List, v);
  }

  @SuppressWarnings("unchecked")
  private static ApiResponse<Object> success(Transport.TransportResponse res) {
    if (res.status < 200 || res.status >= 300) {
      return null;
    }
    Parsed p = parseBody(res.body);
    if (!p.ok || !(p.value instanceof Map)) {
      return null;
    }
    Map<String, Object> env = (Map<String, Object>) p.value;
    if (!"success".equals(env.get("status"))) {
      return null;
    }
    Object rc = env.get("responseCode");
    Object msg = env.get("message");
    return new ApiResponse<>(
        Json.normalizeMetadata(env.get("responseData")),
        res.status,
        Collections.unmodifiableMap(new LinkedHashMap<>(res.headers)),
        rc instanceof String ? (String) rc : null,
        msg instanceof String ? (String) msg : null);
  }

  private static String outcomeMessage(String base, RequestSpec spec) {
    String hint =
        spec.checkHint != null
            ? " Check its state with " + spec.checkHint + " before retrying."
            : " Check its state before retrying.";
    return base + " The request may have succeeded." + hint;
  }

  private PayPetalException connectionError(
      RequestSpec spec, Transport.FailureKind kind, boolean outcomeUnknown) {
    String base;
    String code;
    switch (kind) {
      case NOT_SENT:
        base = "Could not connect to PayPetal (the request was not sent).";
        code = "connection_failed";
        break;
      case TIMEOUT:
        base = "Timed out waiting for PayPetal to respond.";
        code = "timeout";
        break;
      default:
        base = "The connection to PayPetal failed before a response was received.";
        code = "connection_reset";
    }
    String message = outcomeUnknown ? outcomeMessage(base, spec) : base;
    return new ConnectionException(
        scrub(message), null, null, code, null, spec.reference, outcomeUnknown, null, null);
  }

  private PayPetalException interruptedError(RequestSpec spec, boolean mayHaveRun) {
    boolean outcomeUnknown =
        mayHaveRun && spec.policy != RequestSpec.Policy.READ && !"GET".equals(spec.method);
    String base = "The calling thread was interrupted before PayPetal responded.";
    String message = outcomeUnknown ? outcomeMessage(base, spec) : base;
    return new ConnectionException(
        scrub(message), null, null, "interrupted", null, spec.reference, outcomeUnknown, null, null);
  }

  @SuppressWarnings("unchecked")
  private PayPetalException apiError(RequestSpec spec, Transport.TransportResponse res, boolean ambiguous) {
    Parsed parsed = parseBody(res.body);
    Map<String, Object> env =
        parsed.ok && parsed.value instanceof Map ? (Map<String, Object>) parsed.value : null;
    Object dataRaw = env != null ? env.get("responseData") : null;
    Map<String, Object> data = dataRaw instanceof Map ? (Map<String, Object>) dataRaw : null;
    String errType = str(data, "type");
    String code = data != null && data.get("code") instanceof String
        ? (String) data.get("code")
        : (parsed.ok ? null : "non_json_response");
    String param = str(data, "param");
    int status = res.status;
    String message;
    if (str(data, "message") != null) {
      message = str(data, "message");
    } else if (str(env, "message") != null) {
      message = str(env, "message");
    } else if (parsed.ok) {
      message = "PayPetal returned HTTP " + status + ".";
    } else {
      message = "PayPetal returned HTTP " + status + " with a non-JSON body.";
    }

    boolean special =
        (code != null && spec.outcomeUnknownCodes.contains(code))
            || (spec.outcomeUnknownOn5xx && status >= 500);
    boolean outcomeUnknown = !"GET".equals(spec.method) && (ambiguous || special);
    if (outcomeUnknown) {
      message = outcomeMessage(message, spec);
    }

    Kind kind = classFor(errType, status);
    if (spec.noAuth && LOGIN_PATH.equals(spec.path) && status != 429 && status < 500) {
      kind = Kind.AUTHENTICATION;
    }
    if (!parsed.ok && status < 500 && status != 429 && status != 401 && status != 404) {
      kind = Kind.SERVER;
    }

    Map<String, String> headers = res.headers;
    Object raw;
    if (parsed.ok) {
      raw = scrubDeep(data);
    } else {
      String text = res.body == null ? "" : res.body;
      raw = scrub(text.length() > 500 ? text.substring(0, 500) : text);
    }
    message = scrub(message);
    String ref = spec.reference;
    switch (kind) {
      case VALIDATION:
        return new ValidationException(message, status, errType, code, param, ref, outcomeUnknown, headers, raw);
      case NOT_FOUND:
        return new NotFoundException(message, status, errType, code, param, ref, outcomeUnknown, headers, raw);
      case CONFLICT:
        return new ConflictException(message, status, errType, code, param, ref, outcomeUnknown, headers, raw);
      case PAYMENT:
        return new PaymentException(message, status, errType, code, param, ref, outcomeUnknown, headers, raw);
      case AUTHENTICATION:
        return new AuthenticationException(message, status, errType, code, param, ref, outcomeUnknown, headers, raw);
      case RATE_LIMIT:
        Long ra = parseRetryAfter(headers.get("retry-after"), cfg.clock.nowMillis());
        Integer retryAfter = ra == null ? null : (int) Math.min(ra, Integer.MAX_VALUE);
        return new RateLimitException(
            message, status, errType, code, param, ref, outcomeUnknown, headers, raw, retryAfter);
      case INVALID_REQUEST:
        return new InvalidRequestException(message, status, errType, code, param, ref, outcomeUnknown, headers, raw);
      default:
        return new ServerException(message, status, errType, code, param, ref, outcomeUnknown, headers, raw);
    }
  }

  private static String str(Map<String, Object> m, String key) {
    Object v = m == null ? null : m.get(key);
    return v instanceof String ? (String) v : null;
  }

  enum Kind {
    VALIDATION,
    NOT_FOUND,
    CONFLICT,
    PAYMENT,
    AUTHENTICATION,
    RATE_LIMIT,
    INVALID_REQUEST,
    SERVER
  }

  /** Picks the error class: {@code type} first, then the HTTP status. */
  static Kind classFor(String type, int status) {
    if (status == 429) {
      return Kind.RATE_LIMIT;
    }
    if (status == 401) {
      return Kind.AUTHENTICATION;
    }
    if (type != null) {
      switch (type) {
        case "validation_error":
          return Kind.VALIDATION;
        case "resource_not_found":
        case "not_found_error":
          return Kind.NOT_FOUND;
        case "conflict_error":
          return Kind.CONFLICT;
        case "payment_error":
          return Kind.PAYMENT;
        case "authentication_error":
          return Kind.AUTHENTICATION;
        case "rate_limit_error":
          return Kind.RATE_LIMIT;
        case "invalid_request_error":
          return Kind.INVALID_REQUEST;
        case "server_error":
        case "api_error":
          return Kind.SERVER;
        default:
          break;
      }
    }
    if (status == 404) {
      return Kind.NOT_FOUND;
    }
    if (status == 409) {
      return Kind.CONFLICT;
    }
    if (status == 403) {
      return Kind.AUTHENTICATION;
    }
    if (status >= 500) {
      return Kind.SERVER;
    }
    if (status >= 400) {
      return Kind.INVALID_REQUEST;
    }
    return Kind.SERVER;
  }

  String scrub(String text) {
    String out = text;
    for (String s : cfg.secrets.get()) {
      if (s != null && s.length() >= 4) {
        out = out.replace(s, "[REDACTED]");
      }
    }
    return out;
  }

  @SuppressWarnings("unchecked")
  Object scrubDeep(Object value) {
    if (value instanceof String) {
      return scrub((String) value);
    }
    if (value instanceof List) {
      List<Object> out = new ArrayList<>();
      for (Object v : (List<Object>) value) {
        out.add(scrubDeep(v));
      }
      return out;
    }
    if (value instanceof Map) {
      Map<String, Object> out = new LinkedHashMap<>();
      ((Map<String, Object>) value).forEach((k, v) -> out.put(scrub(k), scrubDeep(v)));
      return out;
    }
    return value;
  }
}
