import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { DatabaseSync } from 'node:sqlite';
import { validateMasterDb } from './validate_master_db.mjs';

export function exportAndroidAssets({ rootDir, sourceDbPath: customSourceDbPath, bumpVersion = false } = {}) {
  const baseDir = rootDir || path.resolve(import.meta.dirname, '../..');
  const sourceDbPath = customSourceDbPath
    ? path.resolve(customSourceDbPath)
    : path.join(baseDir, 'data/master_source.db');
  const schemaPath = path.join(baseDir, 'data/schema/master_schema.sql');
  const assetsDir = path.join(baseDir, 'app/src/main/assets');
  const targetDbPath = path.join(assetsDir, 'master_vocab.db');
  const targetMetaPath = path.join(assetsDir, 'master_meta.json');
  const targetDbTmpPath = `${targetDbPath}.tmp`;
  const targetMetaTmpPath = `${targetMetaPath}.tmp`;
  const targetDbBakPath = `${targetDbPath}.bak`;
  const targetMetaBakPath = `${targetMetaPath}.bak`;

  const report = validateMasterDb(sourceDbPath);
  if (!report.ok) {
    const err = new Error(`Validation failed with ${report.errors.length} error(s): ${report.errors.slice(0, 5).join('; ')}`);
    err.status = 400;
    throw err;
  }

  const version = bumpVersion ? report.version + 1 : report.version;
  const nowIso = new Date().toISOString();

  fs.mkdirSync(assetsDir, { recursive: true });
  if (fs.existsSync(targetDbTmpPath)) fs.rmSync(targetDbTmpPath, { force: true });
  if (fs.existsSync(targetMetaTmpPath)) fs.rmSync(targetMetaTmpPath, { force: true });

  let src = null;
  let dst = null;
  let dbBuf = null;
  let renamedDb = false;
  let renamedMeta = false;
  let hadDbBak = false;
  let hadMetaBak = false;
  try {
    src = new DatabaseSync(sourceDbPath, { readOnly: true });
    src.exec('PRAGMA busy_timeout = 5000');

    let posRows;
    let hanjaRows;
    let wordRows;
    let exRows;
    src.exec('BEGIN');
    try {
      posRows = src.prepare('SELECT code, name_ko, name_ja, sort_order FROM pos_codes').all();
      hanjaRows = src.prepare('SELECT character, on_reading, kun_reading, korean_meaning, stroke_count, jlpt_level FROM hanja').all();
      wordRows = src.prepare('SELECT master_id, expression, reading, meaning, jlpt_level, pos_codes, pitch_hint, is_active, created_at, updated_at FROM words WHERE is_active = 1').all();
      exRows = src.prepare(`
        SELECT e.example_id, e.master_id, e.sentence_ruby, e.translation, e.sort_order
        FROM word_examples e
        INNER JOIN words w ON w.master_id = e.master_id
        WHERE w.is_active = 1
      `).all();
      src.exec('COMMIT');
    } catch (err) {
      try { src.exec('ROLLBACK'); } catch {}
      throw err;
    }

    dst = new DatabaseSync(targetDbTmpPath);
    dst.exec('PRAGMA busy_timeout = 5000');
    dst.exec(fs.readFileSync(schemaPath, 'utf8'));

    dst.exec('BEGIN TRANSACTION');
    try {
      const insPos = dst.prepare('INSERT OR REPLACE INTO pos_codes (code, name_ko, name_ja, sort_order) VALUES (?, ?, ?, ?)');
      for (const r of posRows) insPos.run(r.code, r.name_ko, r.name_ja, r.sort_order);

      const insHanja = dst.prepare('INSERT INTO hanja (character, on_reading, kun_reading, korean_meaning, stroke_count, jlpt_level) VALUES (?, ?, ?, ?, ?, ?)');
      for (const r of hanjaRows) insHanja.run(r.character, r.on_reading, r.kun_reading, r.korean_meaning, r.stroke_count, r.jlpt_level);

      const insWord = dst.prepare('INSERT INTO words (master_id, expression, reading, meaning, jlpt_level, pos_codes, pitch_hint, is_active, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)');
      for (const r of wordRows) {
        insWord.run(r.master_id, r.expression, r.reading, r.meaning, r.jlpt_level, r.pos_codes, r.pitch_hint, r.is_active, r.created_at, r.updated_at);
      }

      const insEx = dst.prepare('INSERT INTO word_examples (example_id, master_id, sentence_ruby, translation, sort_order) VALUES (?, ?, ?, ?, ?)');
      for (const r of exRows) insEx.run(r.example_id, r.master_id, r.sentence_ruby, r.translation, r.sort_order);

      const insMeta = dst.prepare('INSERT OR REPLACE INTO master_meta (key, value) VALUES (?, ?)');
      insMeta.run('version', String(version));
      insMeta.run('built_at', nowIso);
      insMeta.run('schema_version', '1');

      dst.exec('COMMIT');
    } catch (err) {
      try { dst.exec('ROLLBACK'); } catch {}
      throw err;
    }

    dst.exec('VACUUM');
    src.close();
    src = null;
    dst.close();
    dst = null;

    dbBuf = fs.readFileSync(targetDbTmpPath);
    const sha256 = crypto.createHash('sha256').update(dbBuf).digest('hex');

    const jlptOrder = ['N5', 'N4', 'N3', 'N2', 'N1', 'NONE'];
    const rawJlptCounts = new Map();
    for (const r of wordRows) {
      const level = r.jlpt_level || 'NONE';
      rawJlptCounts.set(level, (rawJlptCounts.get(level) || 0) + 1);
    }
    const jlptMap = {};
    for (const level of jlptOrder) {
      if (rawJlptCounts.has(level)) {
        jlptMap[level] = rawJlptCounts.get(level);
        rawJlptCounts.delete(level);
      }
    }
    for (const [level, cnt] of rawJlptCounts.entries()) {
      jlptMap[level] = cnt;
    }

    const meta = {
      version,
      schemaVersion: 1,
      builtAt: nowIso,
      wordCount: wordRows.length,
      exampleCount: exRows.length,
      hanjaCount: hanjaRows.length,
      jlptCounts: jlptMap,
      sizeBytes: dbBuf.length,
      sha256,
    };

    fs.writeFileSync(targetMetaTmpPath, JSON.stringify(meta, null, 2), 'utf8');

    // 두 산출물(.db, .json)을 백업 후 교체하고, 모두 성공한 뒤에만 원본 DB 버전을 증가시킵니다.
    if (fs.existsSync(targetDbBakPath)) fs.rmSync(targetDbBakPath, { force: true });
    if (fs.existsSync(targetMetaBakPath)) fs.rmSync(targetMetaBakPath, { force: true });
    try {
      if (fs.existsSync(targetDbPath)) {
        fs.copyFileSync(targetDbPath, targetDbBakPath);
        hadDbBak = true;
      }
      if (fs.existsSync(targetMetaPath)) {
        fs.copyFileSync(targetMetaPath, targetMetaBakPath);
        hadMetaBak = true;
      }
      fs.renameSync(targetDbTmpPath, targetDbPath);
      renamedDb = true;
      fs.renameSync(targetMetaTmpPath, targetMetaPath);
      renamedMeta = true;

      if (bumpVersion) {
        const rwSrc = new DatabaseSync(sourceDbPath);
        try {
          rwSrc.exec('PRAGMA busy_timeout = 5000');
          rwSrc.exec('BEGIN TRANSACTION');
          try {
            rwSrc.prepare("INSERT OR REPLACE INTO master_meta (key, value) VALUES ('version', ?)").run(String(version));
            rwSrc.prepare("INSERT OR REPLACE INTO master_meta (key, value) VALUES ('built_at', ?)").run(nowIso);
            rwSrc.exec('COMMIT');
          } catch (err) {
            try { rwSrc.exec('ROLLBACK'); } catch {}
            throw err;
          }
        } finally {
          try { rwSrc.close(); } catch {}
        }
      }
    } catch (swapErr) {
      if (renamedDb) {
        if (hadDbBak && fs.existsSync(targetDbBakPath)) {
          try { fs.renameSync(targetDbBakPath, targetDbPath); } catch {}
        } else if (!hadDbBak && fs.existsSync(targetDbPath)) {
          try { fs.rmSync(targetDbPath, { force: true }); } catch {}
        }
      }
      if (renamedMeta) {
        if (hadMetaBak && fs.existsSync(targetMetaBakPath)) {
          try { fs.renameSync(targetMetaBakPath, targetMetaPath); } catch {}
        } else if (!hadMetaBak && fs.existsSync(targetMetaPath)) {
          try { fs.rmSync(targetMetaPath, { force: true }); } catch {}
        }
      }
      throw swapErr;
    }

    return { targetDbPath, targetMetaPath, meta };
  } finally {
    if (src) {
      try { src.close(); } catch {}
    }
    if (dst) {
      try { dst.close(); } catch {}
    }
    if (!renamedDb && fs.existsSync(targetDbTmpPath)) {
      try { fs.rmSync(targetDbTmpPath, { force: true }); } catch {}
    }
    if (!renamedMeta && fs.existsSync(targetMetaTmpPath)) {
      try { fs.rmSync(targetMetaTmpPath, { force: true }); } catch {}
    }
    if (fs.existsSync(targetDbBakPath)) {
      try { fs.rmSync(targetDbBakPath, { force: true }); } catch {}
    }
    if (fs.existsSync(targetMetaBakPath)) {
      try { fs.rmSync(targetMetaBakPath, { force: true }); } catch {}
    }
  }
}

if (process.argv[1] && path.resolve(process.argv[1]) === path.resolve(import.meta.filename)) {
  const bumpVersion = process.argv.includes('--bump-version');
  const result = exportAndroidAssets({ bumpVersion });
  console.log('Exported Android master assets successfully:');
  console.log(JSON.stringify(result.meta, null, 2));
}
