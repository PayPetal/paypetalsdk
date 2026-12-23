import { ValidationError } from '../errors.js';

/** A naira amount as a decimal string with up to 2 decimal places, e.g. `"2500"` or `"2500.50"`. */
export type Amount = string;

const AMOUNT = /^\d+(\.\d{1,2})?$/;

/**
 * Validates an amount parameter. Only strings are accepted, never JS numbers, so no float rounding
 * can ever change the amount that is sent.
 */
export function checkAmount(value: unknown, param: string, reference: string | null = null): string {
  if (typeof value !== 'string') {
    throw new ValidationError({
      message: `${param} must be a decimal string such as "2500.00" (numbers are not accepted, to avoid float rounding).`,
      type: 'validation_error',
      code: 'invalid_amount',
      param,
      reference,
    });
  }
  if (!AMOUNT.test(value) || /^0+(\.0+)?$/.test(value)) {
    throw new ValidationError({
      message: `${param} must be a positive amount with up to 2 decimal places, such as "2500.00".`,
      type: 'validation_error',
      code: 'invalid_amount',
      param,
      reference,
    });
  }
  return value;
}

/** Validates the currency. Only NGN is supported; it is sent as "NGN" when omitted. */
export function checkCurrency(value: unknown, reference: string | null = null): 'NGN' {
  if (value === undefined || value === null || value === 'NGN') return 'NGN';
  throw new ValidationError({
    message: 'currency must be "NGN".',
    type: 'validation_error',
    code: 'invalid_currency',
    param: 'currency',
    reference,
  });
}
