import { APIPromise } from './api-promise.js';
import type { ApiResult } from './requester.js';

export interface PageParams {
  /** 1-based page number. Default 1. */
  page?: number;
  /** Items per page. */
  size?: number;
}

/** The page envelope returned by list endpoints. */
export interface RawPage<T> {
  content?: T[] | null;
  totalElements?: number;
  totalPages?: number;
  pageNumber?: number;
  pageSize?: number;
  [key: string]: unknown;
}

/** Hard stop for auto-paging, in case a server never reports the last page. */
export const MAX_AUTO_PAGES = 10_000;

type Fetcher<T> = (params: PageParams) => Promise<ApiResult<RawPage<T>>>;

function idOf(item: unknown): string | null {
  if (item === null || typeof item !== 'object') return null;
  const o = item as Record<string, unknown>;
  for (const k of ['id', 'reference', 'customerId', 'recordId', 'idempotencyKey']) {
    if (typeof o[k] === 'string' && o[k]) return `${k}:${o[k] as string}`;
  }
  if (o.customer && typeof o.customer === 'object') {
    const c = (o.customer as Record<string, unknown>).customerId;
    if (typeof c === 'string') return `customer:${c}`;
  }
  return null;
}

/** One page of results. Iterate it with `for await` to walk every following page. */
export class Page<T> implements AsyncIterable<T> {
  /** Items on this page. */
  readonly data: T[];
  readonly totalElements: number;
  readonly totalPages: number;
  /** 1-based page number of this page. */
  readonly page: number;
  readonly size: number;

  constructor(
    raw: RawPage<T>,
    private readonly params: PageParams,
    private readonly fetcher: Fetcher<T>,
  ) {
    this.data = Array.isArray(raw?.content) ? raw.content : [];
    this.totalElements = typeof raw?.totalElements === 'number' ? raw.totalElements : this.data.length;
    this.totalPages = typeof raw?.totalPages === 'number' ? raw.totalPages : 1;
    this.page = params.page ?? 1;
    this.size = typeof raw?.pageSize === 'number' ? raw.pageSize : (params.size ?? this.data.length);
  }

  hasNextPage(): boolean {
    return this.data.length > 0 && this.page < this.totalPages;
  }

  async getNextPage(): Promise<Page<T> | null> {
    if (!this.hasNextPage()) return null;
    const params = { ...this.params, page: this.page + 1 };
    const res = await this.fetcher(params);
    return new Page<T>(res.data, params, this.fetcher);
  }

  /**
   * Yields every item from this page onwards. Lists are newest-first, so items created while you
   * iterate can shift pages: duplicates are skipped, and items created mid-walk may be missed.
   */
  async *[Symbol.asyncIterator](): AsyncIterator<T> {
    const seen = new Set<string>();
    let page: Page<T> | null = this as Page<T>;
    for (let count = 0; page && count < MAX_AUTO_PAGES; count++) {
      for (const item of page.data) {
        const id = idOf(item);
        if (id !== null) {
          if (seen.has(id)) continue;
          seen.add(id);
        }
        yield item;
      }
      page = await page.getNextPage();
    }
  }
}

/**
 * Returned by `list()` methods: `await` it for the first {@link Page}, or iterate it directly with
 * `for await (const item of client.payouts.list())` to auto-page through every result.
 */
export class PagePromise<T> extends APIPromise<Page<T>> implements AsyncIterable<T> {
  constructor(params: PageParams, fetcher: Fetcher<T>) {
    const p = { ...params };
    super(fetcher(p).then((r) => ({ data: new Page<T>(r.data, p, fetcher), response: r.response })));
  }

  async *[Symbol.asyncIterator](): AsyncIterator<T> {
    const first = await this;
    yield* first;
  }
}
