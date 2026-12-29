import { inspect } from 'node:util';
import { MemoryTokenStore, TokenManager, loginBody, tokenStoreKey } from './core/auth.js';
import type { TokenStore } from './core/auth.js';
import type { Logger } from './core/redact.js';
import { REDACTED } from './core/redact.js';
import { Requester } from './core/requester.js';
import type { FetchLike, Transport } from './core/transport.js';
import { fetchTransport } from './core/transport.js';
import { AuthenticationError, ValidationError } from './errors.js';
import { Banks, PayoutAccounts, SubWallets } from './resources/accounts.js';
import { Customers } from './resources/customers.js';
import { TrustCore, TrustVault } from './resources/escrow.js';
import { Collections, Payments, Transactions } from './resources/payments.js';
import { Payouts } from './resources/payouts.js';
import { VERSION } from './version.js';
import { Webhooks } from './webhooks.js';

export type Environment = 'sandbox' | 'production';

export const BASE_URLS: Readonly<Record<Environment, string>> = Object.freeze({
  sandbox: 'https://sandbox.paypetalhq.xyz',
  production: 'https://connect.paypetal.co',
});

export interface PayPetalOptions {
  /**
   * Required: `'sandbox'` or `'production'`. There is no default, so you never move real money by
   * accident. Falls back to the `PAYPETAL_ENVIRONMENT` environment variable.
   */
  environment?: Environment;
  /** Falls back to `PAYPETAL_APP_ID`. */
  appId?: string;
  /** Falls back to `PAYPETAL_SECRET_KEY`. Server-side only: never ship it to a browser or app. */
  secretKey?: string;
  /** Checks webhook signatures. Not your secret key. Falls back to `PAYPETAL_WEBHOOK_SECRET`. */
  webhookSecret?: string;
  /** Override the API host (for tests or mocks). Must be https, except localhost. */
  baseUrl?: string;
  /** Per-attempt timeout in milliseconds. Default 30 000. */
  timeout?: number;
  /** Automatic retries for safe failures. Default 2. Set 0 to disable. */
  maxRetries?: number;
  /** Longest `Retry-After` (seconds) the SDK will wait on a 429 before raising. Default 60. */
  maxRetryAfter?: number;
  /** Custom `fetch` (for instrumentation or tests). Defaults to the global `fetch`. */
  fetch?: FetchLike;
  /** An undici `Dispatcher`, e.g. `new ProxyAgent(url)`, for proxies. */
  dispatcher?: unknown;
  /** Where access tokens are cached. Default: in memory, per process. */
  tokenStore?: TokenStore;
  /** Receives redacted request events. Never receives credentials, tokens or codes. */
  logger?: Logger;
  /** Appended to the User-Agent header. */
  userAgentSuffix?: string;
  /** @internal Replace the HTTP transport (tests). */
  transport?: Transport;
  /** @internal Clock and timing hooks (tests). */
  clock?: { now?: () => number; sleep?: (ms: number) => Promise<void>; random?: () => number };
}

const LOCAL_HOSTS = new Set(['localhost', '127.0.0.1', '[::1]']);

function fromEnv(name: string): string | undefined {
  const v = typeof process !== 'undefined' ? process.env?.[name] : undefined;
  return v && v.trim() !== '' ? v.trim() : undefined;
}

function configError(message: string, param: string): ValidationError {
  return new ValidationError({ message, type: 'validation_error', code: 'invalid_configuration', param });
}

/** The PayPetal API client. Create one per appId and reuse it: it caches the access token. */
export class PayPetal {
  readonly environment: Environment;
  readonly baseUrl: string;

  readonly customers: Customers;
  readonly payments: Payments;
  readonly collections: Collections;
  readonly transactions: Transactions;
  readonly banks: Banks;
  readonly subWallets: SubWallets;
  readonly payouts: Payouts;
  readonly payoutAccounts: PayoutAccounts;
  readonly trustCore: TrustCore;
  readonly trustVault: TrustVault;
  readonly webhooks: Webhooks;

  // Kept in a closure-like private field so it never shows up in logs, JSON or inspection.
  readonly #credentials: { appId: string | null; secretKey: string | null; webhookSecret: string | null };

  constructor(options: PayPetalOptions = {}) {
    const env = options.environment ?? (fromEnv('PAYPETAL_ENVIRONMENT') as Environment | undefined);
    if (env !== 'sandbox' && env !== 'production') {
      throw configError(
        "environment is required: pass environment: 'sandbox' or 'production' (or set PAYPETAL_ENVIRONMENT).",
        'environment',
      );
    }
    this.environment = env;

    let baseUrl = options.baseUrl ?? BASE_URLS[env];
    let parsed: URL;
    try {
      parsed = new URL(baseUrl);
    } catch {
      throw configError('baseUrl must be an absolute URL.', 'baseUrl');
    }
    if (parsed.protocol !== 'https:' && !(parsed.protocol === 'http:' && LOCAL_HOSTS.has(parsed.hostname))) {
      throw configError('baseUrl must use https (http is allowed only for localhost).', 'baseUrl');
    }
    if (parsed.username || parsed.password || parsed.search || parsed.hash) {
      throw configError('baseUrl must not contain credentials, a query string or a fragment.', 'baseUrl');
    }
    baseUrl = baseUrl.replace(/\/+$/, '');
    this.baseUrl = baseUrl;

    const appId = options.appId ?? fromEnv('PAYPETAL_APP_ID') ?? null;
    const secretKey = options.secretKey ?? fromEnv('PAYPETAL_SECRET_KEY') ?? null;
    const webhookSecret = options.webhookSecret ?? fromEnv('PAYPETAL_WEBHOOK_SECRET') ?? null;
    this.#credentials = { appId, secretKey, webhookSecret };

    const timeout = options.timeout ?? 30_000;
    if (!Number.isFinite(timeout) || timeout <= 0) throw configError('timeout must be a positive number of milliseconds.', 'timeout');
    const maxRetries = options.maxRetries ?? 2;
    if (!Number.isInteger(maxRetries) || maxRetries < 0 || maxRetries > 10) throw configError('maxRetries must be an integer from 0 to 10.', 'maxRetries');
    const maxRetryAfter = options.maxRetryAfter ?? 60;

    const fetchImpl = options.fetch ?? (globalThis.fetch as unknown as FetchLike | undefined);
    const transport = options.transport ?? (fetchImpl ? fetchTransport(fetchImpl, options.dispatcher) : undefined);
    if (!transport) throw configError('No fetch implementation found. Use Node.js 22 or later, or pass options.fetch.', 'fetch');

    const now = options.clock?.now ?? Date.now;
    const sleep = options.clock?.sleep ?? ((ms: number) => new Promise<void>((r) => setTimeout(r, ms)));
    const random = options.clock?.random ?? Math.random;
    const userAgent = `paypetal-node/${VERSION} node/${process.versions.node}${options.userAgentSuffix ? ` ${options.userAgentSuffix}` : ''}`;
    const secrets = () => {
      const c = this.#credentials;
      const out: Array<string | null> = [c.secretKey, c.webhookSecret, c.appId && c.secretKey ? Buffer.from(`${c.secretKey}:${c.appId}`).toString('base64') : null];
      return out;
    };

    const common = {
      baseUrl,
      transport,
      timeoutMs: timeout,
      maxRetries,
      maxRetryAfterSeconds: maxRetryAfter,
      userAgent,
      logger: options.logger,
      sleep,
      random,
      secrets,
    };

    const loginRequester = new Requester({ ...common, tokens: null });
    const store = options.tokenStore ?? new MemoryTokenStore();
    const tokens = new TokenManager(store, tokenStoreKey(env, baseUrl, appId ?? ''), now, async () => {
      const { appId: id, secretKey: key } = this.#credentials;
      if (!id || !key) {
        throw new AuthenticationError({
          message: 'Missing credentials: pass appId and secretKey, or set PAYPETAL_APP_ID and PAYPETAL_SECRET_KEY.',
          code: 'missing_credentials',
        });
      }
      const res = await loginRequester.request<{ accessToken?: unknown; expireAt?: unknown }>({
        method: 'POST',
        path: '/api/auth/login',
        body: JSON.parse(loginBody(id, key)) as unknown,
        policy: 'read',
        noAuth: true,
      });
      const accessToken = res.data?.accessToken;
      if (typeof accessToken !== 'string' || accessToken === '') {
        throw new AuthenticationError({ message: 'Login succeeded but no access token was returned.', code: 'invalid_login_response', httpStatus: res.response.status });
      }
      return { accessToken, expireAt: res.data?.expireAt };
    });

    const requester = new Requester({ ...common, tokens });
    this.customers = new Customers(requester);
    this.payments = new Payments(requester);
    this.collections = new Collections(requester);
    this.transactions = new Transactions(requester);
    this.banks = new Banks(requester);
    this.subWallets = new SubWallets(requester);
    this.payouts = new Payouts(requester);
    this.payoutAccounts = new PayoutAccounts(requester);
    this.trustCore = new TrustCore(requester);
    this.trustVault = new TrustVault(requester);
    this.webhooks = new Webhooks(() => this.#credentials.webhookSecret);
  }

  /** The appId in use (not secret). */
  get appId(): string | null {
    return this.#credentials.appId;
  }

  toJSON(): Record<string, unknown> {
    return { environment: this.environment, baseUrl: this.baseUrl, appId: this.appId, secretKey: REDACTED, webhookSecret: REDACTED };
  }

  toString(): string {
    return `PayPetal(${this.environment}, appId=${this.appId ?? 'unset'})`;
  }

  [inspect.custom](): string {
    return this.toString();
  }
}
