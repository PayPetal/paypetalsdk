import type { ApiResult, ResponseMeta } from './requester.js';

/**
 * A promise for an API result. `await` it for the data, or call `.withResponse()` to also get the
 * HTTP status and headers.
 */
export class APIPromise<T> implements PromiseLike<T> {
  private readonly dataPromise: Promise<T>;

  constructor(protected readonly resultPromise: Promise<ApiResult<T>>) {
    this.dataPromise = resultPromise.then((r) => r.data);
    // Avoid unhandled-rejection noise when only one of the two promises is consumed.
    this.dataPromise.catch(() => undefined);
    resultPromise.catch(() => undefined);
  }

  /** Resolves to `{ data, response }`, where `response` has `status`, `headers`, `responseCode` and `message`. */
  withResponse(): Promise<{ data: T; response: ResponseMeta }> {
    return this.resultPromise;
  }

  then<R1 = T, R2 = never>(
    onfulfilled?: ((value: T) => R1 | PromiseLike<R1>) | null,
    onrejected?: ((reason: unknown) => R2 | PromiseLike<R2>) | null,
  ): Promise<R1 | R2> {
    return this.dataPromise.then(onfulfilled, onrejected);
  }

  catch<R = never>(onrejected?: ((reason: unknown) => R | PromiseLike<R>) | null): Promise<T | R> {
    return this.dataPromise.catch(onrejected);
  }

  finally(onfinally?: (() => void) | null): Promise<T> {
    return this.dataPromise.finally(onfinally);
  }

  get [Symbol.toStringTag](): string {
    return 'APIPromise';
  }
}
