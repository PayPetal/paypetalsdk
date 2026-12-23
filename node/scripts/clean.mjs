import { rmSync } from 'node:fs';
for (const d of ['dist', '.test-build']) rmSync(new URL(`../${d}`, import.meta.url), { recursive: true, force: true });
