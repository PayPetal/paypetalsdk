// Optional live tests against the SANDBOX only. Skipped unless both variables are set:
//   PAYPETAL_SANDBOX_APP_ID, PAYPETAL_SANDBOX_SECRET_KEY
// They never touch production: the client is pinned to the sandbox host and the test aborts otherwise.
import { strict as assert } from 'node:assert';
import { test } from 'node:test';
import { NotFoundError, PayPetal } from '../../src/index.js';

const appId = process.env.PAYPETAL_SANDBOX_APP_ID;
const secretKey = process.env.PAYPETAL_SANDBOX_SECRET_KEY;
const skip = !appId || !secretKey ? 'set PAYPETAL_SANDBOX_APP_ID and PAYPETAL_SANDBOX_SECRET_KEY to run live sandbox tests' : false;

function client(): PayPetal {
  const c = new PayPetal({ environment: 'sandbox', appId, secretKey });
  assert.equal(c.baseUrl, 'https://sandbox.paypetalhq.xyz', 'live tests must only run against the sandbox');
  return c;
}

test('sandbox: read-only calls', { skip }, async () => {
  const c = client();
  const banks = await c.banks.list();
  assert.ok(Array.isArray(banks) && banks.length > 0);
  const page = await c.customers.list({ size: 1 });
  assert.ok(Array.isArray(page.data));
  const wallet = await c.payouts.getWallet();
  assert.equal(typeof wallet.balance, 'string', 'money is an exact decimal string');
});

test('sandbox: payment link is idempotent on reference', { skip }, async () => {
  const c = client();
  const reference = `sdk-live-${Date.now()}-${Math.random().toString(16).slice(2, 8)}`;
  const params = { amount: '100.00', description: 'SDK live test', redirectUrl: 'https://example.com/return', reference };
  const a = await c.payments.create(params);
  const b = await c.payments.create(params);
  assert.equal(a.data.transactionId, b.data.transactionId, 'same reference returns the same transaction');
  const txn = await c.transactions.retrieve(reference);
  assert.equal(txn.reference, reference);
});

test('sandbox: unknown resources raise NotFoundError', { skip }, async () => {
  await assert.rejects(client().payouts.retrieve('po_does_not_exist_sdk_test'), NotFoundError);
});
