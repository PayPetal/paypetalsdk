import { randomBytes } from 'node:crypto';

/**
 * Generates an idempotency reference: `pp_sdk_` + 32 hex characters (128 random bits).
 * It is 39 characters long, within every reference length rule, and uses only `[a-z0-9_]`.
 */
export function generateReference(): string {
  return `pp_sdk_${randomBytes(16).toString('hex')}`;
}
