import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { DatabaseSync } from 'node:sqlite';
import { validateMasterDb } from './validate_master_db.mjs';

export function exportAndroidAssets({ rootDir, bumpVersion = false } = {}) {
  const baseDir = rootDir || path.resolve(import.meta.dirname, '../..');
  const sourceDbPath = path.join(baseDir, 'data/master_source.db');
  const schemaPath = path.join(baseDir, 'data/schema/master_schema.sql');
  const assetsDir = path.join(baseDir, 'app/src/main/assets');
  const targetDbPath = path.join(assetsDir, 'master_vocab.db');
  const targetMetaPath = path.join(assetsDir, 'master_meta.json');

  const report = validateMasterDb(sourceDbPath);
  if (!report.ok) {
    throw new Error(`Validation failed with ${report.errors.length} error(s): ${report.errors.slice(0, 5).join('; ')}`);
  }

  let version = report.version;
  if (bumpVersion) {
    version += 1;
    const rwSrc = new DatabaseSync(sourceDbPath);
    rwSrc.prepare("INSERT OR REPLACE INTO master_meta (key, value) VALUES ('version', ?)").run(String(version));
    rwSrc.prepare("INSERT OR REPLACE INTO master_meta (key, value) VALUES ('built_at', ?)").run(new Date().toISOString());
    rwSrc.close();
  }

  fs.mkdirSync(assetsDir, { recursive: true });
  if (fs.existsSync(targetDbPath)) fs.rmSync(targetDbPath);

  const src = new DatabaseSync(sourceDbPath, { readOnly: true });
  const dst = new DatabaseSync(targetDbPath);
  dst.exec(fs.readFileSync(schemaPath, 'utf8'));

  const nowIso = new Date().toISOString();

  dst.exec('BEGIN TRANSACTION');
  try {
    const posRows = src.prepare('SELECT code, name_ko, name_ja, sort_order FROM pos_codes').all();
    const insPos = dst.prepare('INSERT OR REPLACE INTO pos_codes (code, name_ko, name_ja, sort_order) VALUES (?, ?, ?, ?)');
    for (const r of posRows) insPos.run(r.code, r.name_ko, r.name_ja, r.sort_order);

    const hanjaRows = src.prepare('SELECT character, on_reading, kun_reading, korean_meaning, stroke_count, jlpt_level FROM hanja').all();
    const insHanja = dst.prepare('INSERT INTO hanja (character, on_reading, kun_reading, korean_meaning, stroke_count, jlpt_level) VALUES (?, ?, ?, ?, ?, ?)');
    for (const r of hanjaRows) insHanja.run(r.character, r.on_reading, r.kun_reading, r.korean_meaning, r.stroke_count, r.jlpt_level);

    const wordRows = src.prepare('SELECT master_id, expression, reading, meaning, jlpt_level, pos_codes, pitch_hint, is_active, created_at, updated_at FROM words WHERE is_active = 1').all();
    const insWord = dst.prepare('INSERT INTO words (master_id, expression, reading, meaning, jlpt_level, pos_codes, pitch_hint, is_active, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)');
    for (const r of wordRows) {
      insWord.run(r.master_id, r.expression, r.reading, r.meaning, r.jlpt_level, r.pos_codes, r.pitch_hint, r.is_active, r.created_at, r.updated_at);
    }

    const exRows = src.prepare(`
      SELECT e.example_id, e.master_id, e.sentence_ruby, e.translation, e.sort_order
      FROM word_examples e
      INNER JOIN words w ON w.master_id = e.master_id
      WHERE w.is_active = 1
    `).all();
    const insEx = dst.prepare('INSERT INTO word_examples (example_id, master_id, sentence_ruby, translation, sort_order) VALUES (?, ?, ?, ?, ?)');
    for (const r of exRows) insEx.run(r.example_id, r.master_id, r.sentence_ruby, r.translation, r.sort_order);

    const insMeta = dst.prepare('INSERT OR REPLACE INTO master_meta (key, value) VALUES (?, ?)');
    insMeta.run('version', String(version));
    insMeta.run('built_at', nowIso);
    insMeta.run('schema_version', '1');

    dst.exec('COMMIT');
  } catch (err) {
    dst.exec('ROLLBACK');
    throw err;
  }

  src.close();
  dst.exec('VACUUM');
  dst.close();

  const dbBuf = fs.readFileSync(targetDbPath);
  const sha256 = crypto.createHash('sha256').update(dbBuf).digest('hex');

  const jlptMap = {};
  for (const row of report.jlptCounts) jlptMap[row.jlpt_level] = row.cnt;

  const meta = {
    version,
    schemaVersion: 1,
    builtAt: nowIso,
    wordCount: report.activeWords,
    exampleCount: report.examples,
    hanjaCount: report.hanja,
    jlptCounts: jlptMap,
    sizeBytes: dbBuf.length,
    sha256,
  };
  fs.writeFileSync(targetMetaPath, JSON.stringify(meta, null, 2), 'utf8');

  return { targetDbPath, targetMetaPath, meta };
}

if (process.argv[1] && path.resolve(process.argv[1]) === path.resolve(import.meta.filename)) {
  const bumpVersion = process.argv.includes('--bump-version');
  const result = exportAndroidAssets({ bumpVersion });
  console.log('Exported Android master assets successfully:');
  console.log(JSON.stringify(result.meta, null, 2));
}
