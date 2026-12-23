package africa.paypetal;

import africa.paypetal.exception.ValidationException;
import africa.paypetal.param.ListParams;
import africa.paypetal.param.MilestoneParams;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Local validation. Throws {@link ValidationException} before anything is sent. */
final class Validate {
  private static final Pattern AMOUNT = Pattern.compile("^\\d+(\\.\\d{1,2})?$");
  private static final Pattern BANK_CODE = Pattern.compile("^\\d{3,6}$");
  private static final Pattern ACCOUNT_NUMBER = Pattern.compile("^\\d{10}$");
  private static final Pattern CODE = Pattern.compile("^\\d{6}$");
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final char[] HEX = "0123456789abcdef".toCharArray();

  private Validate() {}

  static ValidationException fail(String param, String message, String reference, String code) {
    return new ValidationException(
        message, null, "validation_error", code, param, reference, false, null, null);
  }

  static ValidationException fail(String param, String message, String reference) {
    return fail(param, message, reference, "invalid_parameter");
  }

  /** {@code pp_sdk_} + 32 hex characters (128 random bits): fits every reference rule. */
  static String generateReference() {
    byte[] b = new byte[16];
    RANDOM.nextBytes(b);
    StringBuilder sb = new StringBuilder("pp_sdk_");
    for (byte x : b) {
      sb.append(HEX[(x >> 4) & 0xf]).append(HEX[x & 0xf]);
    }
    return sb.toString();
  }

  /** A decimal string or {@link BigDecimal} with up to 2 places and greater than 0. */
  static String amount(Object value, String param, String reference) {
    String text;
    if (value instanceof BigDecimal) {
      text = ((BigDecimal) value).toPlainString();
    } else if (value instanceof String) {
      text = (String) value;
    } else if (value == null) {
      throw fail(param, param + " is required.", reference, "missing_parameter");
    } else {
      throw fail(
          param,
          param + " must be a decimal string such as \"2500.00\" or a BigDecimal.",
          reference,
          "invalid_amount");
    }
    if (!AMOUNT.matcher(text).matches()) {
      throw fail(
          param,
          param + " must be a positive amount with up to 2 decimal places, such as \"2500.00\".",
          reference,
          "invalid_amount");
    }
    if (new BigDecimal(text).signum() <= 0) {
      throw fail(param, param + " must be greater than 0.", reference, "invalid_amount");
    }
    return text;
  }

  static String currency(String value, String reference) {
    if (value == null || "NGN".equals(value)) {
      return "NGN";
    }
    throw fail("currency", "currency must be \"NGN\".", reference, "invalid_currency");
  }

  static String required(String value, String param, String reference) {
    if (value == null || value.isBlank()) {
      throw fail(param, param + " is required.", reference, "missing_parameter");
    }
    return value;
  }

  static String required(String value, String param) {
    return required(value, param, null);
  }

  static String pattern(String value, Pattern regex, String param, String message, String reference) {
    if (!regex.matcher(value).matches()) {
      throw fail(param, message, reference);
    }
    return value;
  }

  /** A required path segment, percent-encoded. */
  static String path(String value, String param) {
    return encode(required(value, param));
  }

  /** Percent-encodes everything except RFC 3986 unreserved characters. */
  static String encode(String s) {
    StringBuilder sb = new StringBuilder();
    for (byte b : s.getBytes(StandardCharsets.UTF_8)) {
      int c = b & 0xff;
      if ((c >= 'a' && c <= 'z')
          || (c >= 'A' && c <= 'Z')
          || (c >= '0' && c <= '9')
          || c == '-'
          || c == '.'
          || c == '_'
          || c == '~') {
        sb.append((char) c);
      } else {
        sb.append('%').append(Character.toUpperCase(HEX[c >> 4])).append(Character.toUpperCase(HEX[c & 0xf]));
      }
    }
    return sb.toString();
  }

  static String bankCode(String value, String reference) {
    return pattern(
        required(value, "bankCode", reference),
        BANK_CODE,
        "bankCode",
        "bankCode must be 3 to 6 digits.",
        reference);
  }

  static String accountNumber(String value, String reference) {
    return pattern(
        required(value, "accountNumber", reference),
        ACCOUNT_NUMBER,
        "accountNumber",
        "accountNumber must be 10 digits (NUBAN).",
        reference);
  }

  /** A 6-digit code. Never echoed in the message. */
  static String code(String value) {
    if (value == null || !CODE.matcher(value).matches()) {
      throw fail("code", "code must be the 6-digit code that was sent.", null);
    }
    return value;
  }

  static String url(String value, String param, String reference) {
    String s = required(value, param, reference);
    boolean ok;
    try {
      URI u = new URI(s);
      String scheme = u.getScheme();
      ok =
          ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
              && u.getRawAuthority() != null
              && !u.getRawAuthority().isEmpty();
    } catch (java.net.URISyntaxException e) {
      ok = false;
    }
    if (!ok) {
      throw fail(param, param + " must be an absolute http(s) URL.", reference);
    }
    return s;
  }

  static Map<String, Object> pageParams(ListParams params) {
    Map<String, Object> out = new LinkedHashMap<>();
    if (params == null) {
      return out;
    }
    if (params.getPage() != null) {
      if (params.getPage() < 1) {
        throw fail("page", "page must be an integer of 1 or more.", null);
      }
      out.put("page", params.getPage());
    }
    if (params.getSize() != null) {
      if (params.getSize() < 1) {
        throw fail("size", "size must be an integer of 1 or more.", null);
      }
      out.put("size", params.getSize());
    }
    return out;
  }

  static List<Map<String, Object>> milestones(List<MilestoneParams> value, String param, String reference) {
    if (value == null || value.isEmpty()) {
      throw fail(param, param + " must be a non-empty list.", reference, "invalid_milestones");
    }
    List<Map<String, Object>> out = new ArrayList<>();
    for (int i = 0; i < value.size(); i++) {
      MilestoneParams m = value.get(i);
      Map<String, Object> entry = new LinkedHashMap<>();
      entry.put("amount", amount(m == null ? null : m.getAmount(), param + "[" + i + "].amount", reference));
      if (m != null && m.getDescription() != null) {
        entry.put("description", required(m.getDescription(), param + "[" + i + "].description", reference));
      }
      out.add(entry);
    }
    return out;
  }
}
