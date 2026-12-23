// Marks the CommonJS build so Node loads dist/cjs/*.js as CommonJS inside a "type": "module" package.
import { writeFileSync } from 'node:fs';
writeFileSync(new URL('../dist/cjs/package.json', import.meta.url), JSON.stringify({ type: 'commonjs' }) + '\n');
