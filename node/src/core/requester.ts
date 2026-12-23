import {
  AuthenticationError,
  ConnectionError,
  PayPetalError,
  RateLimitError,
  ServerError,
  errorClassFor,
} from '../errors.js';
import type { StoredToken, TokenManager } from './auth.js';
import { normalizeMetadata, parseJson } from './json.js';
import type { Logger } from './redact.js';
import { scrub, scrubDeep } from './redact.js';
import type { Transport, TransportResponse } from './transport.js';
import { TransportFailure } from './transport.js';

/**
 * How a call may be retried after a timeout, a connection reset or a 5xx.
 *
 * - `read`: no side effects; always retried.
 * - `idempotent`: the server deduplicates on the reference the SDK pins; retried.
 * - `unsafe`: never retried; the error is flagged `outcomeUnknown`.
 *
 * Whatever the policy, the SDK retries 429s (after `Retry-After`), requests that were provably never
 * sent, and one 401 after re-login: none of these can have taken effect.
 */
export type RetryPolicy = 'read' | 'idempotent' | 'unsafe';

export interface RequestSpec {
  method: 'GET' | 'POST' | 'PUT' | 'DELETE';
  path: string;
  query?: Record<string, string | number | undefined>;
  body?: unknown;
  policy: RetryPolicy;
  /** Reference pinned for this call, attached to every error. */
  reference?: string | null;
  /**
   * Error codes that mean "the server could not confirm the outcome" for this endpoint. They are
   * flagged `outcomeUnknown` whatever their HTTP status.
   */
  outcomeUnknownCodes?: ReadonlyArray<string>;
  /** Treat every 5xx as outcome unknown (endpoints that hold a claim while confirming). */
  outcomeUnknownOn5xx?: boolean;
  /** Shown in outcomeUnknown errors: how to check state. */
  checkHint?: string;
  /** Skip authentication (login itself). */
  noAuth?: boolean;
}

export interface ResponseMeta {
  status: number;
  headers: Readonly<Record<string, string>>;
  responseCode: string | null;
  message: string | null;
}

export interface ApiResult<T> {
  data: T;
  response: ResponseMeta;
}

export interface RequesterOptions {
  baseUrl: string;
  transport: Transport;
  timeoutMs: number;
  maxRetries: number;
  maxRetryAfterSeconds: number;
  userAgent: string;
  tokens: TokenManager | null;
  logger?: Logger;
  sleep: (ms: number) => Promise<void>;
  random: () => number;
  /** Values that must never appear in error messages. */
  secrets: () => ReadonlyArray<string | null | undefined>;
}

const BACKOFF_BASE_MS = 500;
const BACKOFF_CAP_MS = 8000;

interface Envelope {
  status?: unknown;
  responseCode?: unknown;
  message?: unknown;
  responseData?: unknown;
}

export class Requester {
  constructor(private readonly o: RequesterOptions) {}

  backoffMs(retryIndex: number): number {
    const ceiling = Math.min(BACKOFF_CAP_MS, BACKOFF_BASE_MS * 2 ** retryIndex);
    return Math.floor(this.o.random() * ceiling);
  }

  buildUrl(path: string, query?: RequestSpec['query']): string {
    let url = this.o.baseUrl + path;
    if (query) {
      const params = new URLSearchParams();
      for (const [k, v] of Object.entries(query)) if (v !== undefined) params.append(k, String(v));
      const qs = params.toString();
      if (qs) url += `?${qs}`;
    }
    return url;
  }

  async request<T>(spec: RequestSpec): Promise<ApiResult<T>> {
    const url = this.buildUrl(spec.path, spec.query);
    const bodyText = spec.body === undefined ? undefined : JSON.stringify(spec.body);
    let retries = 0;
    let reauthed = false;

    for (;;) {
      let token: StoredToken | null = null;
      const headers: Record<string, string> = {
        accept: 'application/json',
        'user-agent': this.o.userAgent,
      };
      if (bodyText !== undefined) headers['content-type'] = 'application/json';
      if (!spec.noAuth) {
        if (!this.o.tokens) throw new Error('internal: no token manager');
        try {
          token = await this.o.tokens.getToken();
        } catch (err) {
          throw withReference(err, spec.reference ?? null);
        }
        headers.authorization = `Bearer ${token.accessToken}`;
      }

      const started = Date.now();
      let res: TransportResponse;
      try {
        res = await this.o.transport({
          method: spec.method,
          url,
          headers,
          body: bodyText,
          timeoutMs: this.o.timeoutMs,
        });
      } catch (err) {
        const failure =
          err instanceof TransportFailure ? err : new TransportFailure('reset', 'The request failed.', { cause: err });
        const mayHaveRun = failure.kind !== 'not_sent';
        const retryable = !mayHaveRun || spec.policy !== 'unsafe';
        if (retryable && retries < this.o.maxRetries) {
          const delay = this.backoffMs(retries);
          this.log({ event: 'retry', method: spec.method, path: spec.path, attempt: retries + 1, delayMs: delay, reason: failure.kind });
          retries++;
          await this.o.sleep(delay);
          continue;
        }
        throw this.connectionError(spec, failure, mayHaveRun && spec.policy !== 'read');
      }
      this.log({ event: 'response', method: spec.method, path: spec.path, status: res.status, durationMs: Date.now() - started });

      // 401 on an API call: the JWT filter rejects before any handler runs, so one re-login and replay is safe.
      if (res.status === 401 && !spec.noAuth && token && !reauthed) {
        reauthed = true;
        await this.o.tokens!.invalidate(token);
        this.log({ event: 'relogin', method: spec.method, path: spec.path });
        continue;
      }

      if (res.status === 429) {
        const retryAfter = parseRetryAfter(res.headers['retry-after']);
        if (retries < this.o.maxRetries && (retryAfter === null || retryAfter <= this.o.maxRetryAfterSeconds)) {
          const delay = retryAfter !== null ? retryAfter * 1000 : this.backoffMs(retries);
          this.log({ event: 'retry', method: spec.method, path: spec.path, attempt: retries + 1, delayMs: delay, reason: 'rate_limited' });
          retries++;
          await this.o.sleep(delay);
          continue;
        }
        throw this.apiError(spec, res, false);
      }

      const parsed = this.parseBody(res);
      const env = parsed.ok ? (parsed.value as Envelope) : null;
      const isSuccess =
        res.status >= 200 && res.status < 300 && env !== null && typeof env === 'object' && env.status === 'success';
      if (isSuccess) {
        return {
          data: normalizeMetadata(env.responseData ?? null) as T,
          response: {
            status: res.status,
            headers: Object.freeze({ ...res.headers }),
            responseCode: typeof env.responseCode === 'string' ? env.responseCode : null,
            message: typeof env.message === 'string' ? env.message : null,
          },
        };
      }

      // 5xx, or a 2xx without a readable success envelope: the server may or may not have acted.
      const gatewayOrServer = res.status >= 500 || (res.status >= 200 && res.status < 300);
      if (gatewayOrServer && spec.policy !== 'unsafe' && retries < this.o.maxRetries && res.status !== 501) {
        const delay = this.backoffMs(retries);
        this.log({ event: 'retry', method: spec.method, path: spec.path, attempt: retries + 1, delayMs: delay, reason: `http_${res.status}` });
        retries++;
        await this.o.sleep(delay);
        continue;
      }
      throw this.apiError(spec, res, gatewayOrServer && spec.policy !== 'read');
    }
  }

  private parseBody(res: TransportResponse): { ok: true; value: unknown } | { ok: false } {
    if (!res.body) return { ok: false };
    try {
      const v = parseJson(res.body);
      return v !== null && typeof v === 'object' ? { ok: true, value: v } : { ok: false };
    } catch {
      return { ok: false };
    }
  }

  private log(e: Parameters<Logger>[0]): void {
    if (!this.o.logger) return;
    try {
      this.o.logger(e);
    } catch {
      // a broken logger must never break a payment call
    }
  }

  private safe(text: string): string {
    return scrub(text, this.o.secrets());
  }

  private outcomeMessage(base: string, spec: RequestSpec): string {
    const hint = spec.checkHint ? ` Check its state with ${spec.checkHint} before retrying.` : ' Check its state before retrying.';
    return `${base} The request may have succeeded.${hint}`;
  }

  connectionError(spec: RequestSpec, failure: TransportFailure, outcomeUnknown: boolean): ConnectionError {
    const message = outcomeUnknown ? this.outcomeMessage(failure.message, spec) : failure.message;
    return new ConnectionError({
      message: this.safe(message),
      httpStatus: null,
      code: failure.kind === 'timeout' ? 'timeout' : failure.kind === 'not_sent' ? 'connection_failed' : 'connection_reset',
      reference: spec.reference ?? null,
      outcomeUnknown,
      cause: failure,
    });
  }

  apiError(spec: RequestSpec, res: TransportResponse, ambiguous: boolean): PayPetalError {
    const parsed = this.parseBody(res);
    const env = parsed.ok ? (parsed.value as Envelope) : null;
    const data = env && env.responseData && typeof env.responseData === 'object' ? (env.responseData as Record<string, unknown>) : null;
    const type = typeof data?.type === 'string' ? data.type : null;
    const code = typeof data?.code === 'string' ? data.code : parsed.ok ? null : 'non_json_response';
    const param = typeof data?.param === 'string' ? data.param : null;
    let message =
      typeof data?.message === 'string'
        ? data.message
        : typeof env?.message === 'string'
          ? env.message
          : parsed.ok
            ? `PayPetal returned HTTP ${res.status}.`
            : `PayPetal returned HTTP ${res.status} with a non-JSON body.`;

    const special =
      (code !== null && (spec.outcomeUnknownCodes ?? []).includes(code)) ||
      (spec.outcomeUnknownOn5xx === true && res.status >= 500);
    const outcomeUnknown = spec.method !== 'GET' && (ambiguous || special);
    if (outcomeUnknown) message = this.outcomeMessage(message, spec);

    let Cls = errorClassFor(type, res.status);
    if (spec.noAuth && spec.path === '/api/auth/login' && res.status !== 429 && res.status < 500) Cls = AuthenticationError;
    if (!parsed.ok && res.status < 500 && res.status !== 429 && res.status !== 401 && res.status !== 404) Cls = ServerError;

    const raw = parsed.ok ? scrubDeep(data ?? null, this.o.secrets()) : this.safe(res.body.slice(0, 500));
    return new Cls({
      message: this.safe(message),
      httpStatus: res.status,
      type,
      code,
      param,
      reference: spec.reference ?? null,
      outcomeUnknown,
      retryAfter: Cls === RateLimitError ? parseRetryAfter(res.headers['retry-after']) : null,
      headers: res.headers,
      raw,
    });
  }
}

/** `Retry-After` in seconds (delta-seconds or HTTP date). */
export function parseRetryAfter(value: string | undefined, nowMs: number = Date.now()): number | null {
  if (value === undefined) return null;
  const v = value.trim();
  if (/^\d+$/.test(v)) return Number(v);
  const t = Date.parse(v);
  if (Number.isFinite(t)) return Math.max(0, Math.ceil((t - nowMs) / 1000));
  return null;
}

/** Re-raises a login failure as part of the calling request, carrying its reference. */
function withReference(err: unknown, reference: string | null): unknown {
  if (!(err instanceof PayPetalError) || reference === null || err.reference === reference) return err;
  const Cls = err.constructor as new (init: ConstructorParameters<typeof PayPetalError>[0]) => PayPetalError;
  return new Cls({
    message: err.message,
    httpStatus: err.httpStatus,
    type: err.type,
    code: err.code,
    param: err.param,
    reference,
    outcomeUnknown: false,
    retryAfter: err instanceof RateLimitError ? err.retryAfter : null,
    headers: { ...err.headers },
    raw: err.raw,
    cause: err.cause,
  });
}
