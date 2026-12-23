package africa.paypetal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.function.Function;

/**
 * One page of results. Iterating a page yields this page's items; {@link #autoPagingIterable()} walks
 * every following page too.
 *
 * @param <T> the item type
 */
public final class Page<T> implements Iterable<T> {
  static final int MAX_AUTO_PAGES = 10_000;

  /** Fetches the raw page data for the given query. */
  interface Fetcher {
    Object fetch(Map<String, Object> params);
  }

  private final List<T> data;
  private final long totalElements;
  private final int totalPages;
  private final int page;
  private final int size;
  private final Map<String, Object> params;
  private final Function<Map<String, Object>, T> wrap;
  private final Fetcher fetcher;

  @SuppressWarnings("unchecked")
  Page(Object raw, Map<String, Object> params, Function<Map<String, Object>, T> wrap, Fetcher fetcher) {
    Map<String, Object> m = raw instanceof Map ? (Map<String, Object>) raw : Collections.emptyMap();
    List<T> items = new ArrayList<>();
    Object content = m.get("content");
    if (content instanceof List) {
      for (Object x : (List<Object>) content) {
        if (x instanceof Map) {
          items.add(wrap.apply((Map<String, Object>) x));
        }
      }
    }
    this.data = Collections.unmodifiableList(items);
    this.totalElements = m.get("totalElements") instanceof Long ? (Long) m.get("totalElements") : items.size();
    this.totalPages = asInt(m.get("totalPages"), 1);
    this.page = params.get("page") instanceof Integer ? (Integer) params.get("page") : 1;
    this.size =
        asInt(m.get("pageSize"), params.get("size") instanceof Integer ? (Integer) params.get("size") : items.size());
    this.params = Collections.unmodifiableMap(new LinkedHashMap<>(params));
    this.wrap = wrap;
    this.fetcher = fetcher;
  }

  private static int asInt(Object v, int fallback) {
    if (v instanceof Long && (Long) v <= Integer.MAX_VALUE && (Long) v >= Integer.MIN_VALUE) {
      return (int) (long) (Long) v;
    }
    return fallback;
  }

  /** Items on this page. */
  public List<T> getData() {
    return data;
  }

  /** Total items across all pages. */
  public long getTotalElements() {
    return totalElements;
  }

  /** Number of pages. */
  public int getTotalPages() {
    return totalPages;
  }

  /** The 1-based number of this page. */
  public int getPage() {
    return page;
  }

  /** Items per page. */
  public int getSize() {
    return size;
  }

  /** True if another page follows. */
  public boolean hasNextPage() {
    return !data.isEmpty() && page < totalPages;
  }

  /** Fetches the next page, or returns {@code null} if this is the last. */
  public Page<T> getNextPage() {
    if (!hasNextPage()) {
      return null;
    }
    Map<String, Object> next = new LinkedHashMap<>(params);
    next.put("page", page + 1);
    return new Page<>(fetcher.fetch(next), next, wrap, fetcher);
  }

  /** Iterates this page's items only. */
  @Override
  public Iterator<T> iterator() {
    return data.iterator();
  }

  /**
   * Every item from this page onwards, fetching pages as needed. Lists are newest-first, so items can
   * shift between pages while you iterate: duplicates are skipped, and items created mid-walk may be
   * missed. Each call to {@code iterator()} starts again from this page.
   */
  public Iterable<T> autoPagingIterable() {
    return () -> new AutoIterator<>(this);
  }

  @Override
  public String toString() {
    return "Page(page=" + page + ", size=" + size + ", totalPages=" + totalPages
        + ", totalElements=" + totalElements + ", data=" + data + ")";
  }

  private static final class AutoIterator<T> implements Iterator<T> {
    private final Set<String> seen = new HashSet<>();
    private Page<T> current;
    private int index;
    private int pages = 1;
    private T next;

    AutoIterator(Page<T> first) {
      this.current = first;
    }

    @Override
    public boolean hasNext() {
      while (next == null) {
        if (current == null) {
          return false;
        }
        if (index < current.data.size()) {
          T item = current.data.get(index++);
          String id = identity(item);
          if (id != null && !seen.add(id)) {
            continue;
          }
          next = item;
        } else {
          current = pages < MAX_AUTO_PAGES ? current.getNextPage() : null;
          pages++;
          index = 0;
        }
      }
      return true;
    }

    @Override
    public T next() {
      if (!hasNext()) {
        throw new NoSuchElementException();
      }
      T out = next;
      next = null;
      return out;
    }
  }

  static String identity(Object item) {
    if (!(item instanceof africa.paypetal.model.PayPetalObject)) {
      return null;
    }
    africa.paypetal.model.PayPetalObject o = (africa.paypetal.model.PayPetalObject) item;
    for (String k : new String[] {"id", "reference", "customerId", "recordId", "idempotencyKey"}) {
      Object v = o.get(k);
      if (v instanceof String && !((String) v).isEmpty()) {
        return k + ":" + v;
      }
    }
    Object cust = o.get("customer");
    if (cust instanceof Map) {
      Object cid = ((Map<?, ?>) cust).get("customerId");
      if (cid instanceof String) {
        return "customer:" + cid;
      }
    }
    return null;
  }
}
