package africa.paypetal;

import africa.paypetal.exception.SignatureVerificationException;
import africa.paypetal.model.PaymentCompletedEvent;
import africa.paypetal.model.PayoutEvent;
import africa.paypetal.model.TrustCoreEvent;
import africa.paypetal.model.TrustCoreMilestoneEvent;
import africa.paypetal.model.TrustVaultEvent;
import africa.paypetal.model.WebhookPayload;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Webhook signature verification, parsing and de-duplication.
 *
 * <p>PayPetal signs every webhook with your <b>webhook secret</b>: the {@value #SIGNATURE_HEADER} header is
 * the lower-case hex HMAC-SHA256 of the raw request body. Always verify the exact bytes you received,
 * before any JSON parsing.
 */
public final class Webhook {
  /** The signature header. */
  public static final String SIGNATURE_HEADER = "X-PayPetal-Signature";

  public static final String PAYMENT_COMPLETED = "payment.completed";
  public static final String TRUSTCORE_PAYMENT_PAID = "trustcore.payment.paid";
  public static final String TRUSTCORE_PAYMENT_COMPLETED = "trustcore.payment.completed";
  public static final String TRUSTCORE_PAYMENT_REFUND = "trustcore.payment.refund";
  public static final String TRUSTCORE_MILESTONE_RELEASED = "trustcore.milestone.released";
  public static final String TRUSTCORE_MILESTONE_FAILED = "trustcore.milestone.failed";
  public static final String TRUSTVAULT_MILESTONE_RELEASED = "trustvault.milestone.released";
  public static final String TRUSTVAULT_PAYMENT_COMPLETED = "trustvault.payment.completed";
  public static final String PAYOUT_SUCCESSFUL = "payout.successful";
  public static final String PAYOUT_FAILED = "payout.failed";
  /** The type of events this SDK version does not know. */
  public static final String UNKNOWN = "unknown";

  /** Every event name this SDK version knows. */
  public static final List<String> KNOWN_EVENT_TYPES =
      List.of(
          PAYMENT_COMPLETED,
          TRUSTCORE_PAYMENT_PAID,
          TRUSTCORE_PAYMENT_COMPLETED,
          TRUSTCORE_PAYMENT_REFUND,
          TRUSTCORE_MILESTONE_RELEASED,
          TRUSTCORE_MILESTONE_FAILED,
          TRUSTVAULT_MILESTONE_RELEASED,
          TRUSTVAULT_PAYMENT_COMPLETED,
          PAYOUT_SUCCESSFUL,
          PAYOUT_FAILED);

  private static final Pattern HEX64 = Pattern.compile("^[0-9a-f]{64}$");

  private Webhook() {}

  private static Function<Map<String, Object>, WebhookPayload> payload(String name) {
    switch (name) {
      case PAYMENT_COMPLETED:
        return PaymentCompletedEvent::new;
      case TRUSTCORE_PAYMENT_PAID:
      case TRUSTCORE_PAYMENT_COMPLETED:
      case TRUSTCORE_PAYMENT_REFUND:
        return TrustCoreEvent::new;
      case TRUSTCORE_MILESTONE_RELEASED:
      case TRUSTCORE_MILESTONE_FAILED:
        return TrustCoreMilestoneEvent::new;
      case TRUSTVAULT_MILESTONE_RELEASED:
      case TRUSTVAULT_PAYMENT_COMPLETED:
        return TrustVaultEvent::new;
      case PAYOUT_SUCCESSFUL:
      case PAYOUT_FAILED:
        return PayoutEvent::new;
      default:
        return null;
    }
  }

  private static SignatureVerificationException error(String message, String code) {
    return new SignatureVerificationException(message, code);
  }

  private static List<String> secrets(List<String> given) {
    List<String> out = new ArrayList<>();
    if (given != null) {
      for (String s : given) {
        if (s != null && !s.isEmpty()) {
          out.add(s);
        }
      }
    }
    if (out.isEmpty()) {
      throw error("Pass your webhook secret (or a list of secrets during rotation).", "missing_secret");
    }
    return out;
  }

  private static byte[] signature(String signature) {
    if (signature == null || signature.isBlank()) {
      throw error("Missing X-PayPetal-Signature header.", "missing_signature");
    }
    String v = signature.strip().toLowerCase(Locale.ROOT);
    if (!HEX64.matcher(v).matches()) {
      throw error("X-PayPetal-Signature is not a SHA-256 hex digest.", "invalid_signature_format");
    }
    byte[] out = new byte[32];
    for (int i = 0; i < 32; i++) {
      out[i] = (byte) Integer.parseInt(v.substring(2 * i, 2 * i + 2), 16);
    }
    return out;
  }

  private static byte[] hmac(String secret, byte[] body) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      return mac.doFinal(body);
    } catch (NoSuchAlgorithmException | InvalidKeyException e) {
      throw new IllegalStateException("HmacSHA256 is unavailable");
    }
  }

  private static boolean matches(byte[] body, byte[] given, List<String> secrets) {
    boolean ok = false;
    for (String s : secrets(secrets)) {
      // Constant time; every secret is checked.
      ok |= MessageDigest.isEqual(hmac(s, body), given);
    }
    return ok;
  }

  /** True if {@code signature} is the HMAC-SHA256 of {@code rawBody} under {@code secret}. */
  public static boolean verifySignature(byte[] rawBody, String signature, String secret) {
    return verifySignature(rawBody, signature, Collections.singletonList(secret));
  }

  /** True if {@code signature} matches under any of {@code secrets} (constant-time). */
  public static boolean verifySignature(byte[] rawBody, String signature, List<String> secrets) {
    byte[] given;
    try {
      given = signature(signature);
    } catch (SignatureVerificationException e) {
      return false;
    }
    return matches(body(rawBody), given, secrets);
  }

  /** {@link #verifySignature(byte[], String, List)} for a body you hold as a string (UTF-8). */
  public static boolean verifySignature(String rawBody, String signature, List<String> secrets) {
    return verifySignature(utf8(rawBody), signature, secrets);
  }

  /** Verifies the signature, then parses the event. */
  public static WebhookEvent constructEvent(byte[] rawBody, String signature, String secret) {
    return constructEvent(rawBody, signature, Collections.singletonList(secret), null, null);
  }

  /** Verifies the signature against any of {@code secrets} (for key rotation), then parses the event. */
  public static WebhookEvent constructEvent(byte[] rawBody, String signature, List<String> secrets) {
    return constructEvent(rawBody, signature, secrets, null, null);
  }

  /** {@link #constructEvent(byte[], String, List)} for a body you hold as a string (UTF-8). */
  public static WebhookEvent constructEvent(String rawBody, String signature, List<String> secrets) {
    return constructEvent(utf8(rawBody), signature, secrets, null, null);
  }

  /**
   * Verifies the signature, then parses the event.
   *
   * @param rawBody the exact request body bytes
   * @param signature the {@value #SIGNATURE_HEADER} header value
   * @param secrets your webhook secret, or several during rotation
   * @param tolerance if not null, reject events whose {@code timestamp} is further than this from now.
   *     Off by default because PayPetal redelivers the original body (and timestamp) when it retries.
   * @param clock the clock for {@code tolerance}; {@code null} for the system clock
   * @throws SignatureVerificationException if the signature does not match or the body is not an event
   */
  @SuppressWarnings("unchecked")
  public static WebhookEvent constructEvent(
      byte[] rawBody, String signature, List<String> secrets, Duration tolerance, Clock clock) {
    byte[] body = body(rawBody);
    byte[] given = signature(signature);
    if (!matches(body, given, secrets)) {
      throw error(
          "Webhook signature does not match. Check that you use the raw body and the right webhook secret.",
          "signature_mismatch");
    }
    Object payload;
    try {
      payload = Json.parse(body);
    } catch (Json.InvalidJson e) {
      payload = e;
    }
    if (payload instanceof Json.InvalidJson) {
      throw error("Webhook body is not valid JSON.", "invalid_payload");
    }
    if (!(payload instanceof Map)) {
      throw error("Webhook body is not a JSON object.", "invalid_payload");
    }
    Map<String, Object> data = (Map<String, Object>) Json.normalizeMetadata(payload);
    if (tolerance != null) {
      Long stamp = TokenManager.parseExpireAt(data.get("timestamp"));
      long now = (clock == null ? Clock.systemUTC() : clock).millis();
      if (stamp == null || Math.abs(now - stamp) > tolerance.toMillis()) {
        throw error("Webhook timestamp is outside the allowed tolerance.", "timestamp_outside_tolerance");
      }
    }
    Object n = data.get("event");
    String name = n instanceof String ? (String) n : "";
    Function<Map<String, Object>, WebhookPayload> ctor = payload(name);
    if (ctor == null) {
      return new WebhookEvent(UNKNOWN, name, new WebhookPayload(data));
    }
    return new WebhookEvent(name, name, ctor.apply(data));
  }

  /**
   * A key for de-duplicating deliveries: {@code event:reference}, plus {@code :milestoneId} for
   * milestone events. Failure events also include their {@code timestamp}, so a milestone that fails
   * twice is not dropped (a redelivery of the same failure is then not de-duplicated).
   */
  @SuppressWarnings("unchecked")
  public static String dedupeKey(WebhookEvent event) {
    WebhookPayload d = event.getData();
    String name = !event.getEventName().isEmpty() ? event.getEventName() : event.getType();
    Object ref = d.get("reference");
    List<String> parts = new ArrayList<>();
    parts.add(name);
    if (ref instanceof String) {
      parts.add((String) ref);
    } else {
      Object id = d.get("id");
      parts.add(id == null || Boolean.FALSE.equals(id) || "".equals(id) ? "" : String.valueOf(id));
    }
    if (name.contains(".milestone.")) {
      Object mid = d.get("milestoneId");
      Object nested = d.get("milestone");
      if (!(mid instanceof String) && nested instanceof Map) {
        mid = ((Map<String, Object>) nested).get("milestoneId");
      }
      parts.add(mid instanceof String ? (String) mid : "");
    }
    Object ts = d.get("timestamp");
    if (name.endsWith(".failed") || (parts.get(1).isEmpty() && ts instanceof String)) {
      parts.add(ts instanceof String ? (String) ts : "");
    }
    return String.join(":", parts);
  }

  private static byte[] body(byte[] rawBody) {
    if (rawBody == null) {
      throw error(
          "Webhook body must be the raw request body bytes, exactly as received.", "raw_body_required");
    }
    return Arrays.copyOf(rawBody, rawBody.length);
  }

  private static byte[] utf8(String s) {
    if (s == null) {
      throw error(
          "Webhook body must be the raw request body bytes, exactly as received.", "raw_body_required");
    }
    return s.getBytes(StandardCharsets.UTF_8);
  }
}
