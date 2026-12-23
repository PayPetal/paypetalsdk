package africa.paypetal;

import com.fasterxml.jackson.core.JsonEncoding;
import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Exact JSON. Every number becomes a {@link BigDecimal}, except the fields the API defines as integers
 * (page counters and sequence numbers), which become {@link Long}. No amount ever passes through a
 * binary floating-point type.
 */
final class Json {
  static final Set<String> INTEGER_KEYS =
      Set.of("totalElements", "totalPages", "pageNumber", "pageSize", "sequence", "milestoneSequence");

  private static final JsonFactory FACTORY = JsonFactory.builder().build();

  private Json() {}

  /** Thrown when text is not valid JSON. Carries no input. */
  static final class InvalidJson extends Exception {
    private static final long serialVersionUID = 1L;

    InvalidJson() {
      super("Invalid JSON", null, false, false);
    }
  }

  static Object parse(String text) throws InvalidJson {
    try (JsonParser p = FACTORY.createParser(text)) {
      JsonToken first = p.nextToken();
      if (first == null) {
        throw new InvalidJson();
      }
      Object value = read(p, first, null);
      if (p.nextToken() != null) {
        throw new InvalidJson();
      }
      return value;
    } catch (IOException | RuntimeException e) {
      throw new InvalidJson();
    }
  }

  static Object parse(byte[] bytes) throws InvalidJson {
    // Strict UTF-8: malformed bytes are invalid JSON, not silently replaced.
    String text;
    try {
      text =
          StandardCharsets.UTF_8
              .newDecoder()
              .decode(java.nio.ByteBuffer.wrap(bytes))
              .toString();
    } catch (java.nio.charset.CharacterCodingException e) {
      throw new InvalidJson();
    }
    return parse(text);
  }

  private static Object read(JsonParser p, JsonToken t, String key) throws IOException {
    switch (t) {
      case START_OBJECT:
        {
          Map<String, Object> out = new LinkedHashMap<>();
          JsonToken n;
          while ((n = p.nextToken()) == JsonToken.FIELD_NAME) {
            String name = p.currentName();
            out.put(name, read(p, p.nextToken(), name));
          }
          if (n != JsonToken.END_OBJECT) {
            throw new IOException("unterminated object");
          }
          return out;
        }
      case START_ARRAY:
        {
          List<Object> out = new ArrayList<>();
          JsonToken n;
          while ((n = p.nextToken()) != JsonToken.END_ARRAY) {
            if (n == null) {
              throw new IOException("unterminated array");
            }
            out.add(read(p, n, null));
          }
          return out;
        }
      case VALUE_STRING:
        return p.getText();
      case VALUE_NUMBER_INT:
      case VALUE_NUMBER_FLOAT:
        {
          BigDecimal d = p.getDecimalValue();
          if (key != null && INTEGER_KEYS.contains(key)) {
            try {
              return d.longValueExact();
            } catch (ArithmeticException e) {
              return d;
            }
          }
          return d;
        }
      case VALUE_TRUE:
        return Boolean.TRUE;
      case VALUE_FALSE:
        return Boolean.FALSE;
      case VALUE_NULL:
        return null;
      default:
        throw new IOException("unexpected token");
    }
  }

  /** Turns {@code metadata} sent as a JSON-encoded string into a map, recursively. */
  @SuppressWarnings("unchecked")
  static Object normalizeMetadata(Object value) {
    if (value instanceof List) {
      List<Object> out = new ArrayList<>();
      for (Object v : (List<Object>) value) {
        out.add(normalizeMetadata(v));
      }
      return out;
    }
    if (value instanceof Map) {
      Map<String, Object> out = new LinkedHashMap<>();
      for (Map.Entry<String, Object> e : ((Map<String, Object>) value).entrySet()) {
        Object v = e.getValue();
        if ("metadata".equals(e.getKey())
            && v instanceof String
            && ((String) v).strip().startsWith("{")) {
          Object parsed;
          try {
            parsed = parse((String) v);
          } catch (InvalidJson x) {
            parsed = null;
          }
          out.put(e.getKey(), parsed instanceof Map ? parsed : v);
        } else {
          out.put(e.getKey(), normalizeMetadata(v));
        }
      }
      return out;
    }
    return value;
  }

  /** Thrown when a request body cannot be encoded. Carries no input. */
  static final class Unencodable extends Exception {
    private static final long serialVersionUID = 1L;
    final boolean badText;

    Unencodable(boolean badText) {
      super("Unencodable value", null, false, false);
      this.badText = badText;
    }
  }

  /**
   * Serialises a request body as UTF-8. {@link BigDecimal} values become strings (the API takes
   * amounts as strings).
   */
  static byte[] write(Object value) throws Unencodable {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (JsonGenerator g = FACTORY.createGenerator(out, JsonEncoding.UTF8)) {
      writeValue(g, value);
    } catch (IOException e) {
      throw new Unencodable(true);
    }
    return out.toByteArray();
  }

  @SuppressWarnings("unchecked")
  private static void writeValue(JsonGenerator g, Object v) throws IOException, Unencodable {
    if (v == null) {
      g.writeNull();
    } else if (v instanceof String) {
      String s = (String) v;
      checkText(s);
      g.writeString(s);
    } else if (v instanceof Boolean) {
      g.writeBoolean((Boolean) v);
    } else if (v instanceof BigDecimal) {
      g.writeString(((BigDecimal) v).toPlainString());
    } else if (v instanceof Integer || v instanceof Long || v instanceof Short || v instanceof Byte) {
      g.writeNumber(((Number) v).longValue());
    } else if (v instanceof BigInteger) {
      g.writeNumber((BigInteger) v);
    } else if (v instanceof Double || v instanceof Float) {
      double d = ((Number) v).doubleValue();
      if (Double.isNaN(d) || Double.isInfinite(d)) {
        throw new Unencodable(false);
      }
      g.writeNumber(d);
    } else if (v instanceof Map) {
      g.writeStartObject();
      for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
        if (!(e.getKey() instanceof String)) {
          throw new Unencodable(false);
        }
        String k = (String) e.getKey();
        checkText(k);
        g.writeFieldName(k);
        writeValue(g, e.getValue());
      }
      g.writeEndObject();
    } else if (v instanceof List) {
      g.writeStartArray();
      for (Object x : (List<Object>) v) {
        writeValue(g, x);
      }
      g.writeEndArray();
    } else {
      throw new Unencodable(false);
    }
  }

  private static void checkText(String s) throws Unencodable {
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (Character.isHighSurrogate(c)) {
        if (i + 1 >= s.length() || !Character.isLowSurrogate(s.charAt(i + 1))) {
          throw new Unencodable(true);
        }
        i++;
      } else if (Character.isLowSurrogate(c)) {
        throw new Unencodable(true);
      }
    }
  }

  /** A read-only deep copy. */
  @SuppressWarnings("unchecked")
  static Object freeze(Object value) {
    if (value instanceof Map) {
      Map<String, Object> out = new LinkedHashMap<>();
      ((Map<String, Object>) value).forEach((k, v) -> out.put(k, freeze(v)));
      return Collections.unmodifiableMap(out);
    }
    if (value instanceof List) {
      List<Object> out = new ArrayList<>();
      for (Object v : (List<Object>) value) {
        out.add(freeze(v));
      }
      return Collections.unmodifiableList(out);
    }
    return value;
  }
}
