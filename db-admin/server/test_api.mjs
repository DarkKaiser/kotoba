import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { createAdminServer } from './app.mjs';

const rootDir = path.resolve(import.meta.dirname, '../..');
const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'kotoba-admin-test-'));
const tmpDbPath = path.join(tmpDir, 'master_source.db');
fs.copyFileSync(path.join(rootDir, 'data/master_source.db'), tmpDbPath);

const { server, close } = createAdminServer({ rootDir, dbPath: tmpDbPath });

await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
const { port } = server.address();
const base = `http://127.0.0.1:${port}`;

async function req(urlPath, opts = {}) {
  const res = await fetch(`${base}${urlPath}`, {
    headers: { 'Content-Type': 'application/json', ...(opts.headers || {}) },
    ...opts,
  });
  const text = await res.text();
  let json = null;
  try { json = JSON.parse(text); } catch {}
  return { status: res.status, json, text };
}

try {
  // 1. Static HTML
  const html = await req('/');
  assert.equal(html.status, 200);
  assert.ok(html.text.includes('Kotoba Admin'));

  // 2. Meta
  const meta = await req('/api/meta');
  assert.equal(meta.status, 200);
  assert.equal(meta.json.counts.activeWords, 3596);
  assert.equal(meta.json.counts.hanja, 2443);

  // 3. Words search & filter
  const list = await req('/api/words?jlpt=N5&q=会う');
  assert.equal(list.status, 200);
  assert.ok(list.json.total >= 1);

  // 4. Create word + example
  const created = await req('/api/words', {
    method: 'POST',
    body: JSON.stringify({
      expression: '試運転',
      reading: 'しうんてん',
      meaning: '시운전',
      jlpt_level: 'N2',
      pos_codes: 'NOUN',
      examples: [{ sentence_ruby: '{新|あたら}しい{機械|きかい}を{試運転|しうんてん}する。', translation: '새 기계를 시운전하다.' }],
    }),
  });
  assert.equal(created.status, 201);
  const newId = created.json.master_id;
  assert.ok(newId.startsWith('N2_'));
  assert.equal(created.json.examples.length, 1);
  assert.equal(created.json.hanja.length, 3);

  // 5. Reject broken ruby syntax
  const badEx = await req(`/api/words/${newId}/examples`, {
    method: 'POST',
    body: JSON.stringify({ sentence_ruby: '{壊れた', translation: '깨진 예문' }),
  });
  assert.equal(badEx.status, 400);

  // 6. Add valid example & update word
  const goodEx = await req(`/api/words/${newId}/examples`, {
    method: 'POST',
    body: JSON.stringify({ sentence_ruby: '{試運転|しうんてん}が{無事|ぶじ}に{終|お}わった。', translation: '시운전이 무사히 끝났다.' }),
  });
  assert.equal(goodEx.status, 201);

  const upd = await req(`/api/words/${newId}`, {
    method: 'PUT',
    body: JSON.stringify({ meaning: '시운전, 테스트 가동' }),
  });
  assert.equal(upd.status, 200);
  assert.equal(upd.json.meaning, '시운전, 테스트 가동');

  // 7. Soft delete then hard delete
  const softDel = await req(`/api/words/${newId}`, { method: 'DELETE' });
  assert.equal(softDel.status, 200);
  assert.equal(softDel.json.hard, false);

  const hardDel = await req(`/api/words/${newId}?hard=1`, { method: 'DELETE' });
  assert.equal(hardDel.status, 200);
  assert.equal(hardDel.json.hard, true);

  // 8. Hanja lookup & CRUD
  const lookup = await req('/api/hanja/lookup?text=' + encodeURIComponent('日本語'));
  assert.equal(lookup.status, 200);
  assert.equal(lookup.json.items.length, 3);
  assert.ok(lookup.json.items.every(i => i.found));

  // 9. Audit summary
  const audit = await req('/api/audit/summary');
  assert.equal(audit.status, 200);
  assert.equal(audit.json.ok, true);
  assert.equal(audit.json.missingKanjiCount, 0);

  // 10. CSV export
  const csv = await req('/api/export/csv');
  assert.equal(csv.status, 200);
  assert.ok(csv.text.includes('master_id,expression,reading'));

  console.log('ALL 10 db-admin API tests passed!');
} finally {
  await close();
  fs.rmSync(tmpDir, { recursive: true, force: true });
}
