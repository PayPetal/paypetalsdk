package africa.paypetal;

import africa.paypetal.param.ListParams;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Shared plumbing for the resource services. */
abstract class Service {
  final Requester requester;

  Service(Requester requester) {
    this.requester = requester;
  }

  final <T> ApiResponse<T> call(RequestSpec spec, Function<Object, T> wrap) {
    ApiResponse<Object> res = requester.request(spec);
    return res.withData(wrap.apply(res.getData()));
  }

  final <T> ApiResponse<Page<T>> list(
      String path, Function<Map<String, Object>, T> wrap, ListParams params, Map<String, Object> extra) {
    Map<String, Object> first = Validate.pageParams(params);
    Page.Fetcher fetcher =
        p -> {
          RequestSpec.Builder b = RequestSpec.of("GET", path, RequestSpec.Policy.READ);
          extra.forEach(b::query);
          p.forEach(b::query);
          return requester.request(b.build()).getData();
        };
    RequestSpec.Builder b = RequestSpec.of("GET", path, RequestSpec.Policy.READ);
    extra.forEach(b::query);
    first.forEach(b::query);
    ApiResponse<Object> res = requester.request(b.build());
    return res.withData(new Page<>(res.getData(), first, wrap, fetcher));
  }

  final <T> ApiResponse<Page<T>> list(String path, Function<Map<String, Object>, T> wrap, ListParams params) {
    return list(path, wrap, params, Collections.emptyMap());
  }

  @SuppressWarnings("unchecked")
  static <T> Function<Object, T> object(Function<Map<String, Object>, T> ctor) {
    return d -> ctor.apply(d instanceof Map ? (Map<String, Object>) d : Collections.emptyMap());
  }

  @SuppressWarnings("unchecked")
  static <T> Function<Object, T> objectWith(Function<Map<String, Object>, T> ctor, String key, String value) {
    return d -> {
      Map<String, Object> m = new LinkedHashMap<>();
      if (d instanceof Map) {
        m.putAll((Map<String, Object>) d);
      }
      m.put(key, value);
      return ctor.apply(m);
    };
  }

  @SuppressWarnings("unchecked")
  static <T> Function<Object, List<T>> listOf(Function<Map<String, Object>, T> ctor) {
    return d -> {
      List<T> out = new ArrayList<>();
      if (d instanceof List) {
        for (Object x : (List<Object>) d) {
          if (x instanceof Map) {
            out.add(ctor.apply((Map<String, Object>) x));
          }
        }
      }
      return Collections.unmodifiableList(out);
    };
  }

  static Function<Object, String> string() {
    return d -> d instanceof String ? (String) d : String.valueOf(d);
  }

  static Map<String, Object> body() {
    return new LinkedHashMap<>();
  }

  @Override
  public String toString() {
    return getClass().getSimpleName();
  }
}
