import type { APIPromise } from '../core/api-promise.js';
import { checkCurrency } from '../core/money.js';
import type { PageParams, PagePromise } from '../core/pagination.js';
import { checkAccountNumber, checkBankCode, pathParam, requireString } from '../core/validate.js';
import type {
  Bank,
  BankAccountResolution,
  PayoutAccount,
  PayoutAccountParams,
  ResolveAccountParams,
  SubWallet,
  SubWalletCreateParams,
} from '../types.js';
import { Resource } from './base.js';

export class Banks extends Resource {
  /** Lists supported banks and their codes. */
  list(): APIPromise<Bank[]> {
    return this.call(() => ({ method: 'GET', path: '/api/v1/account/banks', policy: 'read' }));
  }

  /** Looks up the account name for a bank account. Has no side effects, so it is retried like a read. */
  resolveAccount(params: ResolveAccountParams): APIPromise<BankAccountResolution> {
    return this.call(() => ({
      method: 'POST',
      path: '/api/v1/account/bank/validate',
      body: { accountNumber: checkAccountNumber(params?.accountNumber), bankCode: checkBankCode(params?.bankCode) },
      policy: 'read',
    }));
  }
}

export class SubWallets extends Resource {
  /**
   * Creates a sub-wallet. Not retried automatically after a timeout or server error: on
   * `outcomeUnknown`, call `subWallets.retrieve(reference)` before trying again.
   */
  create(params: SubWalletCreateParams): APIPromise<SubWallet> {
    return this.call(() => {
      const reference = requireString(params?.reference, 'reference');
      return {
        method: 'POST',
        path: '/api/v1/account/subwallet/create',
        body: {
          name: requireString(params?.name, 'name', reference),
          currency: checkCurrency(params?.currency, reference),
          reference,
        },
        policy: 'unsafe',
        reference,
        checkHint: 'subWallets.retrieve(reference)',
      };
    });
  }

  /** Retrieves a sub-wallet by the `reference` you gave it (case-insensitive). */
  retrieve(reference: string): APIPromise<SubWallet> {
    return this.call(() => ({
      method: 'GET',
      path: '/api/v1/account/subwallet',
      query: { recordId: requireString(reference, 'reference') },
      policy: 'read',
    }));
  }

  list(params?: PageParams): PagePromise<SubWallet> {
    return this.paginate<SubWallet>('/api/v1/account/subwallets', params);
  }
}

export class PayoutAccounts extends Resource {
  /** Lists customers' payout bank accounts. */
  list(params?: PageParams): PagePromise<PayoutAccount> {
    return this.paginate<PayoutAccount>('/api/v1/escrow/payout-accounts', params);
  }

  /** Adds a payout bank account for a customer. Not retried automatically. */
  add(customerId: string, params: PayoutAccountParams): APIPromise<PayoutAccount> {
    return this.call(() => ({
      method: 'POST',
      path: `/api/v1/escrow/payout-accounts/${pathParam(customerId, 'customerId')}`,
      body: { accountNumber: checkAccountNumber(params?.accountNumber), bankCode: checkBankCode(params?.bankCode) },
      policy: 'unsafe',
      checkHint: 'payoutAccounts.list()',
    }));
  }

  /** Replaces a customer's payout bank account. Not retried automatically. */
  update(customerId: string, params: PayoutAccountParams): APIPromise<PayoutAccount> {
    return this.call(() => ({
      method: 'PUT',
      path: `/api/v1/escrow/payout-accounts/${pathParam(customerId, 'customerId')}`,
      body: { accountNumber: checkAccountNumber(params?.accountNumber), bankCode: checkBankCode(params?.bankCode) },
      policy: 'unsafe',
      checkHint: 'payoutAccounts.list()',
    }));
  }

  /** Removes a customer's payout bank account. Resolves to PayPetal's confirmation message. */
  remove(customerId: string): APIPromise<string> {
    return this.call(() => ({
      method: 'DELETE',
      path: `/api/v1/escrow/payout-accounts/${pathParam(customerId, 'customerId')}`,
      policy: 'unsafe',
      checkHint: 'payoutAccounts.list()',
    }));
  }
}
