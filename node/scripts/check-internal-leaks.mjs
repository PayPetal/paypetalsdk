// Fails if anything that would be published mentions an internal name, path or note.
// Run before every publish (prepublishOnly), in CI and in the release workflow.
//
// The patterns are deliberately not in this repository. They are read from the PAYPETAL_LEAK_PATTERNS
// environment variable (a CI secret), or from ../internal/leak-patterns.txt in the SDK workspace: one
// regular expression per line (a leading (?i) means case-insensitive), # for comments.
import { readdirSync, readFileSync, statSync, existsSync } from 'node:fs';
import { join } from 'node:path';

const root = new URL('..', import.meta.url).pathname;
const targets = ['dist', 'src', 'examples', 'README.md', 'CHANGELOG.md', 'SECURITY.md', 'package.json'];

function loadPatterns() {
  let text = process.env.PAYPETAL_LEAK_PATTERNS ?? '';
  if (!text.trim()) {
    const file = join(root, '..', 'internal', 'leak-patterns.txt');
    if (!existsSync(file)) {
      console.error('no patterns: set PAYPETAL_LEAK_PATTERNS or provide ../internal/leak-patterns.txt');
      process.exit(2);
    }
    text = readFileSync(file, 'utf8');
  }
  const out = [];
  for (const raw of text.split('\n')) {
    const line = raw.trim();
    if (!line || line.startsWith('#')) continue;
    const ci = line.startsWith('(?i)');
    out.push(new RegExp(ci ? line.slice(4) : line, ci ? 'i' : ''));
  }
  if (!out.length) {
    console.error('no patterns found');
    process.exit(2);
  }
  return out;
}

const patterns = loadPatterns();
const forbiddenName = /(^|\/)\.env[^/]*$/;
const hits = [];
let files = 0;
function walk(p) {
  if (!existsSync(p)) return;
  if (statSync(p).isDirectory()) return readdirSync(p).forEach((e) => walk(join(p, e)));
  files++;
  const rel = p.slice(root.length);
  if (forbiddenName.test(rel)) hits.push(`${rel}: forbidden file`);
  const text = readFileSync(p, 'utf8');
  // Report the pattern number, not the pattern, so CI logs don't reveal it either.
  patterns.forEach((re, i) => {
    if (re.test(text) || re.test(rel)) hits.push(`${rel}: matches internal pattern #${i + 1}`);
  });
}
targets.forEach((t) => walk(join(root, t)));
if (hits.length) {
  console.error('Internal references found in publishable files:\n  ' + hits.join('\n  '));
  process.exit(1);
}
console.log(`no internal references in ${files} publishable files`);
