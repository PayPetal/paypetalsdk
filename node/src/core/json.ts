/**
 * Lossless JSON decoding for money.
 *
 * Every JSON number is returned as its exact source text (a string), except fields that the API
 * defines as integers (page counters and sequence numbers), which become JS numbers. No amount ever
 * passes through binary floating point.
 */

/** Response fields that the API documents as integers. */
export const INTEGER_KEYS: ReadonlySet<string> = new Set([
  'totalElements',
  'totalPages',
  'pageNumber',
  'pageSize',
  'sequence',
  'milestoneSequence',
]);

const INTEGER_LITERAL = /^-?\d{1,15}$/;

function convertNumber(key: string, source: string): string | number {
  if (INTEGER_KEYS.has(key) && INTEGER_LITERAL.test(source)) return Number(source);
  return source;
}

type ReviverContext = { source?: string };

let nativeSourceSupport: boolean | undefined;

/** Whether `JSON.parse` passes the number's source text to the reviver (Node 22+ normally). */
export function hasNativeSourceAccess(): boolean {
  if (nativeSourceSupport === undefined) {
    try {
      let seen: string | undefined;
      JSON.parse('{"a":1.10}', function (this: unknown, k: string, v: unknown, ctx?: ReviverContext) {
        if (k === 'a') seen = ctx?.source;
        return v;
      } as (this: unknown, k: string, v: unknown) => unknown);
      nativeSourceSupport = seen === '1.10';
    } catch {
      nativeSourceSupport = false;
    }
  }
  return nativeSourceSupport;
}

/** Parses JSON text, keeping numbers exact. Throws `SyntaxError` on invalid JSON. */
export function parseJson(text: string, opts: { forceFallback?: boolean } = {}): unknown {
  if (!opts.forceFallback && hasNativeSourceAccess()) {
    return JSON.parse(text, function (this: unknown, key: string, value: unknown, ctx?: ReviverContext) {
      if (typeof value === 'number' && ctx && typeof ctx.source === 'string') {
        return convertNumber(key, ctx.source);
      }
      return value;
    } as (this: unknown, k: string, v: unknown) => unknown);
  }
  return new LosslessParser(text).parseDocument();
}

/** Small strict JSON parser used only when the runtime lacks reviver source access. */
class LosslessParser {
  private i = 0;
  constructor(private readonly s: string) {}

  parseDocument(): unknown {
    this.ws();
    const v = this.value('');
    this.ws();
    if (this.i !== this.s.length) this.fail('Unexpected trailing data');
    return v;
  }

  private fail(msg: string): never {
    throw new SyntaxError(`${msg} in JSON at position ${this.i}`);
  }

  private ws(): void {
    while (this.i < this.s.length) {
      const c = this.s.charCodeAt(this.i);
      if (c === 0x20 || c === 0x0a || c === 0x0d || c === 0x09) this.i++;
      else break;
    }
  }

  private value(key: string): unknown {
    const c = this.s[this.i];
    if (c === '{') return this.object();
    if (c === '[') return this.array();
    if (c === '"') return this.string();
    if (c === 't') return this.literal('true', true);
    if (c === 'f') return this.literal('false', false);
    if (c === 'n') return this.literal('null', null);
    if (c === '-' || (c !== undefined && c >= '0' && c <= '9')) return this.number(key);
    return this.fail('Unexpected token');
  }

  private literal<T>(word: string, v: T): T {
    if (this.s.startsWith(word, this.i)) {
      this.i += word.length;
      return v;
    }
    return this.fail('Unexpected token');
  }

  private number(key: string): string | number {
    const m = /^-?(0|[1-9]\d*)(\.\d+)?([eE][+-]?\d+)?/.exec(this.s.slice(this.i));
    if (!m) return this.fail('Invalid number');
    this.i += m[0].length;
    return convertNumber(key, m[0]);
  }

  private string(): string {
    this.i++; // opening quote
    let out = '';
    let start = this.i;
    for (;;) {
      if (this.i >= this.s.length) this.fail('Unterminated string');
      const c = this.s.charCodeAt(this.i);
      if (c === 0x22) {
        out += this.s.slice(start, this.i);
        this.i++;
        return out;
      }
      if (c < 0x20) this.fail('Bad control character in string literal');
      if (c === 0x5c) {
        out += this.s.slice(start, this.i);
        const e = this.s[this.i + 1];
        this.i += 2;
        switch (e) {
          case '"': out += '"'; break;
          case '\\': out += '\\'; break;
          case '/': out += '/'; break;
          case 'b': out += '\b'; break;
          case 'f': out += '\f'; break;
          case 'n': out += '\n'; break;
          case 'r': out += '\r'; break;
          case 't': out += '\t'; break;
          case 'u': {
            const hex = this.s.slice(this.i, this.i + 4);
            if (!/^[0-9a-fA-F]{4}$/.test(hex)) this.fail('Bad Unicode escape');
            out += String.fromCharCode(parseInt(hex, 16));
            this.i += 4;
            break;
          }
          default:
            this.fail('Bad escaped character');
        }
        start = this.i;
      } else {
        this.i++;
      }
    }
  }

  private array(): unknown[] {
    this.i++;
    const out: unknown[] = [];
    this.ws();
    if (this.s[this.i] === ']') {
      this.i++;
      return out;
    }
    for (;;) {
      this.ws();
      out.push(this.value(String(out.length)));
      this.ws();
      const c = this.s[this.i++];
      if (c === ']') return out;
      if (c !== ',') this.fail('Expected , or ]');
    }
  }

  private object(): Record<string, unknown> {
    this.i++;
    const out: Record<string, unknown> = {};
    this.ws();
    if (this.s[this.i] === '}') {
      this.i++;
      return out;
    }
    for (;;) {
      this.ws();
      if (this.s[this.i] !== '"') this.fail('Expected property name');
      const k = this.string();
      this.ws();
      if (this.s[this.i++] !== ':') this.fail('Expected :');
      this.ws();
      const v = this.value(k);
      if (k === '__proto__') {
        Object.defineProperty(out, k, { value: v, enumerable: true, configurable: true, writable: true });
      } else {
        out[k] = v;
      }
      this.ws();
      const c = this.s[this.i++];
      if (c === '}') return out;
      if (c !== ',') this.fail('Expected , or }');
    }
  }
}

/**
 * Normalises `metadata` that the API sends as a JSON-encoded string into an object.
 * Leaves any other value untouched. Applied recursively to every `metadata` key.
 */
export function normalizeMetadata(value: unknown): unknown {
  if (Array.isArray(value)) {
    for (let i = 0; i < value.length; i++) value[i] = normalizeMetadata(value[i]);
    return value;
  }
  if (value !== null && typeof value === 'object') {
    const obj = value as Record<string, unknown>;
    for (const k of Object.keys(obj)) {
      if (k === 'metadata' && typeof obj[k] === 'string') {
        const s = (obj[k] as string).trim();
        if (s.startsWith('{')) {
          try {
            const parsed = parseJson(s);
            if (parsed !== null && typeof parsed === 'object' && !Array.isArray(parsed)) {
              obj[k] = parsed;
              continue;
            }
          } catch {
            // keep the original string
          }
        }
      } else {
        obj[k] = normalizeMetadata(obj[k]);
      }
    }
  }
  return value;
}
