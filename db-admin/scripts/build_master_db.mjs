import fs from 'node:fs';
import path from 'node:path';
import { DatabaseSync } from 'node:sqlite';

const rootDir = path.resolve(import.meta.dirname, '../..');
const schemaPath = path.join(rootDir, 'data/schema/master_schema.sql');
const wordsSeedPath = path.join(rootDir, 'data/seeds/words.json');
const hanjaSeedPath = path.join(rootDir, 'data/seeds/hanja.json');
const dbPath = path.join(rootDir, 'data/master_source.db');

if (!fs.existsSync(wordsSeedPath) || !fs.existsSync(hanjaSeedPath)) {
  console.error('Seed files not found. Expected data/seeds/words.json and data/seeds/hanja.json');
  process.exit(1);
}

if (fs.existsSync(dbPath)) {
  fs.rmSync(dbPath);
}

const db = new DatabaseSync(dbPath);
const schemaSql = fs.readFileSync(schemaPath, 'utf8');
db.exec(schemaSql);

const hanjaList = JSON.parse(fs.readFileSync(hanjaSeedPath, 'utf8'));
const wordList = JSON.parse(fs.readFileSync(wordsSeedPath, 'utf8'));
const now = Date.now();

db.exec('BEGIN TRANSACTION');
try {
  const insertHanja = db.prepare(`
    INSERT OR REPLACE INTO hanja (character, on_reading, kun_reading, korean_meaning, stroke_count, jlpt_level)
    VALUES (?, ?, ?, ?, ?, ?)
  `);
  for (const h of hanjaList) {
    insertHanja.run(
      h.character,
      h.on_reading || '',
      h.kun_reading || '',
      h.korean_meaning || '',
      Number(h.stroke_count || 0),
      h.jlpt_level || 'NONE'
    );
  }

  const insertWord = db.prepare(`
    INSERT INTO words (master_id, expression, reading, meaning, jlpt_level, pos_codes, pitch_hint, is_active, created_at, updated_at)
    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
  `);
  const insertExample = db.prepare(`
    INSERT INTO word_examples (example_id, master_id, sentence_ruby, translation, sort_order)
    VALUES (?, ?, ?, ?, ?)
  `);

  for (const w of wordList) {
    const isActive = w.is_active === undefined ? 1 : Number(w.is_active ? 1 : 0);
    insertWord.run(
      w.master_id,
      w.expression.trim(),
      w.reading.trim(),
      w.meaning.trim(),
      w.jlpt_level || 'NONE',
      w.pos_codes || 'OTHER',
      w.pitch_hint || '',
      isActive,
      now,
      now
    );
    const examples = Array.isArray(w.examples) ? w.examples : [];
    for (let i = 0; i < examples.length; i++) {
      const ex = examples[i];
      insertExample.run(
        ex.example_id || `EX_${w.master_id}_${i + 1}`,
        w.master_id,
        ex.sentence_ruby.trim(),
        ex.translation.trim(),
        Number(ex.sort_order ?? i)
      );
    }
  }

  const insertMeta = db.prepare('INSERT OR REPLACE INTO master_meta (key, value) VALUES (?, ?)');
  insertMeta.run('version', '1');
  insertMeta.run('built_at', new Date(now).toISOString());
  insertMeta.run('schema_version', '1');

  db.exec('COMMIT');
} catch (err) {
  db.exec('ROLLBACK');
  throw err;
}

db.exec('VACUUM');
db.close();

console.log(`Built master_source.db successfully:`);
console.log(`  - Hanja: ${hanjaList.length}`);
console.log(`  - Words: ${wordList.length}`);
console.log(`  - File:  ${dbPath}`);
