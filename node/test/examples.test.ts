// Runs the README examples end-to-end against a mocked fetch (no network), using the built package.
import { strict as assert } from 'node:assert';
import { test } from 'node:test';

type Call = { method: string; path: string; body: unknown; auth: string | null };

function ok(data: unknown): Response {
  return new Response(JSON.stringify({ status: 'success', responseCode: '00', message: 'ok', responseData: data }), {
    status: 200,
    headers: { 'content-type': 'application/json' },
  });
}

function installMockFetch(route: (c: Call) => Response): Call[] {
  const calls: Call[] = [];
  globalThis.fetch = (async (input: string, init: RequestInit) => {
    const url = new URL(input);
    assert.equal(url.origin, 'https://sandbox.paypetalhq.xyz', 'examples must only call the sandbox');
    const headers = new Headers(init.headers);
    const c: Call = { method: String(init.method), path: url.pathname + url.search, body: init.body ? JSON.parse(String(init.body)) : null, auth: headers.get('authorization') };
    calls.push(c);
    if (c.path === '/api/auth/login') return ok({ accessToken: 'tok_example', expireAt: '2099-01-01T00:00:00Z' });
    return route(c);
  }) as typeof fetch;
  return calls;
}

const realFetch = globalThis.fetch;
const silence = () => {
  const orig = { log: console.log, error: console.error };
  console.log = () => {};
  console.error = () => {};
  return () => Object.assign(console, orig);
};

test('examples', async (t) => {
  process.env.PAYPETAL_APP_ID = 'app_test_example';
  process.env.PAYPETAL_SECRET_KEY = 'sk_test_example_secret';
  process.env.PAYPETAL_WEBHOOK_SECRET = 'whsec_test_example_secret';
  t.after(() => {
    globalThis.fetch = realFetch;
    delete process.env.PAYPETAL_APP_ID;
    delete process.env.PAYPETAL_SECRET_KEY;
    delete process.env.PAYPETAL_WEBHOOK_SECRET;
  });

  await t.test('quickstart', async () => {
    const calls = installMockFetch((c) => {
      if (c.path === '/api/v1/pay/initiate') return ok({ paymentUrl: 'https://sandbox.paypetalhq.xyz/pay?pid=x', data: { reference: 'x', amount: 2500 } });
      return ok({ transactionId: 'T1', reference: 'x', status: 'PENDING', amount: 2500 });
    });
    const restore = silence();
    try {
      await import('../examples/quickstart.js');
    } finally {
      restore();
    }
    assert.deepEqual(calls.map((c) => c.path.split('/').slice(0, 4).join('/')), ['/api/auth/login', '/api/v1/pay', '/api/v1/transaction']);
    assert.equal((calls[1]?.body as Record<string, unknown>).amount, '2500.00');
  });

  await t.test('payout with authorization code', async () => {
    process.argv[2] = '123456';
    const calls = installMockFetch((c) => {
      if (c.path === '/api/v1/account/payout-wallet') return ok({ id: 'pw-1', balance: 50000, currency: 'NGN' });
      if (c.path === '/api/v1/account/bank/validate') return ok({ accountName: 'ADA', accountNumber: '0123456789', bankCode: '000013', bankName: 'Test Bank' });
      if (c.path === '/api/v1/payouts') return ok({ id: 'po_1', reference: 'r', status: 'AWAITING_AUTHORIZATION' });
      return ok({ id: 'po_1', status: 'PROCESSING' });
    });
    const restore = silence();
    try {
      await import('../examples/payout.js');
    } finally {
      restore();
    }
    const authorize = calls.find((c) => c.path === '/api/v1/payouts/po_1/authorize');
    assert.deepEqual(authorize?.body, { code: '123456' });
  });

  await t.test('trustvault escrow', async () => {
    process.argv[2] = '654321';
    const calls = installMockFetch((c) => {
      if (c.path === '/api/v1/customer') return ok({ customerId: 'cust_00000000000001' });
      if (c.path === '/api/v1/escrow/trustvault/agreement')
        return ok({ paymentInfo: { paymentUrl: 'https://sandbox.paypetalhq.xyz/pay?pid=k' }, agreement: { reference: 'TV1', status: 'CREATED' } });
      if (c.path.endsWith('/release/auth')) return ok({ message: 'sent', releaseAmount: 20000 });
      return ok({ reference: 'TV1', status: 'COMPLETED', releasedNow: 20000, remainingAmount: 0 });
    });
    const restore = silence();
    try {
      await import('../examples/trustvault.js');
    } finally {
      restore();
    }
    assert.ok(calls.some((c) => c.path === '/api/v1/escrow/trustvault/agreement/TV1/release'));
  });
});
