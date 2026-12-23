package africa.paypetal.model;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * An object returned by the API.
 *
 * <ul>
 *   <li>Typed getters use the API's field names ({@code payout.getTotalDebit()}).
 *   <li>Money is {@link BigDecimal}, never {@code double}.
 *   <li>Status-like fields are plain strings, so a new value never breaks your code.
 *   <li>Fields this SDK version does not know are kept: see {@link #getAdditionalProperties()} and
 *       {@link #get(String)}.
 * </ul>
 *
 * <p>Objects are read-only.
 */
public class PayPetalObject {
  private static final Pattern NUMBER = Pattern.compile("^-?\\d+(\\.\\d+)?$");

  private final Map<String, Object> data;

  /**
   * Wraps raw API data (keys as the API sends them). The SDK creates these; you may create them in your
   * own tests.
   */
  public PayPetalObject(Map<String, ?> data) {
    @SuppressWarnings("unchecked")
    Map<String, Object> frozen =
        data == null ? Collections.emptyMap() : (Map<String, Object>) freeze(data);
    this.data = frozen;
  }

  /** The raw value of a field, using the API's key ({@code "totalDebit"}); {@code null} if absent. */
  public Object get(String key) {
    return data.get(key);
  }

  /** True if the API sent this field (even as {@code null}). */
  public boolean has(String key) {
    return data.containsKey(key);
  }

  /** All fields as read-only plain data with the API's keys. Money values are {@link BigDecimal}. */
  public Map<String, Object> toMap() {
    return data;
  }

  /** Fields this SDK version has no getter for, such as ones added to the API later. */
  public Map<String, Object> getAdditionalProperties() {
    Set<String> known = knownFields();
    Map<String, Object> out = new LinkedHashMap<>();
    data.forEach(
        (k, v) -> {
          if (!known.contains(k)) {
            out.put(k, v);
          }
        });
    return Collections.unmodifiableMap(out);
  }

  /** The API keys this class has getters for. */
  protected Set<String> knownFields() {
    return Collections.emptySet();
  }

  /** A string field; {@code null} if absent or not a string. */
  protected final String getString(String key) {
    Object v = data.get(key);
    return v instanceof String ? (String) v : null;
  }

  /** A money field as an exact decimal; {@code null} if absent or not a number. */
  protected final BigDecimal getDecimal(String key) {
    return toDecimal(data.get(key));
  }

  /** An integer field; {@code null} if absent, not a whole number, or out of range. */
  protected final Integer getInteger(String key) {
    BigDecimal d = toDecimal(data.get(key));
    if (d == null) {
      return null;
    }
    try {
      return d.intValueExact();
    } catch (ArithmeticException e) {
      return null;
    }
  }

  /** A boolean field; {@code null} if absent or not a boolean. */
  protected final Boolean getBoolean(String key) {
    Object v = data.get(key);
    return v instanceof Boolean ? (Boolean) v : null;
  }

  /** A JSON object field as a read-only map; {@code null} if absent or not an object. */
  @SuppressWarnings("unchecked")
  protected final Map<String, Object> getMap(String key) {
    Object v = data.get(key);
    return v instanceof Map ? (Map<String, Object>) v : null;
  }

  /** A nested object; {@code null} if absent or not an object. */
  protected final <T> T getObject(String key, Function<Map<String, Object>, T> wrap) {
    Map<String, Object> m = getMap(key);
    return m == null ? null : wrap.apply(m);
  }

  /** A list of nested objects; {@code null} if absent or not a list. Non-object items are skipped. */
  @SuppressWarnings("unchecked")
  protected final <T> List<T> getList(String key, Function<Map<String, Object>, T> wrap) {
    Object v = data.get(key);
    if (!(v instanceof List)) {
      return null;
    }
    List<T> out = new ArrayList<>();
    for (Object item : (List<Object>) v) {
      if (item instanceof Map) {
        out.add(wrap.apply((Map<String, Object>) item));
      }
    }
    return Collections.unmodifiableList(out);
  }

  private static BigDecimal toDecimal(Object v) {
    if (v instanceof BigDecimal) {
      return (BigDecimal) v;
    }
    if (v instanceof Long || v instanceof Integer || v instanceof Short || v instanceof Byte) {
      return BigDecimal.valueOf(((Number) v).longValue());
    }
    if (v instanceof BigInteger) {
      return new BigDecimal((BigInteger) v);
    }
    if (v instanceof String && NUMBER.matcher((String) v).matches()) {
      return new BigDecimal((String) v);
    }
    return null;
  }

  @SuppressWarnings("unchecked")
  private static Object freeze(Object value) {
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
    if (value instanceof PayPetalObject) {
      return ((PayPetalObject) value).toMap();
    }
    return value;
  }

  @Override
  public boolean equals(Object o) {
    return o != null && o.getClass() == getClass() && ((PayPetalObject) o).data.equals(data);
  }

  @Override
  public int hashCode() {
    return Objects.hash(getClass(), data);
  }

  @Override
  public String toString() {
    return getClass().getSimpleName() + data;
  }
}
