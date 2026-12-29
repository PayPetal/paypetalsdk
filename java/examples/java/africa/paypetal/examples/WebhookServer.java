package africa.paypetal.examples;

import africa.paypetal.Webhook;
import africa.paypetal.WebhookEvent;
import africa.paypetal.exception.SignatureVerificationException;
import africa.paypetal.model.PaymentCompletedEvent;
import africa.paypetal.model.PayoutEvent;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** A webhook endpoint with only the JDK. Use a database for de-duplication in production. */
public final class WebhookServer {
  private final List<String> secrets;
  private final Set<String> processed = ConcurrentHashMap.newKeySet();

  /** {@code secrets}: your secret key, or the new and old keys during rotation. */
  public WebhookServer(List<String> secrets) {
    this.secrets = secrets;
  }

  public static void main(String[] args) throws IOException {
    HttpServer server = HttpServer.create(new InetSocketAddress(8080), 0);
    WebhookServer handler = new WebhookServer(List.of(System.getenv("PAYPETAL_WEBHOOK_SECRET")));
    server.createContext("/webhooks/paypetal", handler::handle);
    server.start();
  }

  /** Returns the HTTP status to send. */
  public int receive(byte[] rawBody, String signature) {
    WebhookEvent event;
    try {
      // Verify the raw bytes, before any JSON parsing.
      event = Webhook.constructEvent(rawBody, signature, secrets);
    } catch (SignatureVerificationException e) {
      return 400;
    }
    if (!processed.add(event.dedupeKey())) {
      return 200; // a redelivery
    }
    if (event.getData() instanceof PayoutEvent) {
      PayoutEvent p = (PayoutEvent) event.getData();
      System.out.println("Payout " + p.getReference() + " is " + p.getStatus() + " (" + p.getAmount() + ")");
    } else if (event.getData() instanceof PaymentCompletedEvent) {
      PaymentCompletedEvent p = (PaymentCompletedEvent) event.getData();
      System.out.println("Payment " + p.getReference() + " completed: " + p.getAmount());
    } else {
      System.out.println("Ignoring " + event.getEventName());
    }
    return 200;
  }

  void handle(HttpExchange ex) throws IOException {
    byte[] body = ex.getRequestBody().readAllBytes();
    int status = receive(body, ex.getRequestHeaders().getFirst(Webhook.SIGNATURE_HEADER));
    ex.sendResponseHeaders(status, -1);
    ex.close();
  }
}
