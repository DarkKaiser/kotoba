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
  assert.equal(meta.json.counts.activeWords, 4284);
  assert.equal(meta.json.counts.hanja, 2450);
  assert.equal(typeof meta.json.counts.activeExamples, 'number');
  assert.equal(typeof meta.json.lastUpdatedAt, 'number');
  assert.equal(typeof meta.json.hasUnbuiltChanges, 'boolean');
  assert.ok(meta.json.recentChanges && typeof meta.json.recentChanges.totalCount === 'number');
  assert.ok(Array.isArray(meta.json.recentChanges.items));
  assert.ok(meta.json.auditSummary && typeof meta.json.auditSummary.errorCount === 'number');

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

  // 11. Duplicate check API
  const dup = await req('/api/words/check-duplicate?expression=' + encodeURIComponent('会う') + '&reading=' + encodeURIComponent('あう'));
  assert.equal(dup.status, 200);
  assert.ok(dup.json.duplicates.length >= 1);

  // 12. Bulk update API
  const bulkWord = await req('/api/words', {
    method: 'POST',
    body: JSON.stringify({
      expression: '一括テスト',
      reading: 'いっかつてすと',
      meaning: '일괄 테스트',
      jlpt_level: 'N3',
      pos_codes: 'NOUN',
    }),
  });
  assert.equal(bulkWord.status, 201);
  const bulkId = bulkWord.json.master_id;

  const bulkRes = await req('/api/words/bulk', {
    method: 'POST',
    body: JSON.stringify({ masterIds: [bulkId, 'NON_EXISTENT_9999'], action: 'set_jlpt', jlptLevel: 'N1' }),
  });
  assert.equal(bulkRes.status, 200);
  assert.equal(bulkRes.json.updated, 1);
  assert.equal(bulkRes.json.failed.length, 1);

  const bulkDeact = await req('/api/words/bulk', {
    method: 'POST',
    body: JSON.stringify({ masterIds: [bulkId], action: 'deactivate' }),
  });
  assert.equal(bulkDeact.status, 200);
  assert.equal(bulkDeact.json.updated, 1);

  await req(`/api/words/${bulkId}?hard=1`, { method: 'DELETE' });

  // 13. Import JSON dryRun & skipped report
  const dryRes = await req('/api/import/json', {
    method: 'POST',
    body: JSON.stringify({
      dryRun: true,
      items: [
        { expression: '', reading: 'ぬけ', meaning: '누락 테스트' },
        {
          master_id: 'IMPORT_TEST_0001',
          expression: '検証語',
          reading: 'けんしょうご',
          meaning: '검증 단어',
          jlpt_level: 'N2',
          examples: [{ sentence_ruby: '{壊れた', translation: '오류 예문' }],
        },
      ],
    }),
  });
  assert.equal(dryRes.status, 200);
  assert.equal(dryRes.json.dryRun, true);
  assert.equal(dryRes.json.inserted, 1);
  assert.equal(dryRes.json.skippedWords.length, 1);
  assert.equal(dryRes.json.skippedExamples.length, 1);

  // dryRun did not persist
  const notCreated = await req('/api/words/IMPORT_TEST_0001');
  assert.equal(notCreated.status, 404);

  // 14. Hanja sort order (N5 before NONE)
  const hanjaList = await req('/api/hanja?pageSize=10');
  assert.equal(hanjaList.status, 200);
  assert.equal(hanjaList.json.items[0].jlpt_level, 'N5');

  // 15. Hanja usage reverse lookup
  const usage = await req('/api/hanja/' + encodeURIComponent('日') + '/usage');
  assert.equal(usage.status, 200);
  assert.equal(usage.json.character, '日');
  assert.ok(usage.json.count > 0);
  assert.ok(Array.isArray(usage.json.samples) && usage.json.samples.length > 0);

  // 16. Hanja update skips unchanged PUT & touches last_modified_at on real change
  const beforeMeta = await req('/api/meta');
  const firstHanja = hanjaList.json.items[0];
  await new Promise(r => setTimeout(r, 15));
  const unchangedHanjaPut = await req('/api/hanja/' + encodeURIComponent(firstHanja.character), {
    method: 'PUT',
    body: JSON.stringify({ korean_meaning: firstHanja.korean_meaning }),
  });
  assert.equal(unchangedHanjaPut.status, 200);
  assert.equal(unchangedHanjaPut.json.unchanged, true);
  const afterUnchangedMeta = await req('/api/meta');
  assert.equal(afterUnchangedMeta.json.lastUpdatedAt, beforeMeta.json.lastUpdatedAt);

  await new Promise(r => setTimeout(r, 15));
  const updHanja = await req('/api/hanja/' + encodeURIComponent(firstHanja.character), {
    method: 'PUT',
    body: JSON.stringify({ korean_meaning: `${firstHanja.korean_meaning} (검증)` }),
  });
  assert.equal(updHanja.status, 200);
  assert.equal(updHanja.json.unchanged, false);
  const afterMeta = await req('/api/meta');
  assert.ok(afterMeta.json.lastUpdatedAt > beforeMeta.json.lastUpdatedAt);
  assert.equal(afterMeta.json.hasUnbuiltChanges, true);

  // 원복
  await req('/api/hanja/' + encodeURIComponent(firstHanja.character), {
    method: 'PUT',
    body: JSON.stringify({ korean_meaning: firstHanja.korean_meaning }),
  });

  // 17. Hanja GET single & POST duplicate returns 409 (no silent overwrite)
  const oneHanja = await req('/api/hanja/' + encodeURIComponent(firstHanja.character));
  assert.equal(oneHanja.status, 200);
  assert.equal(oneHanja.json.character, firstHanja.character);

  const dupHanja = await req('/api/hanja', {
    method: 'POST',
    body: JSON.stringify({ character: firstHanja.character, korean_meaning: '덮어쓰기 시도' }),
  });
  assert.equal(dupHanja.status, 409);
  assert.ok(dupHanja.json.existing);

  // 18. Pagination clamping when page > totalPages
  const clampedWords = await req('/api/words?jlpt=N5&page=9999&pageSize=50');
  assert.equal(clampedWords.status, 200);
  assert.equal(clampedWords.json.page, clampedWords.json.totalPages);
  assert.ok(clampedWords.json.items.length > 0);

  const clampedHanja = await req('/api/hanja?jlpt=N5&page=9999&pageSize=50');
  assert.equal(clampedHanja.status, 200);
  assert.equal(clampedHanja.json.page, clampedHanja.json.totalPages);
  assert.ok(clampedHanja.json.items.length > 0);

  // 19. Sort direction toggle & jlpt/example_count sort
  const sortJlptDesc = await req('/api/words?sort=jlpt&dir=desc&pageSize=10');
  assert.equal(sortJlptDesc.status, 200);
  assert.equal(sortJlptDesc.json.dir, 'desc');

  const sortExDesc = await req('/api/words?sort=example_count&dir=desc&pageSize=10');
  assert.equal(sortExDesc.status, 200);
  assert.ok(sortExDesc.json.items[0].example_count >= sortExDesc.json.items[sortExDesc.json.items.length - 1].example_count);

  // 20. Bulk set_pos
  const posWord = await req('/api/words', {
    method: 'POST',
    body: JSON.stringify({
      expression: '品詞テスト',
      reading: 'ひんしてすと',
      meaning: '품사 테스트',
      jlpt_level: 'N4',
      pos_codes: 'NOUN',
    }),
  });
  const posId = posWord.json.master_id;
  const bulkPosRes = await req('/api/words/bulk', {
    method: 'POST',
    body: JSON.stringify({ masterIds: [posId], action: 'set_pos', posCodes: 'VERB' }),
  });
  assert.equal(bulkPosRes.status, 200);
  assert.equal(bulkPosRes.json.updated, 1);
  const posUpdated = await req(`/api/words/${posId}`);
  assert.equal(posUpdated.json.pos_codes, 'VERB');

  // 21. Filtered export JSON/CSV
  const filteredJson = await req(`/api/export/json?ids=${encodeURIComponent(posId)}`);
  assert.equal(filteredJson.status, 200);
  assert.equal(filteredJson.json.length, 1);
  assert.equal(filteredJson.json[0].master_id, posId);

  const filteredCsv = await req(`/api/export/csv?ids=${encodeURIComponent(posId)}`);
  assert.equal(filteredCsv.status, 200);
  assert.ok(filteredCsv.text.includes(posId));

  await req(`/api/words/${posId}?hard=1`, { method: 'DELETE' });

  // 22. Audit summary includes missingKanjiList array
  assert.ok(Array.isArray(audit.json.missingKanjiList));

  // 23. POST /api/words respects is_active: 0
  const inactiveCreated = await req('/api/words', {
    method: 'POST',
    body: JSON.stringify({
      expression: '非活性テスト',
      reading: 'ひかっせいてすと',
      meaning: '비활성 테스트',
      jlpt_level: 'N3',
      pos_codes: 'NOUN',
      is_active: 0,
    }),
  });
  assert.equal(inactiveCreated.status, 201);
  assert.equal(inactiveCreated.json.is_active, 0);
  await req(`/api/words/${inactiveCreated.json.master_id}?hard=1`, { method: 'DELETE' });

  // 24. Import JSON validates pos_codes and reports warnings for invalid jlpt_level / duplicate pair
  const importCheck = await req('/api/import/json', {
    method: 'POST',
    body: JSON.stringify({
      dryRun: true,
      items: [
        {
          master_id: 'IMPORT_BAD_POS',
          expression: '誤品詞',
          reading: 'ごひんし',
          meaning: '오류 품사',
          jlpt_level: 'N3',
          pos_codes: 'INVALID_POS',
        },
        {
          master_id: 'IMPORT_WARN_TEST',
          expression: '会う',
          reading: 'あう',
          meaning: '만나다 (중복 테스트)',
          jlpt_level: 'N9',
          pos_codes: 'VERB',
        },
      ],
    }),
  });
  assert.equal(importCheck.status, 200);
  assert.equal(importCheck.json.skippedWords.length, 1);
  assert.ok(importCheck.json.skippedWords[0].reason.includes('INVALID_POS'));
  assert.equal(importCheck.json.inserted, 1);
  assert.ok(Array.isArray(importCheck.json.warnings));
  assert.equal(importCheck.json.warnings.length, 2);

  // 25. Hanja usage & missing filters
  const usedHanja = await req('/api/hanja?usage=used&pageSize=10');
  const unusedHanja = await req('/api/hanja?usage=unused&pageSize=10');
  assert.equal(usedHanja.status, 200);
  assert.equal(unusedHanja.status, 200);
  assert.equal(usedHanja.json.total + unusedHanja.json.total, meta.json.counts.hanja);

  const missingKun = await req('/api/hanja?missing=kun&pageSize=10');
  assert.equal(missingKun.status, 200);
  assert.ok(missingKun.json.total > 0);
  assert.ok(missingKun.json.items.every(h => !h.kun_reading || !h.kun_reading.trim()));

  const missingOn = await req('/api/hanja?missing=on&pageSize=10');
  assert.equal(missingOn.status, 200);
  assert.ok(missingOn.json.total > 0);

  const missingStroke = await req('/api/hanja?missing=stroke&pageSize=10');
  assert.equal(missingStroke.status, 200);
  assert.ok(missingStroke.json.total > 0);

  // 26. Import JSON diff check (unchanged word skips UPDATE & preserves updated_at)
  const sampleWordRes = await req('/api/words?jlpt=N5&pageSize=10');
  const sampleId = sampleWordRes.json.items[0].master_id;
  const sampleDetail = await req(`/api/words/${sampleId}`);
  const origUpdatedAt = sampleDetail.json.updated_at;
  await new Promise(r => setTimeout(r, 15));
  const unchangedImport = await req('/api/import/json', {
    method: 'POST',
    body: JSON.stringify({
      dryRun: false,
      items: [
        {
          master_id: sampleDetail.json.master_id,
          expression: sampleDetail.json.expression,
          reading: sampleDetail.json.reading,
          meaning: sampleDetail.json.meaning,
          jlpt_level: sampleDetail.json.jlpt_level,
          pos_codes: sampleDetail.json.pos_codes,
          pitch_hint: sampleDetail.json.pitch_hint || '',
          is_active: sampleDetail.json.is_active,
          examples: sampleDetail.json.examples.map(e => ({
            sentence_ruby: e.sentence_ruby,
            translation: e.translation,
          })),
        },
      ],
    }),
  });
  assert.equal(unchangedImport.status, 200);
  assert.equal(unchangedImport.json.inserted, 0);
  assert.equal(unchangedImport.json.updated, 0);
  assert.equal(unchangedImport.json.unchanged, 1);
  assert.equal(unchangedImport.json.replacedExampleWordCount, 0);

  const afterSampleDetail = await req(`/api/words/${sampleId}`);
  assert.equal(afterSampleDetail.json.updated_at, origUpdatedAt);

  // 27. Bulk set_jlpt / set_pos return previous & restore_fields reverts them
  const origJlpt = sampleDetail.json.jlpt_level;
  const origPos = sampleDetail.json.pos_codes;
  const bulkJlptUpd = await req('/api/words/bulk', {
    method: 'POST',
    body: JSON.stringify({ masterIds: [sampleId], action: 'set_jlpt', jlptLevel: 'N1' }),
  });
  assert.equal(bulkJlptUpd.status, 200);
  assert.ok(Array.isArray(bulkJlptUpd.json.previous) && bulkJlptUpd.json.previous.length === 1);
  assert.equal(bulkJlptUpd.json.previous[0].jlpt_level, origJlpt);

  const restoreJlpt = await req('/api/words/bulk', {
    method: 'POST',
    body: JSON.stringify({ action: 'restore_fields', previous: bulkJlptUpd.json.previous }),
  });
  assert.equal(restoreJlpt.status, 200);
  assert.equal(restoreJlpt.json.updated, 1);

  const restoredJlptWord = await req(`/api/words/${sampleId}`);
  assert.equal(restoredJlptWord.json.jlpt_level, origJlpt);

  const bulkPosUpd = await req('/api/words/bulk', {
    method: 'POST',
    body: JSON.stringify({ masterIds: [sampleId], action: 'set_pos', posCodes: 'ADV' }),
  });
  assert.equal(bulkPosUpd.status, 200);
  assert.ok(Array.isArray(bulkPosUpd.json.previous) && bulkPosUpd.json.previous.length === 1);
  assert.equal(bulkPosUpd.json.previous[0].pos_codes, origPos);

  const restorePos = await req('/api/words/bulk', {
    method: 'POST',
    body: JSON.stringify({ action: 'restore_fields', previous: bulkPosUpd.json.previous }),
  });
  assert.equal(restorePos.status, 200);
  assert.equal(restorePos.json.updated, 1);

  const restoredPosWord = await req(`/api/words/${sampleId}`);
  assert.equal(restoredPosWord.json.pos_codes, origPos);

  // 28. Import JSON dryRun returns changedItems field diff
  const diffImport = await req('/api/import/json', {
    method: 'POST',
    body: JSON.stringify({
      dryRun: true,
      items: [
        {
          master_id: sampleDetail.json.master_id,
          expression: sampleDetail.json.expression,
          reading: sampleDetail.json.reading,
          meaning: `${sampleDetail.json.meaning} (수정 테스트)`,
          jlpt_level: sampleDetail.json.jlpt_level,
          pos_codes: sampleDetail.json.pos_codes,
          pitch_hint: sampleDetail.json.pitch_hint || '',
          is_active: sampleDetail.json.is_active,
          examples: [{ sentence_ruby: '{テスト|てすと}です。', translation: '테스트입니다.' }],
        },
      ],
    }),
  });
  assert.equal(diffImport.status, 200);
  assert.equal(diffImport.json.updated, 1);
  assert.equal(diffImport.json.changedItemsTotal, 1);
  assert.equal(diffImport.json.changedItems.length, 1);
  assert.equal(diffImport.json.changedItems[0].master_id, sampleDetail.json.master_id);
  assert.equal(diffImport.json.changedItems[0].examplesReplaced, true);
  assert.ok(diffImport.json.changedItems[0].changes.some(c => c.field === '뜻'));

  // 29. Audit summary includes unmarkedRubyCount & hanjaStats, words filter supports unmarkedRuby=1
  assert.equal(typeof audit.json.unmarkedRubyCount, 'number');
  assert.equal(audit.json.unmarkedRubyCount, 0);
  assert.ok(audit.json.hanjaStats && typeof audit.json.hanjaStats.noOn === 'number');
  assert.ok(audit.json.hanjaStats.noStroke > 0);

  const unmarkedWord = await req('/api/words', {
    method: 'POST',
    body: JSON.stringify({
      expression: '未表記テスト',
      reading: 'みひょうきてすと',
      meaning: '루비 미표기 테스트',
      jlpt_level: 'N3',
      pos_codes: 'NOUN',
      examples: [{ sentence_ruby: '日本語のテストです。', translation: '일본어 테스트입니다.' }],
    }),
  });
  assert.equal(unmarkedWord.status, 201);
  const unmarkedId = unmarkedWord.json.master_id;

  const auditWithUnmarked = await req('/api/audit/summary');
  assert.equal(auditWithUnmarked.status, 200);
  assert.equal(auditWithUnmarked.json.unmarkedRubyCount, 1);

  const unmarkedList = await req('/api/words?unmarkedRuby=1&active=1');
  assert.equal(unmarkedList.status, 200);
  assert.equal(unmarkedList.json.total, 1);
  assert.ok(unmarkedList.json.items.some(w => w.master_id === unmarkedId));

  await req(`/api/words/${unmarkedId}?hard=1`, { method: 'DELETE' });

  // 30. Bulk activate/deactivate return previous & restore_fields restores mixed is_active states accurately
  const mixedActiveRes = await req('/api/words', {
    method: 'POST',
    body: JSON.stringify({
      expression: '混合活性',
      reading: 'こんごうかっせい',
      meaning: '혼합 활성',
      jlpt_level: 'N3',
      pos_codes: 'NOUN',
      is_active: 1,
    }),
  });
  const mixedInactiveRes = await req('/api/words', {
    method: 'POST',
    body: JSON.stringify({
      expression: '混合非活性',
      reading: 'こんごうひかっせい',
      meaning: '혼합 비활성',
      jlpt_level: 'N3',
      pos_codes: 'NOUN',
      is_active: 0,
    }),
  });
  const activeId = mixedActiveRes.json.master_id;
  const inactiveId = mixedInactiveRes.json.master_id;

  const mixedDeact = await req('/api/words/bulk', {
    method: 'POST',
    body: JSON.stringify({ masterIds: [activeId, inactiveId], action: 'deactivate' }),
  });
  assert.equal(mixedDeact.status, 200);
  assert.equal(mixedDeact.json.updated, 1);
  assert.equal(mixedDeact.json.unchanged, 1);
  assert.ok(Array.isArray(mixedDeact.json.previous) && mixedDeact.json.previous.length === 1);
  assert.equal(mixedDeact.json.previous[0].masterId, activeId);

  const restoreActive = await req('/api/words/bulk', {
    method: 'POST',
    body: JSON.stringify({ action: 'restore_fields', previous: mixedDeact.json.previous }),
  });
  assert.equal(restoreActive.status, 200);
  assert.equal(restoreActive.json.updated, 1);

  const checkActive = await req(`/api/words/${activeId}`);
  const checkInactive = await req(`/api/words/${inactiveId}`);
  assert.equal(checkActive.json.is_active, 1);
  assert.equal(checkInactive.json.is_active, 0);

  await req(`/api/words/${activeId}?hard=1`, { method: 'DELETE' });
  await req(`/api/words/${inactiveId}?hard=1`, { method: 'DELETE' });

  // 31. Import JSON auto-backup & GET /api/backups + POST /api/backups/restore
  const backupImport = await req('/api/import/json', {
    method: 'POST',
    body: JSON.stringify({
      dryRun: false,
      items: [
        {
          master_id: 'BACKUP_TEST_0001',
          expression: '復旧語',
          reading: 'ふっきゅうご',
          meaning: '복구 테스트',
          jlpt_level: 'N3',
          pos_codes: 'NOUN',
        },
      ],
    }),
  });
  assert.equal(backupImport.status, 200);
  assert.ok(backupImport.json.backupFile);

  const createdForBackup = await req('/api/words/BACKUP_TEST_0001');
  assert.equal(createdForBackup.status, 200);

  const backupsList = await req('/api/backups');
  assert.equal(backupsList.status, 200);
  assert.ok(backupsList.json.items.some(b => b.filename === backupImport.json.backupFile));

  const badRestore = await req('/api/backups/restore', {
    method: 'POST',
    body: JSON.stringify({ filename: '../master_source.db' }),
  });
  assert.equal(badRestore.status, 400);

  const restoreRes = await req('/api/backups/restore', {
    method: 'POST',
    body: JSON.stringify({ filename: backupImport.json.backupFile }),
  });
  assert.equal(restoreRes.status, 200);
  assert.equal(restoreRes.json.restoredFrom, backupImport.json.backupFile);

  const afterRestoreWord = await req('/api/words/BACKUP_TEST_0001');
  assert.equal(afterRestoreWord.status, 404);

  // 32. Reject invalid master_id format in POST /api/words and import
  const badIdWord = await req('/api/words', {
    method: 'POST',
    body: JSON.stringify({
      master_id: 'BAD/ID WITH SPACE',
      expression: '不正ID',
      reading: 'ふせいあいでぃー',
      meaning: '유효하지 않은 ID 테스트',
      jlpt_level: 'N3',
      pos_codes: 'NOUN',
    }),
  });
  assert.equal(badIdWord.status, 400);

  const badIdImport = await req('/api/import/json', {
    method: 'POST',
    body: JSON.stringify({
      dryRun: true,
      items: [
        {
          master_id: 'BAD/ID',
          expression: '不正',
          reading: 'ふせい',
          meaning: '스킵 테스트',
          jlpt_level: 'N3',
          pos_codes: 'NOUN',
        },
      ],
    }),
  });
  assert.equal(badIdImport.status, 200);
  assert.equal(badIdImport.json.skippedWords.length, 1);
  assert.ok(badIdImport.json.skippedWords[0].reason.includes('Master ID'));

  // 33. Import JSON dryRun returns insertedItems preview list
  const insPreview = await req('/api/import/json', {
    method: 'POST',
    body: JSON.stringify({
      dryRun: true,
      items: [
        {
          master_id: 'NEW_PREVIEW_0001',
          expression: '新規確認',
          reading: 'しんきかくにん',
          meaning: '신규 미리보기 확인',
          jlpt_level: 'N2',
          pos_codes: 'NOUN',
          examples: [{ sentence_ruby: '{新規|しんき}{確認|かくにん}です。', translation: '신규 확인입니다.' }],
        },
      ],
    }),
  });
  assert.equal(insPreview.status, 200);
  assert.equal(insPreview.json.inserted, 1);
  assert.equal(insPreview.json.insertedItemsTotal, 1);
  assert.equal(insPreview.json.insertedItems.length, 1);
  assert.equal(insPreview.json.insertedItems[0].master_id, 'NEW_PREVIEW_0001');
  assert.equal(insPreview.json.insertedItems[0].exampleCount, 1);

  // 34. POST /api/ruby/suggest preserves existing markup and applies DB/current words
  const rubySuggest = await req('/api/ruby/suggest', {
    method: 'POST',
    body: JSON.stringify({
      text: '{今日|きょう}は新しい単語を会う。',
      currentExpression: '単語',
      currentReading: 'たんご',
    }),
  });
  assert.equal(rubySuggest.status, 200);
  assert.equal(rubySuggest.json.changed, true);
  assert.ok(rubySuggest.json.suggested.startsWith('{今日|きょう}は'));
  assert.ok(rubySuggest.json.suggested.includes('{単語|たんご}'));
  assert.ok(rubySuggest.json.suggested.includes('{会|あ}う'));
  assert.ok(rubySuggest.json.replacedCount >= 2);

  // 35. POST /api/backups creates manual snapshot
  const manualBackup = await req('/api/backups', { method: 'POST' });
  assert.equal(manualBackup.status, 201);
  assert.equal(manualBackup.json.ok, true);
  assert.ok(manualBackup.json.filename.endsWith('_manual.db'));

  const backupsAfterManual = await req('/api/backups');
  assert.equal(backupsAfterManual.status, 200);
  assert.ok(backupsAfterManual.json.items.some(b => b.filename === manualBackup.json.filename));

  // 36. GET /api/words/ids & POST /api/export/json
  const unmarkedExportWord = await req('/api/words', {
    method: 'POST',
    body: JSON.stringify({
      expression: '抽出未表記',
      reading: 'ちゅうしゅつみひょうき',
      meaning: '추출용 루비 미표기 테스트',
      jlpt_level: 'N3',
      pos_codes: 'NOUN',
      examples: [{ sentence_ruby: '東京のテストです。', translation: '도쿄 테스트입니다.' }],
    }),
  });
  assert.equal(unmarkedExportWord.status, 201);
  const unmarkedExportId = unmarkedExportWord.json.master_id;

  const filteredIds = await req('/api/words/ids?unmarkedRuby=1&active=1');
  assert.equal(filteredIds.status, 200);
  assert.equal(filteredIds.json.total, 1);
  assert.equal(filteredIds.json.ids.length, 1);
  assert.equal(filteredIds.json.ids[0], unmarkedExportId);

  const postExport = await req('/api/export/json', {
    method: 'POST',
    body: JSON.stringify({ ids: filteredIds.json.ids.slice(0, 3) }),
  });
  assert.equal(postExport.status, 200);
  assert.equal(postExport.json.length, 1);
  assert.equal(postExport.json[0].master_id, unmarkedExportId);

  // 37. GET /api/words includes ruby_status for unmarked examples
  const unmarkedPage = await req('/api/words?unmarkedRuby=1&active=1&pageSize=10');
  assert.equal(unmarkedPage.status, 200);
  assert.ok(unmarkedPage.json.items.length > 0);
  assert.equal(unmarkedPage.json.items[0].ruby_status, 'unmarked');
  assert.ok(unmarkedPage.json.items[0].unmarked_ruby_count >= 1);

  await req(`/api/words/${unmarkedExportId}?hard=1`, { method: 'DELETE' });

  // 38. GET /api/hanja includes usage_count & supports sort=usage_desc
  const hanjaByUsage = await req('/api/hanja?sort=usage_desc&pageSize=10');
  assert.equal(hanjaByUsage.status, 200);
  assert.equal(typeof hanjaByUsage.json.items[0].usage_count, 'number');
  assert.ok(hanjaByUsage.json.items[0].usage_count >= hanjaByUsage.json.items[hanjaByUsage.json.items.length - 1].usage_count);
  assert.ok(hanjaByUsage.json.items[0].usage_count > 0);

  // 39. GET /api/export/hanja/json & POST /api/import/hanja/json (dryRun + apply + backup)
  const exportHanja = await req('/api/export/hanja/json?jlpt=N5');
  assert.equal(exportHanja.status, 200);
  assert.ok(Array.isArray(exportHanja.json) && exportHanja.json.length > 0);
  assert.equal(typeof exportHanja.json[0].usage_count, 'number');

  const sampleHanja = exportHanja.json[0];
  const hanjaDry = await req('/api/import/hanja/json', {
    method: 'POST',
    body: JSON.stringify({
      dryRun: true,
      items: [
        { character: 'AB', korean_meaning: '오류 2글자' },
        { character: sampleHanja.character, stroke_count: 99 },
        { character: sampleHanja.character, stroke_count: 12 },
        { character: '龍', korean_meaning: '용 용', on_reading: 'リュウ', kun_reading: 'たつ', stroke_count: 16, jlpt_level: 'N1' },
      ],
    }),
  });
  assert.equal(hanjaDry.status, 200);
  assert.equal(hanjaDry.json.target, 'hanja');
  assert.equal(hanjaDry.json.skippedWords.length, 2);
  assert.ok(hanjaDry.json.updated + hanjaDry.json.unchanged >= 1);

  const hanjaImportApply = await req('/api/import/hanja/json', {
    method: 'POST',
    body: JSON.stringify({
      dryRun: false,
      items: [{ character: sampleHanja.character, stroke_count: 12 }],
    }),
  });
  assert.equal(hanjaImportApply.status, 200);
  assert.equal(hanjaImportApply.json.updated, 1);
  assert.ok(hanjaImportApply.json.backupFile);

  const updatedHanjaCheck = await req('/api/hanja/' + encodeURIComponent(sampleHanja.character));
  assert.equal(updatedHanjaCheck.json.stroke_count, 12);

  // 40. POST /api/backups/restore touches last_modified_at so hasUnbuiltChanges becomes true
  const beforeRestoreMeta = await req('/api/meta');
  await new Promise(r => setTimeout(r, 15));
  const restoreHanjaRes = await req('/api/backups/restore', {
    method: 'POST',
    body: JSON.stringify({ filename: hanjaImportApply.json.backupFile }),
  });
  assert.equal(restoreHanjaRes.status, 200);
  const afterRestoreMeta = await req('/api/meta');
  assert.ok(afterRestoreMeta.json.lastUpdatedAt > beforeRestoreMeta.json.lastUpdatedAt);
  assert.equal(afterRestoreMeta.json.hasUnbuiltChanges, true);

  // 41. Audit jlptCounts order is N5 -> N4 -> N3 -> N2 -> N1 (-> NONE)
  const jlptOrder = audit.json.jlptCounts.map(j => j.jlpt_level);
  const rankMap = { N5: 1, N4: 2, N3: 3, N2: 4, N1: 5, NONE: 6 };
  for (let i = 1; i < jlptOrder.length; i++) {
    assert.ok((rankMap[jlptOrder[i - 1]] || 99) <= (rankMap[jlptOrder[i]] || 99), `Unexpected JLPT order: ${jlptOrder.join(',')}`);
  }

  // 42. Word search with includeExamples=1 matches example translation and pitch_hint
  const exSearchWord = await req('/api/words', {
    method: 'POST',
    body: JSON.stringify({
      expression: '検索語',
      reading: 'けんさくご',
      meaning: '검색 테스트용',
      jlpt_level: 'N3',
      pos_codes: 'NOUN',
      pitch_hint: '고유힌트키워드XYZ',
      examples: [{ sentence_ruby: '{検索|けんさく}テスト{固有例文|こゆうれいぶん}。', translation: '고유번역키워드ABC입니다.' }],
    }),
  });
  assert.equal(exSearchWord.status, 201);
  const exSearchId = exSearchWord.json.master_id;

  const withoutEx = await req('/api/words?q=' + encodeURIComponent('고유번역키워드ABC'));
  assert.equal(withoutEx.status, 200);
  assert.equal(withoutEx.json.total, 0);

  const withEx = await req('/api/words?includeExamples=1&q=' + encodeURIComponent('고유번역키워드ABC'));
  assert.equal(withEx.status, 200);
  assert.ok(withEx.json.items.some(w => w.master_id === exSearchId));

  const withHint = await req('/api/words?includeExamples=1&q=' + encodeURIComponent('고유힌트키워드XYZ'));
  assert.equal(withHint.status, 200);
  assert.ok(withHint.json.items.some(w => w.master_id === exSearchId));

  await req(`/api/words/${exSearchId}?hard=1`, { method: 'DELETE' });

  // 43. Unchanged PUT on word/example skips updated_at & bulk counts unchanged rows
  const sameWordBefore = await req(`/api/words/${sampleId}`);
  await new Promise(r => setTimeout(r, 15));
  const sameWordPut = await req(`/api/words/${sampleId}`, {
    method: 'PUT',
    body: JSON.stringify({
      expression: sameWordBefore.json.expression,
      reading: sameWordBefore.json.reading,
      meaning: sameWordBefore.json.meaning,
      jlpt_level: sameWordBefore.json.jlpt_level,
      pos_codes: sameWordBefore.json.pos_codes,
      pitch_hint: sameWordBefore.json.pitch_hint || '',
      is_active: sameWordBefore.json.is_active,
    }),
  });
  assert.equal(sameWordPut.status, 200);
  assert.equal(sameWordPut.json.unchanged, true);
  assert.equal(sameWordPut.json.updated_at, sameWordBefore.json.updated_at);

  if (sameWordBefore.json.examples.length > 0) {
    const ex0 = sameWordBefore.json.examples[0];
    const sameExPut = await req(`/api/examples/${encodeURIComponent(ex0.example_id)}`, {
      method: 'PUT',
      body: JSON.stringify({
        sentence_ruby: ex0.sentence_ruby,
        translation: ex0.translation,
        sort_order: ex0.sort_order,
      }),
    });
    assert.equal(sameExPut.status, 200);
    assert.equal(sameExPut.json.unchanged, true);
  }

  const sameBulkRes = await req('/api/words/bulk', {
    method: 'POST',
    body: JSON.stringify({ masterIds: [sampleId], action: 'set_jlpt', jlptLevel: sameWordBefore.json.jlpt_level }),
  });
  assert.equal(sameBulkRes.status, 200);
  assert.equal(sameBulkRes.json.updated, 0);
  assert.equal(sameBulkRes.json.unchanged, 1);
  assert.equal(sameBulkRes.json.previous.length, 0);

  // 44. Backups list includes summary & GET /api/backups/:filename downloads file
  const backupsWithSummary = await req('/api/backups');
  assert.equal(backupsWithSummary.status, 200);
  const manualItem = backupsWithSummary.json.items.find(b => b.filename === manualBackup.json.filename);
  assert.ok(manualItem && manualItem.summary);
  assert.equal(typeof manualItem.summary.version, 'number');
  assert.ok(manualItem.summary.activeWords > 0);
  assert.ok(manualItem.summary.hanja > 0);

  const dlRes = await fetch(`${base}/api/backups/${encodeURIComponent(manualBackup.json.filename)}`);
  assert.equal(dlRes.status, 200);
  assert.ok((dlRes.headers.get('content-disposition') || '').includes(manualBackup.json.filename));

  // 45. Word filter supports rubyError=1
  const rubyErrFilter = await req('/api/words?rubyError=1&active=1');
  assert.equal(rubyErrFilter.status, 200);
  assert.equal(rubyErrFilter.json.total, 0);

  // 46. Import JSON skipDuplicatePairs skips existing & in-batch duplicates without master_id
  const skipDupImport = await req('/api/import/json', {
    method: 'POST',
    body: JSON.stringify({
      dryRun: true,
      skipDuplicatePairs: true,
      items: [
        { expression: '会う', reading: 'あう', meaning: '중복 기존 단어', jlpt_level: 'N5', pos_codes: 'VERB' },
        { expression: '重複新規語', reading: 'ちょうふくしんきご', meaning: '신규 첫 번째', jlpt_level: 'N2', pos_codes: 'NOUN' },
        { expression: '重複新規語', reading: 'ちょうふくしんきご', meaning: '신규 배치 중복', jlpt_level: 'N2', pos_codes: 'NOUN' },
      ],
    }),
  });
  assert.equal(skipDupImport.status, 200);
  assert.equal(skipDupImport.json.inserted, 1);
  assert.equal(skipDupImport.json.skippedWords.length, 2);
  assert.ok(skipDupImport.json.skippedWords.every(s => s.reason.includes('중복 자동 스킵')));

  // 47. Restore oldest (10th) backup without rotation deleting the restore target
  const currentBackupList = await req('/api/backups');
  const needed = Math.max(0, 10 - currentBackupList.json.items.length);
  for (let i = 0; i < needed; i++) {
    const bRes = await req('/api/backups', { method: 'POST' });
    assert.equal(bRes.status, 201);
    await new Promise(r => setTimeout(r, 5));
  }
  const fullBackups = await req('/api/backups');
  assert.ok(fullBackups.json.items.length >= 10);
  const oldestBackup = fullBackups.json.items[fullBackups.json.items.length - 1];
  const restoreOldest = await req('/api/backups/restore', {
    method: 'POST',
    body: JSON.stringify({ filename: oldestBackup.filename }),
  });
  assert.equal(restoreOldest.status, 200);
  assert.equal(restoreOldest.json.restoredFrom, oldestBackup.filename);

  // 48. Strict validation on word/hanja CRUD (pos_codes, is_active="0", stroke_count, missing DELETE 404)
  const badPosCreate = await req('/api/words', {
    method: 'POST',
    body: JSON.stringify({
      expression: '品詞エラー',
      reading: 'ひんしえらー',
      meaning: '오류 품사',
      jlpt_level: 'N3',
      pos_codes: 'INVALID_CODE',
    }),
  });
  assert.equal(badPosCreate.status, 400);

  const strActiveWord = await req('/api/words', {
    method: 'POST',
    body: JSON.stringify({
      expression: '文字列状態',
      reading: 'もじれつじょうたい',
      meaning: '문자열 상태',
      jlpt_level: 'N3',
      pos_codes: 'NOUN',
      is_active: '1',
    }),
  });
  assert.equal(strActiveWord.status, 201);
  const strActiveId = strActiveWord.json.master_id;
  const setStrInactive = await req(`/api/words/${strActiveId}`, {
    method: 'PUT',
    body: JSON.stringify({ is_active: '0' }),
  });
  assert.equal(setStrInactive.status, 200);
  assert.equal(setStrInactive.json.is_active, 0);
  const badPosPut = await req(`/api/words/${strActiveId}`, {
    method: 'PUT',
    body: JSON.stringify({ pos_codes: '' }),
  });
  assert.equal(badPosPut.status, 400);
  await req(`/api/words/${strActiveId}?hard=1`, { method: 'DELETE' });

  const badStrokeHanja = await req('/api/hanja', {
    method: 'POST',
    body: JSON.stringify({ character: '龘', stroke_count: 'abc' }),
  });
  assert.equal(badStrokeHanja.status, 400);
  const negStrokeHanja = await req('/api/hanja', {
    method: 'POST',
    body: JSON.stringify({ character: '龘', stroke_count: -1 }),
  });
  assert.equal(negStrokeHanja.status, 400);
  const delMissingHanja = await req('/api/hanja/' + encodeURIComponent('龘'), { method: 'DELETE' });
  assert.equal(delMissingHanja.status, 404);

  // 49. Atomic example reorder endpoint
  const reorderWord = await req('/api/words', {
    method: 'POST',
    body: JSON.stringify({
      expression: '順序確認',
      reading: 'じゅんじょかくにん',
      meaning: '순서 확인',
      jlpt_level: 'N2',
      pos_codes: 'NOUN',
      examples: [
        { sentence_ruby: '{一|いち}つ{目|め}。', translation: '첫 번째.' },
        { sentence_ruby: '{二|に}つ{目|め}。', translation: '두 번째.' },
      ],
    }),
  });
  assert.equal(reorderWord.status, 201);
  const rId = reorderWord.json.master_id;
  const [exA, exB] = reorderWord.json.examples;
  const badReorder = await req(`/api/words/${rId}/examples/reorder`, {
    method: 'PUT',
    body: JSON.stringify({ exampleIds: [exA.example_id] }),
  });
  assert.equal(badReorder.status, 400);
  const okReorder = await req(`/api/words/${rId}/examples/reorder`, {
    method: 'PUT',
    body: JSON.stringify({ exampleIds: [exB.example_id, exA.example_id] }),
  });
  assert.equal(okReorder.status, 200);
  assert.equal(okReorder.json.examples[0].example_id, exB.example_id);
  assert.equal(okReorder.json.examples[1].example_id, exA.example_id);

  // 50. Import JSON catches cross-word / duplicate example_id conflicts and tracks in-batch duplicate master_id
  const exConflictImport = await req('/api/import/json', {
    method: 'POST',
    body: JSON.stringify({
      dryRun: true,
      items: [
        {
          master_id: 'EX_CONFLICT_TEST',
          expression: '衝突確認',
          reading: 'しょうとつかくにん',
          meaning: '충돌 확인',
          jlpt_level: 'N2',
          pos_codes: 'NOUN',
          examples: [
            { example_id: exA.example_id, sentence_ruby: '{衝突|しょうとつ}。', translation: '타 단어 ID 충돌.' },
            { example_id: 'DUP_EX_1', sentence_ruby: '{最初|さいしょ}。', translation: '첫번째.' },
            { example_id: 'DUP_EX_1', sentence_ruby: '{重複|ちょうふく}。', translation: '배치 내 중복.' },
          ],
        },
        {
          master_id: 'EX_CONFLICT_TEST',
          expression: '衝突確認',
          reading: 'しょうとつかくにん',
          meaning: '충돌 확인',
          jlpt_level: 'N2',
          pos_codes: 'NOUN',
        },
      ],
    }),
  });
  assert.equal(exConflictImport.status, 200);
  assert.equal(exConflictImport.json.skippedExamples.length, 2);
  assert.equal(exConflictImport.json.inserted, 1);
  assert.equal(exConflictImport.json.unchanged, 1);
  await req(`/api/words/${rId}?hard=1`, { method: 'DELETE' });

  // 51. LIKE wildcard escaping & hanja usage instr()
  const wildSearch = await req('/api/words?q=' + encodeURIComponent('%'));
  assert.equal(wildSearch.status, 200);
  assert.equal(wildSearch.json.total, 0);
  const underscoreUsage = await req('/api/hanja/' + encodeURIComponent('%') + '/usage');
  assert.equal(underscoreUsage.status, 200);
  assert.equal(underscoreUsage.json.count, 0);

  // 52. Invalid JSON body -> 400 & foreign Origin on mutation -> 403
  const badJsonRes = await fetch(`${base}/api/words`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: '{invalid json',
  });
  assert.equal(badJsonRes.status, 400);

  const csrfRes = await fetch(`${base}/api/backups`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Origin: 'https://evil.example',
    },
    body: '{}',
  });
  assert.equal(csrfRes.status, 403);

  // 53. Import JSON avoids auto-generated example_id PK collision & skips invalid is_active
  const exAutoSeqRes = await req('/api/import/json', {
    method: 'POST',
    body: JSON.stringify({
      dryRun: false,
      items: [
        {
          master_id: 'EX_AUTO_SEQ_0001',
          expression: '自動採番',
          reading: 'じどうさいばん',
          meaning: '자동 채번 테스트',
          jlpt_level: 'N2',
          pos_codes: 'NOUN',
          examples: [
            { example_id: 'EX_EX_AUTO_SEQ_0001_2', sentence_ruby: '{最初|さいしょ}の{例|れい}。', translation: '첫 번째 예문.' },
            { sentence_ruby: '{次|つぎ}の{例|れい}。', translation: '두 번째 예문.' },
          ],
        },
        {
          master_id: 'BAD_ACTIVE_0001',
          expression: '不正状態',
          reading: 'ふせいじょうたい',
          meaning: '잘못된 활성 상태',
          jlpt_level: 'N2',
          pos_codes: 'NOUN',
          is_active: 'invalid_flag',
        },
      ],
    }),
  });
  assert.equal(exAutoSeqRes.status, 200);
  assert.equal(exAutoSeqRes.json.inserted, 1);
  assert.equal(exAutoSeqRes.json.skippedWords.length, 1);
  const autoSeqWord = await req('/api/words/EX_AUTO_SEQ_0001');
  assert.equal(autoSeqWord.status, 200);
  assert.equal(autoSeqWord.json.examples.length, 2);
  await req('/api/words/EX_AUTO_SEQ_0001?hard=1', { method: 'DELETE' });

  // 54. Reject restoring corrupted backup file
  const corruptBackupDir = path.join(path.dirname(tmpDbPath), '.backups');
  fs.mkdirSync(corruptBackupDir, { recursive: true });
  const corruptFilename = 'master_source_20990101_000000_000_corrupt.db';
  fs.writeFileSync(path.join(corruptBackupDir, corruptFilename), 'not a sqlite db');
  const corruptRestoreRes = await req('/api/backups/restore', {
    method: 'POST',
    body: JSON.stringify({ filename: corruptFilename }),
  });
  assert.equal(corruptRestoreRes.status, 400);
  const afterCorruptMeta = await req('/api/meta');
  assert.equal(afterCorruptMeta.status, 200);
  fs.rmSync(path.join(corruptBackupDir, corruptFilename), { force: true });

  // 55. Import JSON preserves omitted optional fields and keeps existing examples when all incoming examples fail validation
  const preserveWord = await req('/api/words', {
    method: 'POST',
    body: JSON.stringify({
      expression: '保持確認',
      reading: 'ほじかくにん',
      meaning: '기존 필드 보존',
      jlpt_level: 'N3',
      pos_codes: 'VERB',
      pitch_hint: '유지힌트',
      is_active: 0,
      examples: [{ sentence_ruby: '{保持|ほじ}する。', translation: '유지하다.' }],
    }),
  });
  assert.equal(preserveWord.status, 201);
  const pId = preserveWord.json.master_id;

  const partialBadExImport = await req('/api/import/json', {
    method: 'POST',
    body: JSON.stringify({
      dryRun: false,
      items: [
        {
          master_id: pId,
          expression: '保持確認',
          reading: 'ほじかくにん',
          meaning: '뜻만 변경',
          examples: [{ sentence_ruby: '{壊れた', translation: '검증 실패 예문' }],
        },
      ],
    }),
  });
  assert.equal(partialBadExImport.status, 200);
  assert.equal(partialBadExImport.json.updated, 1);
  assert.equal(partialBadExImport.json.skippedExamples.length, 1);
  assert.ok(partialBadExImport.json.warnings.some(w => w.reason.includes('기존 예문을 유지')));

  const afterPreserve = await req(`/api/words/${pId}`);
  assert.equal(afterPreserve.status, 200);
  assert.equal(afterPreserve.json.meaning, '뜻만 변경');
  assert.equal(afterPreserve.json.jlpt_level, 'N3');
  assert.equal(afterPreserve.json.pos_codes, 'VERB');
  assert.equal(afterPreserve.json.pitch_hint, '유지힌트');
  assert.equal(afterPreserve.json.is_active, 0);
  assert.equal(afterPreserve.json.examples.length, 1);
  assert.equal(afterPreserve.json.examples[0].sentence_ruby, '{保持|ほじ}する。');
  await req(`/api/words/${pId}?hard=1`, { method: 'DELETE' });

  // 56. Import JSON does not collide auto-generated master_id with explicit master_id in the same batch
  const n5MaxList = await req('/api/words?jlpt=N5&sort=id&dir=desc&pageSize=1&active=all');
  const maxMatch = /^N5_(\d+)$/.exec(n5MaxList.json.items[0]?.master_id || 'N5_0000');
  const nextExplicitId = `N5_${String(Number(maxMatch ? maxMatch[1] : 0) + 1).padStart(4, '0')}`;
  const mixImportRes = await req('/api/import/json', {
    method: 'POST',
    body: JSON.stringify({
      dryRun: false,
      items: [
        {
          expression: '自動採番猫',
          reading: 'じどうさいばんねこ',
          meaning: '자동 채번 테스트 고양이',
          jlpt_level: 'N5',
          pos_codes: 'NOUN',
        },
        {
          master_id: nextExplicitId,
          expression: '明示番号犬',
          reading: 'めいじばんごういぬ',
          meaning: '명시 번호 테스트 개',
          jlpt_level: 'N5',
          pos_codes: 'NOUN',
        },
      ],
    }),
  });
  assert.equal(mixImportRes.status, 200);
  assert.equal(mixImportRes.json.inserted, 2);
  assert.equal(mixImportRes.json.updated, 0);

  const catSearch = await req('/api/words?q=' + encodeURIComponent('自動採番猫'));
  assert.equal(catSearch.status, 200);
  assert.equal(catSearch.json.total, 1);
  const catId = catSearch.json.items[0].master_id;
  assert.notEqual(catId, nextExplicitId);

  const dogGet = await req(`/api/words/${nextExplicitId}`);
  assert.equal(dogGet.status, 200);
  assert.equal(dogGet.json.expression, '明示番号犬');

  await req(`/api/words/${catId}?hard=1`, { method: 'DELETE' });
  await req(`/api/words/${nextExplicitId}?hard=1`, { method: 'DELETE' });

  // 57. Reject non-hanja or unsupported characters (including '/', '々', compatibility ideographs) in hanja APIs
  const badHanjaSlash = await req('/api/hanja', {
    method: 'POST',
    body: JSON.stringify({ character: '/', korean_meaning: '슬래시' }),
  });
  assert.equal(badHanjaSlash.status, 400);

  const badHanjaAscii = await req('/api/hanja', {
    method: 'POST',
    body: JSON.stringify({ character: 'A', korean_meaning: '에이' }),
  });
  assert.equal(badHanjaAscii.status, 400);

  const badHanjaRepeat = await req('/api/hanja', {
    method: 'POST',
    body: JSON.stringify({ character: '々', korean_meaning: '반복 기호' }),
  });
  assert.equal(badHanjaRepeat.status, 400);

  const badHanjaImport = await req('/api/import/hanja/json', {
    method: 'POST',
    body: JSON.stringify({
      dryRun: true,
      items: [
        { character: '/', korean_meaning: '슬래시' },
        { character: 'あ', korean_meaning: '히라가나' },
        { character: '々', korean_meaning: '반복 기호' },
        { character: '\uF929', korean_meaning: '호환 한자' },
      ],
    }),
  });
  assert.equal(badHanjaImport.status, 200);
  assert.equal(badHanjaImport.json.inserted, 0);
  assert.equal(badHanjaImport.json.skippedWords.length, 4);

  // Encoded slash stays unmatched on route regex instead of collapsing into /api/hanja//
  const encodedSlashGet = await req('/api/hanja/%2F');
  assert.equal(encodedSlashGet.status, 404);

  // 58. skipDuplicatePairs skips duplicate word before example validation / example_id claiming
  const skipDupExOrder = await req('/api/import/json', {
    method: 'POST',
    body: JSON.stringify({
      dryRun: true,
      skipDuplicatePairs: true,
      items: [
        {
          expression: '会う',
          reading: 'あう',
          meaning: '중복 기존 단어',
          jlpt_level: 'N5',
          pos_codes: 'VERB',
          examples: [
            { example_id: 'EX_SKIP_DUP_CLAIM_1', sentence_ruby: '{会|あ}う。', translation: '만나다.' },
            { sentence_ruby: '{壊れた', translation: '스킵될 단어의 잘못된 예문' },
          ],
        },
        {
          expression: '新規正常語',
          reading: 'しんきせいじょうご',
          meaning: '정상 신규 단어',
          jlpt_level: 'N2',
          pos_codes: 'NOUN',
          examples: [
            { example_id: 'EX_SKIP_DUP_CLAIM_1', sentence_ruby: '{新規|しんき}。', translation: '신규.' },
          ],
        },
      ],
    }),
  });
  assert.equal(skipDupExOrder.status, 200);
  assert.equal(skipDupExOrder.json.inserted, 1);
  assert.equal(skipDupExOrder.json.skippedWords.length, 1);
  assert.equal(skipDupExOrder.json.skippedExamples.length, 0);

  // 59. GET /api/hanja guards against non-numeric pagination parameters
  const hanjaBadPage = await req('/api/hanja?page=abc&pageSize=xyz');
  assert.equal(hanjaBadPage.status, 200);
  assert.equal(hanjaBadPage.json.page, 1);
  assert.equal(hanjaBadPage.json.pageSize, 60);
  assert.ok(hanjaBadPage.json.items.length > 0);

  console.log('ALL 59 db-admin API tests passed!');
} finally {
  await close();
  fs.rmSync(tmpDir, { recursive: true, force: true });
}
