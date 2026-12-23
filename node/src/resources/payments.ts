import type { APIPromise } from '../core/api-promise.js';
import { checkAmount, checkCurrency } from '../core/money.js';
import { generateReference } from '../core/reference.js';
import { checkMetadata, checkUrl, matchPattern, optionalString, pathParam, requireString } from '../core/validate.js';
import type {
  Collection,
  CollectionCreateParams,
  PaymentCreateParams,
  PaymentLink,
  Transaction,
} from '../types.js';
import { Resource } from './base.js';

const CHECKOUT_REFERENCE = /^[A-Za-z0-9_.-]{14,64}$/;
const CHECKOUT_REFERENCE_MSG = 'reference must be 14 to 64 characters: letters, digits, "-", "_" or ".".';

function pinReference(given: unknown): string {
  if (given === undefined || given === null) return generateReference();
  const ref = requireString(given, 'reference');
  return matchPattern(ref, CHECKOUT_REFERENCE, 'reference', CHECKOUT_REFERENCE_MSG, ref);
}

export class Payments extends Resource {
  /**
   * Creates a payment link. Safe to retry: the same `reference` returns the same link, so the SDK
   * retries timeouts and server errors with the reference it pinned (generated if you omit it).
   */
  create(params: PaymentCreateParams): APIPromise<PaymentLink> {
    let reference = '';
    return this.call(
      () => {
        reference = pinReference(params?.reference);
        const body: Record<string, unknown> = {
          reference,
          amount: checkAmount(params?.amount, 'amount', reference),
          currency: checkCurrency(params?.currency, reference),
          description: requireString(params?.description, 'description', reference),
          redirectUrl: checkUrl(params?.redirectUrl, 'redirectUrl', reference),
        };
        const metadata = checkMetadata(params?.metadata, reference);
        if (metadata !== undefined) body.metadata = metadata;
        return {
          method: 'POST',
          path: '/api/v1/pay/initiate',
          body,
          policy: 'idempotent',
          reference,
          checkHint: 'transactions.retrieve(reference)',
        };
      },
      (data) => ({ ...data, reference }),
    );
  }
}

export class Collections extends Resource {
  /**
   * Opens a one-time virtual account for a bank transfer. Safe to retry while it is pending: the same
   * `reference` returns the same account.
   */
  create(params: CollectionCreateParams): APIPromise<Collection> {
    let reference = '';
    return this.call(
      () => {
        reference = pinReference(params?.reference);
        const body: Record<string, unknown> = {
          reference,
          amount: checkAmount(params?.amount, 'amount', reference),
          currency: checkCurrency(params?.currency, reference),
          description: requireString(params?.description, 'description', reference),
        };
        const dest = optionalString(params?.destinationAccountId, 'destinationAccountId', reference);
        if (dest !== undefined) body.destinationAccountId = dest;
        const metadata = checkMetadata(params?.metadata, reference);
        if (metadata !== undefined) body.metadata = metadata;
        return {
          method: 'POST',
          path: '/api/v1/collect/initiate',
          body,
          policy: 'idempotent',
          reference,
          checkHint: 'transactions.retrieve(reference)',
        };
      },
      (data) => ({ ...data, reference }),
    );
  }
}

export class Transactions extends Resource {
  /** Retrieves a payment or collection by your `reference` or PayPetal's `transactionId`. */
  retrieve(referenceOrTransactionId: string): APIPromise<Transaction> {
    return this.call(() => ({
      method: 'GET',
      path: `/api/v1/transaction/${pathParam(referenceOrTransactionId, 'referenceOrTransactionId')}`,
      policy: 'read',
    }));
  }
}
