import { createHash } from 'node:crypto';

/** A cached access token. */
export interface StoredToken {
  accessToken: string;
  /** Epoch milliseconds after which the token must not be used. */
  expiresAtMs: number;
}

/**
 * Where access tokens are cached. The default is in-memory (per process). Use a shared store (for
 * example LyteCache) when many processes share one appId, so they do not each log in.
 * Keys never contain your secret key.
 */
export interface TokenStore {
  get(key: string): Promise<StoredToken | null> | StoredToken | null;
  set(key: string, token: StoredToken, ttlSeconds: number): Promise<void> | void;
  delete(key: string): Promise<void> | void;
}

export class MemoryTokenStore implements TokenStore {
  private readonly map = new Map<string, StoredToken>();
  get(key: string): StoredToken | null {
    return this.map.get(key) ?? null;
  }
  set(key: string, token: StoredToken): void {
    this.map.set(key, token);
  }
  delete(key: string): void {
    this.map.delete(key);
  }
}

/** `paypetal:token:v1:{environment}:{hash12(baseUrl)}:{appId}`. */
export function tokenStoreKey(environment: string, baseUrl: string, appId: string): string {
  const h = createHash('sha256').update(baseUrl).digest('hex').slice(0, 12);
  return `paypetal:token:v1:${environment}:${h}:${appId}`;
}

/** `base64("secretKey:appId")`, standard alphabet, padded, no line breaks. */
export function loginBody(appId: string, secretKey: string): string {
  return JSON.stringify({ base64Hashed: Buffer.from(`${secretKey}:${appId}`, 'utf8').toString('base64') });
}

/** Renew this long before `expireAt`. */
export const RENEW_BEFORE_MS = 60 * 60 * 1000;
/** Tokens never live longer than this, whatever `expireAt` says. */
export const MAX_TOKEN_LIFETIME_MS = 7 * 24 * 60 * 60 * 1000;

/** Parses `expireAt` (`2027-01-01T10:00:00.000+00:00` or `...Z`). Returns NaN when unreadable. */
export function parseExpireAt(value: unknown): number {
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}/.test(value)) return NaN;
  return Date.parse(value);
}

/**
 * Single-flight token cache. All concurrent callers share one login.
 */
export class TokenManager {
  private inflight: Promise<StoredToken> | null = null;
  private memo: StoredToken | null = null;

  constructor(
    private readonly store: TokenStore,
    private readonly key: string,
    private readonly now: () => number,
    private readonly login: () => Promise<{ accessToken: string; expireAt: unknown }>,
  ) {}

  private usable(t: StoredToken | null): t is StoredToken {
    return !!t && typeof t.accessToken === 'string' && t.accessToken.length > 0 && this.now() < t.expiresAtMs - RENEW_BEFORE_MS;
  }

  /** Returns a usable token, logging in (once, shared) if needed. */
  async getToken(): Promise<StoredToken> {
    if (this.usable(this.memo)) return this.memo;
    if (this.inflight) return this.inflight;
    this.inflight = (async () => {
      try {
        const cached = await this.store.get(this.key);
        if (this.usable(cached)) {
          this.memo = cached;
          return cached;
        }
        const started = this.now();
        const res = await this.login();
        const parsed = parseExpireAt(res.expireAt);
        const cap = started + MAX_TOKEN_LIFETIME_MS;
        // An unreadable expireAt is treated as short-lived: usable for this call, renewed on the next.
        const expiresAtMs = Number.isFinite(parsed) ? Math.min(parsed, cap) : started + RENEW_BEFORE_MS + 60_000;
        const token: StoredToken = { accessToken: res.accessToken, expiresAtMs };
        const ttl = Math.floor((expiresAtMs - RENEW_BEFORE_MS - this.now()) / 1000);
        if (ttl > 0) await this.store.set(this.key, token, ttl);
        this.memo = token;
        return token;
      } finally {
        this.inflight = null;
      }
    })();
    return this.inflight;
  }

  /**
   * Discards `failed` after a 401, unless a newer token already replaced it (so concurrent 401s
   * cause one login, not several).
   */
  async invalidate(failed: StoredToken): Promise<void> {
    if (this.memo && this.memo.accessToken !== failed.accessToken) return;
    this.memo = null;
    const cached = await this.store.get(this.key);
    if (!cached || cached.accessToken === failed.accessToken) await this.store.delete(this.key);
  }
}
