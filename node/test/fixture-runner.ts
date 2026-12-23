/**
 * Runs the shared fixtures (test/fixtures, synced from the monorepo's spec/fixtures) against this SDK.
 * See test/fixtures/README.md for the format.
 */
import { readFileSync, readdirSync, statSync } from 'node:fs';
import { join } from 'node:path';
import { inspect } from 'node:util';
import { PayPetal, constructEvent, dedupeKey, verifySignature } from '../src/index.js';
import type { PayPetalOptions } from '../src/index.js';
import { TransportFailure } from '../src/core/transport.js';
import type { TransportRequest, TransportResponse } from '../src/core/transport.js';
import type { LogEvent } from '../src/core/redact.js';
import { Page } from '../src/core/pagination.js';

type Json = null | boolean | number | string | Json[] | { [k: string]: Json };
type Obj = Record<string, Json>;

export const FIXTURES_DIR = join(process.cwd(), 'test', 'fixtures');

export function listFixtures(dir = FIXTURES_DIR): string[] {
  const out: string[] = [];
  for (const entry of readdirSync(dir).sort()) {
    const p = join(dir, entry);
    if (statSync(p).isDirectory()) out.push(...listFixtures(p));
    else if (entry.endsWith('.json')) out.push(p);
  }
  return out;
}

export function loadFixture(path: string): Obj {
  return JSON.parse(readFileSync(path, 'utf8')) as Obj;
}

// ------------------------------------------------------------------ matching

/** Canonical decimal form: [sign, digits without leading/trailing zeros, exponent]. */
function canonicalDecimal(s: string): string | null {
  const m = /^(-?)(\d+)(?:\.(\d+))?(?:[eE]([+-]?\d+))?$/.exec(s.trim());
  if (!m) return null;
  const sign = m[1] ?? '';
  let digits = (m[2] ?? '') + (m[3] ?? '');
  let exp = Number(m[4] ?? '0') - (m[3] ?? '').length;
  digits = digits.replace(/^0+/, '');
  if (digits === '') return '0';
  while (digits.endsWith('0')) {
    digits = digits.slice(0, -1);
    exp++;
  }
  return `${sign}${digits}e${exp}`;
}

class Ctx {
  captures = new Map<string, unknown>();
  failures: string[] = [];
  fail(msg: string): void {
    this.failures.push(msg);
  }
}

const REF_RE = /^pp_sdk_[0-9a-f]{32}$/;

function match(expected: Json | undefined, actual: unknown, path: string, ctx: Ctx, exact = false): void {
  if (typeof expected === 'string' && expected.startsWith('$')) {
    if (expected === '$any') {
      if (actual === undefined) ctx.fail(`${path}: expected a value, got undefined`);
      return;
    }
    if (expected === '$absent') {
      if (actual !== undefined && actual !== null) ctx.fail(`${path}: expected absent, got ${JSON.stringify(actual)}`);
      return;
    }
    if (expected === '$ref') {
      if (typeof actual !== 'string' || !REF_RE.test(actual)) ctx.fail(`${path}: expected generated reference, got ${JSON.stringify(actual)}`);
      return;
    }
    if (expected.startsWith('$capture:')) {
      if (actual === undefined) ctx.fail(`${path}: nothing to capture`);
      ctx.captures.set(expected.slice(9), actual);
      return;
    }
    if (expected.startsWith('$same:')) {
      const want = ctx.captures.get(expected.slice(6));
      if (want === undefined) ctx.fail(`${path}: capture ${expected} was never recorded`);
      else if (want !== actual) ctx.fail(`${path}: expected ${JSON.stringify(want)} (${expected}), got ${JSON.stringify(actual)}`);
      return;
    }
  }
  if (expected !== null && typeof expected === 'object' && !Array.isArray(expected) && '$decimal' in expected) {
    const want = canonicalDecimal(String(expected.$decimal));
    if (typeof actual === 'number') {
      ctx.fail(`${path}: money must not be a JS number (got ${actual})`);
      return;
    }
    const got = typeof actual === 'string' ? canonicalDecimal(actual) : null;
    if (got === null || got !== want) ctx.fail(`${path}: expected decimal ${String(expected.$decimal)}, got ${JSON.stringify(actual)}`);
    return;
  }
  if (Array.isArray(expected)) {
    if (!Array.isArray(actual)) {
      ctx.fail(`${path}: expected array, got ${JSON.stringify(actual)}`);
      return;
    }
    if (actual.length !== expected.length) {
      ctx.fail(`${path}: expected ${expected.length} items, got ${actual.length}`);
      return;
    }
    expected.forEach((e, i) => match(e, actual[i], `${path}[${i}]`, ctx, exact));
    return;
  }
  if (expected !== null && typeof expected === 'object') {
    if (actual === null || typeof actual !== 'object') {
      ctx.fail(`${path}: expected object, got ${JSON.stringify(actual)}`);
      return;
    }
    const a = actual as Record<string, unknown>;
    for (const [k, v] of Object.entries(expected)) {
      if (v === '$absent') {
        if (a[k] !== undefined && a[k] !== null) ctx.fail(`${path}.${k}: expected absent`);
        continue;
      }
      if (!(k in a)) {
        ctx.fail(`${path}.${k}: missing`);
        continue;
      }
      match(v, a[k], `${path}.${k}`, ctx, exact);
    }
    if (exact) {
      for (const k of Object.keys(a)) if (!(k in expected)) ctx.fail(`${path}.${k}: unexpected key`);
    }
    return;
  }
  if (expected !== actual) ctx.fail(`${path}: expected ${JSON.stringify(expected)}, got ${JSON.stringify(actual)}`);
}

// ------------------------------------------------------------------ mock transport

interface Exchange {
  request: Obj;
  response: Obj;
  used?: boolean;
}

class MockServer {
  exchanges: Exchange[] = [];
  urls: string[] = [];
  tokens = new Set<string>();
  barrier: Promise<void> = Promise.resolve();

  constructor(
    private readonly ctx: Ctx,
    private readonly baseUrl: string,
  ) {}

  load(exchanges: Json[] | undefined): void {
    this.exchanges = ((exchanges ?? []) as unknown as Exchange[]).map((e) => ({ ...e, used: false }));
    this.urls = [];
    for (const e of this.exchanges) {
      const body = e.response?.body as Obj | undefined;
      const data = body?.responseData as Obj | undefined;
      if (data && typeof data.accessToken === 'string') this.tokens.add(data.accessToken);
    }
  }

  transport = async (req: TransportRequest): Promise<TransportResponse> => {
    this.urls.push(req.url);
    if (!req.url.startsWith(this.baseUrl + '/')) this.ctx.fail(`request to unexpected host: ${req.url}`);
    const url = new URL(req.url);
    const path = url.pathname;
    const ex = this.exchanges.find((e) => !e.used && e.request.method === req.method && e.request.path === path);
    if (!ex) {
      this.ctx.fail(`unexpected request ${req.method} ${path}${url.search}`);
      throw new TransportFailure('not_sent', 'no exchange');
    }
    ex.used = true;
    const r = ex.request;
    const label = `${req.method} ${path}`;
    if (r.query !== undefined) {
      const got: Record<string, string> = {};
      url.searchParams.forEach((v, k) => (got[k] = v));
      match(r.query, got, `${label} query`, this.ctx, true);
    }
    const headers: Record<string, string> = {};
    for (const [k, v] of Object.entries(req.headers)) headers[k.toLowerCase()] = v;
    if (r.headers) {
      for (const [k, v] of Object.entries(r.headers as Obj)) match(v, headers[k.toLowerCase()], `${label} header ${k}`, this.ctx);
    }
    for (const h of (r.headersAbsent as string[] | undefined) ?? []) {
      if (headers[h.toLowerCase()] !== undefined) this.ctx.fail(`${label}: header ${h} must be absent`);
    }
    if (r.body !== undefined || r.bodyContains !== undefined) {
      let body: unknown;
      try {
        body = req.body === undefined ? undefined : JSON.parse(req.body);
      } catch {
        this.ctx.fail(`${label}: body is not JSON`);
      }
      if (r.body !== undefined) match(r.body, body, `${label} body`, this.ctx, true);
      if (r.bodyContains !== undefined) match(r.bodyContains, body, `${label} body`, this.ctx);
    }
    const resp = ex.response;
    if (resp.awaitConcurrent) await this.barrier;
    if (typeof resp.network === 'string') throw new TransportFailure(resp.network as 'timeout' | 'reset' | 'not_sent', `mock ${resp.network}`);
    const rh: Record<string, string> = {};
    for (const [k, v] of Object.entries((resp.headers as Obj | undefined) ?? {})) rh[k.toLowerCase()] = String(v);
    const text = typeof resp.rawBody === 'string' ? resp.rawBody : JSON.stringify(resp.body ?? null);
    return { status: Number(resp.status), headers: rh, body: text };
  };

  assertAllUsed(where: string): void {
    for (const e of this.exchanges) {
      if (!e.used) this.ctx.fail(`${where}: expected request ${String(e.request.method)} ${String(e.request.path)} was not made`);
    }
  }
}

// ------------------------------------------------------------------ runner

const BASE: Record<string, string> = { sandbox: 'https://sandbox.paypetalhq.xyz', production: 'https://connect.paypetal.co' };

function invoke(client: PayPetal, call: string, args: Json[]): unknown {
  const [res, method] = call.split('.') as [string, string];
  const resource = (client as unknown as Record<string, Record<string, (...a: unknown[]) => unknown>>)[res];
  if (!resource || typeof resource[method] !== 'function') throw new Error(`fixture calls unknown method ${call}`);
  return resource[method](...args);
}

function pageView(p: Page<unknown>): Record<string, unknown> {
  return { data: p.data, page: p.page, size: p.size, totalPages: p.totalPages, totalElements: p.totalElements, hasNextPage: p.hasNextPage() };
}

async function runCall(client: PayPetal, s: Obj): Promise<{ result?: unknown; response?: unknown; error?: unknown }> {
  try {
    const promise = invoke(client, s.call as string, (s.args as Json[]) ?? []);
    if (s.iterate) {
      const items: unknown[] = [];
      for await (const item of promise as AsyncIterable<unknown>) items.push(item);
      return { result: items };
    }
    if (s.withResponse) {
      const r = await (promise as { withResponse(): Promise<{ data: unknown; response: unknown }> }).withResponse();
      return { result: r.data, response: r.response };
    }
    const result = await (promise as Promise<unknown>);
    return { result: result instanceof Page ? pageView(result) : result };
  } catch (error) {
    return { error };
  }
}

function checkOutcome(out: { result?: unknown; response?: unknown; error?: unknown }, expect: Obj, where: string, ctx: Ctx): void {
  if (expect.error !== undefined) {
    if (out.error === undefined) {
      ctx.fail(`${where}: expected ${JSON.stringify(expect.error)}, but the call succeeded with ${JSON.stringify(out.result)}`);
      return;
    }
    const e = out.error as Record<string, unknown> & Error;
    const want = { ...(expect.error as Obj) };
    const cls = want.class;
    delete want.class;
    if (cls !== undefined && e.name !== cls) ctx.fail(`${where}: expected ${String(cls)}, got ${e.name}: ${e.message}`);
    const notContains = (want.messageNotContains as string[] | undefined) ?? [];
    delete want.messageNotContains;
    for (const s of notContains) if (String(e.message).includes(s) || inspect(e, { depth: 6 }).includes(s)) ctx.fail(`${where}: error exposes ${s.slice(0, 6)}…`);
    match(want, e, `${where} error`, ctx);
    return;
  }
  if (out.error !== undefined) {
    const e = out.error as Error;
    ctx.fail(`${where}: unexpected ${e.name}: ${e.message}`);
    return;
  }
  if (expect.result !== undefined) match(expect.result, out.result, `${where} result`, ctx);
  if (expect.response !== undefined) match(expect.response, out.response, `${where} response`, ctx);
}

function checkSleeps(sleeps: number[], expect: Obj, where: string, ctx: Ctx): void {
  if (expect.sleepsMs !== undefined) {
    const want = expect.sleepsMs as number[];
    if (JSON.stringify(want) !== JSON.stringify(sleeps)) ctx.fail(`${where}: expected sleeps ${JSON.stringify(want)}, got ${JSON.stringify(sleeps)}`);
  }
  if (expect.sleepsCount !== undefined && sleeps.length !== expect.sleepsCount) {
    ctx.fail(`${where}: expected ${String(expect.sleepsCount)} sleeps, got ${sleeps.length}`);
  }
  const max = (expect.maxSleepMs as number | undefined) ?? 60_000;
  for (const ms of sleeps) if (ms < 0 || ms > max) ctx.fail(`${where}: sleep ${ms}ms outside [0, ${max}]`);
}

export interface FixtureResult {
  failures: string[];
}

export async function runApiFixture(fx: Obj): Promise<FixtureResult> {
  const ctx = new Ctx();
  const config = (fx.config ?? {}) as Obj;
  for (const k of Object.keys(process.env)) if (k.startsWith('PAYPETAL_')) delete process.env[k];

  const env = config.environment as string | undefined;
  const baseUrl = (config.baseUrl as string | undefined) ?? BASE[env ?? ''] ?? 'https://invalid.example';
  let clock = Date.parse((config.now as string | undefined) ?? '2027-01-01T00:00:00Z');
  let sleeps: number[] = [];
  const logs: LogEvent[] = [];
  const server = new MockServer(ctx, baseUrl);

  const options: PayPetalOptions = {
    environment: env as PayPetalOptions['environment'],
    transport: server.transport,
    clock: {
      now: () => clock,
      sleep: async (ms: number) => {
        sleeps.push(ms);
        clock += ms;
      },
      random: () => 0.5,
    },
    logger: (e) => logs.push(e),
  };
  if (config.appId !== undefined) options.appId = config.appId as string;
  if (config.secretKey !== undefined) options.secretKey = config.secretKey as string;
  if (config.baseUrl !== undefined) options.baseUrl = config.baseUrl as string;
  if (config.maxRetries !== undefined) options.maxRetries = config.maxRetries as number;
  if (config.maxRetryAfter !== undefined) options.maxRetryAfter = config.maxRetryAfter as number;
  if (config.timeoutMs !== undefined) options.timeout = config.timeoutMs as number;

  const secrets: string[] = [];
  if (typeof config.secretKey === 'string') {
    secrets.push(config.secretKey);
    if (typeof config.appId === 'string') secrets.push(Buffer.from(`${config.secretKey}:${config.appId}`).toString('base64'));
  }
  const errors: unknown[] = [];

  let client: PayPetal | null = null;
  const steps = (fx.steps as Obj[]) ?? [];
  for (let i = 0; i < steps.length; i++) {
    const s = steps[i] as Obj;
    const where = `step ${i + 1}`;
    if (s.construct) {
      try {
        new PayPetal(options);
        ctx.fail(`${where}: construction should have failed`);
      } catch (error) {
        errors.push(error);
        checkOutcome({ error }, s.expect as Obj, where, ctx);
      }
      continue;
    }
    if (!client) {
      try {
        client = new PayPetal(options);
      } catch (error) {
        ctx.fail(`${where}: construction failed: ${(error as Error).message}`);
        break;
      }
    }
    if (s.advanceSeconds !== undefined && s.call === undefined && s.concurrent === undefined) {
      clock += (s.advanceSeconds as number) * 1000;
      continue;
    }
    if (s.inspectClient) {
      const forms = [String(client), JSON.stringify(client), inspect(client, { depth: 10, showHidden: true })];
      for (const bad of (s.expect as Obj).notContains as string[]) for (const f of forms) if (f.includes(bad)) ctx.fail(`${where}: client form exposes a secret`);
      continue;
    }
    server.load(s.exchanges as Json[]);
    sleeps = [];
    const expect = (s.expect ?? {}) as Obj;
    if (s.concurrent) {
      let release!: () => void;
      server.barrier = new Promise<void>((r) => (release = r));
      const calls = (s.concurrent as Obj[]).map((c) => runCall(client!, c));
      setImmediate(() => release());
      const outs = await Promise.all(calls);
      outs.forEach((o, j) => {
        if (o.error) errors.push(o.error);
        checkOutcome(o, ((s.concurrent as Obj[])[j] as Obj).expect as Obj, `${where}.${j + 1}`, ctx);
      });
    } else {
      for (const a of (s.args as Json[]) ?? []) collectCodes(a, secrets, s.call as string);
      const out = await runCall(client, s);
      if (out.error) errors.push(out.error);
      checkOutcome(out, expect, where, ctx);
      checkSleeps(sleeps, expect, where, ctx);
      if (expect.captured) match(expect.captured as Obj, Object.fromEntries(ctx.captures), `${where} captured`, ctx);
      if (typeof expect.baseUrl === 'string') {
        for (const u of server.urls) if (!u.startsWith(`${expect.baseUrl}/`)) ctx.fail(`${where}: request went to ${u}`);
      }
    }
    server.assertAllUsed(where);
  }

  // No secret may leak into logs, errors or the client's string forms.
  const leakSources: string[] = [JSON.stringify(logs)];
  for (const e of errors) leakSources.push(String(e), JSON.stringify(e), inspect(e, { depth: 8 }));
  if (client) leakSources.push(String(client), JSON.stringify(client), inspect(client, { depth: 10, showHidden: true }));
  for (const t of server.tokens) secrets.push(t);
  for (const secret of secrets) {
    for (const src of leakSources) if (src.includes(secret)) ctx.fail(`secret leak: ${secret.slice(0, 6)}… found in logs/errors/client`);
  }
  return { failures: ctx.failures };
}

function collectCodes(arg: Json, out: string[], call: string): void {
  if (!/authorize|release/i.test(call)) return;
  if (typeof arg === 'string' && /^\d{6}$/.test(arg)) out.push(arg);
}

export function runWebhookFixture(fx: Obj): FixtureResult {
  const ctx = new Ctx();
  for (const c of (fx.cases as Obj[]) ?? []) {
    const where = String(c.name);
    const raw = Buffer.from(c.rawBody as string, 'utf8');
    const options = (c.options ?? {}) as Obj;
    const expect = c.expect as Obj;
    const opts: { toleranceSeconds?: number; now?: () => number } = {};
    if (options.toleranceSeconds !== undefined) opts.toleranceSeconds = options.toleranceSeconds as number;
    if (options.now !== undefined) {
      const now = Date.parse(options.now as string);
      opts.now = () => now;
    }
    if (expect.verifySignature !== undefined) {
      const v = verifySignature(raw, c.signature as string | null, c.secrets as string[]);
      if (v !== expect.verifySignature) ctx.fail(`${where}: verifySignature returned ${v}`);
    }
    try {
      const ev = constructEvent(raw, c.signature as string | null, c.secrets as string[], opts);
      if (expect.error) {
        ctx.fail(`${where}: expected ${JSON.stringify(expect.error)}, got event ${ev.type}`);
        continue;
      }
      if (expect.type !== undefined && ev.type !== expect.type) ctx.fail(`${where}: type ${ev.type}`);
      if (expect.eventName !== undefined && (ev.type !== 'unknown' || ev.eventName !== expect.eventName)) ctx.fail(`${where}: eventName`);
      if (expect.dedupeKey !== undefined && dedupeKey(ev) !== expect.dedupeKey) ctx.fail(`${where}: dedupeKey ${dedupeKey(ev)}`);
      if (expect.data !== undefined) match(expect.data as Obj, ev.data, `${where} data`, ctx);
    } catch (error) {
      if (!expect.error) {
        ctx.fail(`${where}: unexpected ${(error as Error).name}: ${(error as Error).message}`);
        continue;
      }
      const want = { ...(expect.error as Obj) };
      if (want.class !== undefined && (error as Error).name !== want.class) ctx.fail(`${where}: expected ${String(want.class)}, got ${(error as Error).name}`);
      delete want.class;
      match(want, error, `${where} error`, ctx);
      for (const s of (c.secrets as string[]) ?? []) if (inspect(error, { depth: 6 }).includes(s)) ctx.fail(`${where}: error exposes the secret`);
    }
  }
  return { failures: ctx.failures };
}
