export { PayPetal, BASE_URLS } from './client.js';
export type { Environment, PayPetalOptions } from './client.js';
export { PayPetal as default } from './client.js';

export {
  PayPetalError,
  ValidationError,
  NotFoundError,
  ConflictError,
  PaymentError,
  AuthenticationError,
  RateLimitError,
  InvalidRequestError,
  ServerError,
  ConnectionError,
  SignatureVerificationError,
} from './errors.js';

export { MemoryTokenStore } from './core/auth.js';
export type { TokenStore, StoredToken } from './core/auth.js';
export type { Logger, LogEvent } from './core/redact.js';
export type { FetchLike } from './core/transport.js';
export { APIPromise } from './core/api-promise.js';
export { Page, PagePromise } from './core/pagination.js';
export type { PageParams } from './core/pagination.js';
export type { ResponseMeta } from './core/requester.js';

export { constructEvent, verifySignature, dedupeKey, Webhooks, SIGNATURE_HEADER, KNOWN_EVENT_TYPES } from './webhooks.js';
export type {
  WebhookEvent,
  KnownEventType,
  ConstructEventOptions,
  PaymentCompletedEvent,
  TrustCorePaidEvent,
  TrustCoreCompletedEvent,
  TrustCoreRefundEvent,
  TrustCoreMilestoneEvent,
  TrustVaultMilestoneReleasedEvent,
  TrustVaultPaymentCompletedEvent,
  TrustVaultMilestoneSummary,
  PayoutEvent,
} from './webhooks.js';

export type * from './types.js';
export { VERSION } from './version.js';
