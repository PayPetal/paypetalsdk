// Copies the shared fixtures from the monorepo's spec/fixtures into test/fixtures, so this package
// can also live in its own repository. Run with --check in CI to fail when they drift.
import { cpSync, existsSync, readFileSync, readdirSync, rmSync, statSync } from 'node:fs';
import { join, relative } from 'node:path';

const here = new URL('..', import.meta.url).pathname;
const src = join(here, '..', 'spec', 'fixtures');
const dst = join(here, 'test', 'fixtures');
const check = process.argv.includes('--check');

function files(dir) {
  if (!existsSync(dir)) return [];
  return readdirSync(dir).flatMap((e) => {
    const p = join(dir, e);
    return statSync(p).isDirectory() ? files(p) : [p];
  });
}

if (!existsSync(src)) {
  console.log('No ../spec/fixtures (standalone checkout); using test/fixtures as is.');
  process.exit(0);
}
if (check) {
  const a = files(src).map((f) => [relative(src, f), readFileSync(f, 'utf8')]);
  const b = new Map(files(dst).map((f) => [relative(dst, f), readFileSync(f, 'utf8')]));
  const drift = a.filter(([k, v]) => b.get(k) !== v).map(([k]) => k);
  if (drift.length || a.length !== b.size) {
    console.error(`test/fixtures is out of date (${drift.length} changed). Run: node scripts/sync-fixtures.mjs`);
    process.exit(1);
  }
  console.log(`fixtures in sync (${a.length} files)`);
} else {
  rmSync(dst, { recursive: true, force: true });
  cpSync(src, dst, { recursive: true });
  console.log(`synced ${files(dst).length} fixture files`);
}
