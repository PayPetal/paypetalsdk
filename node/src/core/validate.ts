import { ValidationError } from '../errors.js';

function fail(param: string, message: string, reference: string | null, code = 'invalid_parameter'): never {
  throw new ValidationError({ message, type: 'validation_error', code, param, reference });
}

/** A required, non-blank string. */
export function requireString(value: unknown, param: string, reference: string | null = null): string {
  if (typeof value !== 'string' || value.trim() === '') fail(param, `${param} is required.`, reference, 'missing_parameter');
  return value;
}

/** A path segment: required, encoded so it can never change the URL path. */
export function pathParam(value: unknown, param: string): string {
  return encodeURIComponent(requireString(value, param));
}

export function optionalString(value: unknown, param: string, reference: string | null = null): string | undefined {
  if (value === undefined || value === null) return undefined;
  if (typeof value !== 'string') fail(param, `${param} must be a string.`, reference);
  return value;
}

export function matchPattern(value: string, re: RegExp, param: string, message: string, reference: string | null = null): string {
  if (!re.test(value)) fail(param, message, reference);
  return value;
}

export function checkBankCode(value: unknown, reference: string | null = null): string {
  return matchPattern(requireString(value, 'bankCode', reference), /^\d{3,6}$/, 'bankCode', 'bankCode must be 3 to 6 digits.', reference);
}

export function checkAccountNumber(value: unknown, reference: string | null = null): string {
  return matchPattern(
    requireString(value, 'accountNumber', reference),
    /^\d{10}$/,
    'accountNumber',
    'accountNumber must be 10 digits (NUBAN).',
    reference,
  );
}

export function checkCode(value: unknown): string {
  // Never echo the code itself in the message.
  if (typeof value !== 'string' || !/^\d{6}$/.test(value)) fail('code', 'code must be the 6-digit code that was sent.', null);
  return value;
}

export function checkPage(params: { page?: unknown; size?: unknown } | undefined): { page?: number; size?: number } {
  const out: { page?: number; size?: number } = {};
  if (params?.page !== undefined) {
    if (!Number.isInteger(params.page) || (params.page as number) < 1) fail('page', 'page must be an integer of 1 or more.', null);
    out.page = params.page as number;
  }
  if (params?.size !== undefined) {
    if (!Number.isInteger(params.size) || (params.size as number) < 1) fail('size', 'size must be an integer of 1 or more.', null);
    out.size = params.size as number;
  }
  return out;
}

export function checkMetadata(value: unknown, reference: string | null): Record<string, unknown> | null | undefined {
  if (value === undefined || value === null) return value as null | undefined;
  if (typeof value !== 'object' || Array.isArray(value)) fail('metadata', 'metadata must be an object.', reference);
  return value as Record<string, unknown>;
}

export function checkUrl(value: unknown, param: string, reference: string | null): string {
  const s = requireString(value, param, reference);
  try {
    const u = new URL(s);
    if (u.protocol !== 'https:' && u.protocol !== 'http:') throw new Error('scheme');
  } catch {
    fail(param, `${param} must be an absolute http(s) URL.`, reference);
  }
  return s;
}
