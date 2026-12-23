package africa.paypetal.param;

/** Paging for list calls. Pages are 1-based. */
public final class ListParams {
  private final Integer page;
  private final Integer size;

  private ListParams(Builder b) {
    this.page = b.page;
    this.size = b.size;
  }

  /** A new builder. */
  public static Builder builder() {
    return new Builder();
  }

  /** The 1-based page number, or {@code null} for the first page. */
  public Integer getPage() {
    return page;
  }

  /** Items per page, or {@code null} for the API default. */
  public Integer getSize() {
    return size;
  }

  @Override
  public String toString() {
    return "ListParams{page=" + page + ", size=" + size + "}";
  }

  /** Builds {@link ListParams}. */
  public static final class Builder {
    private Integer page;
    private Integer size;

    private Builder() {}

    /** The 1-based page number. */
    public Builder page(int page) {
      this.page = page;
      return this;
    }

    /** Items per page. */
    public Builder size(int size) {
      this.size = size;
      return this;
    }

    /** The parameters. */
    public ListParams build() {
      return new ListParams(this);
    }
  }
}
