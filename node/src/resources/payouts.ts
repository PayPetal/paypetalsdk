import type { APIPromise } from '../core/api-promise.js';
import { checkAmount } from '../core/money.js';
import type { PageParams, PagePromise } from '../core/pagination.js';
import { generateReference } from '../core/reference.js';
import {
  checkAccountNumber,
  checkBankCode,
  checkCode,
  matchPattern,
  optionalString,
  pathParam,
  requireString,
} from '../core/validate.js';
import { ValidationError } from '../errors.js';
import type { Payout, PayoutCreateParams, PayoutWallet } from '../types.js';
import { Resource } from './base.js';

export class Payouts extends Resource {
  /**
   * Sends money to a bank account. Safe to retry: the same `reference` returns the original payout
   * and never pays twice, so the SDK retries timeouts and server errors with the reference it pinned.
   *
   * If `authorizationRequired` is true, PayPetal sends a 6-digit code to the business owner; pass it
   * to {@link Payouts.authorize}.
   */
  create(params: PayoutCreateParams): APIPromise<Payout> {
    return this.call(() => {
      const reference =
        params?.reference === undefined || params?.reference === null
          ? generateReference()
          : matchPattern(
              requireString(params.reference, 'reference'),
              /^[A-Za-z0-9_.-]{1,64}$/,
              'reference',
              'reference must be up to 64 characters: letters, digits, "-", "_" or ".".',
              params.reference,
            );
      const body: Record<string, unknown> = {
        sourceId: matchPattern(
          requireString(params?.sourceId, 'sourceId', reference),
          /^[A-Za-z0-9-]{1,64}$/,
          'sourceId',
          'sourceId must be your payout wallet id or a sub-wallet id.',
          reference,
        ),
        amount: checkAmount(params?.amount, 'amount', reference),
        bankCode: checkBankCode(params?.bankCode, reference),
        accountNumber: checkAccountNumber(params?.accountNumber, reference),
        reference,
      };
      const description = optionalString(params?.description, 'description', reference);
      if (description !== undefined) {
        if (description.length > 100) {
          throw new ValidationError({
            message: 'description must be at most 100 characters.',
            type: 'validation_error',
            code: 'invalid_parameter',
            param: 'description',
            reference,
          });
        }
        body.description = description;
      }
      return {
        method: 'POST',
        path: '/api/v1/payouts',
        body,
        policy: 'idempotent',
        reference,
        checkHint: 'payouts.list() or retry with the same reference',
      };
    });
  }

  retrieve(id: string): APIPromise<Payout> {
    return this.call(() => ({ method: 'GET', path: `/api/v1/payouts/${pathParam(id, 'id')}`, policy: 'read' }));
  }

  list(params?: PageParams): PagePromise<Payout> {
    return this.paginate<Payout>('/api/v1/payouts', params);
  }

  /**
   * Authorizes a payout with the 6-digit code. Never retried automatically: on `outcomeUnknown`, call
   * `payouts.retrieve(id)` to see whether it moved past `AWAITING_AUTHORIZATION`.
   */
  authorize(id: string, code: string): APIPromise<Payout> {
    return this.call(() => ({
      method: 'POST',
      path: `/api/v1/payouts/${pathParam(id, 'id')}/authorize`,
      body: { code: checkCode(code) },
      policy: 'unsafe',
      checkHint: 'payouts.retrieve(id)',
    }));
  }

  /** Sends a new authorization code. Never retried automatically (a retry would replace the code just sent). */
  resendCode(id: string): APIPromise<Payout> {
    return this.call(() => ({
      method: 'POST',
      path: `/api/v1/payouts/${pathParam(id, 'id')}/resend-code`,
      policy: 'unsafe',
      checkHint: 'payouts.retrieve(id)',
    }));
  }

  /** Your payout wallet: its `id` is a valid `sourceId`. */
  getWallet(): APIPromise<PayoutWallet> {
    return this.call(() => ({ method: 'GET', path: '/api/v1/account/payout-wallet', policy: 'read' }));
  }
}
