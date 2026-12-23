package africa.paypetal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import africa.paypetal.exception.ConnectionException;
import africa.paypetal.exception.ServerException;
import africa.paypetal.model.Payout;
import africa.paypetal.param.CustomerCreateParams;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Real HTTP through java.net.http against a local server. */
class HttpTest {
  static final String LOGIN =
      "{\"status\":\"success\",\"responseData\":{\"accessToken\":\"tok_http_1\","
          + "\"expireAt\":\"2099-01-01T00:00:00Z\"}}";
  static final String PAYOUT =
      "{\"status\":\"success\",\"responseData\":{\"id\":\"po_1\",\"amount\":15000.10,"
          + "\"totalDebit\":15050.10,\"status\":\"PROCESSING\"}}";

  HttpServer server;
  String base;
  final Map<String, AtomicInteger> hits = new ConcurrentHashMap<>();
  final List<Map<String, List<String>>> headers = new CopyOnWriteArrayList<>();

  @BeforeEach
  void start() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/", this::handle);
    server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
    server.start();
    base = "http://localhost:" + server.getAddress().getPort();
  }

  @AfterEach
  void stop() {
    server.stop(0);
  }

  void handle(HttpExchange ex) throws IOException {
    String path = ex.getRequestURI().getPath();
    hits.computeIfAbsent(path, k -> new AtomicInteger()).incrementAndGet();
    headers.add(ex.getRequestHeaders());
    ex.getRequestBody().readAllBytes();
    if (path.equals("/api/auth/login")) {
      send(ex, 200, LOGIN);
    } else if (path.equals("/api/v1/payouts/po_1")) {
      send(ex, 200, PAYOUT);
    } else if (path.equals("/api/v1/customer")) {
      sleep(1500); // longer than the client timeout
      send(ex, 200, "{\"status\":\"success\",\"responseData\":{}}");
    } else if (path.startsWith("/r/")) {
      ex.getResponseHeaders().add("Location", base + "/api/v1/payouts/po_1");
      send(ex, 302, "");
    } else {
      send(ex, 404, "{\"status\":\"error\",\"responseData\":{\"type\":\"resource_not_found\"}}");
    }
  }

  static void sleep(long ms) {
    try {
      Thread.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  static void send(HttpExchange ex, int status, String body) throws IOException {
    byte[] b = body.getBytes(StandardCharsets.UTF_8);
    ex.getResponseHeaders().add("Content-Type", "application/json");
    ex.getResponseHeaders().add("X-Request-Id", "req_1");
    ex.sendResponseHeaders(status, b.length == 0 ? -1 : b.length);
    try (OutputStream os = ex.getResponseBody()) {
      os.write(b);
    }
  }

  PayPetalClient client(String url, Duration timeout) {
    return PayPetalClient.builder()
        .environment(Environment.SANDBOX)
        .baseUrl(url)
        .appId("app_test_http")
        .secretKey("sk_test_http_secret")
        .timeout(timeout)
        .env(k -> null)
        .build();
  }

  @Test
  void loginThenCallWithExactMoneyAndHeaders() {
    PayPetalClient c = client(base, Duration.ofSeconds(5));
    ApiResponse<Payout> res = c.payouts().retrieveWithResponse("po_1");
    assertEquals(new BigDecimal("15000.10"), res.getData().getAmount());
    assertEquals("req_1", res.getHeaders().get("x-request-id"));
    assertEquals(200, res.getStatusCode());
    Map<String, List<String>> call = headers.get(1);
    assertEquals(List.of("Bearer tok_http_1"), call.get("Authorization"));
    assertTrue(call.get("User-agent").get(0).startsWith("paypetal-java/" + Version.VERSION + " java/"));
    assertNull(headers.get(0).get("Authorization"));
    assertEquals(List.of("application/json"), headers.get(0).get("Content-type"));
  }

  @Test
  void timeoutOnAnUnsafeCallIsOutcomeUnknownAndNotRetried() {
    PayPetalClient c = client(base, Duration.ofMillis(300));
    ConnectionException e = assertThrows(ConnectionException.class,
        () -> c.customers().create(CustomerCreateParams.builder()
            .fullname("A").email("a@example.com").phoneNumber("0800").build()));
    assertEquals("timeout", e.getCode());
    assertTrue(e.isOutcomeUnknown());
    assertNull(e.getCause());
    assertEquals(1, hits.get("/api/v1/customer").get());
  }

  @Test
  void connectionRefusedIsNotSentAndRetried() throws IOException {
    int port;
    try (ServerSocket s = new ServerSocket(0)) {
      port = s.getLocalPort();
    }
    PayPetalClient c = client("http://127.0.0.1:" + port, Duration.ofSeconds(2));
    ConnectionException e = assertThrows(ConnectionException.class,
        () -> c.customers().create(CustomerCreateParams.builder()
            .fullname("A").email("a@example.com").phoneNumber("0800").build()));
    assertEquals("connection_failed", e.getCode());
    assertFalse(e.isOutcomeUnknown());
  }

  @Test
  void resetAfterTheRequestIsOutcomeUnknownForUnsafeCalls() throws Exception {
    AtomicInteger accepted = new AtomicInteger();
    try (ServerSocket s = new ServerSocket(0)) {
      Thread t = new Thread(() -> {
        while (!s.isClosed()) {
          try (Socket sock = s.accept()) {
            accepted.incrementAndGet();
            byte[] buf = new byte[8192];
            int n = sock.getInputStream().read(buf);
            String req = n > 0 ? new String(buf, 0, n, StandardCharsets.UTF_8) : "";
            if (req.startsWith("POST /api/auth/login")) {
              String resp = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nConnection: close\r\n"
                  + "Content-Length: " + LOGIN.length() + "\r\n\r\n" + LOGIN;
              sock.getOutputStream().write(resp.getBytes(StandardCharsets.UTF_8));
            } else {
              sock.setSoLinger(true, 0); // RST instead of a response
            }
          } catch (IOException ignored) {
            // closed
          }
        }
      });
      t.setDaemon(true);
      t.start();
      PayPetalClient c = client("http://127.0.0.1:" + s.getLocalPort(), Duration.ofSeconds(2));
      ConnectionException e = assertThrows(ConnectionException.class,
          () -> c.payouts().authorize("po_1", "123456"));
      assertEquals("connection_reset", e.getCode());
      assertTrue(e.isOutcomeUnknown());
      assertTrue(e.getMessage().contains("payouts().retrieve(id)"));
      assertFalse(e.getMessage().contains("123456"));
      assertEquals(2, accepted.get(), "login, then one attempt with no retry");
    }
  }

  @Test
  void redirectsAreNotFollowed() {
    PayPetalClient c = client(base + "/r", Duration.ofSeconds(5));
    ServerException e = assertThrows(ServerException.class, () -> c.transactions().retrieve("t1"));
    assertEquals(302, e.getHttpStatus());
    assertEquals("non_json_response", e.getCode());
    assertNull(hits.get("/api/v1/payouts/po_1"), "the Location was not followed");
  }
}
