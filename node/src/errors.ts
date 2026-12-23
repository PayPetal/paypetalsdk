/**
 * Error classes. Every error the SDK raises is a {@link PayPetalError}.
 *
 * Classes are chosen from the API's `type` field, then from the HTTP status, never from `message`.
 */

export interface PayPetalErrorInit {
  message: string;
  httpStatus?: number | null;
  type?: string | null;
  code?: string | null;
  param?: string | null;
  reference?: string | null;
  outcomeUnknown?: boolean;
  retryAfter?: number | null;
  headers?: Record<string, string>;
  raw?: unknown;
  cause?: unknown;
}

export class PayPetalError extends Error {
  /** HTTP status of the response, or `null` when no response was received. */
  readonly httpStatus: number | null;
  /** Error class reported by the API, such as `validation_error`. */
  readonly type: string | null;
  /** Machine-readable error code reported by the API, such as `insufficient_balance`. */
  readonly code: string | null;
  /** Request field the error refers to, when the API says so. */
  readonly param: string | null;
  /**
   * The idempotency reference used by the call (`reference` or `referenceId`), whether you supplied it
   * or the SDK generated it. Reuse it when you retry the operation yourself.
   */
  readonly reference: string | null;
  /**
   * `true` when the request may have taken effect even though it failed: for example a timeout on a
   * payout authorization. Check the object's state before retrying.
   */
  readonly outcomeUnknown: boolean;
  /** Response headers, lower-cased, when a response was received. */
  readonly headers: Readonly<Record<string, string>>;
  /** The parsed `responseData` or raw body excerpt, for debugging. Never contains credentials. */
  readonly raw: unknown;

  constructor(init: PayPetalErrorInit) {
    super(init.message, init.cause === undefined ? undefined : { cause: init.cause });
    this.name = new.target.name;
    this.httpStatus = init.httpStatus ?? null;
    this.type = init.type ?? null;
    this.code = init.code ?? null;
    this.param = init.param ?? null;
    this.reference = init.reference ?? null;
    this.outcomeUnknown = init.outcomeUnknown ?? false;
    this.headers = Object.freeze({ ...(init.headers ?? {}) });
    this.raw = init.raw ?? null;
  }

  toJSON(): Record<string, unknown> {
    return {
      name: this.name,
      message: this.message,
      httpStatus: this.httpStatus,
      type: this.type,
      code: this.code,
      param: this.param,
      reference: this.reference,
      outcomeUnknown: this.outcomeUnknown,
    };
  }
}

/** The request was rejected because a field is missing or invalid. Also raised locally before sending. */
export class ValidationError extends PayPetalError {}
/** The object or endpoint does not exist (HTTP 404). */
export class NotFoundError extends PayPetalError {}
/** The request conflicts with the current state, such as a duplicate reference. */
export class ConflictError extends PayPetalError {}
/** A payment rule rejected the request, such as insufficient balance or an expired code. */
export class PaymentError extends PayPetalError {}
/** Login failed or the access token was rejected. Check your appId, secretKey and environment. */
export class AuthenticationError extends PayPetalError {}
/** Too many requests (HTTP 429). `retryAfter` is in seconds. */
export class RateLimitError extends PayPetalError {
  readonly retryAfter: number | null;
  constructor(init: PayPetalErrorInit) {
    super(init);
    this.retryAfter = init.retryAfter ?? null;
  }
  override toJSON(): Record<string, unknown> {
    return { ...super.toJSON(), retryAfter: this.retryAfter };
  }
}
/** The request is not valid in this context (wrong method, wrong state, unsupported operation). */
export class InvalidRequestError extends PayPetalError {}
/** PayPetal returned a server error (HTTP 5xx) or an unreadable response. */
export class ServerError extends PayPetalError {}
/** No response was received: DNS, connection, TLS, timeout or reset. */
export class ConnectionError extends PayPetalError {}
/** A webhook signature did not match any of the supplied secrets, or the payload was malformed. */
export class SignatureVerificationError extends PayPetalError {}

export type PayPetalErrorClass =
  | typeof ValidationError
  | typeof NotFoundError
  | typeof ConflictError
  | typeof PaymentError
  | typeof AuthenticationError
  | typeof RateLimitError
  | typeof InvalidRequestError
  | typeof ServerError
  | typeof ConnectionError;

const BY_TYPE: Record<string, PayPetalErrorClass> = {
  validation_error: ValidationError,
  resource_not_found: NotFoundError,
  not_found_error: NotFoundError,
  conflict_error: ConflictError,
  payment_error: PaymentError,
  authentication_error: AuthenticationError,
  rate_limit_error: RateLimitError,
  invalid_request_error: InvalidRequestError,
  server_error: ServerError,
  api_error: ServerError,
};

/** Picks the error class: `type` first, then HTTP status. */
export function errorClassFor(type: string | null | undefined, httpStatus: number | null): PayPetalErrorClass {
  if (httpStatus === 429) return RateLimitError;
  if (httpStatus === 401) return AuthenticationError;
  if (type && Object.prototype.hasOwnProperty.call(BY_TYPE, type)) return BY_TYPE[type] as PayPetalErrorClass;
  if (httpStatus === null) return ConnectionError;
  if (httpStatus === 404) return NotFoundError;
  if (httpStatus === 409) return ConflictError;
  if (httpStatus === 403) return AuthenticationError;
  if (httpStatus >= 500) return ServerError;
  if (httpStatus >= 400) return InvalidRequestError;
  return ServerError;
}
