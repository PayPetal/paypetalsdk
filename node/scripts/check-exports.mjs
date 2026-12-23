// Verifies the built package loads through both ESM import and CommonJS require.
import { createRequire } from 'node:module';
import { existsSync } from 'node:fs';

const require = createRequire(import.meta.url);
const esm = await import('paypetal');
const cjs = require('paypetal');
const names = ['PayPetal', 'PayPetalError', 'ValidationError', 'RateLimitError', 'ConnectionError', 'SignatureVerificationError', 'constructEvent', 'verifySignature', 'dedupeKey', 'MemoryTokenStore', 'VERSION'];
for (const [label, mod] of [['esm', esm], ['cjs', cjs]]) {
  for (const n of names) if (!(n in mod)) throw new Error(`${label} build is missing export ${n}`);
  const c = new mod.PayPetal({ environment: 'sandbox', appId: 'a', secretKey: 's' });
  if (typeof c.payouts.create !== 'function') throw new Error(`${label}: client is broken`);
}
if (esm.default !== esm.PayPetal) throw new Error('esm default export should be PayPetal');
for (const f of ['dist/esm/index.d.ts', 'dist/cjs/index.d.ts', 'dist/cjs/package.json']) if (!existsSync(new URL(`../${f}`, import.meta.url))) throw new Error(`missing ${f}`);
console.log(`exports ok (esm + cjs, VERSION ${esm.VERSION})`);
