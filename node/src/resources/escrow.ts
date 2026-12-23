import type { APIPromise } from '../core/api-promise.js';
import { checkAmount, checkCurrency } from '../core/money.js';
import type { PageParams, PagePromise } from '../core/pagination.js';
import { generateReference } from '../core/reference.js';
import { checkCode, checkMetadata, checkUrl, pathParam, requireString } from '../core/validate.js';
import { ValidationError } from '../errors.js';
import type {
  MilestoneInput,
  TrustCoreAgreement,
  TrustCoreAgreementCreated,
  TrustCoreCreateParams,
  TrustCoreDisbursement,
  TrustCoreMilestone,
  TrustCoreMilestoneRelease,
  TrustVaultAgreement,
  TrustVaultAgreementCreated,
  TrustVaultCreateParams,
  TrustVaultRelease,
  TrustVaultReleaseCode,
} from '../types.js';
import { Resource } from './base.js';

/**
 * Customer ids look like `cust_` + 14 lowercase letters or digits. Any other initiator is a sub-wallet,
 * which is debited at creation and is not safe to retry automatically.
 */
const CUSTOMER_ID = /^cust_[a-z0-9]{14}$/;

/** TrustCore: the server could not confirm a wallet credit; the milestone may have been paid. */
const TRUSTCORE_RELEASE_UNCONFIRMED = ['wallet_credit_failed'];
/** TrustVault: the release is being confirmed; funds may have moved. */
const TRUSTVAULT_RELEASE_UNCONFIRMED = ['the_release_is_being_confirmed_contact_support_if_it_doesn_t_reflect_shortly'];

function pinReferenceId(given: unknown): string {
  if (given === undefined || given === null) return generateReference();
  return requireString(given, 'referenceId');
}

function checkMilestones(value: unknown, param: string, reference: string): MilestoneInput[] {
  if (!Array.isArray(value) || value.length === 0) {
    throw new ValidationError({
      message: `${param} must be a non-empty array.`,
      type: 'validation_error',
      code: 'invalid_milestones',
      param,
      reference,
    });
  }
  return value.map((m: unknown, i) => {
    const item = (m ?? {}) as Partial<MilestoneInput>;
    const out: MilestoneInput = { amount: checkAmount(item.amount, `${param}[${i}].amount`, reference) };
    if (item.description !== undefined) out.description = requireString(item.description, `${param}[${i}].description`, reference);
    return out;
  });
}

export class TrustCore extends Resource {
  /**
   * Creates a TrustCore escrow agreement.
   *
   * - Customer initiator (`cust_…`): returns a `paymentUrl`; safe to retry, so the SDK retries with the
   *   pinned `referenceId`.
   * - Sub-wallet initiator: the sub-wallet is debited immediately. A lost response is **not** retried
   *   (a retry could debit twice); you get `outcomeUnknown: true` and should call
   *   `trustCore.retrieve(referenceId)` first.
   */
  create(params: TrustCoreCreateParams): APIPromise<TrustCoreAgreementCreated> {
    let referenceId = '';
    return this.call(
      () => {
        referenceId = pinReferenceId(params?.referenceId);
        const initiator = requireString(params?.initiator, 'initiator', referenceId);
        const body: Record<string, unknown> = {
          referenceId,
          initiator,
          counterparty: requireString(params?.counterparty, 'counterparty', referenceId),
          currency: checkCurrency(params?.currency, referenceId),
          amount: checkAmount(params?.amount, 'amount', referenceId),
          description: requireString(params?.description, 'description', referenceId),
          redirectUrl: checkUrl(params?.redirectUrl, 'redirectUrl', referenceId),
        };
        if (params?.merchantCharge !== undefined && params.merchantCharge !== null) {
          body.merchantCharge = params.merchantCharge === '0' ? '0' : checkAmount(params.merchantCharge, 'merchantCharge', referenceId);
        }
        if (params?.milestone !== undefined && params.milestone !== null) {
          body.milestone = { milestones: checkMilestones(params.milestone.milestones, 'milestone.milestones', referenceId) };
        }
        const metadata = checkMetadata(params?.metadata, referenceId);
        if (metadata !== undefined) body.metadata = metadata;
        return {
          method: 'POST',
          path: '/api/v1/escrow/trustcores',
          body,
          policy: CUSTOMER_ID.test(initiator) ? 'idempotent' : 'unsafe',
          reference: referenceId,
          checkHint: 'trustCore.retrieve(referenceId) and your sub-wallet balance',
        };
      },
      (data) => ({ ...data, referenceId }),
    );
  }

  retrieve(reference: string): APIPromise<TrustCoreAgreement> {
    return this.call(() => ({
      method: 'GET',
      path: `/api/v1/escrow/trustcore/${pathParam(reference, 'reference')}`,
      policy: 'read',
    }));
  }

  /** Lists all your TrustCore agreements. */
  list(params?: PageParams): PagePromise<TrustCoreAgreement> {
    return this.paginate<TrustCoreAgreement>('/api/v1/escrow/trustcores/all', params);
  }

  /** Lists the TrustCore agreements of one customer. */
  listForCustomer(customerId: string, params?: PageParams): PagePromise<TrustCoreAgreement> {
    return this.paginate<TrustCoreAgreement>('/api/v1/escrow/trustcores', params, () => ({
      customerId: requireString(customerId, 'customerId'),
    }));
  }

  /**
   * Pays the escrowed funds out to the counterparty. Never retried automatically: on
   * `outcomeUnknown`, check `payoutStatus` with `trustCore.retrieve(reference)`.
   */
  complete(reference: string): APIPromise<TrustCoreDisbursement> {
    return this.call(() => ({
      method: 'PUT',
      path: `/api/v1/escrow/trustcore/${pathParam(reference, 'reference')}/complete`,
      policy: 'unsafe',
      reference,
      outcomeUnknownOn5xx: true,
      checkHint: 'trustCore.retrieve(reference) (payoutStatus)',
    }));
  }

  /**
   * Refunds the escrowed funds to the initiator. Never retried automatically: on `outcomeUnknown`,
   * check `refundStatus` with `trustCore.retrieve(reference)`.
   */
  refund(reference: string): APIPromise<TrustCoreDisbursement> {
    return this.call(() => ({
      method: 'PUT',
      path: `/api/v1/escrow/trustcore/${pathParam(reference, 'reference')}/refund`,
      policy: 'unsafe',
      reference,
      outcomeUnknownOn5xx: true,
      checkHint: 'trustCore.retrieve(reference) (refundStatus)',
    }));
  }

  listMilestones(reference: string): APIPromise<TrustCoreMilestone[]> {
    return this.call(() => ({
      method: 'GET',
      path: `/api/v1/escrow/trustcore/${pathParam(reference, 'reference')}/milestones`,
      policy: 'read',
    }));
  }

  /**
   * Releases one milestone to the counterparty. Never retried automatically. On `outcomeUnknown`,
   * do not release again until you have confirmed the payment did not land: a `PENDING` milestone
   * does not prove it was not paid.
   */
  releaseMilestone(reference: string, milestoneId: string): APIPromise<TrustCoreMilestoneRelease> {
    return this.call(() => ({
      method: 'PUT',
      path: `/api/v1/escrow/trustcore/${pathParam(reference, 'reference')}/milestones/${pathParam(milestoneId, 'milestoneId')}/release`,
      policy: 'unsafe',
      reference,
      outcomeUnknownCodes: TRUSTCORE_RELEASE_UNCONFIRMED,
      checkHint: "trustCore.listMilestones(reference) and the receiver's account (a PENDING milestone does not prove it was not paid)",
    }));
  }
}

export class TrustVault extends Resource {
  /** Creates a TrustVault agreement. Safe to retry: the same `referenceId` returns the same agreement. */
  create(params: TrustVaultCreateParams): APIPromise<TrustVaultAgreementCreated> {
    let referenceId = '';
    return this.call(
      () => {
        referenceId = pinReferenceId(params?.referenceId);
        const body: Record<string, unknown> = {
          referenceId,
          customerId: requireString(params?.customerId, 'customerId', referenceId),
          currency: checkCurrency(params?.currency, referenceId),
          amount: checkAmount(params?.amount, 'amount', referenceId),
          type: requireString(params?.type, 'type', referenceId),
          feePayer: requireString(params?.feePayer, 'feePayer', referenceId),
          description: requireString(params?.description, 'description', referenceId),
          redirectUrl: checkUrl(params?.redirectUrl, 'redirectUrl', referenceId),
        };
        if (params?.milestone !== undefined && params.milestone !== null) {
          body.milestone = {
            milestoneType: requireString(params.milestone.milestoneType, 'milestone.milestoneType', referenceId),
            milestones: checkMilestones(params.milestone.milestones, 'milestone.milestones', referenceId),
          };
        }
        const metadata = checkMetadata(params?.metadata, referenceId);
        if (metadata !== undefined) body.metadata = metadata;
        return {
          method: 'POST',
          path: '/api/v1/escrow/trustvault/agreement',
          body,
          policy: 'idempotent',
          reference: referenceId,
          checkHint: 'trustVault.retrieve(referenceId)',
        };
      },
      (data) => ({ ...data, referenceId }),
    );
  }

  /** Retrieves an agreement by its `reference` or your `referenceId`. */
  retrieve(reference: string): APIPromise<TrustVaultAgreement> {
    return this.call(() => ({
      method: 'GET',
      path: `/api/v1/escrow/trustvault/agreement/${pathParam(reference, 'reference')}`,
      policy: 'read',
    }));
  }

  list(params?: PageParams): PagePromise<TrustVaultAgreement> {
    return this.paginate<TrustVaultAgreement>('/api/v1/escrow/trustvault/agreements', params);
  }

  /** Sends the customer a code to approve releasing the whole agreement. Never retried automatically. */
  requestReleaseCode(reference: string): APIPromise<TrustVaultReleaseCode> {
    return this.call(() => ({
      method: 'PUT',
      path: `/api/v1/escrow/trustvault/agreement/${pathParam(reference, 'reference')}/release/auth`,
      policy: 'unsafe',
      reference,
      checkHint: 'with the customer whether a code arrived',
    }));
  }

  /** Releases the agreement with the customer's code. Never retried automatically. */
  release(reference: string, code: string): APIPromise<TrustVaultRelease> {
    return this.call(() => ({
      method: 'PUT',
      path: `/api/v1/escrow/trustvault/agreement/${pathParam(reference, 'reference')}/release`,
      body: { code: checkCode(code) },
      policy: 'unsafe',
      reference,
      outcomeUnknownCodes: TRUSTVAULT_RELEASE_UNCONFIRMED,
      checkHint: 'trustVault.retrieve(reference)',
    }));
  }

  /** Sends the customer a code to approve releasing one milestone. Never retried automatically. */
  requestMilestoneReleaseCode(reference: string, milestoneId: string): APIPromise<TrustVaultReleaseCode> {
    return this.call(() => ({
      method: 'PUT',
      path: `/api/v1/escrow/trustvault/agreement/${pathParam(reference, 'reference')}/milestones/${pathParam(milestoneId, 'milestoneId')}/release/auth`,
      policy: 'unsafe',
      reference,
      checkHint: 'with the customer whether a code arrived',
    }));
  }

  /** Releases one milestone with the customer's code. Never retried automatically. */
  releaseMilestone(reference: string, milestoneId: string, code: string): APIPromise<TrustVaultRelease> {
    return this.call(() => ({
      method: 'PUT',
      path: `/api/v1/escrow/trustvault/agreement/${pathParam(reference, 'reference')}/milestones/${pathParam(milestoneId, 'milestoneId')}/release`,
      body: { code: checkCode(code) },
      policy: 'unsafe',
      reference,
      outcomeUnknownCodes: TRUSTVAULT_RELEASE_UNCONFIRMED,
      checkHint: 'trustVault.retrieve(reference)',
    }));
  }
}
