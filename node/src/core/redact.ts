/**
 * Redaction for anything that may reach a log line or error. Credentials, tokens and authorization
 * codes are never emitted.
 */

export const REDACTED = '[REDACTED]';

const SENSITIVE_KEYS = new Set([
  'authorization',
  'secretkey',
  'secret',
  'webhooksecret',
  'base64hashed',
  'accesstoken',
  'token',
  'code',
  'password',
  'x-paypetal-signature',
]);

/** Deep-copies `value`, replacing sensitive fields with `[REDACTED]`. */
export function redact(value: unknown, depth = 0): unknown {
  if (depth > 20) return REDACTED;
  if (Array.isArray(value)) return value.map((v) => redact(v, depth + 1));
  if (value !== null && typeof value === 'object') {
    const out: Record<string, unknown> = {};
    for (const [k, v] of Object.entries(value as Record<string, unknown>)) {
      out[k] = SENSITIVE_KEYS.has(k.toLowerCase()) ? REDACTED : redact(v, depth + 1);
    }
    return out;
  }
  return value;
}

/** Replaces every occurrence of the given secret strings in `text`. */
export function scrub(text: string, secrets: ReadonlyArray<string | null | undefined>): string {
  let out = text;
  for (const s of secrets) {
    if (s && s.length >= 4) out = out.split(s).join(REDACTED);
  }
  return out;
}

export interface LogEvent {
  /** e.g. `request`, `response`, `retry`, `login`. */
  event: string;
  method?: string;
  path?: string;
  status?: number;
  attempt?: number;
  delayMs?: number;
  reason?: string;
  durationMs?: number;
}

/** Receives structured, already-redacted events. Never receives credentials, tokens or codes. */
export type Logger = (event: LogEvent) => void;

/** Deep-copies `value`, scrubbing the given secrets out of every string. */
export function scrubDeep(value: unknown, secrets: ReadonlyArray<string | null | undefined>, depth = 0): unknown {
  if (typeof value === 'string') return scrub(value, secrets);
  if (depth > 20) return REDACTED;
  if (Array.isArray(value)) return value.map((v) => scrubDeep(v, secrets, depth + 1));
  if (value !== null && typeof value === 'object') {
    const out: Record<string, unknown> = {};
    for (const [k, v] of Object.entries(value as Record<string, unknown>)) out[k] = scrubDeep(v, secrets, depth + 1);
    return out;
  }
  return value;
}
