import { strict as assert } from 'node:assert';
import { relative } from 'node:path';
import { test } from 'node:test';
import { FIXTURES_DIR, listFixtures, loadFixture, runApiFixture, runWebhookFixture } from './fixture-runner.js';

const files = listFixtures();

test('fixtures are present', () => {
  assert.ok(files.length > 100, `expected the shared fixtures in ${FIXTURES_DIR}`);
});

for (const file of files) {
  const fx = loadFixture(file);
  test(`fixture ${relative(FIXTURES_DIR, file)}`, async () => {
    const res = fx.kind === 'webhook' ? runWebhookFixture(fx) : await runApiFixture(fx);
    assert.deepEqual(res.failures, [], `${String(fx.name)}\n  ${res.failures.join('\n  ')}`);
  });
}
