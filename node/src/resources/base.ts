import { APIPromise } from '../core/api-promise.js';
import type { PageParams, RawPage } from '../core/pagination.js';
import { PagePromise } from '../core/pagination.js';
import type { ApiResult, RequestSpec, Requester } from '../core/requester.js';
import { checkPage } from '../core/validate.js';

export abstract class Resource {
  constructor(protected readonly requester: Requester) {}

  /** Runs a request. Local validation errors are returned as rejected promises, never thrown synchronously. */
  protected call<T>(build: () => RequestSpec, map?: (data: T) => T): APIPromise<T> {
    let p: Promise<ApiResult<T>>;
    try {
      const spec = build();
      p = this.requester.request<T>(spec);
      if (map) p = p.then((r) => ({ data: map(r.data), response: r.response }));
    } catch (err) {
      p = Promise.reject(err);
    }
    return new APIPromise<T>(p);
  }

  protected paginate<T>(path: string, params: PageParams | undefined, extraQuery: () => Record<string, string> = () => ({})): PagePromise<T> {
    const fetcher = (p: PageParams): Promise<ApiResult<RawPage<T>>> => {
      try {
        const q = checkPage(p);
        return this.requester.request<RawPage<T>>({
          method: 'GET',
          path,
          query: { ...extraQuery(), page: q.page, size: q.size },
          policy: 'read',
        });
      } catch (err) {
        return Promise.reject(err);
      }
    };
    return new PagePromise<T>({ page: params?.page, size: params?.size }, fetcher);
  }
}
