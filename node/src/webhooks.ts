import { createHmac, timingSafeEqual } from 'node:crypto';
import { normalizeMetadata, parseJson } from './core/json.js';
import { SignatureVerificationError } from './errors.js';
import type { Customer, Metadata, Money, OpenEnum, Payout, Timestamp } from './types.js';

/** The header PayPetal signs webhooks with. */
export const SIGNATURE_HEADER = 'x-paypetal-signature';

// ---------------------------------------------------------------- payloads

interface BaseEvent {
  /** When PayPetal sent the event. */
  timestamp: Timestamp;
  event: string;
  businessId?: string;
  [key: string]: unknown;
}

export interface PaymentCompletedEvent extends BaseEvent {
  event: 'payment.completed';
  reference: string;
  transactionId: string;
  currency?: string;
  amount?: Money;
  fee?: Money;
  merchantCharge?: Money;
  totalAmount?: Money;
  status: string;
  paymentMethod?: string;
  operationType?: string;
  description?: string;
  payer?: string | null;
  redirectUrl?: string | null;
  metadata?: Metadata | null;
  createdAt?: Timestamp;
}

interface TrustCoreBaseEvent extends BaseEvent {
  reference: string;
  transactionId: string;
  currency?: string;
  amount?: Money;
  status?: string;
  paymentType?: string;
  initiator?: Customer | string;
  counterparty?: Customer;
  metadata?: Metadata | null;
}

export interface TrustCorePaidEvent extends TrustCoreBaseEvent {
  event: 'trustcore.payment.paid';
  description?: string;
  merchantChargeAmount?: Money;
  feePayer?: string;
  redirectUrl?: string;
  createdAt?: Timestamp;
  hasMilestones?: boolean;
  milestones?: Array<{
    milestoneId: string;
    sequence?: number;
    description?: string;
    amount?: Money;
    status?: string;
    createdAt?: Timestamp;
    [key: string]: unknown;
  }>;
}

export interface TrustCoreCompletedEvent extends TrustCoreBaseEvent {
  event: 'trustcore.payment.completed';
}

export interface TrustCoreRefundEvent extends TrustCoreBaseEvent {
  event: 'trustcore.payment.refund';
  refundAmount?: Money;
  merchantChargeRefunded?: Money;
}

export interface TrustCoreMilestoneEvent extends TrustCoreBaseEvent {
  event: 'trustcore.milestone.released' | 'trustcore.milestone.failed';
  agreementStatus?: string;
  milestoneId: string;
  milestoneDescription?: string;
  milestoneAmount?: Money;
  milestoneSequence?: number;
  /** Only on `trustcore.milestone.failed`. */
  failureReason?: string;
}

export interface TrustVaultMilestoneSummary {
  milestoneId: string;
  description?: string;
  milestoneType?: string;
  value?: Money;
  amount?: Money;
  status?: string;
  [key: string]: unknown;
}

interface TrustVaultBaseEvent extends BaseEvent {
  reference: string;
  idempotencyKey?: string;
  type?: string;
  currency?: string;
  amount?: Money;
  releasedNow?: Money;
  releasedAmount?: Money;
  remainingAmount?: Money;
  agreementStatus?: string;
  description?: string;
  customerId?: string;
  metadata?: Metadata | null;
  releasedAt?: Timestamp;
}

export interface TrustVaultMilestoneReleasedEvent extends TrustVaultBaseEvent {
  event: 'trustvault.milestone.released';
  milestone: TrustVaultMilestoneSummary;
}

export interface TrustVaultPaymentCompletedEvent extends TrustVaultBaseEvent {
  event: 'trustvault.payment.completed';
  milestones?: TrustVaultMilestoneSummary[];
}

export interface PayoutEvent extends BaseEvent, Omit<Payout, 'status'> {
  event: 'payout.successful' | 'payout.failed';
  status: OpenEnum<'SUCCESSFUL' | 'FAILED'>;
}

/** A verified webhook. Narrow on `type`. Events this SDK version does not know have `type: 'unknown'`. */
export type WebhookEvent =
  | { type: 'payment.completed'; data: PaymentCompletedEvent }
  | { type: 'trustcore.payment.paid'; data: TrustCorePaidEvent }
  | { type: 'trustcore.payment.completed'; data: TrustCoreCompletedEvent }
  | { type: 'trustcore.payment.refund'; data: TrustCoreRefundEvent }
  | { type: 'trustcore.milestone.released'; data: TrustCoreMilestoneEvent }
  | { type: 'trustcore.milestone.failed'; data: TrustCoreMilestoneEvent }
  | { type: 'trustvault.milestone.released'; data: TrustVaultMilestoneReleasedEvent }
  | { type: 'trustvault.payment.completed'; data: TrustVaultPaymentCompletedEvent }
  | { type: 'payout.successful'; data: PayoutEvent }
  | { type: 'payout.failed'; data: PayoutEvent }
  | { type: 'unknown'; eventName: string; data: Record<string, unknown> };

export type KnownEventType = Exclude<WebhookEvent['type'], 'unknown'>;

export const KNOWN_EVENT_TYPES: ReadonlyArray<KnownEventType> = [
  'payment.completed',
  'trustcore.payment.paid',
  'trustcore.payment.completed',
  'trustcore.payment.refund',
  'trustcore.milestone.released',
  'trustcore.milestone.failed',
  'trustvault.milestone.released',
  'trustvault.payment.completed',
  'payout.successful',
  'payout.failed',
];

export interface ConstructEventOptions {
  /**
   * Reject events whose `timestamp` is more than this many seconds from now. Off by default:
   * PayPetal redelivers the same body (with the original timestamp) when it retries.
   */
  toleranceSeconds?: number;
  /** Clock override for tests (epoch ms). */
  now?: () => number;
}

export type RawBody = string | Uint8Array;

function toBuffer(rawBody: unknown): Buffer {
  if (typeof rawBody === 'string') return Buffer.from(rawBody, 'utf8');
  if (rawBody instanceof Uint8Array) return Buffer.from(rawBody.buffer, rawBody.byteOffset, rawBody.byteLength);
  throw new SignatureVerificationError({
    message:
      'Webhook body must be the raw request body (string or Buffer), exactly as received. ' +
      'It looks like it was already parsed as JSON: use a raw-body parser for the webhook route ' +
      "(Express: express.raw({ type: 'application/json' }); Next.js: await req.text()).",
    code: 'raw_body_required',
  });
}

function verifyError(code: string, message: string): SignatureVerificationError {
  return new SignatureVerificationError({ message, code });
}

function normalizeSecrets(secret: string | ReadonlyArray<string>): string[] {
  const list = (Array.isArray(secret) ? secret : [secret]).filter((s): s is string => typeof s === 'string' && s.length > 0);
  if (list.length === 0) throw verifyError('missing_secret', 'Pass your webhook secret (or a list of secrets during rotation).');
  return list;
}

function normalizeSignature(signature: string | ReadonlyArray<string> | null | undefined): Buffer {
  const value = Array.isArray(signature) ? signature[0] : signature;
  if (typeof value !== 'string' || value.trim() === '') {
    throw verifyError('missing_signature', 'Missing X-PayPetal-Signature header.');
  }
  const hex = value.trim().toLowerCase();
  if (!/^[0-9a-f]{64}$/.test(hex)) throw verifyError('invalid_signature_format', 'X-PayPetal-Signature is not a SHA-256 hex digest.');
  return Buffer.from(hex, 'hex');
}

/**
 * Returns true if `signature` is the HMAC-SHA256 of `rawBody` under any of `secrets`.
 * Compares in constant time and checks every secret.
 */
export function verifySignature(
  rawBody: RawBody,
  signature: string | ReadonlyArray<string> | null | undefined,
  secret: string | ReadonlyArray<string>,
): boolean {
  let given: Buffer;
  try {
    given = normalizeSignature(signature);
  } catch {
    return false;
  }
  const body = toBuffer(rawBody);
  let ok = false;
  for (const s of normalizeSecrets(secret)) {
    const expected = createHmac('sha256', s).update(body).digest();
    if (timingSafeEqual(expected, given)) ok = true;
  }
  return ok;
}

/**
 * Verifies a webhook's signature, then parses it. Throws {@link SignatureVerificationError} if the
 * signature does not match. Pass the **raw** request body, not parsed JSON.
 *
 * @param secret Your webhook secret, or several while rotating.
 */
export function constructEvent(
  rawBody: RawBody,
  signature: string | ReadonlyArray<string> | null | undefined,
  secret: string | ReadonlyArray<string>,
  options: ConstructEventOptions = {},
): WebhookEvent {
  const body = toBuffer(rawBody);
  const given = normalizeSignature(signature);
  if (!verifySignature(body, given.toString('hex'), secret)) {
    throw verifyError('signature_mismatch', 'Webhook signature does not match. Check that you use the raw body and the right webhook secret.');
  }
  let payload: unknown;
  try {
    payload = parseJson(body.toString('utf8'));
  } catch {
    throw verifyError('invalid_payload', 'Webhook body is not valid JSON.');
  }
  if (payload === null || typeof payload !== 'object' || Array.isArray(payload)) {
    throw verifyError('invalid_payload', 'Webhook body is not a JSON object.');
  }
  const data = normalizeMetadata(payload) as Record<string, unknown>;
  if (options.toleranceSeconds !== undefined) {
    const ts = typeof data.timestamp === 'string' ? Date.parse(data.timestamp) : NaN;
    const now = (options.now ?? Date.now)();
    if (!Number.isFinite(ts) || Math.abs(now - ts) > options.toleranceSeconds * 1000) {
      throw verifyError('timestamp_outside_tolerance', 'Webhook timestamp is outside the allowed tolerance.');
    }
  }
  const name = typeof data.event === 'string' ? data.event : '';
  if ((KNOWN_EVENT_TYPES as ReadonlyArray<string>).includes(name)) {
    return { type: name, data } as WebhookEvent;
  }
  return { type: 'unknown', eventName: name, data };
}

/**
 * A key for de-duplicating deliveries: `event:reference`, plus `:milestoneId` for milestone events.
 * Failure events also include their `timestamp`, so a milestone that fails twice is not dropped
 * (the cost: a redelivery of the same failure is also not de-duplicated).
 */
export function dedupeKey(event: WebhookEvent): string {
  const d = event.data as Record<string, unknown>;
  const name = event.type === 'unknown' ? event.eventName : event.type;
  const parts = [name, typeof d.reference === 'string' ? d.reference : String(d.id ?? '')];
  if (name.includes('.milestone.')) {
    const nested = d.milestone && typeof d.milestone === 'object' ? (d.milestone as Record<string, unknown>).milestoneId : undefined;
    const milestoneId = typeof d.milestoneId === 'string' ? d.milestoneId : typeof nested === 'string' ? nested : '';
    parts.push(milestoneId);
  }
  if (name.endsWith('.failed') || (parts[1] === '' && typeof d.timestamp === 'string')) {
    parts.push(typeof d.timestamp === 'string' ? d.timestamp : '');
  }
  return parts.join(':');
}

/** Webhook helpers bound to a client's webhook secret. */
export class Webhooks {
  constructor(private readonly defaultSecret: () => string | null) {}

  private secrets(secret?: string | ReadonlyArray<string>): string | ReadonlyArray<string> {
    if (secret !== undefined) return secret;
    const s = this.defaultSecret();
    if (!s) throw verifyError('missing_secret', 'Pass your webhook secret (or a list of secrets during rotation).');
    return s;
  }

  /** See {@link constructEvent}. Uses the client's webhook secret unless you pass `secret`. */
  constructEvent(
    rawBody: RawBody,
    signature: string | ReadonlyArray<string> | null | undefined,
    secret?: string | ReadonlyArray<string>,
    options?: ConstructEventOptions,
  ): WebhookEvent {
    return constructEvent(rawBody, signature, this.secrets(secret), options);
  }

  verifySignature(rawBody: RawBody, signature: string | ReadonlyArray<string> | null | undefined, secret?: string | ReadonlyArray<string>): boolean {
    return verifySignature(rawBody, signature, this.secrets(secret));
  }

  dedupeKey(event: WebhookEvent): string {
    return dedupeKey(event);
  }
}
