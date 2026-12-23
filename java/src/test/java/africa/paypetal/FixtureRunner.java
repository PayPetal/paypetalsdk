package africa.paypetal;

import africa.paypetal.exception.PayPetalException;
import africa.paypetal.model.PayPetalObject;
import africa.paypetal.param.MilestoneParams;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * Runs one shared fixture (src/test/resources/fixtures, synced from spec/fixtures) and returns the
 * failures. See the fixtures README for the contract.
 */
final class FixtureRunner {
  static final Map<String, String> BASE =
      Map.of("sandbox", "https://sandbox.paypetalhq.xyz", "production", "https://connect.paypetal.co");
  private static final Pattern REF = Pattern.compile("^pp_sdk_[0-9a-f]{32}$");
  private static final Pattern SIX_DIGITS = Pattern.compile("^\\d{6}$");

  private FixtureRunner() {}

  // ------------------------------------------------------------------ context and matching

  static final class Ctx {
    final Map<String, Object> captures = Collections.synchronizedMap(new LinkedHashMap<>());
    final List<String> failures = Collections.synchronizedList(new ArrayList<>());

    void fail(String msg) {
      failures.add(msg);
    }
  }

  @SuppressWarnings("unchecked")
  static Map<String, Object> load(Path p) throws Exception {
    return (Map<String, Object>) Json.parse(new String(Files.readAllBytes(p), StandardCharsets.UTF_8));
  }

  /** Converts SDK results into plain data: maps, lists, strings, numbers, booleans. */
  static Object plain(Object v) {
    if (v instanceof PayPetalObject) {
      return ((PayPetalObject) v).toMap();
    }
    if (v instanceof Page) {
      Page<?> p = (Page<?>) v;
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("data", plain(p.getData()));
      m.put("page", (long) p.getPage());
      m.put("size", (long) p.getSize());
      m.put("totalPages", (long) p.getTotalPages());
      m.put("totalElements", p.getTotalElements());
      m.put("hasNextPage", p.hasNextPage());
      return m;
    }
    if (v instanceof List) {
      List<Object> out = new ArrayList<>();
      for (Object x : (List<?>) v) {
        out.add(plain(x));
      }
      return out;
    }
    return v;
  }

  static BigDecimal num(Object v) {
    if (v instanceof BigDecimal) {
      return (BigDecimal) v;
    }
    if (v instanceof Long || v instanceof Integer || v instanceof Short || v instanceof Byte) {
      return BigDecimal.valueOf(((Number) v).longValue());
    }
    return null;
  }

  @SuppressWarnings("unchecked")
  static void match(Object expected, Object actual, String path, Ctx ctx, boolean exact) {
    actual = plain(actual);
    if (expected instanceof String && ((String) expected).startsWith("$")) {
      String e = (String) expected;
      if (e.equals("$any")) {
        if (actual == null) {
          ctx.fail(path + ": expected a value");
        }
        return;
      }
      if (e.equals("$absent")) {
        if (actual != null) {
          ctx.fail(path + ": expected absent, got " + actual);
        }
        return;
      }
      if (e.equals("$ref")) {
        if (!(actual instanceof String) || !REF.matcher((String) actual).matches()) {
          ctx.fail(path + ": expected generated reference, got " + actual);
        }
        return;
      }
      if (e.startsWith("$capture:")) {
        ctx.captures.put(e.substring(9), actual);
        return;
      }
      if (e.startsWith("$same:")) {
        Object want = ctx.captures.get(e.substring(6));
        if (want == null || !want.equals(actual)) {
          ctx.fail(path + ": expected " + want + " (" + e + "), got " + actual);
        }
        return;
      }
    }
    if (expected instanceof Map && ((Map<String, Object>) expected).containsKey("$decimal")) {
      Object want = ((Map<String, Object>) expected).get("$decimal");
      if (actual instanceof Double || actual instanceof Float || actual instanceof Boolean) {
        ctx.fail(path + ": money must not be a binary float/boolean (got " + actual + ")");
        return;
      }
      BigDecimal got = num(actual);
      BigDecimal w = new BigDecimal(String.valueOf(want));
      if (got == null || got.compareTo(w) != 0) {
        ctx.fail(path + ": expected decimal " + want + ", got " + describe(actual));
      }
      return;
    }
    if (expected instanceof List) {
      if (!(actual instanceof List)) {
        ctx.fail(path + ": expected list, got " + describe(actual));
        return;
      }
      List<Object> e = (List<Object>) expected;
      List<Object> a = (List<Object>) actual;
      if (e.size() != a.size()) {
        ctx.fail(path + ": expected " + e.size() + " items, got " + a.size());
        return;
      }
      for (int i = 0; i < e.size(); i++) {
        match(e.get(i), a.get(i), path + "[" + i + "]", ctx, exact);
      }
      return;
    }
    if (expected instanceof Map) {
      if (!(actual instanceof Map)) {
        ctx.fail(path + ": expected object, got " + describe(actual));
        return;
      }
      Map<String, Object> e = (Map<String, Object>) expected;
      Map<String, Object> a = (Map<String, Object>) actual;
      for (Map.Entry<String, Object> en : e.entrySet()) {
        String k = en.getKey();
        if ("$absent".equals(en.getValue())) {
          if (a.get(k) != null) {
            ctx.fail(path + "." + k + ": expected absent");
          }
          continue;
        }
        if (!a.containsKey(k)) {
          ctx.fail(path + "." + k + ": missing");
          continue;
        }
        match(en.getValue(), a.get(k), path + "." + k, ctx, exact);
      }
      if (exact) {
        for (String k : a.keySet()) {
          if (!e.containsKey(k)) {
            ctx.fail(path + "." + k + ": unexpected key");
          }
        }
      }
      return;
    }
    if (expected instanceof Boolean || actual instanceof Boolean) {
      if (expected == null || !expected.equals(actual)) {
        ctx.fail(path + ": expected " + expected + ", got " + actual);
      }
      return;
    }
    BigDecimal en = num(expected);
    BigDecimal an = num(actual);
    if (en != null && an != null) {
      if (en.compareTo(an) != 0) {
        ctx.fail(path + ": expected " + expected + ", got " + actual);
      }
      return;
    }
    if (expected == null ? actual != null : !expected.equals(actual)) {
      ctx.fail(path + ": expected " + expected + ", got " + describe(actual));
    }
  }

  private static String describe(Object v) {
    return v == null ? "null" : v + " (" + v.getClass().getSimpleName() + ")";
  }

  // ------------------------------------------------------------------ fake clock

  static final class FakeClock implements SdkClock {
    final AtomicLong now;
    final List<Long> sleeps = Collections.synchronizedList(new ArrayList<>());

    FakeClock(long start) {
      this.now = new AtomicLong(start);
    }

    @Override
    public long nowMillis() {
      return now.get();
    }

    @Override
    public void sleepMillis(long millis) {
      sleeps.add(millis);
      now.addAndGet(millis);
    }

    @Override
    public double random() {
      return 0.5;
    }
  }

  // ------------------------------------------------------------------ mock transport

  static final class MockTransport implements Transport {
    final Ctx ctx;
    final String baseUrl;
    final List<Map<String, Object>> exchanges = new ArrayList<>();
    final List<Boolean> used = new ArrayList<>();
    final List<String> urls = Collections.synchronizedList(new ArrayList<>());
    final Set<String> tokens = Collections.synchronizedSet(new LinkedHashSet<>());
    volatile CountDownLatch release = new CountDownLatch(0);

    MockTransport(Ctx ctx, String baseUrl) {
      this.ctx = ctx;
      this.baseUrl = baseUrl;
    }

    @SuppressWarnings("unchecked")
    synchronized void load(List<Object> list) {
      exchanges.clear();
      used.clear();
      urls.clear();
      if (list == null) {
        return;
      }
      for (Object o : list) {
        Map<String, Object> e = (Map<String, Object>) o;
        exchanges.add(e);
        used.add(false);
        Map<String, Object> resp = (Map<String, Object>) e.get("response");
        Object body = resp == null ? null : resp.get("body");
        Object data = body instanceof Map ? ((Map<String, Object>) body).get("responseData") : null;
        if (data instanceof Map && ((Map<String, Object>) data).get("accessToken") instanceof String) {
          tokens.add((String) ((Map<String, Object>) data).get("accessToken"));
        }
      }
    }

    @SuppressWarnings("unchecked")
    @Override
    public TransportResponse send(
        String method, String url, Map<String, String> headers, byte[] body, Duration timeout)
        throws TransportFailure, InterruptedException {
      urls.add(url);
      if (!url.startsWith(baseUrl + "/")) {
        ctx.fail("request to unexpected host: " + url);
      }
      String rest = url.substring(Math.min(url.length(), baseUrl.length()));
      int q = rest.indexOf('?');
      String path = q < 0 ? rest : rest.substring(0, q);
      String query = q < 0 ? "" : rest.substring(q + 1);
      Map<String, Object> ex = null;
      synchronized (this) {
        for (int i = 0; i < exchanges.size(); i++) {
          Map<String, Object> req = (Map<String, Object>) exchanges.get(i).get("request");
          if (!used.get(i) && method.equals(req.get("method")) && path.equals(req.get("path"))) {
            used.set(i, true);
            ex = exchanges.get(i);
            break;
          }
        }
      }
      if (ex == null) {
        ctx.fail("unexpected request " + method + " " + path + "?" + query);
        throw new TransportFailure(FailureKind.NOT_SENT);
      }
      Map<String, Object> r = (Map<String, Object>) ex.get("request");
      String label = method + " " + path;
      if (r.containsKey("query")) {
        Map<String, Object> got = new LinkedHashMap<>();
        if (!query.isEmpty()) {
          for (String part : query.split("&")) {
            int eq = part.indexOf('=');
            got.put(
                URLDecoder.decode(part.substring(0, eq), StandardCharsets.UTF_8),
                URLDecoder.decode(part.substring(eq + 1), StandardCharsets.UTF_8));
          }
        }
        match(r.get("query"), got, label + " query", ctx, true);
      }
      Map<String, Object> hdrs = (Map<String, Object>) r.get("headers");
      if (hdrs != null) {
        for (Map.Entry<String, Object> h : hdrs.entrySet()) {
          match(h.getValue(), headers.get(h.getKey().toLowerCase(java.util.Locale.ROOT)),
              label + " header " + h.getKey(), ctx, false);
        }
      }
      List<Object> absent = (List<Object>) r.get("headersAbsent");
      if (absent != null) {
        for (Object h : absent) {
          if (headers.containsKey(((String) h).toLowerCase(java.util.Locale.ROOT))) {
            ctx.fail(label + ": header " + h + " must be absent");
          }
        }
      }
      if (r.containsKey("body") || r.containsKey("bodyContains")) {
        Object parsed = null;
        if (body != null) {
          try {
            parsed = Json.parse(new String(body, StandardCharsets.UTF_8));
          } catch (Json.InvalidJson e) {
            ctx.fail(label + ": body is not JSON");
          }
        }
        if (r.containsKey("body")) {
          match(r.get("body"), parsed, label + " body", ctx, true);
        }
        if (r.containsKey("bodyContains")) {
          match(r.get("bodyContains"), parsed, label + " body", ctx, false);
        }
      }
      Map<String, Object> resp = (Map<String, Object>) ex.get("response");
      if (Boolean.TRUE.equals(resp.get("awaitConcurrent"))) {
        release.await(2, TimeUnit.SECONDS);
      }
      Object network = resp.get("network");
      if ("timeout".equals(network)) {
        throw new TransportFailure(FailureKind.TIMEOUT);
      }
      if ("reset".equals(network)) {
        throw new TransportFailure(FailureKind.RESET);
      }
      if ("not_sent".equals(network)) {
        throw new TransportFailure(FailureKind.NOT_SENT);
      }
      String text;
      if (resp.containsKey("rawBody")) {
        text = (String) resp.get("rawBody");
      } else {
        text = toJson(resp.get("body"));
      }
      Map<String, String> rh = new LinkedHashMap<>();
      Map<String, Object> given = (Map<String, Object>) resp.get("headers");
      if (given != null) {
        given.forEach((k, v) -> rh.put(k.toLowerCase(java.util.Locale.ROOT), plainString(v)));
      }
      return new TransportResponse(((Number) num(resp.get("status"))).intValue(), rh, text);
    }

    synchronized void assertAllUsed(String where) {
      for (int i = 0; i < exchanges.size(); i++) {
        if (!used.get(i)) {
          @SuppressWarnings("unchecked")
          Map<String, Object> req = (Map<String, Object>) exchanges.get(i).get("request");
          ctx.fail(where + ": expected request " + req.get("method") + " " + req.get("path") + " was not made");
        }
      }
    }

    @Override
    public String toString() {
      return "MockTransport";
    }
  }

  /** Fixture JSON with numbers written exactly as numbers (the SDK's writer sends them as strings). */
  @SuppressWarnings("unchecked")
  static String toJson(Object v) {
    if (v == null) {
      return "null";
    }
    if (v instanceof BigDecimal) {
      return ((BigDecimal) v).toPlainString();
    }
    if (v instanceof Number || v instanceof Boolean) {
      return v.toString();
    }
    if (v instanceof String) {
      StringBuilder sb = new StringBuilder("\"");
      for (char c : ((String) v).toCharArray()) {
        if (c == '"' || c == '\\') {
          sb.append('\\').append(c);
        } else if (c < 0x20) {
          sb.append(String.format("\\u%04x", (int) c));
        } else {
          sb.append(c);
        }
      }
      return sb.append('"').toString();
    }
    if (v instanceof Map) {
      StringBuilder sb = new StringBuilder("{");
      for (Map.Entry<String, Object> e : ((Map<String, Object>) v).entrySet()) {
        if (sb.length() > 1) {
          sb.append(',');
        }
        sb.append(toJson(e.getKey())).append(':').append(toJson(e.getValue()));
      }
      return sb.append('}').toString();
    }
    StringBuilder sb = new StringBuilder("[");
    for (Object x : (List<Object>) v) {
      if (sb.length() > 1) {
        sb.append(',');
      }
      sb.append(toJson(x));
    }
    return sb.append(']').toString();
  }

  static String plainString(Object v) {
    return v instanceof BigDecimal ? ((BigDecimal) v).toPlainString() : String.valueOf(v);
  }

  // ------------------------------------------------------------------ invocation

  /** The call cannot be expressed through the Java API's types (a compile error for a user). */
  static final class StaticRejection extends Exception {
    private static final long serialVersionUID = 1L;

    StaticRejection(String message) {
      super(message);
    }
  }

  static final class Outcome {
    Object result;
    Map<String, Object> response;
    PayPetalException error;
    StaticRejection rejected;
    Throwable unexpected;
  }

  @SuppressWarnings("unchecked")
  static Object buildParams(Class<?> type, Map<String, Object> args) throws Exception {
    Object builder = type.getMethod("builder").invoke(null);
    Class<?> bc = builder.getClass();
    for (Map.Entry<String, Object> en : args.entrySet()) {
      String key = en.getKey();
      Object value = en.getValue();
      if (key.equals("milestone")) {
        Map<String, Object> m = (Map<String, Object>) value;
        if (m.containsKey("milestoneType")) {
          bc.getMethod("milestoneType", String.class).invoke(builder, m.get("milestoneType"));
        }
        if (m.containsKey("milestones")) {
          List<MilestoneParams> list = new ArrayList<>();
          for (Object o : (List<Object>) m.get("milestones")) {
            Map<String, Object> item = (Map<String, Object>) o;
            if (!(item.get("amount") instanceof String)) {
              throw new StaticRejection("milestone amount must be a String or BigDecimal");
            }
            list.add(MilestoneParams.of((String) item.get("amount"), (String) item.get("description")));
          }
          bc.getMethod("milestones", List.class).invoke(builder, list);
        }
        continue;
      }
      Method target;
      Object arg = value;
      try {
        if (value == null || value instanceof String) {
          target = bc.getMethod(key, String.class);
        } else if (value instanceof Map) {
          target = bc.getMethod(key, Map.class);
        } else if (value instanceof Long || (value instanceof BigDecimal && ((BigDecimal) value).scale() <= 0)) {
          target = bc.getMethod(key, int.class);
          arg = num(value).intValueExact();
        } else {
          throw new NoSuchMethodException(key);
        }
      } catch (NoSuchMethodException e) {
        throw new StaticRejection("no " + type.getSimpleName() + ".Builder." + key + "(" + describe(value) + ")");
      }
      target.invoke(builder, arg);
    }
    return bc.getMethod("build").invoke(builder);
  }

  @SuppressWarnings("unchecked")
  static Outcome invoke(PayPetalClient client, Map<String, Object> step) {
    Outcome out = new Outcome();
    String[] call = ((String) step.get("call")).split("\\.");
    boolean withResponse = Boolean.TRUE.equals(step.get("withResponse"));
    List<Object> args = step.get("args") == null ? List.of() : (List<Object>) step.get("args");
    try {
      Object service = PayPetalClient.class.getMethod(call[0]).invoke(client);
      String name = call[1] + (withResponse ? "WithResponse" : "");
      Method method = null;
      for (Method m : service.getClass().getMethods()) {
        if (m.getName().equals(name) && m.getParameterCount() == args.size()) {
          method = m;
        }
      }
      if (method == null) {
        throw new IllegalStateException("no method " + call[0] + "." + name + "/" + args.size());
      }
      Object[] actual = new Object[args.size()];
      Class<?>[] types = method.getParameterTypes();
      for (int i = 0; i < args.size(); i++) {
        Object a = args.get(i);
        if (a instanceof Map) {
          actual[i] = buildParams(types[i], (Map<String, Object>) a);
        } else if (a == null || a instanceof String) {
          if (types[i] != String.class) {
            throw new StaticRejection("argument " + i + " is not a String");
          }
          actual[i] = a;
        } else {
          throw new StaticRejection("argument " + i + " is " + describe(a));
        }
      }
      Object result;
      try {
        result = method.invoke(service, actual);
      } catch (InvocationTargetException e) {
        throw e.getCause();
      }
      if (Boolean.TRUE.equals(step.get("iterate"))) {
        List<Object> items = new ArrayList<>();
        for (Object x : ((Page<Object>) result).autoPagingIterable()) {
          items.add(x);
        }
        out.result = items;
      } else if (withResponse) {
        ApiResponse<Object> r = (ApiResponse<Object>) result;
        out.result = r.getData();
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("status", (long) r.getStatusCode());
        resp.put("headers", r.getHeaders());
        out.response = resp;
      } else {
        out.result = result;
      }
    } catch (PayPetalException e) {
      out.error = e;
    } catch (StaticRejection e) {
      out.rejected = e;
    } catch (Throwable t) {
      out.unexpected = t;
    }
    return out;
  }

  static String canonicalClass(PayPetalException e) {
    String n = e.getClass().getSimpleName();
    return n.endsWith("Exception") ? n.substring(0, n.length() - "Exception".length()) + "Error" : n;
  }

  @SuppressWarnings("unchecked")
  static void checkOutcome(Outcome out, Map<String, Object> expect, String where, Ctx ctx) {
    if (out.unexpected != null) {
      StringWriter sw = new StringWriter();
      out.unexpected.printStackTrace(new PrintWriter(sw));
      ctx.fail(where + ": unexpected " + sw);
      return;
    }
    if (out.rejected != null) {
      if (!Boolean.TRUE.equals(expect.get("staticRejectionAllowed"))) {
        ctx.fail(where + ": the Java API cannot express this call: " + out.rejected.getMessage());
      }
      return;
    }
    if (expect.containsKey("error")) {
      PayPetalException err = out.error;
      if (err == null) {
        ctx.fail(where + ": expected " + expect.get("error") + ", but the call succeeded with " + plain(out.result));
        return;
      }
      Map<String, Object> want = new LinkedHashMap<>((Map<String, Object>) expect.get("error"));
      Object cls = want.remove("class");
      if (cls != null && !cls.equals(canonicalClass(err))) {
        ctx.fail(where + ": expected " + cls + ", got " + err);
      }
      List<Object> notContains = (List<Object>) want.remove("messageNotContains");
      if (notContains != null) {
        for (Object s : notContains) {
          if (err.getMessage().contains((String) s) || err.toString().contains((String) s)
              || String.valueOf(err.getRaw()).contains((String) s)) {
            ctx.fail(where + ": error exposes " + ((String) s).substring(0, 6) + "...");
          }
        }
      }
      Map<String, Object> actual = new LinkedHashMap<>();
      for (String k : want.keySet()) {
        actual.put(k, errorField(err, k));
      }
      match(want, actual, where + " error", ctx, false);
      return;
    }
    if (out.error != null) {
      ctx.fail(where + ": unexpected " + out.error);
      return;
    }
    if (expect.containsKey("result")) {
      match(expect.get("result"), out.result, where + " result", ctx, false);
    }
    if (expect.containsKey("response")) {
      match(expect.get("response"), out.response, where + " response", ctx, false);
    }
  }

  static Object errorField(PayPetalException e, String k) {
    switch (k) {
      case "httpStatus":
        return e.getHttpStatus() == null ? null : (long) e.getHttpStatus();
      case "type":
        return e.getType();
      case "code":
        return e.getCode();
      case "param":
        return e.getParam();
      case "reference":
        return e.getReference();
      case "outcomeUnknown":
        return e.isOutcomeUnknown();
      case "headers":
        return e.getHeaders();
      case "retryAfter":
        return e instanceof africa.paypetal.exception.RateLimitException
            ? toLong(((africa.paypetal.exception.RateLimitException) e).getRetryAfter())
            : null;
      default:
        return "<unknown field " + k + ">";
    }
  }

  private static Long toLong(Integer i) {
    return i == null ? null : (long) i;
  }

  @SuppressWarnings("unchecked")
  static void checkSleeps(List<Long> sleeps, Map<String, Object> expect, String where, Ctx ctx) {
    if (expect.containsKey("sleepsMs")) {
      List<Object> want = (List<Object>) expect.get("sleepsMs");
      List<Long> w = new ArrayList<>();
      for (Object o : want) {
        w.add(num(o).longValueExact());
      }
      if (!w.equals(sleeps)) {
        ctx.fail(where + ": expected sleeps " + w + ", got " + sleeps);
      }
    }
    if (expect.containsKey("sleepsCount") && num(expect.get("sleepsCount")).intValue() != sleeps.size()) {
      ctx.fail(where + ": expected " + expect.get("sleepsCount") + " sleeps, got " + sleeps.size());
    }
    long cap = expect.containsKey("maxSleepMs") ? num(expect.get("maxSleepMs")).longValue() : 60_000L;
    for (long m : sleeps) {
      if (m < 0 || m > cap) {
        ctx.fail(where + ": sleep " + m + "ms outside [0, " + cap + "]");
      }
    }
  }

  // ------------------------------------------------------------------ leak-scan helpers

  static final class LogCapture extends Handler {
    final List<String> lines = Collections.synchronizedList(new ArrayList<>());

    @Override
    public void publish(LogRecord r) {
      String msg = r.getMessage();
      if (r.getParameters() != null) {
        msg = java.text.MessageFormat.format(msg, r.getParameters());
      }
      lines.add(r.getLevel() + " " + msg + (r.getThrown() != null ? " " + stack(r.getThrown()) : ""));
    }

    @Override
    public void flush() {}

    @Override
    public void close() {}
  }

  static String stack(Throwable t) {
    StringWriter sw = new StringWriter();
    t.printStackTrace(new PrintWriter(sw));
    return sw.toString();
  }

  /** All fields of an object (including inherited private ones), one level deep. */
  static String fieldDump(Object o) {
    StringBuilder sb = new StringBuilder();
    for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
      for (Field f : c.getDeclaredFields()) {
        if (Modifier.isStatic(f.getModifiers())) {
          continue;
        }
        try {
          f.setAccessible(true);
          sb.append(f.getName()).append('=').append(f.get(o)).append(';');
        } catch (ReflectiveOperationException | RuntimeException e) {
          sb.append(f.getName()).append("=<inaccessible>;");
        }
      }
    }
    return sb.toString();
  }

  /**
   * What a JSON serialiser or template engine would see: every public no-argument getter, recursively.
   */
  static String beanDump(Object o, int depth, IdentityHashMap<Object, Boolean> seen) {
    if (o == null || depth > 3 || seen.containsKey(o)) {
      return String.valueOf(o == null ? null : "<seen>");
    }
    if (o instanceof String || o instanceof Number || o instanceof Boolean || o instanceof Enum
        || o instanceof Service || o instanceof Webhooks) {
      return o.toString();
    }
    seen.put(o, true);
    StringBuilder sb = new StringBuilder(o.toString()).append('{');
    for (Method m : o.getClass().getMethods()) {
      if (m.getParameterCount() != 0 || Modifier.isStatic(m.getModifiers())
          || m.getDeclaringClass() == Object.class) {
        continue;
      }
      String n = m.getName();
      boolean accessor = n.startsWith("get") || n.startsWith("is");
      if (!accessor || n.equals("getClass")) {
        continue;
      }
      try {
        sb.append(n).append('=').append(beanDump(m.invoke(o), depth + 1, seen)).append(',');
      } catch (ReflectiveOperationException | RuntimeException e) {
        sb.append(n).append("=<error>,");
      }
    }
    return sb.append('}').toString();
  }

  static List<String> clientForms(PayPetalClient client) {
    List<String> forms = new ArrayList<>();
    forms.add(String.valueOf(client));
    forms.add(beanDump(client, 0, new IdentityHashMap<>()));
    return forms;
  }

  // ------------------------------------------------------------------ fixtures

  @SuppressWarnings("unchecked")
  static List<String> runApiFixture(Map<String, Object> fx) throws Exception {
    Ctx ctx = new Ctx();
    Map<String, Object> config =
        fx.get("config") == null ? Map.of() : (Map<String, Object>) fx.get("config");
    String env = (String) config.get("environment");
    String baseUrl =
        config.get("baseUrl") != null
            ? (String) config.get("baseUrl")
            : BASE.getOrDefault(env == null ? "" : env, "https://invalid.example");
    String nowIso = config.get("now") != null ? (String) config.get("now") : "2027-01-01T00:00:00Z";
    FakeClock clock = new FakeClock(Instant.parse(nowIso).toEpochMilli());
    MockTransport transport = new MockTransport(ctx, baseUrl);

    Logger log = Logger.getLogger("africa.paypetal");
    LogCapture capture = new LogCapture();
    capture.setLevel(Level.ALL);
    Level oldLevel = log.getLevel();
    log.addHandler(capture);
    log.setLevel(Level.ALL);

    List<String> secrets = new ArrayList<>();
    if (config.get("secretKey") instanceof String) {
      secrets.add((String) config.get("secretKey"));
      if (config.get("appId") instanceof String) {
        secrets.add(
            Base64.getEncoder()
                .encodeToString((config.get("secretKey") + ":" + config.get("appId")).getBytes(StandardCharsets.UTF_8)));
      }
    }
    List<PayPetalException> errors = new ArrayList<>();
    PayPetalClient client = null;
    try {
      List<Object> steps = fx.get("steps") == null ? List.of() : (List<Object>) fx.get("steps");
      for (int i = 0; i < steps.size(); i++) {
        Map<String, Object> s = (Map<String, Object>) steps.get(i);
        String where = "step " + (i + 1);
        Map<String, Object> expect =
            s.get("expect") == null ? Map.of() : (Map<String, Object>) s.get("expect");
        if (Boolean.TRUE.equals(s.get("construct"))) {
          Outcome o = new Outcome();
          try {
            makeClient(config, clock, transport);
            ctx.fail(where + ": construction should have failed");
            continue;
          } catch (PayPetalException e) {
            o.error = e;
            errors.add(e);
          }
          checkOutcome(o, expect, where, ctx);
          continue;
        }
        if (client == null) {
          try {
            client = makeClient(config, clock, transport);
          } catch (PayPetalException e) {
            ctx.fail(where + ": construction failed: " + e);
            break;
          }
        }
        if (s.containsKey("advanceSeconds") && !s.containsKey("call") && !s.containsKey("concurrent")) {
          clock.now.addAndGet(num(s.get("advanceSeconds")).multiply(BigDecimal.valueOf(1000)).longValue());
          continue;
        }
        if (Boolean.TRUE.equals(s.get("inspectClient"))) {
          for (Object bad : (List<Object>) expect.get("notContains")) {
            for (String form : clientForms(client)) {
              if (form.contains((String) bad)) {
                ctx.fail(where + ": client form exposes a secret");
              }
            }
          }
          continue;
        }
        transport.load((List<Object>) s.get("exchanges"));
        clock.sleeps.clear();
        if (s.containsKey("concurrent")) {
          List<Object> calls = (List<Object>) s.get("concurrent");
          transport.release = new CountDownLatch(1);
          ExecutorService pool = Executors.newFixedThreadPool(calls.size());
          List<Future<Outcome>> futures = new ArrayList<>();
          final PayPetalClient c = client;
          for (Object call : calls) {
            futures.add(pool.submit(() -> invoke(c, (Map<String, Object>) call)));
          }
          Thread.sleep(50);
          transport.release.countDown();
          for (int j = 0; j < futures.size(); j++) {
            Outcome o = futures.get(j).get(10, TimeUnit.SECONDS);
            if (o.error != null) {
              errors.add(o.error);
            }
            Map<String, Object> cexp = (Map<String, Object>) ((Map<String, Object>) calls.get(j)).get("expect");
            checkOutcome(o, cexp == null ? Map.of() : cexp, where + "." + (j + 1), ctx);
          }
          pool.shutdownNow();
        } else {
          String call = (String) s.get("call");
          List<Object> args = s.get("args") == null ? List.of() : (List<Object>) s.get("args");
          for (Object a : args) {
            if (a instanceof String && SIX_DIGITS.matcher((String) a).matches()
                && Pattern.compile("authorize|release", Pattern.CASE_INSENSITIVE).matcher(call).find()) {
              secrets.add((String) a);
            }
          }
          Outcome o = invoke(client, s);
          if (o.error != null) {
            errors.add(o.error);
          }
          if (o.rejected != null && !transport.urls.isEmpty()) {
            ctx.fail(where + ": a statically rejected call sent a request");
          }
          checkOutcome(o, expect, where, ctx);
          checkSleeps(new ArrayList<>(clock.sleeps), expect, where, ctx);
          if (expect.containsKey("captured")) {
            match(expect.get("captured"), new LinkedHashMap<>(ctx.captures), where + " captured", ctx, false);
          }
          if (expect.get("baseUrl") instanceof String) {
            for (String u : transport.urls) {
              if (!u.startsWith(expect.get("baseUrl") + "/")) {
                ctx.fail(where + ": request went to " + u);
              }
            }
          }
          if (o.rejected != null) {
            transport.load(null);
            continue;
          }
        }
        transport.assertAllUsed(where);
      }
    } finally {
      log.removeHandler(capture);
      log.setLevel(oldLevel);
    }

    List<String> sources = new ArrayList<>();
    sources.add(String.join("\n", capture.lines));
    for (PayPetalException e : errors) {
      sources.add(e.getMessage());
      sources.add(e.toString());
      sources.add(String.valueOf(e.getRaw()));
      sources.add(stack(e));
      sources.add(fieldDump(e));
      sources.add(String.valueOf(e.getCause()));
    }
    if (client != null) {
      sources.addAll(clientForms(client));
    }
    secrets.addAll(transport.tokens);
    for (String secret : secrets) {
      for (String src : sources) {
        if (src != null && src.contains(secret)) {
          ctx.fail("secret leak: " + secret.substring(0, Math.min(6, secret.length())) + "... found in logs/errors/client");
          break;
        }
      }
    }
    return ctx.failures;
  }

  static PayPetalClient makeClient(Map<String, Object> config, FakeClock clock, Transport transport) {
    PayPetalClient.Builder b =
        PayPetalClient.builder().transport(transport).clock(clock).env(k -> null);
    if (config.containsKey("environment")) {
      b.environment((String) config.get("environment"));
    }
    if (config.containsKey("appId")) {
      b.appId((String) config.get("appId"));
    }
    if (config.containsKey("secretKey")) {
      b.secretKey((String) config.get("secretKey"));
    }
    if (config.containsKey("baseUrl")) {
      b.baseUrl((String) config.get("baseUrl"));
    }
    if (config.containsKey("maxRetries")) {
      b.maxRetries(num(config.get("maxRetries")).intValueExact());
    }
    if (config.containsKey("maxRetryAfter")) {
      b.maxRetryAfter(Duration.ofMillis(num(config.get("maxRetryAfter")).multiply(BigDecimal.valueOf(1000)).longValue()));
    }
    if (config.containsKey("timeoutMs")) {
      b.timeout(Duration.ofMillis(num(config.get("timeoutMs")).longValue()));
    }
    return b.build();
  }

  @SuppressWarnings("unchecked")
  static List<String> runWebhookFixture(Map<String, Object> fx) {
    Ctx ctx = new Ctx();
    for (Object o : (List<Object>) fx.get("cases")) {
      Map<String, Object> c = (Map<String, Object>) o;
      String where = (String) c.get("name");
      byte[] raw = ((String) c.get("rawBody")).getBytes(StandardCharsets.UTF_8);
      Map<String, Object> expect = (Map<String, Object>) c.get("expect");
      Map<String, Object> options = c.get("options") == null ? Map.of() : (Map<String, Object>) c.get("options");
      String sig = (String) c.get("signature");
      List<String> secrets = new ArrayList<>();
      for (Object s : (List<Object>) c.get("secrets")) {
        secrets.add((String) s);
      }
      Duration tolerance =
          options.containsKey("toleranceSeconds")
              ? Duration.ofMillis(num(options.get("toleranceSeconds")).multiply(BigDecimal.valueOf(1000)).longValue())
              : null;
      Clock clock =
          options.containsKey("now")
              ? Clock.fixed(Instant.parse((String) options.get("now")), ZoneOffset.UTC)
              : null;
      if (expect.containsKey("verifySignature")) {
        boolean got;
        try {
          got = Webhook.verifySignature(raw, sig, secrets);
        } catch (PayPetalException e) {
          got = false;
        }
        if (got != (Boolean) expect.get("verifySignature")) {
          ctx.fail(where + ": verifySignature returned " + got);
        }
      }
      WebhookEvent ev;
      try {
        ev = Webhook.constructEvent(raw, sig, secrets, tolerance, clock);
      } catch (africa.paypetal.exception.SignatureVerificationException err) {
        if (!expect.containsKey("error")) {
          ctx.fail(where + ": unexpected " + err);
          continue;
        }
        Map<String, Object> want = new LinkedHashMap<>((Map<String, Object>) expect.get("error"));
        Object cls = want.remove("class");
        if (cls != null && !cls.equals(canonicalClass(err))) {
          ctx.fail(where + ": expected " + cls + ", got " + err);
        }
        Map<String, Object> actual = new LinkedHashMap<>();
        for (String k : want.keySet()) {
          actual.put(k, errorField(err, k));
        }
        match(want, actual, where + " error", ctx, false);
        for (String s : secrets) {
          if (s != null && !s.isEmpty() && (err.toString().contains(s) || stack(err).contains(s))) {
            ctx.fail(where + ": error exposes the secret");
          }
        }
        continue;
      }
      if (expect.containsKey("error")) {
        ctx.fail(where + ": expected " + expect.get("error") + ", got event " + ev.getType());
        continue;
      }
      if (expect.containsKey("type") && !expect.get("type").equals(ev.getType())) {
        ctx.fail(where + ": type " + ev.getType());
      }
      if (expect.containsKey("eventName")
          && (!"unknown".equals(ev.getType()) || !expect.get("eventName").equals(ev.getEventName()))) {
        ctx.fail(where + ": eventName " + ev.getEventName());
      }
      if (expect.containsKey("dedupeKey") && !expect.get("dedupeKey").equals(Webhook.dedupeKey(ev))) {
        ctx.fail(where + ": dedupeKey " + Webhook.dedupeKey(ev));
      }
      if (expect.containsKey("data")) {
        match(expect.get("data"), ev.getData(), where + " data", ctx, false);
      }
    }
    return ctx.failures;
  }
}
