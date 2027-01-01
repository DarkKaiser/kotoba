import fs from 'node:fs';
import path from 'node:path';
import { DatabaseSync } from 'node:sqlite';

const VALID_JLPT = new Set(['N5', 'N4', 'N3', 'N2', 'N1', 'NONE']);

export function validateRubySyntax(text) {
  if (!text || typeof text !== 'string') return 'Empty sentence';
  let depth = 0;
  let pipeCount = 0;
  let leftLen = 0;
  let rightLen = 0;
  let inRight = false;

  for (let i = 0; i < text.length; i++) {
    const ch = text[i];
    if (ch === '{') {
      if (depth > 0) return `Nested '{' at index ${i}`;
      depth = 1;
      pipeCount = 0;
      leftLen = 0;
      rightLen = 0;
      inRight = false;
    } else if (ch === '}') {
      if (depth !== 1) return `Unmatched '}' at index ${i}`;
      if (pipeCount !== 1) return `Expected single '|' inside {} before index ${i}`;
      if (leftLen === 0 || rightLen === 0) return `Empty ruby segment before index ${i}`;
      depth = 0;
    } else if (ch === '|' && depth === 1) {
      pipeCount++;
      inRight = true;
    } else if (depth === 1) {
      if (inRight) rightLen++;
      else leftLen++;
    }
  }
  if (depth !== 0) return "Unclosed '{'";
  return null;
}

export function extractUnmarkedKanji(text) {
  const stripped = String(text || '').replace(/\{[^{}]*\}/g, '');
  const seen = new Set();
  const list = [];
  for (const ch of stripped) {
    if (/[\u4e00-\u9faf\u3400-\u4dbf]/.test(ch) && !seen.has(ch)) {
      seen.add(ch);
      list.push(ch);
    }
  }
  return list;
}

export function validateMasterDb(dbPath) {
  if (!fs.existsSync(dbPath)) {
    throw new Error(`DB file not found: ${dbPath}`);
  }
  const db = new DatabaseSync(dbPath, { readOnly: true });
  db.exec('PRAGMA busy_timeout = 5000');
  try {
    const errors = [];
    const warnings = [];

    const validPos = new Set(db.prepare('SELECT code FROM pos_codes').all().map(r => r.code));
    const hanjaSet = new Set(db.prepare('SELECT character FROM hanja').all().map(r => r.character));

    const words = db.prepare('SELECT * FROM words WHERE is_active = 1').all();
    const seenPairs = new Map();
    const missingKanjiSet = new Set();
    const usedKanjiSet = new Set();

    for (const w of words) {
      if (!w.master_id?.trim()) errors.push(`Blank master_id`);
      if (!w.expression?.trim()) errors.push(`${w.master_id}: blank expression`);
      if (!w.reading?.trim()) errors.push(`${w.master_id}: blank reading`);
      if (!w.meaning?.trim()) errors.push(`${w.master_id}: blank meaning`);
      if (!VALID_JLPT.has(w.jlpt_level)) errors.push(`${w.master_id}: invalid jlpt_level '${w.jlpt_level}'`);

      const posList = (w.pos_codes || '').split(',').map(s => s.trim()).filter(Boolean);
      if (posList.length === 0) {
        errors.push(`${w.master_id}: empty pos_codes`);
      } else {
        for (const p of posList) {
          if (!validPos.has(p)) errors.push(`${w.master_id}: unknown pos '${p}'`);
        }
      }

      const pairKey = `${w.expression}||${w.reading}`;
      if (seenPairs.has(pairKey)) {
        warnings.push(`Duplicate (expression, reading): ${pairKey} (${seenPairs.get(pairKey)} & ${w.master_id})`);
      } else {
        seenPairs.set(pairKey, w.master_id);
      }

      for (const ch of String(w.expression || '')) {
        if (/[\u4e00-\u9faf\u3400-\u4dbf]/.test(ch)) {
          usedKanjiSet.add(ch);
          if (!hanjaSet.has(ch)) {
            missingKanjiSet.add(ch);
          }
        }
      }
    }

    const examples = db.prepare(`
      SELECT e.* FROM word_examples e
      INNER JOIN words w ON w.master_id = e.master_id
      WHERE w.is_active = 1
    `).all();

    const wordsWithExample = new Set();
    const unmarkedRubyWordIds = new Set();
    for (const ex of examples) {
      wordsWithExample.add(ex.master_id);
      const rubyErr = validateRubySyntax(ex.sentence_ruby);
      if (rubyErr) {
        errors.push(`${ex.example_id} (${ex.master_id}): ruby error - ${rubyErr} | ${ex.sentence_ruby}`);
      } else {
        const unmarked = extractUnmarkedKanji(ex.sentence_ruby);
        if (unmarked.length > 0) {
          unmarkedRubyWordIds.add(ex.master_id);
          warnings.push(`Unmarked kanji in example (${ex.master_id}): ${unmarked.join(', ')}`);
        }
      }
      if (!ex.translation?.trim()) errors.push(`${ex.example_id} (${ex.master_id}): blank translation`);
    }

    const noExampleWords = words.filter(w => !wordsWithExample.has(w.master_id));
    if (noExampleWords.length > 0) {
      warnings.push(`Active words without examples: ${noExampleWords.length}`);
    }

    let unusedHanjaCount = 0;
    for (const ch of hanjaSet) {
      if (!usedKanjiSet.has(ch)) unusedHanjaCount++;
    }

    const hanjaStats = {
      total: hanjaSet.size,
      noOn: db.prepare("SELECT COUNT(*) as c FROM hanja WHERE TRIM(COALESCE(on_reading, '')) = ''").get().c,
      noKun: db.prepare("SELECT COUNT(*) as c FROM hanja WHERE TRIM(COALESCE(kun_reading, '')) = ''").get().c,
      noMeaning: db.prepare("SELECT COUNT(*) as c FROM hanja WHERE TRIM(COALESCE(korean_meaning, '')) = ''").get().c,
      noStroke: db.prepare('SELECT COUNT(*) as c FROM hanja WHERE COALESCE(stroke_count, 0) <= 0').get().c,
      unused: unusedHanjaCount,
    };

    const jlptCounts = db.prepare(`
      SELECT jlpt_level, COUNT(*) as cnt
      FROM words
      WHERE is_active = 1
      GROUP BY jlpt_level
      ORDER BY CASE jlpt_level
        WHEN 'N5' THEN 1
        WHEN 'N4' THEN 2
        WHEN 'N3' THEN 3
        WHEN 'N2' THEN 4
        WHEN 'N1' THEN 5
        ELSE 6
      END
    `).all();

    const versionRow = db.prepare("SELECT value FROM master_meta WHERE key = 'version'").get();

    return {
      ok: errors.length === 0,
      version: Number(versionRow?.value || 1),
      activeWords: words.length,
      examples: examples.length,
      hanja: hanjaSet.size,
      hanjaStats,
      jlptCounts,
      unmarkedRubyCount: unmarkedRubyWordIds.size,
      missingKanjiCount: missingKanjiSet.size,
      missingKanjiSample: Array.from(missingKanjiSet).slice(0, 30),
      missingKanjiList: Array.from(missingKanjiSet),
      errors,
      warnings,
    };
  } finally {
    try { db.close(); } catch {}
  }
}

// CLI execution
if (process.argv[1] && path.resolve(process.argv[1]) === path.resolve(import.meta.filename)) {
  const rootDir = path.resolve(import.meta.dirname, '../..');
  const dbPath = process.argv[2] || path.join(rootDir, 'data/master_source.db');
  const report = validateMasterDb(dbPath);
  console.log(JSON.stringify({
    ...report,
    errors: report.errors.slice(0, 30),
    warnings: report.warnings.slice(0, 30),
    totalErrors: report.errors.length,
    totalWarnings: report.warnings.length,
  }, null, 2));
  if (!report.ok) {
    process.exit(1);
  }
}
