import { strict as assert } from 'node:assert';
import { createServer } from 'node:http';
import type { AddressInfo } from 'node:net';
import { describe, test } from 'node:test';
import { createHmac } from 'node:crypto';
import { inspect } from 'node:util';
import {
  AuthenticationError,
  ConnectionError,
  MemoryTokenStore,
  PayPetal,
  ValidationError,
} from '../src/index.js';
import type { TokenStore } from '../src/index.js';
import { hasNativeSourceAccess, parseJson } from '../src/core/json.js';
import { classifyFetchError } from '../src/core/transport.js';
import type { TransportRequest, TransportResponse } from '../src/core/transport.js';
import { tokenStoreKey } from '../src/core/auth.js';
import { parseRetryAfter } from '../src/core/requester.js';

const APP = 'app_test_unit';
const SECRET = 'sk_test_unit_secret_value';

function okBody(data: unknown): string {
  return JSON.stringify({ status: 'success', responseCode: '00', message: 'ok', responseData: data });
}

describe('lossless JSON', () => {
  const samples = [
    '{"amount":12345678901234567.89,"fee":0.10,"n":-0,"e":1E2,"x":-1.5e-3}',
    '{"totalPages":3,"pageNumber":1,"sequence":2,"content":[{"amount":1}]}',
    '{"s":"a\\"b\\\\c\\/d\\b\\f\\n\\r\\t\\u00e9\\ud83d\\ude00","arr":[1,[2,{"k":null}],true,false]}',
    '  {"__proto__":{"polluted":1},"a":[]}  ',
    '[]',
    '"just a string"',
  ];
  test('native reviver source access is available on this runtime', () => {
    assert.equal(hasNativeSourceAccess(), true);
  });
  for (const s of samples) {
    test(`fallback parser matches native: ${s.slice(0, 30)}`, () => {
      assert.deepEqual(parseJson(s, { forceFallback: true }), parseJson(s));
    });
  }
  test('numbers become exact strings, integer keys stay numbers', () => {
    const v = parseJson(samples[0] as string) as Record<string, unknown>;
    assert.equal(v.amount, '12345678901234567.89');
    assert.equal(v.fee, '0.10');
    const p = parseJson(samples[1] as string) as Record<string, unknown>;
    assert.equal(p.totalPages, 3);
    assert.equal(p.sequence, 2);
  });
  test('fallback does not pollute prototypes', () => {
    const v = parseJson(samples[3] as string, { forceFallback: true }) as Record<string, unknown>;
    assert.equal(({} as Record<string, unknown>).polluted, undefined);
    assert.ok(Object.prototype.hasOwnProperty.call(v, '__proto__'));
  });
  for (const bad of ['{', '{"a":}', '[1,]', '{"a":1}x', '01', '"\u0001"', '{"a":tru}']) {
    test(`fallback rejects invalid JSON ${JSON.stringify(bad)}`, () => {
      assert.throws(() => parseJson(bad, { forceFallback: true }), SyntaxError);
    });
  }
});

describe('transport classification', () => {
  const err = (code: string) => Object.assign(new TypeError('fetch failed'), { cause: Object.assign(new Error('x'), { code }) });
  test('connection refused / DNS / TLS are not_sent', () => {
    for (const c of ['ECONNREFUSED', 'ENOTFOUND', 'EAI_AGAIN', 'UND_ERR_CONNECT_TIMEOUT', 'CERT_HAS_EXPIRED', 'ERR_TLS_CERT_ALTNAME_INVALID']) {
      assert.equal(classifyFetchError(err(c)), 'not_sent', c);
    }
  });
  test('resets and unknown failures may have been sent', () => {
    assert.equal(classifyFetchError(err('ECONNRESET')), 'reset');
    assert.equal(classifyFetchError(err('UND_ERR_SOCKET')), 'reset');
    assert.equal(classifyFetchError(new Error('weird')), 'reset');
  });
  test('timeouts', () => {
    assert.equal(classifyFetchError(Object.assign(new Error('t'), { name: 'TimeoutError' })), 'timeout');
    assert.equal(classifyFetchError(err('UND_ERR_HEADERS_TIMEOUT')), 'timeout');
  });
  test('Retry-After parsing', () => {
    assert.equal(parseRetryAfter('7'), 7);
    assert.equal(parseRetryAfter(undefined), null);
    assert.equal(parseRetryAfter('soon'), null);
    assert.equal(parseRetryAfter('Wed, 21 Oct 2015 07:28:10 GMT', Date.parse('Wed, 21 Oct 2015 07:28:00 GMT')), 10);
  });
});

describe('client configuration', () => {
  test('token store key never contains the secret and separates environments', () => {
    const a = tokenStoreKey('sandbox', 'https://sandbox.paypetalhq.xyz', APP);
    const b = tokenStoreKey('production', 'https://connect.paypetal.co', APP);
    assert.notEqual(a, b);
    assert.ok(!a.includes(SECRET));
    assert.match(a, /^paypetal:token:v1:sandbox:[0-9a-f]{12}:app_test_unit$/);
  });
  test('reads credentials from the environment', () => {
    process.env.PAYPETAL_APP_ID = APP;
    process.env.PAYPETAL_SECRET_KEY = SECRET;
    process.env.PAYPETAL_ENVIRONMENT = 'sandbox';
    try {
      const c = new PayPetal();
      assert.equal(c.appId, APP);
      assert.equal(c.environment, 'sandbox');
      assert.ok(!inspect(c, { showHidden: true, depth: 10 }).includes(SECRET));
      assert.ok(!JSON.stringify(c).includes(SECRET));
    } finally {
      delete process.env.PAYPETAL_APP_ID;
      delete process.env.PAYPETAL_SECRET_KEY;
      delete process.env.PAYPETAL_ENVIRONMENT;
    }
  });
  test('webhooks are checked with the webhook secret, never the secret key', () => {
    const body = '{"event":"payment.completed","reference":"r1"}';
    const sign = (key: string) => createHmac('sha256', key).update(body).digest('hex');
    const WEBHOOK = 'whsec_test_unit_value';
    const c = new PayPetal({ environment: 'sandbox', appId: APP, secretKey: SECRET, webhookSecret: WEBHOOK });
    assert.equal(c.webhooks.constructEvent(body, sign(WEBHOOK)).type, 'payment.completed');
    assert.equal(c.webhooks.verifySignature(body, sign(SECRET)), false);
    for (const form of [inspect(c, { showHidden: true, depth: 10 }), JSON.stringify(c)]) assert.ok(!form.includes(WEBHOOK));
    const without = new PayPetal({ environment: 'sandbox', appId: APP, secretKey: SECRET });
    assert.throws(() => without.webhooks.constructEvent(body, sign(SECRET)), { code: 'missing_secret' });
  });
  test('rejects invalid options', () => {
    assert.throws(() => new PayPetal({ environment: 'sandbox', timeout: 0 }), ValidationError);
    assert.throws(() => new PayPetal({ environment: 'sandbox', maxRetries: -1 }), ValidationError);
    assert.throws(() => new PayPetal({ environment: 'sandbox', baseUrl: 'https://user:pw@example.com' }), ValidationError);
    assert.doesNotThrow(() => new PayPetal({ environment: 'sandbox', baseUrl: 'http://127.0.0.1:1234/' }));
  });
  test('local validation rejects without a network call and never throws synchronously', async () => {
    let calls = 0;
    const c = new PayPetal({ environment: 'sandbox', appId: APP, secretKey: SECRET, transport: async () => (calls++, { status: 500, headers: {}, body: '' }) });
    const p = c.payouts.create({ sourceId: 'pw-1', amount: 10 as unknown as string, bankCode: '000013', accountNumber: '0123456789' });
    await assert.rejects(p, ValidationError);
    assert.equal(calls, 0);
  });
});

/** A scripted transport for scenarios the shared fixtures can't express. */
function scripted(handler: (req: TransportRequest, n: number) => Promise<TransportResponse> | TransportResponse) {
  let n = 0;
  const log: TransportRequest[] = [];
  return {
    log,
    transport: async (req: TransportRequest) => {
      log.push(req);
      return handler(req, n++);
    },
  };
}

describe('auth edge cases', () => {
  test('concurrent 401s cause a single re-login', async () => {
    let logins = 0;
    let revoked = false;
    let rejected = 0;
    const s = scripted(async (req) => {
      if (req.url.endsWith('/api/auth/login')) {
        logins++;
        await new Promise((r) => setTimeout(r, 5));
        return { status: 200, headers: {}, body: okBody({ accessToken: `tok${logins}`, expireAt: '2099-01-01T00:00:00Z' }) };
      }
      if (revoked && req.headers.authorization === 'Bearer tok1') {
        rejected++;
        return { status: 401, headers: {}, body: JSON.stringify({ status: 'error', responseData: { type: 'authentication_error', code: 'token_expired' } }) };
      }
      return { status: 200, headers: {}, body: okBody([]) };
    });
    const c = new PayPetal({ environment: 'sandbox', appId: APP, secretKey: SECRET, transport: s.transport });
    await c.banks.list();
    assert.equal(logins, 1);
    revoked = true;
    await Promise.all([c.banks.list(), c.banks.list(), c.banks.list()]);
    assert.equal(rejected, 3, 'all three in-flight calls saw the 401');
    assert.equal(logins, 2, 'but only one re-login happened');
  });

  test('a shared token store lets two clients reuse one login', async () => {
    let logins = 0;
    const store: TokenStore = new MemoryTokenStore();
    const s = scripted((req) => {
      if (req.url.endsWith('/api/auth/login')) {
        logins++;
        return { status: 200, headers: {}, body: okBody({ accessToken: 'tokshared', expireAt: '2099-01-01T00:00:00Z' }) };
      }
      return { status: 200, headers: {}, body: okBody([]) };
    });
    const a = new PayPetal({ environment: 'sandbox', appId: APP, secretKey: SECRET, transport: s.transport, tokenStore: store });
    const b = new PayPetal({ environment: 'sandbox', appId: APP, secretKey: SECRET, transport: s.transport, tokenStore: store });
    await a.banks.list();
    await b.banks.list();
    assert.equal(logins, 1);
  });

  test('a failed login is not cached', async () => {
    let n = 0;
    const s = scripted((req) => {
      if (req.url.endsWith('/api/auth/login')) {
        n++;
        if (n === 1) return { status: 400, headers: {}, body: JSON.stringify({ status: 'error', responseData: { type: 'validation_error', code: 'invalid_credentials', message: 'Invalid Credentials' } }) };
        return { status: 200, headers: {}, body: okBody({ accessToken: 'tok', expireAt: '2099-01-01T00:00:00Z' }) };
      }
      return { status: 200, headers: {}, body: okBody([]) };
    });
    const c = new PayPetal({ environment: 'sandbox', appId: APP, secretKey: SECRET, transport: s.transport });
    await assert.rejects(c.banks.list(), AuthenticationError);
    await c.banks.list();
    assert.equal(n, 2);
  });
});

describe('real fetch against a local server', () => {
  async function withServer(
    handler: Parameters<typeof createServer>[1],
    fn: (base: string) => Promise<void>,
  ): Promise<void> {
    const server = createServer(handler);
    await new Promise<void>((r) => server.listen(0, '127.0.0.1', r));
    const { port } = server.address() as AddressInfo;
    try {
      await fn(`http://127.0.0.1:${port}`);
    } finally {
      server.closeAllConnections();
      await new Promise<void>((r) => server.close(() => r()));
    }
  }

  test('login, call and money decoding over HTTP', async () => {
    const seen: Array<{ url?: string; auth?: string; body: string }> = [];
    await withServer(
      (req, res) => {
        let body = '';
        req.on('data', (c: Buffer) => (body += c.toString()));
        req.on('end', () => {
          seen.push({ url: req.url, auth: req.headers.authorization, body });
          res.setHeader('content-type', 'application/json');
          if (req.url === '/api/auth/login') return res.end(okBody({ accessToken: 'tok_http', expireAt: '2099-01-01T00:00:00.000+00:00' }));
          res.setHeader('x-request-id', 'req_1');
          res.end('{"status":"success","responseCode":"00","message":"ok","responseData":{"id":"pw","balance":99999999999999999.99,"currency":"NGN"}}');
        });
      },
      async (base) => {
        const c = new PayPetal({ environment: 'sandbox', appId: APP, secretKey: SECRET, baseUrl: base });
        const { data, response } = await c.payouts.getWallet().withResponse();
        assert.equal(data.balance, '99999999999999999.99');
        assert.equal(response.status, 200);
        assert.equal(response.headers['x-request-id'], 'req_1');
        assert.equal(seen[0]?.auth, undefined, 'login carries no Authorization header');
        assert.deepEqual(JSON.parse(seen[0]?.body ?? '{}'), { base64Hashed: Buffer.from(`${SECRET}:${APP}`).toString('base64') });
        assert.equal(seen[1]?.auth, 'Bearer tok_http');
      },
    );
  });

  test('a response slower than the timeout is a timeout (outcome unknown for unsafe calls)', async () => {
    await withServer(
      (req, res) => {
        if (req.url === '/api/auth/login') return void res.end(okBody({ accessToken: 't', expireAt: '2099-01-01T00:00:00Z' }));
        setTimeout(() => res.end(okBody({})), 500);
      },
      async (base) => {
        const c = new PayPetal({ environment: 'sandbox', appId: APP, secretKey: SECRET, baseUrl: base, timeout: 100 });
        const err = await c.payouts.authorize('po_1', '123456').then(
          () => assert.fail('should time out'),
          (e: unknown) => e,
        );
        assert.ok(err instanceof ConnectionError);
        assert.equal(err.outcomeUnknown, true);
        assert.equal(err.code, 'timeout');
        assert.ok(!inspect(err, { depth: 8 }).includes('123456'), 'the authorization code never appears in errors');
      },
    );
  });

  test('connection refused is retried as not sent, then raised without outcomeUnknown', async () => {
    const server = createServer();
    await new Promise<void>((r) => server.listen(0, '127.0.0.1', r));
    const { port } = server.address() as AddressInfo;
    await new Promise<void>((r) => server.close(() => r()));
    const sleeps: number[] = [];
    const c = new PayPetal({
      environment: 'sandbox',
      appId: APP,
      secretKey: SECRET,
      baseUrl: `http://127.0.0.1:${port}`,
      clock: { sleep: async (ms) => void sleeps.push(ms) },
    });
    const err = await c.payouts.authorize('po_1', '123456').then(
      () => assert.fail('should fail'),
      (e: unknown) => e,
    );
    assert.ok(err instanceof ConnectionError);
    assert.equal(err.outcomeUnknown, false);
    assert.equal(sleeps.length, 2, 'login was retried twice');
  });

  test('redirects are refused rather than followed', async () => {
    await withServer(
      (_req, res) => {
        res.statusCode = 302;
        res.setHeader('location', 'https://attacker.example/');
        res.end();
      },
      async (base) => {
        const c = new PayPetal({ environment: 'sandbox', appId: APP, secretKey: SECRET, baseUrl: base, maxRetries: 0 });
        await assert.rejects(c.banks.list(), (e: unknown) => e instanceof AuthenticationError || e instanceof ConnectionError);
      },
    );
  });
});
