import type { APIPromise } from '../core/api-promise.js';
import type { PageParams, PagePromise } from '../core/pagination.js';
import { optionalString, pathParam, requireString } from '../core/validate.js';
import { ValidationError } from '../errors.js';
import type { Customer, CustomerCreateParams, CustomerUpdateParams } from '../types.js';
import { Resource } from './base.js';

export class Customers extends Resource {
  /**
   * Creates a customer. Not retried automatically after a timeout or server error: a lost response
   * raises an error with `outcomeUnknown: true`; list or retrieve your customers before trying again.
   */
  create(params: CustomerCreateParams): APIPromise<Customer> {
    return this.call(() => ({
      method: 'POST',
      path: '/api/v1/customer',
      body: {
        fullname: requireString(params?.fullname, 'fullname'),
        email: requireString(params?.email, 'email'),
        phoneNumber: requireString(params?.phoneNumber, 'phoneNumber'),
      },
      policy: 'unsafe',
      checkHint: 'customers.list()',
    }));
  }

  retrieve(customerId: string): APIPromise<Customer> {
    return this.call(() => ({ method: 'GET', path: `/api/v1/customer/${pathParam(customerId, 'customerId')}`, policy: 'read' }));
  }

  /** Changes only the fields you send. */
  update(customerId: string, params: CustomerUpdateParams): APIPromise<Customer> {
    return this.call(() => {
      const body: Record<string, string> = {};
      for (const k of ['fullname', 'email', 'phoneNumber'] as const) {
        const v = optionalString(params?.[k], k);
        if (v !== undefined) body[k] = v;
      }
      if (Object.keys(body).length === 0) {
        throw new ValidationError({ message: 'Send at least one field to update.', type: 'validation_error', code: 'missing_parameter' });
      }
      return {
        method: 'PUT',
        path: `/api/v1/customer/${pathParam(customerId, 'customerId')}`,
        body,
        policy: 'unsafe',
        checkHint: 'customers.retrieve(customerId)',
      };
    });
  }

  /** Deletes a customer. Resolves to PayPetal's confirmation message. */
  delete(customerId: string): APIPromise<string> {
    return this.call(() => ({
      method: 'DELETE',
      path: `/api/v1/customer/${pathParam(customerId, 'customerId')}`,
      policy: 'unsafe',
      checkHint: 'customers.retrieve(customerId)',
    }));
  }

  /** Lists customers. `await` for one page, or `for await` to iterate all of them. */
  list(params?: PageParams): PagePromise<Customer> {
    return this.paginate<Customer>('/api/v1/customer/all', params);
  }
}
