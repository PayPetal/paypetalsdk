/**
 * The HTTP layer. The default transport uses the global `fetch`; tests and advanced users can supply
 * their own. A transport either returns a response or throws a {@link TransportFailure}.
 */

export interface TransportRequest {
  method: string;
  url: string;
  headers: Record<string, string>;
  body?: string;
  timeoutMs: number;
}

export interface TransportResponse {
  status: number;
  headers: Record<string, string>;
  body: string;
}

/**
 * - `not_sent`: the request provably never reached the server (DNS, connection refused, TLS handshake).
 * - `timeout`: no response within the timeout; the server may have processed it.
 * - `reset`: the connection failed after sending; the server may have processed it.
 */
export type TransportFailureKind = 'not_sent' | 'timeout' | 'reset';

export class TransportFailure extends Error {
  constructor(
    readonly kind: TransportFailureKind,
    message: string,
    options?: { cause?: unknown },
  ) {
    super(message, options);
    this.name = 'TransportFailure';
  }
}

export type Transport = (req: TransportRequest) => Promise<TransportResponse>;

/** A `fetch`-compatible function. */
export type FetchLike = (input: string, init: RequestInit) => Promise<Response>;

const NOT_SENT_CODES = new Set([
  'ENOTFOUND',
  'EAI_AGAIN',
  'EAI_NONAME',
  'ECONNREFUSED',
  'EHOSTUNREACH',
  'ENETUNREACH',
  'EADDRNOTAVAIL',
  'UND_ERR_CONNECT_TIMEOUT',
  'UND_ERR_INVALID_ARG',
  'CERT_HAS_EXPIRED',
  'DEPTH_ZERO_SELF_SIGNED_CERT',
  'SELF_SIGNED_CERT_IN_CHAIN',
  'UNABLE_TO_VERIFY_LEAF_SIGNATURE',
  'UNABLE_TO_GET_ISSUER_CERT_LOCALLY',
  'ERR_TLS_CERT_ALTNAME_INVALID',
  'ERR_SSL_WRONG_VERSION_NUMBER',
]);

function errorCodes(err: unknown): string[] {
  const codes: string[] = [];
  let cur: unknown = err;
  for (let depth = 0; cur && depth < 5; depth++) {
    const c = (cur as { code?: unknown }).code;
    if (typeof c === 'string') codes.push(c);
    cur = (cur as { cause?: unknown }).cause;
  }
  return codes;
}

/** Classifies a `fetch` failure. Unknown failures are treated as "may have been sent". */
export function classifyFetchError(err: unknown): TransportFailureKind {
  const name = (err as { name?: unknown })?.name;
  if (name === 'TimeoutError') return 'timeout';
  const codes = errorCodes(err);
  if (codes.some((c) => NOT_SENT_CODES.has(c) || c.startsWith('ERR_TLS_') || c.startsWith('ERR_SSL_'))) {
    return 'not_sent';
  }
  if (codes.includes('UND_ERR_HEADERS_TIMEOUT') || codes.includes('UND_ERR_BODY_TIMEOUT')) return 'timeout';
  return 'reset';
}

export function fetchTransport(fetchImpl: FetchLike, dispatcher?: unknown): Transport {
  return async (req) => {
    const init: Record<string, unknown> = {
      method: req.method,
      headers: req.headers,
      signal: AbortSignal.timeout(req.timeoutMs),
      redirect: 'error',
    };
    if (req.body !== undefined) init.body = req.body;
    if (dispatcher !== undefined) init['dispatcher'] = dispatcher;
    let res: Response;
    try {
      res = await fetchImpl(req.url, init as RequestInit);
    } catch (err) {
      const kind = classifyFetchError(err);
      throw new TransportFailure(kind, describe(kind), { cause: sanitizeCause(err) });
    }
    let body: string;
    try {
      body = await res.text();
    } catch (err) {
      const kind = classifyFetchError(err) === 'timeout' ? 'timeout' : 'reset';
      throw new TransportFailure(kind, describe(kind), { cause: sanitizeCause(err) });
    }
    const headers: Record<string, string> = {};
    res.headers.forEach((v, k) => {
      headers[k.toLowerCase()] = v;
    });
    return { status: res.status, headers, body };
  };
}

function describe(kind: TransportFailureKind): string {
  switch (kind) {
    case 'not_sent':
      return 'Could not connect to PayPetal (the request was not sent).';
    case 'timeout':
      return 'Timed out waiting for PayPetal to respond.';
    default:
      return 'The connection to PayPetal failed before a response was received.';
  }
}

/** Keeps only the error name and code: fetch errors can embed request details. */
function sanitizeCause(err: unknown): Error {
  const name = (err as { name?: unknown })?.name;
  const e = new Error(`${typeof name === 'string' ? name : 'Error'}${errorCodes(err).length ? ` (${errorCodes(err).join(', ')})` : ''}`);
  return e;
}
