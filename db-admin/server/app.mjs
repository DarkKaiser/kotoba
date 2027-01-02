import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import { DatabaseSync } from 'node:sqlite';
import { validateMasterDb, validateRubySyntax, extractUnmarkedKanji } from '../scripts/validate_master_db.mjs';
import { exportAndroidAssets } from '../scripts/export_android_assets.mjs';

const VALID_JLPT = new Set(['N5', 'N4', 'N3', 'N2', 'N1', 'NONE']);
const VALID_MASTER_ID_RE = /^[A-Za-z0-9_-]+$/;
const KANJI_CHAR_RE = /[\u4e00-\u9faf\u3400-\u4dbf]/;
const SINGLE_HANJA_RE = /^[\p{Script=Han}\u3005]$/u;
const KANA_CHAR_RE = /^[\u3040-\u309f\u30a0-\u30ff]$/;

function buildWordRubySnippet(expr, read) {
  const e = String(expr || '').trim();
  const r = String(read || '').trim();
  if (!e || !r || e === r) return e;

  const eChars = Array.from(e);
  const rChars = Array.from(r);

  // 앞쪽 공통 가나 접두사 분리
  let prefixLen = 0;
  while (
    prefixLen < eChars.length - 1
    && prefixLen < rChars.length - 1
    && eChars[prefixLen] === rChars[prefixLen]
    && KANA_CHAR_RE.test(eChars[prefixLen])
  ) {
    prefixLen++;
  }

  // 뒤쪽 공통 가나 접미사(오쿠리가나) 분리
  let suffixLen = 0;
  while (
    suffixLen < eChars.length - prefixLen - 1
    && suffixLen < rChars.length - prefixLen - 1
    && eChars[eChars.length - 1 - suffixLen] === rChars[rChars.length - 1 - suffixLen]
    && KANA_CHAR_RE.test(eChars[eChars.length - 1 - suffixLen])
  ) {
    suffixLen++;
  }

  const prefix = eChars.slice(0, prefixLen).join('');
  const suffix = suffixLen > 0 ? eChars.slice(eChars.length - suffixLen).join('') : '';
  const coreExpr = eChars.slice(prefixLen, eChars.length - suffixLen).join('');
  const coreRead = rChars.slice(prefixLen, rChars.length - suffixLen).join('');

  if (!coreExpr || !coreRead || coreExpr === coreRead) {
    return `${prefix}${coreExpr}${suffix}`;
  }
  return `${prefix}{${coreExpr}|${coreRead}}${suffix}`;
}

function suggestRubyMarkup(db, text, { currentExpression = '', currentReading = '' } = {}) {
  const src = String(text || '');
  if (!src) return { suggested: src, replacedCount: 0, changed: false };

  // 활성 단어 중 한자를 포함한 표기->대표 읽기 사전 구성 (쉬운 급수·ID순 우선)
  const dict = new Map();
  const curExpr = String(currentExpression || '').trim();
  const curRead = String(currentReading || '').trim();
  if (curExpr && curRead && KANJI_CHAR_RE.test(curExpr) && curExpr !== curRead) {
    dict.set(curExpr, buildWordRubySnippet(curExpr, curRead));
  }

  const rows = db.prepare(`
    SELECT expression, reading
    FROM words
    WHERE is_active = 1
    ORDER BY
      CASE jlpt_level
        WHEN 'N5' THEN 1
        WHEN 'N4' THEN 2
        WHEN 'N3' THEN 3
        WHEN 'N2' THEN 4
        WHEN 'N1' THEN 5
        ELSE 6
      END ASC,
      master_id ASC
  `).all();
  for (const r of rows) {
    const expr = String(r.expression || '').trim();
    const read = String(r.reading || '').trim();
    if (!expr || !read || expr === read || !KANJI_CHAR_RE.test(expr)) continue;
    if (!dict.has(expr)) {
      dict.set(expr, buildWordRubySnippet(expr, read));
    }
  }

  const candidatesByFirstChar = new Map();
  for (const expr of dict.keys()) {
    const first = expr[0];
    if (!candidatesByFirstChar.has(first)) candidatesByFirstChar.set(first, []);
    candidatesByFirstChar.get(first).push(expr);
  }
  if (candidatesByFirstChar.size === 0) return { suggested: src, replacedCount: 0, changed: false };
  for (const list of candidatesByFirstChar.values()) {
    list.sort((a, b) => b.length - a.length);
  }

  // 이미 {표기|읽기}로 감싸진 구간은 그대로 보존하고 나머지 일반 텍스트만 변환
  const rubyBlockRe = /\{[^{}]*\}/g;
  let result = '';
  let lastIndex = 0;
  let replacedCount = 0;

  const convertPlainSegment = segment => {
    if (!segment || !KANJI_CHAR_RE.test(segment)) return segment;
    let out = '';
    let i = 0;
    while (i < segment.length) {
      let matchedExpr = null;
      const bucket = candidatesByFirstChar.get(segment[i]);
      if (bucket) {
        for (const expr of bucket) {
          if (segment.startsWith(expr, i)) {
            matchedExpr = expr;
            break;
          }
        }
      }
      if (matchedExpr) {
        out += dict.get(matchedExpr);
        i += matchedExpr.length;
        replacedCount++;
      } else {
        out += segment[i];
        i++;
      }
    }
    return out;
  };

  let m;
  while ((m = rubyBlockRe.exec(src)) !== null) {
    if (m.index > lastIndex) {
      result += convertPlainSegment(src.slice(lastIndex, m.index));
    }
    result += m[0];
    lastIndex = m.index + m[0].length;
  }
  if (lastIndex < src.length) {
    result += convertPlainSegment(src.slice(lastIndex));
  }

  return { suggested: result, replacedCount, changed: result !== src };
}
const MIME_TYPES = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.ico': 'image/x-icon',
};

function sendJson(res, status, data) {
  const body = JSON.stringify(data);
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': Buffer.byteLength(body),
  });
  res.end(body);
}

function sendError(res, status, message, details = null) {
  sendJson(res, status, details ? { error: message, details } : { error: message });
}

class HttpError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

function escapeLike(str) {
  return String(str ?? '').replace(/[\\%_]/g, '\\$&');
}

function isLocalHostname(hostname) {
  const h = String(hostname || '').toLowerCase();
  return h === 'localhost' || h === '127.0.0.1' || h === '::1' || h === '[::1]';
}

function isAllowedHostHeader(hostHeader) {
  if (!hostHeader) return true;
  try {
    const parsed = new URL(`http://${hostHeader}`);
    return isLocalHostname(parsed.hostname);
  } catch {
    return false;
  }
}

function isAllowedOriginHeader(originHeader) {
  if (!originHeader) return true;
  try {
    const parsed = new URL(originHeader);
    return (parsed.protocol === 'http:' || parsed.protocol === 'https:') && isLocalHostname(parsed.hostname);
  } catch {
    return false;
  }
}

function isPathInsideDir(parentDir, targetPath) {
  const rel = path.relative(path.resolve(parentDir), path.resolve(targetPath));
  return Boolean(rel) && !rel.startsWith('..') && !path.isAbsolute(rel);
}

function withTransaction(db, fn) {
  db.exec('BEGIN TRANSACTION');
  try {
    const result = fn();
    db.exec('COMMIT');
    return result;
  } catch (err) {
    try { db.exec('ROLLBACK'); } catch {}
    throw err;
  }
}

function parseActiveFlag(rawValue, fallback = 1) {
  if (rawValue === undefined || rawValue === null || rawValue === '') return fallback;
  if (rawValue === 1 || rawValue === '1' || rawValue === true || rawValue === 'true') return 1;
  if (rawValue === 0 || rawValue === '0' || rawValue === false || rawValue === 'false') return 0;
  throw new HttpError(400, `유효하지 않은 활성 상태 값입니다: ${rawValue}`);
}

function parseStrokeCount(rawValue, fallback = 0) {
  if (rawValue === undefined || rawValue === null || rawValue === '') return fallback;
  const n = Number(rawValue);
  if (!Number.isFinite(n) || n < 0 || n > 64) {
    throw new HttpError(400, `유효하지 않은 획수입니다 (0~64): ${rawValue}`);
  }
  return Math.round(n);
}

function validateAndNormalizePosCodes(db, rawPos, { fallback = null } = {}) {
  const source = rawPos === undefined || rawPos === null || String(rawPos).trim() === ''
    ? fallback
    : String(rawPos);
  if (source === null || source === undefined || String(source).trim() === '') {
    throw new HttpError(400, '품사 코드(pos_codes)를 1개 이상 선택하세요.');
  }
  const requested = Array.from(new Set(
    String(source).split(',').map(s => s.trim().toUpperCase()).filter(Boolean)
  ));
  if (requested.length === 0) {
    throw new HttpError(400, '품사 코드(pos_codes)를 1개 이상 선택하세요.');
  }
  const validPosCodes = new Set(db.prepare('SELECT code FROM pos_codes').all().map(r => r.code));
  const invalid = requested.filter(c => !validPosCodes.has(c));
  if (invalid.length > 0) {
    throw new HttpError(400, `유효하지 않은 품사 코드입니다: ${invalid.join(', ')}`);
  }
  return requested.join(',');
}

async function readJsonBody(req) {
  const chunks = [];
  let size = 0;
  for await (const chunk of req) {
    size += chunk.length;
    if (size > 15 * 1024 * 1024) throw new HttpError(413, 'Payload too large');
    chunks.push(chunk);
  }
  const raw = Buffer.concat(chunks).toString('utf8').trim();
  if (!raw) return {};
  try {
    return JSON.parse(raw);
  } catch {
    throw new HttpError(400, '유효하지 않은 JSON 본문입니다.');
  }
}

function csvEscape(v) {
  const s = String(v ?? '');
  if (/[",\r\n]/.test(s)) return `"${s.replace(/"/g, '""')}"`;
  return s;
}

function extractKanjiChars(text) {
  const seen = new Set();
  const result = [];
  for (const ch of String(text || '')) {
    if (/[\u4e00-\u9faf\u3400-\u4dbf]/.test(ch) && !seen.has(ch)) {
      seen.add(ch);
      result.push(ch);
    }
  }
  return result;
}

function generateNextMasterId(db, jlptLevel) {
  const prefix = VALID_JLPT.has(jlptLevel) ? jlptLevel : 'NONE';
  const rows = db.prepare('SELECT master_id FROM words WHERE master_id LIKE ?').all(`${prefix}_%`);
  let maxNum = 0;
  const re = new RegExp(`^${prefix}_(\\d+)$`);
  for (const r of rows) {
    const m = re.exec(r.master_id);
    if (m) {
      const n = Number(m[1]);
      if (n > maxNum) maxNum = n;
    }
  }
  return `${prefix}_${String(maxNum + 1).padStart(4, '0')}`;
}

function generateNextExampleId(db, masterId) {
  const rows = db.prepare('SELECT example_id FROM word_examples WHERE master_id = ?').all(masterId);
  let maxNum = 0;
  const re = /_(\d+)$/;
  for (const r of rows) {
    const m = re.exec(r.example_id);
    if (m) {
      const n = Number(m[1]);
      if (n > maxNum) maxNum = n;
    }
  }
  return `EX_${masterId}_${maxNum + 1}`;
}

function touchLastModified(db, now = Date.now()) {
  db.prepare("INSERT OR REPLACE INTO master_meta (key, value) VALUES ('last_modified_at', ?)").run(String(now));
  return now;
}

function getAndroidBuiltAtMs(baseDir) {
  const androidMetaPath = path.join(baseDir, 'app/src/main/assets/master_meta.json');
  if (!fs.existsSync(androidMetaPath)) return { androidAssetsMeta: null, builtAtMs: 0 };
  try {
    const androidAssetsMeta = JSON.parse(fs.readFileSync(androidMetaPath, 'utf8'));
    const rawMs = androidAssetsMeta?.builtAt ? Date.parse(androidAssetsMeta.builtAt) : 0;
    return { androidAssetsMeta, builtAtMs: Number.isFinite(rawMs) ? rawMs : 0 };
  } catch {
    return { androidAssetsMeta: null, builtAtMs: 0 };
  }
}

function buildWordFilter(url, baseDir, db, { defaultActive = '1' } = {}) {
  const q = (url.searchParams.get('q') || '').trim();
  const jlpt = (url.searchParams.get('jlpt') || '').trim().toUpperCase();
  const pos = (url.searchParams.get('pos') || '').trim().toUpperCase();
  const active = (url.searchParams.get('active') ?? defaultActive).trim();
  const noExample = url.searchParams.get('noExample') === '1';
  const unmarkedRuby = url.searchParams.get('unmarkedRuby') === '1';
  const rubyError = url.searchParams.get('rubyError') === '1';
  const changedSinceBuild = url.searchParams.get('changedSinceBuild') === '1';
  const includeExamples = url.searchParams.get('includeExamples') === '1';
  const idsParam = (url.searchParams.get('ids') || '').trim();

  const where = [];
  const params = [];

  if (active === '1') where.push('w.is_active = 1');
  else if (active === '0') where.push('w.is_active = 0');

  if (jlpt && VALID_JLPT.has(jlpt)) {
    where.push('w.jlpt_level = ?');
    params.push(jlpt);
  }
  if (pos) {
    where.push("(',' || w.pos_codes || ',') LIKE ? ESCAPE '\\'");
    params.push(`%,${escapeLike(pos)},%`);
  }
  if (q) {
    const like = `%${escapeLike(q)}%`;
    if (includeExamples) {
      where.push(`(
        w.master_id LIKE ? ESCAPE '\\'
        OR w.expression LIKE ? ESCAPE '\\'
        OR w.reading LIKE ? ESCAPE '\\'
        OR w.meaning LIKE ? ESCAPE '\\'
        OR COALESCE(w.pitch_hint, '') LIKE ? ESCAPE '\\'
        OR EXISTS (
          SELECT 1 FROM word_examples e
          WHERE e.master_id = w.master_id
            AND (e.sentence_ruby LIKE ? ESCAPE '\\' OR e.translation LIKE ? ESCAPE '\\')
        )
      )`);
      params.push(like, like, like, like, like, like, like);
    } else {
      where.push("(w.master_id LIKE ? ESCAPE '\\' OR w.expression LIKE ? ESCAPE '\\' OR w.reading LIKE ? ESCAPE '\\' OR w.meaning LIKE ? ESCAPE '\\')");
      params.push(like, like, like, like);
    }
  }
  if (noExample) {
    where.push('NOT EXISTS (SELECT 1 FROM word_examples e WHERE e.master_id = w.master_id)');
  }
  if (unmarkedRuby && db) {
    const exRows = db.prepare('SELECT master_id, sentence_ruby FROM word_examples').all();
    const matchedIds = new Set();
    for (const r of exRows) {
      if (!validateRubySyntax(r.sentence_ruby) && extractUnmarkedKanji(r.sentence_ruby).length > 0) {
        matchedIds.add(r.master_id);
      }
    }
    if (matchedIds.size > 0) {
      const list = Array.from(matchedIds);
      where.push(`w.master_id IN (${list.map(() => '?').join(',')})`);
      params.push(...list);
    } else {
      where.push('1 = 0');
    }
  }
  if (rubyError && db) {
    const exRows = db.prepare('SELECT master_id, sentence_ruby FROM word_examples').all();
    const matchedIds = new Set();
    for (const r of exRows) {
      if (validateRubySyntax(r.sentence_ruby)) {
        matchedIds.add(r.master_id);
      }
    }
    if (matchedIds.size > 0) {
      const list = Array.from(matchedIds);
      where.push(`w.master_id IN (${list.map(() => '?').join(',')})`);
      params.push(...list);
    } else {
      where.push('1 = 0');
    }
  }
  if (changedSinceBuild) {
    const { builtAtMs } = getAndroidBuiltAtMs(baseDir);
    if (builtAtMs > 0) {
      where.push('w.updated_at > ?');
      params.push(builtAtMs);
    }
  }
  if (idsParam) {
    const idList = Array.from(new Set(idsParam.split(',').map(s => s.trim()).filter(Boolean)));
    if (idList.length > 0) {
      where.push(`w.master_id IN (${idList.map(() => '?').join(',')})`);
      params.push(...idList);
    } else {
      where.push('1 = 0');
    }
  }

  return { whereSql: where.length ? `WHERE ${where.join(' AND ')}` : '', params };
}

function buildHanjaFilter(url) {
  const q = (url.searchParams.get('q') || '').trim();
  const jlpt = (url.searchParams.get('jlpt') || '').trim().toUpperCase();
  const missing = (url.searchParams.get('missing') || '').trim().toLowerCase();

  const where = [];
  const params = [];
  if (jlpt && VALID_JLPT.has(jlpt)) {
    where.push('jlpt_level = ?');
    params.push(jlpt);
  }
  if (missing === 'on') {
    where.push("TRIM(COALESCE(on_reading, '')) = ''");
  } else if (missing === 'kun') {
    where.push("TRIM(COALESCE(kun_reading, '')) = ''");
  } else if (missing === 'meaning') {
    where.push("TRIM(COALESCE(korean_meaning, '')) = ''");
  } else if (missing === 'stroke') {
    where.push('COALESCE(stroke_count, 0) <= 0');
  }
  if (q) {
    where.push("(character LIKE ? ESCAPE '\\' OR on_reading LIKE ? ESCAPE '\\' OR kun_reading LIKE ? ESCAPE '\\' OR korean_meaning LIKE ? ESCAPE '\\')");
    const like = `%${escapeLike(q)}%`;
    params.push(like, like, like, like);
  }
  return { whereSql: where.length ? `WHERE ${where.join(' AND ')}` : '', params };
}

function buildHanjaUsageCountMap(db) {
  const map = new Map();
  const rows = db.prepare('SELECT expression FROM words WHERE is_active = 1').all();
  for (const r of rows) {
    const chars = extractKanjiChars(r.expression);
    for (const ch of chars) {
      map.set(ch, (map.get(ch) || 0) + 1);
    }
  }
  return map;
}

export function createAdminServer({ rootDir, dbPath, publicDir } = {}) {
  const baseDir = rootDir || path.resolve(import.meta.dirname, '../..');
  const resolvedDbPath = dbPath || path.join(baseDir, 'data/master_source.db');
  const resolvedPublicDir = publicDir || path.join(import.meta.dirname, '../public');

  if (!fs.existsSync(resolvedDbPath)) {
    throw new Error(`Master DB not found at ${resolvedDbPath}`);
  }

  const backupDir = path.join(path.dirname(resolvedDbPath), '.backups');
  const MAX_BACKUPS = 10;
  const backupMetaCache = new Map();

  let db = new DatabaseSync(resolvedDbPath);
  db.exec('PRAGMA foreign_keys = ON');
  db.exec('PRAGMA busy_timeout = 5000');

  let cachedAuditSummary = null;
  let cachedAuditKey = null;

  function invalidateAuditCache() {
    cachedAuditSummary = null;
    cachedAuditKey = null;
  }

  function touchAndInvalidate(now = Date.now()) {
    invalidateAuditCache();
    return touchLastModified(db, now);
  }

  function formatBackupTimestamp(date = new Date()) {
    const pad = (n, w = 2) => String(n).padStart(w, '0');
    return `${date.getFullYear()}${pad(date.getMonth() + 1)}${pad(date.getDate())}_${pad(date.getHours())}${pad(date.getMinutes())}${pad(date.getSeconds())}_${pad(date.getMilliseconds(), 3)}`;
  }

  function inspectBackupSummary(fullPath, filename, stat) {
    const cacheKey = `${filename}:${stat.size}:${stat.mtimeMs}`;
    if (backupMetaCache.has(cacheKey)) return backupMetaCache.get(cacheKey);
    let summary = null;
    let snapDb = null;
    try {
      snapDb = new DatabaseSync(fullPath, { readOnly: true });
      const verRow = snapDb.prepare("SELECT value FROM master_meta WHERE key = 'version'").get();
      const activeWords = snapDb.prepare('SELECT COUNT(*) as c FROM words WHERE is_active = 1').get().c;
      const activeExamples = snapDb.prepare(`
        SELECT COUNT(*) as c
        FROM word_examples e
        INNER JOIN words w ON w.master_id = e.master_id
        WHERE w.is_active = 1
      `).get().c;
      const hanja = snapDb.prepare('SELECT COUNT(*) as c FROM hanja').get().c;
      summary = {
        version: Number(verRow?.value || 1),
        activeWords,
        activeExamples,
        hanja,
      };
    } catch {
      summary = null;
    } finally {
      try { snapDb?.close(); } catch {}
    }
    backupMetaCache.set(cacheKey, summary);
    return summary;
  }

  function listDbBackups() {
    if (!fs.existsSync(backupDir)) return [];
    const files = fs.readdirSync(backupDir)
      .filter(f => /^master_source_[\w-]+\.db$/.test(f));
    const aliveNames = new Set(files);
    for (const key of backupMetaCache.keys()) {
      const name = key.split(':')[0];
      if (!aliveNames.has(name)) backupMetaCache.delete(key);
    }
    return files
      .map(filename => {
        const fullPath = path.join(backupDir, filename);
        const stat = fs.statSync(fullPath);
        return {
          filename,
          sizeBytes: stat.size,
          createdAt: stat.mtimeMs,
          summary: inspectBackupSummary(fullPath, filename, stat),
        };
      })
      .sort((a, b) => b.createdAt - a.createdAt || b.filename.localeCompare(a.filename));
  }

  let backupSeq = 0;

  function createDbBackup(tag = 'import', { preserveFilename = null } = {}) {
    fs.mkdirSync(backupDir, { recursive: true });
    const safeTag = String(tag || 'import').replace(/[^a-zA-Z0-9_-]/g, '');
    const stamp = formatBackupTimestamp();
    let filename = `master_source_${stamp}_${safeTag}.db`;
    let targetPath = path.join(backupDir, filename);
    while (fs.existsSync(targetPath)) {
      backupSeq += 1;
      filename = `master_source_${stamp}_${backupSeq}_${safeTag}.db`;
      targetPath = path.join(backupDir, filename);
    }
    const escapedTarget = targetPath.replace(/'/g, "''");
    db.exec(`VACUUM INTO '${escapedTarget}'`);

    const all = listDbBackups();
    if (all.length > MAX_BACKUPS) {
      const removable = preserveFilename ? all.filter(item => item.filename !== preserveFilename) : all;
      const keepLimit = preserveFilename ? MAX_BACKUPS - 1 : MAX_BACKUPS;
      for (const old of removable.slice(Math.max(0, keepLimit))) {
        try { fs.rmSync(path.join(backupDir, old.filename), { force: true }); } catch {}
      }
    }
    return filename;
  }

  function validateBackupFile(filePath) {
    let checkDb = null;
    try {
      checkDb = new DatabaseSync(filePath, { readOnly: true });
      checkDb.exec('PRAGMA busy_timeout = 5000');
      const qc = checkDb.prepare('PRAGMA quick_check').get();
      const qcVal = qc ? Object.values(qc)[0] : '';
      if (String(qcVal).toLowerCase() !== 'ok') {
        throw new HttpError(400, `손상된 백업 파일입니다 (quick_check: ${qcVal || 'unknown'}).`);
      }
      const tables = new Set(
        checkDb.prepare("SELECT name FROM sqlite_master WHERE type = 'table'").all().map(r => r.name)
      );
      const requiredTables = ['words', 'word_examples', 'hanja', 'master_meta', 'pos_codes'];
      const missingTables = requiredTables.filter(t => !tables.has(t));
      if (missingTables.length > 0) {
        throw new HttpError(400, `백업 파일에 필수 테이블이 없습니다: ${missingTables.join(', ')}`);
      }
    } catch (err) {
      if (err instanceof HttpError) throw err;
      throw new HttpError(400, `유효하지 않은 SQLite 백업 파일입니다: ${err.message}`);
    } finally {
      try { checkDb?.close(); } catch {}
    }
  }

  function lookupHanjaForText(text) {
    const chars = extractKanjiChars(text);
    const stmt = db.prepare('SELECT * FROM hanja WHERE character = ?');
    return chars.map(ch => {
      const row = stmt.get(ch);
      return row ? { ...row, found: true } : { character: ch, on_reading: '', kun_reading: '', korean_meaning: '', stroke_count: 0, jlpt_level: 'NONE', found: false };
    });
  }

  const server = http.createServer(async (req, res) => {
    try {
      if (!isAllowedHostHeader(req.headers.host)) {
        return sendError(res, 403, '로컬 호스트 요청만 허용됩니다.');
      }
      const url = new URL(req.url, 'http://localhost');
      const pathname = url.pathname;
      const method = req.method || 'GET';

      if (pathname.startsWith('/api/') && (method === 'POST' || method === 'PUT' || method === 'DELETE')) {
        if (!isAllowedOriginHeader(req.headers.origin)) {
          return sendError(res, 403, '허용되지 않은 Origin의 요청입니다.');
        }
      }

      // --- API Routes ---
      if (pathname === '/api/meta' && method === 'GET') {
        const metaRows = db.prepare('SELECT key, value FROM master_meta').all();
        const metaMap = Object.fromEntries(metaRows.map(r => [r.key, r.value]));
        const posCodes = db.prepare('SELECT code, name_ko, name_ja, sort_order FROM pos_codes ORDER BY sort_order').all();
        const counts = {
          totalWords: db.prepare('SELECT COUNT(*) as c FROM words').get().c,
          activeWords: db.prepare('SELECT COUNT(*) as c FROM words WHERE is_active = 1').get().c,
          inactiveWords: db.prepare('SELECT COUNT(*) as c FROM words WHERE is_active = 0').get().c,
          examples: db.prepare('SELECT COUNT(*) as c FROM word_examples').get().c,
          activeExamples: db.prepare(`
            SELECT COUNT(*) as c
            FROM word_examples e
            INNER JOIN words w ON w.master_id = e.master_id
            WHERE w.is_active = 1
          `).get().c,
          hanja: db.prepare('SELECT COUNT(*) as c FROM hanja').get().c,
        };
        const lastWordUpdatedAt = db.prepare('SELECT COALESCE(MAX(updated_at), 0) as m FROM words').get().m;
        const lastMetaModifiedAt = Number(metaMap.last_modified_at || 0);
        const lastUpdatedAt = Math.max(lastWordUpdatedAt, Number.isFinite(lastMetaModifiedAt) ? lastMetaModifiedAt : 0);
        const { androidAssetsMeta, builtAtMs: validBuiltAtMs } = getAndroidBuiltAtMs(baseDir);
        const hasUnbuiltChanges = !androidAssetsMeta
          || Number(metaMap.version || 1) !== Number(androidAssetsMeta.version || 0)
          || lastUpdatedAt > validBuiltAtMs
          || counts.activeWords !== androidAssetsMeta.wordCount
          || counts.activeExamples !== androidAssetsMeta.exampleCount
          || counts.hanja !== androidAssetsMeta.hanjaCount;

        const recentChangesTotal = validBuiltAtMs > 0
          ? db.prepare('SELECT COUNT(*) as c FROM words WHERE updated_at > ?').get(validBuiltAtMs).c
          : 0;
        const recentChangesItems = validBuiltAtMs > 0
          ? db.prepare(`
              SELECT master_id, expression, reading, meaning, jlpt_level, is_active, updated_at
              FROM words
              WHERE updated_at > ?
              ORDER BY updated_at DESC
              LIMIT 20
            `).all(validBuiltAtMs)
          : [];

        const auditCacheKey = `${lastUpdatedAt}:${counts.activeWords}:${counts.activeExamples}:${counts.hanja}`;
        let auditSummary = cachedAuditKey === auditCacheKey ? cachedAuditSummary : null;
        if (!auditSummary) {
          try {
            const auditReport = validateMasterDb(resolvedDbPath);
            auditSummary = {
              ok: auditReport.ok,
              errorCount: auditReport.errors.length,
              warningCount: auditReport.warnings.length,
              missingKanjiCount: auditReport.missingKanjiCount,
              unmarkedRubyCount: auditReport.unmarkedRubyCount || 0,
            };
            cachedAuditSummary = auditSummary;
            cachedAuditKey = auditCacheKey;
          } catch {
            auditSummary = null;
          }
        }

        return sendJson(res, 200, {
          masterMeta: metaMap,
          posCodes,
          counts,
          lastUpdatedAt,
          hasUnbuiltChanges,
          androidAssetsMeta,
          recentChanges: {
            totalCount: recentChangesTotal,
            items: recentChangesItems,
          },
          auditSummary,
        });
      }

      if (pathname === '/api/words/ids' && method === 'GET') {
        const { whereSql, params } = buildWordFilter(url, baseDir, db, { defaultActive: '1' });
        const rows = db.prepare(`SELECT w.master_id FROM words w ${whereSql} ORDER BY w.master_id ASC`).all(...params);
        const ids = rows.map(r => r.master_id);
        return sendJson(res, 200, { ids, total: ids.length });
      }

      if (pathname === '/api/words' && method === 'GET') {
        const sort = (url.searchParams.get('sort') || 'id').trim();
        const rawDir = (url.searchParams.get('dir') || '').trim().toLowerCase();
        const dir = rawDir === 'asc' || rawDir === 'desc'
          ? rawDir
          : (sort === 'updated' ? 'desc' : 'asc');
        const sqlDir = dir === 'desc' ? 'DESC' : 'ASC';
        const page = Math.max(1, Math.floor(Number(url.searchParams.get('page') || 1)) || 1);
        const pageSize = Math.min(200, Math.max(10, Math.floor(Number(url.searchParams.get('pageSize') || 50)) || 50));

        const { whereSql, params } = buildWordFilter(url, baseDir, db, { defaultActive: '1' });

        const orderMap = {
          id: `w.master_id ${sqlDir}`,
          expression: `w.expression ${sqlDir}, w.master_id ASC`,
          reading: `w.reading ${sqlDir}, w.master_id ASC`,
          updated: `w.updated_at ${sqlDir}, w.master_id ASC`,
          example_count: `example_count ${sqlDir}, w.master_id ASC`,
          jlpt: `CASE w.jlpt_level WHEN 'N5' THEN 1 WHEN 'N4' THEN 2 WHEN 'N3' THEN 3 WHEN 'N2' THEN 4 WHEN 'N1' THEN 5 ELSE 6 END ${sqlDir}, w.master_id ASC`,
        };
        const orderSql = orderMap[sort] || orderMap.id;

        const total = db.prepare(`SELECT COUNT(*) as c FROM words w ${whereSql}`).get(...params).c;
        const totalPages = Math.max(1, Math.ceil(total / pageSize));
        const safePage = Math.min(page, totalPages);
        const offset = (safePage - 1) * pageSize;
        const rawItems = db.prepare(`
          SELECT w.*,
                 (SELECT COUNT(*) FROM word_examples e WHERE e.master_id = w.master_id) AS example_count
          FROM words w
          ${whereSql}
          ORDER BY ${orderSql}
          LIMIT ? OFFSET ?
        `).all(...params, pageSize, offset);

        const pageIds = rawItems.map(w => w.master_id);
        const rubyStatsMap = new Map();
        if (pageIds.length > 0) {
          const exRows = db.prepare(`
            SELECT master_id, sentence_ruby
            FROM word_examples
            WHERE master_id IN (${pageIds.map(() => '?').join(',')})
          `).all(...pageIds);
          for (const ex of exRows) {
            let st = rubyStatsMap.get(ex.master_id);
            if (!st) {
              st = { errorCount: 0, unmarkedCount: 0 };
              rubyStatsMap.set(ex.master_id, st);
            }
            if (validateRubySyntax(ex.sentence_ruby)) {
              st.errorCount++;
            } else if (extractUnmarkedKanji(ex.sentence_ruby).length > 0) {
              st.unmarkedCount++;
            }
          }
        }

        const items = rawItems.map(w => {
          const st = rubyStatsMap.get(w.master_id) || { errorCount: 0, unmarkedCount: 0 };
          const rubyStatus = st.errorCount > 0 ? 'error' : (st.unmarkedCount > 0 ? 'unmarked' : 'ok');
          return {
            ...w,
            ruby_status: rubyStatus,
            ruby_error_count: st.errorCount,
            unmarked_ruby_count: st.unmarkedCount,
          };
        });

        return sendJson(res, 200, { items, total, page: safePage, pageSize, totalPages, sort, dir });
      }

      if (pathname === '/api/words' && method === 'POST') {
        const body = await readJsonBody(req);
        const expression = (body.expression || '').trim();
        const reading = (body.reading || '').trim();
        const meaning = (body.meaning || '').trim();
        const jlpt = (body.jlpt_level || 'NONE').trim().toUpperCase();
        const posCodes = validateAndNormalizePosCodes(db, body.pos_codes, { fallback: 'NOUN' });
        const pitchHint = (body.pitch_hint || '').trim();
        const isActive = parseActiveFlag(body.is_active, 1);

        if (!expression || !reading || !meaning) {
          return sendError(res, 400, '표기(expression), 읽기(reading), 뜻(meaning)은 필수입니다.');
        }
        if (!VALID_JLPT.has(jlpt)) {
          return sendError(res, 400, `유효하지 않은 JLPT 급수입니다: ${jlpt}`);
        }

        const rawMasterId = (body.master_id || '').trim();
        if (rawMasterId && !VALID_MASTER_ID_RE.test(rawMasterId)) {
          return sendError(res, 400, "Master ID는 영문, 숫자, '_', '-'만 사용할 수 있습니다.");
        }
        const masterId = rawMasterId || generateNextMasterId(db, jlpt);
        const dup = db.prepare('SELECT master_id FROM words WHERE master_id = ?').get(masterId);
        if (dup) return sendError(res, 409, `이미 존재하는 master_id입니다: ${masterId}`);

        const examples = Array.isArray(body.examples) ? body.examples : [];
        for (const ex of examples) {
          const rubyErr = validateRubySyntax(ex.sentence_ruby);
          if (rubyErr) return sendError(res, 400, `후리가나 문법 오류: ${rubyErr}`);
          if (!ex.translation?.trim()) return sendError(res, 400, '예문 한국어 번역은 필수입니다.');
        }

        const now = Date.now();
        withTransaction(db, () => {
          db.prepare(`
            INSERT INTO words (master_id, expression, reading, meaning, jlpt_level, pos_codes, pitch_hint, is_active, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          `).run(masterId, expression, reading, meaning, jlpt, posCodes, pitchHint, isActive, now, now);

          const insEx = db.prepare(`
            INSERT INTO word_examples (example_id, master_id, sentence_ruby, translation, sort_order)
            VALUES (?, ?, ?, ?, ?)
          `);
          examples.forEach((ex, idx) => {
            insEx.run(`EX_${masterId}_${idx + 1}`, masterId, ex.sentence_ruby.trim(), ex.translation.trim(), idx);
          });
          touchAndInvalidate(now);
        });

        const created = db.prepare('SELECT * FROM words WHERE master_id = ?').get(masterId);
        const exList = db.prepare('SELECT * FROM word_examples WHERE master_id = ? ORDER BY sort_order, example_id').all(masterId);
        return sendJson(res, 201, { ...created, examples: exList, hanja: lookupHanjaForText(created.expression) });
      }

      if (pathname === '/api/words/check-duplicate' && method === 'GET') {
        const expression = (url.searchParams.get('expression') || '').trim();
        const reading = (url.searchParams.get('reading') || '').trim();
        const excludeId = (url.searchParams.get('excludeId') || '').trim();
        if (!expression || !reading) {
          return sendJson(res, 200, { duplicates: [] });
        }
        const rows = excludeId
          ? db.prepare(`
              SELECT master_id, expression, reading, meaning, jlpt_level, is_active
              FROM words
              WHERE expression = ? AND reading = ? AND master_id != ?
              ORDER BY is_active DESC, master_id ASC
            `).all(expression, reading, excludeId)
          : db.prepare(`
              SELECT master_id, expression, reading, meaning, jlpt_level, is_active
              FROM words
              WHERE expression = ? AND reading = ?
              ORDER BY is_active DESC, master_id ASC
            `).all(expression, reading);
        return sendJson(res, 200, { duplicates: rows });
      }

      if (pathname === '/api/words/bulk' && method === 'POST') {
        const body = await readJsonBody(req);
        const action = String(body.action || '').trim();
        const now = Date.now();
        const failed = [];
        let updated = 0;

        if (action === 'restore_fields') {
          const previousList = Array.isArray(body.previous) ? body.previous : [];
          if (previousList.length === 0) {
            return sendError(res, 400, '복원할 이전 값 목록(previous)이 비어 있습니다.');
          }
          const validPosCodes = new Set(db.prepare('SELECT code FROM pos_codes').all().map(r => r.code));
          const existsStmt = db.prepare('SELECT master_id, jlpt_level, pos_codes, is_active FROM words WHERE master_id = ?');
          const updStmt = db.prepare('UPDATE words SET jlpt_level = ?, pos_codes = ?, is_active = ?, updated_at = ? WHERE master_id = ?');
          db.exec('BEGIN TRANSACTION');
          try {
            for (const item of previousList) {
              const id = String(item?.masterId || '').trim();
              if (!id) continue;
              const existing = existsStmt.get(id);
              if (!existing) {
                failed.push({ masterId: id, reason: '단어를 찾을 수 없음' });
                continue;
              }
              let nextJlpt = existing.jlpt_level;
              if (item.jlpt_level !== undefined) {
                const candidate = String(item.jlpt_level).trim().toUpperCase();
                if (!VALID_JLPT.has(candidate)) {
                  failed.push({ masterId: id, reason: `유효하지 않은 JLPT 급수: ${candidate}` });
                  continue;
                }
                nextJlpt = candidate;
              }
              let nextPos = existing.pos_codes;
              if (item.pos_codes !== undefined) {
                const reqPos = String(item.pos_codes).split(',').map(s => s.trim().toUpperCase()).filter(Boolean);
                const invalidPos = reqPos.filter(c => !validPosCodes.has(c));
                if (reqPos.length === 0 || invalidPos.length > 0) {
                  failed.push({ masterId: id, reason: `유효하지 않은 품사 코드: ${invalidPos.join(', ')}` });
                  continue;
                }
                nextPos = Array.from(new Set(reqPos)).join(',');
              }
              let nextActive = existing.is_active;
              if (item.is_active !== undefined) {
                nextActive = Number(item.is_active) === 0 || item.is_active === false ? 0 : 1;
              }
              updStmt.run(nextJlpt, nextPos, nextActive, now, id);
              updated++;
            }
            if (updated > 0) touchAndInvalidate(now);
            db.exec('COMMIT');
          } catch (err) {
            db.exec('ROLLBACK');
            throw err;
          }
          return sendJson(res, 200, { ok: true, action, updated, failed });
        }

        const masterIds = Array.isArray(body.masterIds)
          ? Array.from(new Set(body.masterIds.map(id => String(id || '').trim()).filter(Boolean)))
          : [];
        if (masterIds.length === 0) {
          return sendError(res, 400, '일괄 처리할 단어를 1개 이상 선택하세요.');
        }

        if (action === 'set_jlpt') {
          const jlptLevel = String(body.jlptLevel || '').trim().toUpperCase();
          if (!VALID_JLPT.has(jlptLevel)) {
            return sendError(res, 400, `유효하지 않은 JLPT 급수입니다: ${jlptLevel}`);
          }
          const existsStmt = db.prepare('SELECT master_id, jlpt_level FROM words WHERE master_id = ?');
          const updStmt = db.prepare('UPDATE words SET jlpt_level = ?, updated_at = ? WHERE master_id = ?');
          const previous = [];
          let unchanged = 0;
          db.exec('BEGIN TRANSACTION');
          try {
            for (const id of masterIds) {
              const row = existsStmt.get(id);
              if (!row) {
                failed.push({ masterId: id, reason: '단어를 찾을 수 없음' });
                continue;
              }
              if (row.jlpt_level === jlptLevel) {
                unchanged++;
                continue;
              }
              previous.push({ masterId: id, jlpt_level: row.jlpt_level });
              updStmt.run(jlptLevel, now, id);
              updated++;
            }
            if (updated > 0) touchAndInvalidate(now);
            db.exec('COMMIT');
          } catch (err) {
            db.exec('ROLLBACK');
            throw err;
          }
          return sendJson(res, 200, { ok: true, action, jlptLevel, updated, unchanged, failed, previous });
        }

        if (action === 'activate' || action === 'deactivate') {
          const nextActive = action === 'activate' ? 1 : 0;
          const existsStmt = db.prepare('SELECT master_id, is_active FROM words WHERE master_id = ?');
          const updStmt = db.prepare('UPDATE words SET is_active = ?, updated_at = ? WHERE master_id = ?');
          const previous = [];
          let unchanged = 0;
          db.exec('BEGIN TRANSACTION');
          try {
            for (const id of masterIds) {
              const row = existsStmt.get(id);
              if (!row) {
                failed.push({ masterId: id, reason: '단어를 찾을 수 없음' });
                continue;
              }
              if (Number(row.is_active) === nextActive) {
                unchanged++;
                continue;
              }
              previous.push({ masterId: id, is_active: Number(row.is_active) });
              updStmt.run(nextActive, now, id);
              updated++;
            }
            if (updated > 0) touchAndInvalidate(now);
            db.exec('COMMIT');
          } catch (err) {
            db.exec('ROLLBACK');
            throw err;
          }
          return sendJson(res, 200, { ok: true, action, updated, unchanged, failed, previous });
        }

        if (action === 'set_pos') {
          const validPosCodes = new Set(db.prepare('SELECT code FROM pos_codes').all().map(r => r.code));
          const requestedPos = String(body.posCodes || '').split(',').map(s => s.trim().toUpperCase()).filter(Boolean);
          if (requestedPos.length === 0) {
            return sendError(res, 400, '변경할 품사를 1개 이상 선택하세요.');
          }
          const invalidPos = requestedPos.filter(c => !validPosCodes.has(c));
          if (invalidPos.length > 0) {
            return sendError(res, 400, `유효하지 않은 품사 코드입니다: ${invalidPos.join(', ')}`);
          }
          const normalizedPos = Array.from(new Set(requestedPos)).join(',');
          const existsStmt = db.prepare('SELECT master_id, pos_codes FROM words WHERE master_id = ?');
          const updStmt = db.prepare('UPDATE words SET pos_codes = ?, updated_at = ? WHERE master_id = ?');
          const previous = [];
          let unchanged = 0;
          db.exec('BEGIN TRANSACTION');
          try {
            for (const id of masterIds) {
              const row = existsStmt.get(id);
              if (!row) {
                failed.push({ masterId: id, reason: '단어를 찾을 수 없음' });
                continue;
              }
              if (String(row.pos_codes || '') === normalizedPos) {
                unchanged++;
                continue;
              }
              previous.push({ masterId: id, pos_codes: row.pos_codes });
              updStmt.run(normalizedPos, now, id);
              updated++;
            }
            if (updated > 0) touchAndInvalidate(now);
            db.exec('COMMIT');
          } catch (err) {
            db.exec('ROLLBACK');
            throw err;
          }
          return sendJson(res, 200, { ok: true, action, posCodes: normalizedPos, updated, unchanged, failed, previous });
        }

        return sendError(res, 400, `지원하지 않는 일괄 작업입니다: ${action}`);
      }

      const wordMatch = pathname.match(/^\/api\/words\/([^/]+)$/);
      if (wordMatch) {
        const masterId = decodeURIComponent(wordMatch[1]);
        if (method === 'GET') {
          const word = db.prepare('SELECT * FROM words WHERE master_id = ?').get(masterId);
          if (!word) return sendError(res, 404, '단어를 찾을 수 없습니다.');
          const examples = db.prepare('SELECT * FROM word_examples WHERE master_id = ? ORDER BY sort_order, example_id').all(masterId);
          return sendJson(res, 200, { ...word, examples, hanja: lookupHanjaForText(word.expression) });
        }
        if (method === 'PUT') {
          const existing = db.prepare('SELECT * FROM words WHERE master_id = ?').get(masterId);
          if (!existing) return sendError(res, 404, '단어를 찾을 수 없습니다.');
          const body = await readJsonBody(req);
          const expression = (body.expression ?? existing.expression).trim();
          const reading = (body.reading ?? existing.reading).trim();
          const meaning = (body.meaning ?? existing.meaning).trim();
          const jlpt = (body.jlpt_level ?? existing.jlpt_level).trim().toUpperCase();
          const posCodes = body.pos_codes === undefined
            ? String(existing.pos_codes || '').trim().toUpperCase()
            : validateAndNormalizePosCodes(db, body.pos_codes);
          const pitchHint = (body.pitch_hint ?? existing.pitch_hint).trim();
          const isActive = parseActiveFlag(body.is_active, Number(existing.is_active));

          if (!expression || !reading || !meaning) {
            return sendError(res, 400, '표기, 읽기, 뜻은 비어 있을 수 없습니다.');
          }
          if (!VALID_JLPT.has(jlpt)) return sendError(res, 400, `유효하지 않은 JLPT 급수: ${jlpt}`);

          const unchanged = existing.expression === expression
            && existing.reading === reading
            && existing.meaning === meaning
            && existing.jlpt_level === jlpt
            && String(existing.pos_codes || '') === posCodes
            && String(existing.pitch_hint || '') === pitchHint
            && Number(existing.is_active) === Number(isActive);

          if (unchanged) {
            const examples = db.prepare('SELECT * FROM word_examples WHERE master_id = ? ORDER BY sort_order, example_id').all(masterId);
            return sendJson(res, 200, { ...existing, examples, hanja: lookupHanjaForText(existing.expression), unchanged: true });
          }

          const now = Date.now();
          withTransaction(db, () => {
            db.prepare(`
              UPDATE words
              SET expression = ?, reading = ?, meaning = ?, jlpt_level = ?, pos_codes = ?, pitch_hint = ?, is_active = ?, updated_at = ?
              WHERE master_id = ?
            `).run(expression, reading, meaning, jlpt, posCodes, pitchHint, isActive, now, masterId);
            touchAndInvalidate(now);
          });

          const updated = db.prepare('SELECT * FROM words WHERE master_id = ?').get(masterId);
          const examples = db.prepare('SELECT * FROM word_examples WHERE master_id = ? ORDER BY sort_order, example_id').all(masterId);
          return sendJson(res, 200, { ...updated, examples, hanja: lookupHanjaForText(updated.expression), unchanged: false });
        }
        if (method === 'DELETE') {
          const existing = db.prepare('SELECT * FROM words WHERE master_id = ?').get(masterId);
          if (!existing) return sendError(res, 404, '단어를 찾을 수 없습니다.');
          const hard = url.searchParams.get('hard') === '1';
          if (hard) {
            withTransaction(db, () => {
              db.prepare('DELETE FROM words WHERE master_id = ?').run(masterId);
              touchAndInvalidate();
            });
            return sendJson(res, 200, { deleted: true, hard: true, master_id: masterId });
          } else {
            const now = Date.now();
            withTransaction(db, () => {
              db.prepare('UPDATE words SET is_active = 0, updated_at = ? WHERE master_id = ?').run(now, masterId);
              touchAndInvalidate(now);
            });
            return sendJson(res, 200, { deleted: true, hard: false, master_id: masterId });
          }
        }
      }

      const wordExReorderMatch = pathname.match(/^\/api\/words\/([^/]+)\/examples\/reorder$/);
      if (wordExReorderMatch && method === 'PUT') {
        const masterId = decodeURIComponent(wordExReorderMatch[1]);
        const word = db.prepare('SELECT master_id FROM words WHERE master_id = ?').get(masterId);
        if (!word) return sendError(res, 404, '단어를 찾을 수 없습니다.');
        const body = await readJsonBody(req);
        const exampleIds = Array.isArray(body.exampleIds)
          ? Array.from(new Set(body.exampleIds.map(s => String(s || '').trim()).filter(Boolean)))
          : [];
        if (exampleIds.length === 0) {
          return sendError(res, 400, '정렬할 예문 ID 목록(exampleIds)이 비어 있습니다.');
        }
        const existingRows = db.prepare('SELECT example_id FROM word_examples WHERE master_id = ?').all(masterId);
        const existingSet = new Set(existingRows.map(r => r.example_id));
        if (exampleIds.length !== existingSet.size || exampleIds.some(id => !existingSet.has(id))) {
          return sendError(res, 400, '요청한 예문 ID 목록이 해당 단어의 예문과 일치하지 않습니다.');
        }
        const now = Date.now();
        withTransaction(db, () => {
          const updOrder = db.prepare('UPDATE word_examples SET sort_order = ? WHERE example_id = ? AND master_id = ?');
          exampleIds.forEach((exId, idx) => {
            updOrder.run(idx, exId, masterId);
          });
          db.prepare('UPDATE words SET updated_at = ? WHERE master_id = ?').run(now, masterId);
          touchAndInvalidate(now);
        });
        const examples = db.prepare('SELECT * FROM word_examples WHERE master_id = ? ORDER BY sort_order, example_id').all(masterId);
        return sendJson(res, 200, { ok: true, examples });
      }

      const wordExMatch = pathname.match(/^\/api\/words\/([^/]+)\/examples$/);
      if (wordExMatch && method === 'POST') {
        const masterId = decodeURIComponent(wordExMatch[1]);
        const word = db.prepare('SELECT master_id FROM words WHERE master_id = ?').get(masterId);
        if (!word) return sendError(res, 404, '단어를 찾을 수 없습니다.');
        const body = await readJsonBody(req);
        const sentenceRuby = (body.sentence_ruby || '').trim();
        const translation = (body.translation || '').trim();
        const rubyErr = validateRubySyntax(sentenceRuby);
        if (rubyErr) return sendError(res, 400, `후리가나 문법 오류: ${rubyErr}`);
        if (!translation) return sendError(res, 400, '예문 한국어 번역은 필수입니다.');

        const exampleId = generateNextExampleId(db, masterId);
        const maxOrder = db.prepare('SELECT COALESCE(MAX(sort_order), -1) as m FROM word_examples WHERE master_id = ?').get(masterId).m;
        const sortOrder = body.sort_order ?? (maxOrder + 1);
        const now = Date.now();
        withTransaction(db, () => {
          db.prepare(`
            INSERT INTO word_examples (example_id, master_id, sentence_ruby, translation, sort_order)
            VALUES (?, ?, ?, ?, ?)
          `).run(exampleId, masterId, sentenceRuby, translation, Number(sortOrder));
          db.prepare('UPDATE words SET updated_at = ? WHERE master_id = ?').run(now, masterId);
          touchAndInvalidate(now);
        });

        const created = db.prepare('SELECT * FROM word_examples WHERE example_id = ?').get(exampleId);
        return sendJson(res, 201, created);
      }

      const exMatch = pathname.match(/^\/api\/examples\/([^/]+)$/);
      if (exMatch) {
        const exampleId = decodeURIComponent(exMatch[1]);
        const existing = db.prepare('SELECT * FROM word_examples WHERE example_id = ?').get(exampleId);
        if (!existing) return sendError(res, 404, '예문을 찾을 수 없습니다.');

        if (method === 'PUT') {
          const body = await readJsonBody(req);
          const sentenceRuby = (body.sentence_ruby ?? existing.sentence_ruby).trim();
          const translation = (body.translation ?? existing.translation).trim();
          const sortOrder = Number(body.sort_order ?? existing.sort_order);
          if (!Number.isFinite(sortOrder)) return sendError(res, 400, '유효하지 않은 예문 순서 값입니다.');
          const rubyErr = validateRubySyntax(sentenceRuby);
          if (rubyErr) return sendError(res, 400, `후리가나 문법 오류: ${rubyErr}`);
          if (!translation) return sendError(res, 400, '예문 한국어 번역은 비어 있을 수 없습니다.');

          const unchanged = existing.sentence_ruby === sentenceRuby
            && existing.translation === translation
            && Number(existing.sort_order) === sortOrder;
          if (unchanged) {
            return sendJson(res, 200, { ...existing, unchanged: true });
          }

          const now = Date.now();
          withTransaction(db, () => {
            db.prepare('UPDATE word_examples SET sentence_ruby = ?, translation = ?, sort_order = ? WHERE example_id = ?')
              .run(sentenceRuby, translation, sortOrder, exampleId);
            db.prepare('UPDATE words SET updated_at = ? WHERE master_id = ?').run(now, existing.master_id);
            touchAndInvalidate(now);
          });
          return sendJson(res, 200, { ...db.prepare('SELECT * FROM word_examples WHERE example_id = ?').get(exampleId), unchanged: false });
        }
        if (method === 'DELETE') {
          const now = Date.now();
          withTransaction(db, () => {
            db.prepare('DELETE FROM word_examples WHERE example_id = ?').run(exampleId);
            db.prepare('UPDATE words SET updated_at = ? WHERE master_id = ?').run(now, existing.master_id);
            touchAndInvalidate(now);
          });
          return sendJson(res, 200, { deleted: true, example_id: exampleId });
        }
      }

      if (pathname === '/api/hanja/lookup' && method === 'GET') {
        const text = url.searchParams.get('text') || '';
        return sendJson(res, 200, { items: lookupHanjaForText(text) });
      }

      if (pathname === '/api/hanja' && method === 'GET') {
        const sort = (url.searchParams.get('sort') || 'jlpt').trim();
        const usage = (url.searchParams.get('usage') || '').trim().toLowerCase();
        const page = Math.max(1, Number(url.searchParams.get('page') || 1));
        const pageSize = Math.min(200, Math.max(10, Number(url.searchParams.get('pageSize') || 60)));

        const { whereSql, params } = buildHanjaFilter(url);
        const usageMap = buildHanjaUsageCountMap(db);
        const jlptRank = level => ({ N5: 1, N4: 2, N3: 3, N2: 4, N1: 5 }[level] || 6);

        let allRows = db.prepare(`SELECT * FROM hanja ${whereSql}`).all(...params)
          .map(row => ({ ...row, usage_count: usageMap.get(row.character) || 0 }));
        if (usage === 'used') {
          allRows = allRows.filter(row => row.usage_count > 0);
        } else if (usage === 'unused') {
          allRows = allRows.filter(row => row.usage_count === 0);
        }

        if (sort === 'usage_desc') {
          allRows.sort((a, b) => (b.usage_count - a.usage_count) || (jlptRank(a.jlpt_level) - jlptRank(b.jlpt_level)) || a.character.localeCompare(b.character));
        } else if (sort === 'stroke') {
          allRows.sort((a, b) => ((Number(a.stroke_count) || 999) - (Number(b.stroke_count) || 999)) || (jlptRank(a.jlpt_level) - jlptRank(b.jlpt_level)) || a.character.localeCompare(b.character));
        } else if (sort === 'char') {
          allRows.sort((a, b) => a.character.localeCompare(b.character));
        } else {
          allRows.sort((a, b) => (jlptRank(a.jlpt_level) - jlptRank(b.jlpt_level)) || a.character.localeCompare(b.character));
        }

        const total = allRows.length;
        const totalPages = Math.max(1, Math.ceil(total / pageSize));
        const safePage = Math.min(page, totalPages);
        const start = (safePage - 1) * pageSize;
        const items = allRows.slice(start, start + pageSize);

        return sendJson(res, 200, { items, total, page: safePage, pageSize, totalPages, sort });
      }

      if (pathname === '/api/hanja' && method === 'POST') {
        const body = await readJsonBody(req);
        const character = (body.character || '').trim();
        if ([...character].length !== 1) return sendError(res, 400, '한자는 정확히 1글자여야 합니다.');
        if (!SINGLE_HANJA_RE.test(character)) return sendError(res, 400, '한자 문자(CJK 한자 1글자)만 등록할 수 있습니다.');
        const jlpt = (body.jlpt_level || 'NONE').trim().toUpperCase();
        if (!VALID_JLPT.has(jlpt)) return sendError(res, 400, `유효하지 않은 JLPT 급수: ${jlpt}`);
        const strokeCount = parseStrokeCount(body.stroke_count, 0);

        const existingHanja = db.prepare('SELECT * FROM hanja WHERE character = ?').get(character);
        if (existingHanja) {
          return sendJson(res, 409, {
            error: `이미 등록된 한자입니다: ${character}`,
            existing: existingHanja,
          });
        }

        withTransaction(db, () => {
          db.prepare(`
            INSERT INTO hanja (character, on_reading, kun_reading, korean_meaning, stroke_count, jlpt_level)
            VALUES (?, ?, ?, ?, ?, ?)
          `).run(
            character,
            (body.on_reading || '').trim(),
            (body.kun_reading || '').trim(),
            (body.korean_meaning || '').trim(),
            strokeCount,
            jlpt
          );
          touchAndInvalidate();
        });
        return sendJson(res, 201, db.prepare('SELECT * FROM hanja WHERE character = ?').get(character));
      }

      const hanjaUsageMatch = pathname.match(/^\/api\/hanja\/([^/]+)\/usage$/);
      if (hanjaUsageMatch && method === 'GET') {
        const character = decodeURIComponent(hanjaUsageMatch[1]);
        const count = db.prepare('SELECT COUNT(*) as c FROM words WHERE is_active = 1 AND instr(expression, ?) > 0').get(character).c;
        const samples = db.prepare(`
          SELECT master_id, expression, reading, meaning, jlpt_level
          FROM words
          WHERE is_active = 1 AND instr(expression, ?) > 0
          ORDER BY
            CASE jlpt_level
              WHEN 'N5' THEN 1
              WHEN 'N4' THEN 2
              WHEN 'N3' THEN 3
              WHEN 'N2' THEN 4
              WHEN 'N1' THEN 5
              ELSE 6
            END ASC,
            master_id ASC
          LIMIT 5
        `).all(character);
        return sendJson(res, 200, { character, count, samples });
      }

      const hanjaMatch = pathname.match(/^\/api\/hanja\/([^/]+)$/);
      if (hanjaMatch) {
        const character = decodeURIComponent(hanjaMatch[1]);
        if (method === 'GET') {
          const existing = db.prepare('SELECT * FROM hanja WHERE character = ?').get(character);
          if (!existing) return sendError(res, 404, '한자를 찾을 수 없습니다.');
          return sendJson(res, 200, existing);
        }
        if (method === 'PUT') {
          const existing = db.prepare('SELECT * FROM hanja WHERE character = ?').get(character);
          if (!existing) return sendError(res, 404, '한자를 찾을 수 없습니다.');
          const body = await readJsonBody(req);
          const rawJlpt = (body.jlpt_level ?? existing.jlpt_level).trim().toUpperCase();
          if (!VALID_JLPT.has(rawJlpt)) return sendError(res, 400, `유효하지 않은 JLPT 급수: ${rawJlpt}`);
          const jlpt = rawJlpt;
          const onReading = (body.on_reading ?? existing.on_reading).trim();
          const kunReading = (body.kun_reading ?? existing.kun_reading).trim();
          const koreanMeaning = (body.korean_meaning ?? existing.korean_meaning).trim();
          const strokeCount = parseStrokeCount(body.stroke_count, Number(existing.stroke_count || 0));

          const unchanged = String(existing.on_reading || '') === onReading
            && String(existing.kun_reading || '') === kunReading
            && String(existing.korean_meaning || '') === koreanMeaning
            && Number(existing.stroke_count || 0) === strokeCount
            && String(existing.jlpt_level || 'NONE') === jlpt;
          if (unchanged) {
            return sendJson(res, 200, { ...existing, unchanged: true });
          }

          withTransaction(db, () => {
            db.prepare(`
              UPDATE hanja SET on_reading = ?, kun_reading = ?, korean_meaning = ?, stroke_count = ?, jlpt_level = ?
              WHERE character = ?
            `).run(onReading, kunReading, koreanMeaning, strokeCount, jlpt, character);
            touchAndInvalidate();
          });
          return sendJson(res, 200, { ...db.prepare('SELECT * FROM hanja WHERE character = ?').get(character), unchanged: false });
        }
        if (method === 'DELETE') {
          const existing = db.prepare('SELECT character FROM hanja WHERE character = ?').get(character);
          if (!existing) return sendError(res, 404, '한자를 찾을 수 없습니다.');
          withTransaction(db, () => {
            db.prepare('DELETE FROM hanja WHERE character = ?').run(character);
            touchAndInvalidate();
          });
          return sendJson(res, 200, { deleted: true, character });
        }
      }

      if (pathname === '/api/audit/summary' && method === 'GET') {
        const report = validateMasterDb(resolvedDbPath);
        const posStats = {};
        for (const r of db.prepare('SELECT pos_codes FROM words WHERE is_active = 1').all()) {
          for (const p of (r.pos_codes || '').split(',').map(s => s.trim()).filter(Boolean)) {
            posStats[p] = (posStats[p] || 0) + 1;
          }
        }
        return sendJson(res, 200, { ...report, posStats });
      }

      if (pathname === '/api/ruby/suggest' && method === 'POST') {
        const body = await readJsonBody(req);
        const text = String(body.text || '');
        if (!text.trim()) {
          return sendJson(res, 200, { suggested: text, replacedCount: 0, changed: false });
        }
        const suggestion = suggestRubyMarkup(db, text, {
          currentExpression: body.currentExpression || '',
          currentReading: body.currentReading || '',
        });
        return sendJson(res, 200, suggestion);
      }

      if (pathname === '/api/export/json' && method === 'POST') {
        const body = await readJsonBody(req);
        const idList = Array.isArray(body.ids)
          ? Array.from(new Set(body.ids.map(s => String(s || '').trim()).filter(Boolean)))
          : [];
        if (idList.length === 0) {
          return sendError(res, 400, '내보낼 단어 ID 목록(ids)이 비어 있습니다.');
        }
        const words = db.prepare(`SELECT * FROM words WHERE master_id IN (${idList.map(() => '?').join(',')}) ORDER BY master_id`).all(...idList);
        const examples = db.prepare(`SELECT * FROM word_examples WHERE master_id IN (${idList.map(() => '?').join(',')}) ORDER BY master_id, sort_order`).all(...idList);
        const exByWord = new Map();
        for (const ex of examples) {
          if (!exByWord.has(ex.master_id)) exByWord.set(ex.master_id, []);
          exByWord.get(ex.master_id).push(ex);
        }
        const payload = words.map(w => ({ ...w, examples: exByWord.get(w.master_id) || [] }));
        const out = JSON.stringify(payload, null, 2);
        res.writeHead(200, {
          'Content-Type': 'application/json; charset=utf-8',
          'Content-Disposition': 'attachment; filename="kotoba_master_words_selected.json"',
        });
        return res.end(out);
      }

      if (pathname === '/api/export/hanja/json' && method === 'GET') {
        const hasFilter = ['q', 'jlpt', 'usage', 'missing'].some(k => url.searchParams.has(k));
        const usage = (url.searchParams.get('usage') || '').trim().toLowerCase();
        const { whereSql, params } = hasFilter ? buildHanjaFilter(url) : { whereSql: '', params: [] };
        const usageMap = buildHanjaUsageCountMap(db);
        let rows = db.prepare(`
          SELECT * FROM hanja ${whereSql}
          ORDER BY
            CASE jlpt_level
              WHEN 'N5' THEN 1
              WHEN 'N4' THEN 2
              WHEN 'N3' THEN 3
              WHEN 'N2' THEN 4
              WHEN 'N1' THEN 5
              ELSE 6
            END ASC,
            character ASC
        `).all(...params).map(r => ({ ...r, usage_count: usageMap.get(r.character) || 0 }));
        if (usage === 'used') rows = rows.filter(r => r.usage_count > 0);
        else if (usage === 'unused') rows = rows.filter(r => r.usage_count === 0);
        const out = JSON.stringify(rows, null, 2);
        const filename = hasFilter ? 'kotoba_hanja_filtered.json' : 'kotoba_hanja.json';
        res.writeHead(200, {
          'Content-Type': 'application/json; charset=utf-8',
          'Content-Disposition': `attachment; filename="${filename}"`,
        });
        return res.end(out);
      }

      if (pathname === '/api/import/hanja/json' && method === 'POST') {
        const body = await readJsonBody(req);
        const items = Array.isArray(body) ? body : body.items;
        const dryRun = !Array.isArray(body) && Boolean(body.dryRun);
        if (!Array.isArray(items) || items.length === 0) {
          return sendError(res, 400, '가져올 한자 배열이 비어 있습니다.');
        }

        let inserted = 0;
        let updated = 0;
        let unchanged = 0;
        const skipped = [];
        const warnings = [];
        const changedItems = [];
        let changedItemsTotal = 0;
        const insertedItems = [];
        let insertedItemsTotal = 0;
        const simulatedNew = new Set();
        const simulatedHanja = new Map();
        const findStmt = db.prepare('SELECT * FROM hanja WHERE character = ?');
        const plan = [];

        for (let idx = 0; idx < items.length; idx++) {
          const raw = items[idx] || {};
          const ch = String(raw.character || '').trim();
          if ([...ch].length !== 1) {
            skipped.push({ index: idx, character: ch || '-', reason: '한자는 정확히 1글자여야 합니다.' });
            continue;
          }
          if (!SINGLE_HANJA_RE.test(ch)) {
            skipped.push({ index: idx, character: ch, reason: '한자 문자(CJK 한자 1글자)만 등록할 수 있습니다.' });
            continue;
          }

          const rawStroke = raw.stroke_count === undefined || raw.stroke_count === null || raw.stroke_count === '' ? null : Number(raw.stroke_count);
          if (rawStroke !== null && (!Number.isFinite(rawStroke) || rawStroke < 0 || rawStroke > 64)) {
            skipped.push({ index: idx, character: ch, reason: `유효하지 않은 획수: ${raw.stroke_count}` });
            continue;
          }

          const dbExisting = findStmt.get(ch);
          const existing = simulatedHanja.get(ch) || dbExisting;
          const hasJlpt = raw.jlpt_level !== undefined && raw.jlpt_level !== null && String(raw.jlpt_level).trim() !== '';
          const rawJlpt = hasJlpt ? String(raw.jlpt_level).trim().toUpperCase() : (existing?.jlpt_level || 'NONE');
          let jlpt = VALID_JLPT.has(rawJlpt) ? rawJlpt : (existing?.jlpt_level || 'NONE');
          if (hasJlpt && !VALID_JLPT.has(rawJlpt)) {
            warnings.push({ index: idx, character: ch, reason: `유효하지 않은 JLPT 급수('${rawJlpt}')를 '${jlpt}'로 보정합니다.` });
          }

          const onReading = raw.on_reading !== undefined ? String(raw.on_reading || '').trim() : (existing?.on_reading || '');
          const kunReading = raw.kun_reading !== undefined ? String(raw.kun_reading || '').trim() : (existing?.kun_reading || '');
          const koreanMeaning = raw.korean_meaning !== undefined ? String(raw.korean_meaning || '').trim() : (existing?.korean_meaning || '');
          const strokeCount = rawStroke !== null ? Math.round(rawStroke) : Number(existing?.stroke_count || 0);

          if (existing) {
            const changes = [];
            if (String(existing.korean_meaning || '') !== koreanMeaning) changes.push({ field: '한국어 뜻', before: existing.korean_meaning || '', after: koreanMeaning });
            if (String(existing.on_reading || '') !== onReading) changes.push({ field: '음독', before: existing.on_reading || '', after: onReading });
            if (String(existing.kun_reading || '') !== kunReading) changes.push({ field: '훈독', before: existing.kun_reading || '', after: kunReading });
            if (Number(existing.stroke_count || 0) !== strokeCount) changes.push({ field: '획수', before: String(existing.stroke_count || 0), after: String(strokeCount) });
            if (String(existing.jlpt_level || 'NONE') !== jlpt) changes.push({ field: '급수', before: existing.jlpt_level || 'NONE', after: jlpt });

            if (changes.length === 0) {
              unchanged++;
              continue;
            }
            updated++;
            changedItemsTotal++;
            if (changedItems.length < 50) {
              changedItems.push({ character: ch, changes });
            }
            simulatedHanja.set(ch, {
              character: ch,
              on_reading: onReading,
              kun_reading: kunReading,
              korean_meaning: koreanMeaning,
              stroke_count: strokeCount,
              jlpt_level: jlpt,
            });
            plan.push({ character: ch, onReading, kunReading, koreanMeaning, strokeCount, jlpt });
            continue;
          }

          if (simulatedNew.has(ch)) {
            updated++;
          } else {
            inserted++;
            insertedItemsTotal++;
            if (insertedItems.length < 50) {
              insertedItems.push({ character: ch, on_reading: onReading, kun_reading: kunReading, korean_meaning: koreanMeaning, stroke_count: strokeCount, jlpt_level: jlpt });
            }
            simulatedNew.add(ch);
          }
          simulatedHanja.set(ch, {
            character: ch,
            on_reading: onReading,
            kun_reading: kunReading,
            korean_meaning: koreanMeaning,
            stroke_count: strokeCount,
            jlpt_level: jlpt,
          });
          plan.push({ character: ch, onReading, kunReading, koreanMeaning, strokeCount, jlpt });
        }

        if (dryRun) {
          return sendJson(res, 200, {
            ok: true,
            dryRun: true,
            target: 'hanja',
            total: items.length,
            inserted,
            updated,
            unchanged,
            insertedItems,
            insertedItemsTotal,
            changedItems,
            changedItemsTotal,
            skippedWords: skipped,
            skippedExamples: [],
            warnings,
          });
        }

        let backupFile = null;
        if (plan.length > 0) {
          backupFile = createDbBackup('import_hanja');
        }

        db.exec('BEGIN TRANSACTION');
        try {
          const insStmt = db.prepare(`
            INSERT INTO hanja (character, on_reading, kun_reading, korean_meaning, stroke_count, jlpt_level)
            VALUES (?, ?, ?, ?, ?, ?)
          `);
          const updStmt = db.prepare(`
            UPDATE hanja SET on_reading = ?, kun_reading = ?, korean_meaning = ?, stroke_count = ?, jlpt_level = ?
            WHERE character = ?
          `);
          for (const row of plan) {
            if (findStmt.get(row.character)) {
              updStmt.run(row.onReading, row.kunReading, row.koreanMeaning, row.strokeCount, row.jlpt, row.character);
            } else {
              insStmt.run(row.character, row.onReading, row.kunReading, row.koreanMeaning, row.strokeCount, row.jlpt);
            }
          }
          if (plan.length > 0) touchAndInvalidate();
          db.exec('COMMIT');
        } catch (err) {
          db.exec('ROLLBACK');
          throw err;
        }

        return sendJson(res, 200, {
          ok: true,
          dryRun: false,
          target: 'hanja',
          total: items.length,
          inserted,
          updated,
          unchanged,
          skippedWords: skipped,
          skippedExamples: [],
          warnings,
          backupFile,
        });
      }

      if (pathname === '/api/export/json' && method === 'GET') {
        const hasFilter = ['q', 'jlpt', 'pos', 'active', 'noExample', 'unmarkedRuby', 'rubyError', 'changedSinceBuild', 'includeExamples', 'ids'].some(k => url.searchParams.has(k));
        const { whereSql, params } = hasFilter
          ? buildWordFilter(url, baseDir, db, { defaultActive: 'all' })
          : { whereSql: '', params: [] };
        const words = db.prepare(`SELECT * FROM words w ${whereSql} ORDER BY w.master_id`).all(...params);
        const examples = db.prepare('SELECT * FROM word_examples ORDER BY master_id, sort_order').all();
        const exByWord = new Map();
        for (const ex of examples) {
          if (!exByWord.has(ex.master_id)) exByWord.set(ex.master_id, []);
          exByWord.get(ex.master_id).push(ex);
        }
        const payload = words.map(w => ({ ...w, examples: exByWord.get(w.master_id) || [] }));
        const body = JSON.stringify(payload, null, 2);
        const filename = hasFilter ? 'kotoba_master_words_filtered.json' : 'kotoba_master_words.json';
        res.writeHead(200, {
          'Content-Type': 'application/json; charset=utf-8',
          'Content-Disposition': `attachment; filename="${filename}"`,
        });
        return res.end(body);
      }

      if (pathname === '/api/export/csv' && method === 'GET') {
        const hasFilter = ['q', 'jlpt', 'pos', 'active', 'noExample', 'unmarkedRuby', 'rubyError', 'changedSinceBuild', 'includeExamples', 'ids'].some(k => url.searchParams.has(k));
        const { whereSql, params } = hasFilter
          ? buildWordFilter(url, baseDir, db, { defaultActive: 'all' })
          : { whereSql: '', params: [] };
        const words = db.prepare(`
          SELECT w.*,
                 (SELECT e.sentence_ruby FROM word_examples e WHERE e.master_id = w.master_id ORDER BY e.sort_order LIMIT 1) AS ex_ja,
                 (SELECT e.translation FROM word_examples e WHERE e.master_id = w.master_id ORDER BY e.sort_order LIMIT 1) AS ex_ko
          FROM words w ${whereSql} ORDER BY w.master_id
        `).all(...params);
        const header = ['master_id', 'expression', 'reading', 'meaning', 'jlpt_level', 'pos_codes', 'is_active', 'ex_ja', 'ex_ko'];
        const lines = [header.join(',')];
        for (const w of words) {
          lines.push(header.map(k => csvEscape(w[k])).join(','));
        }
        const bom = '\uFEFF';
        const filename = hasFilter ? 'kotoba_master_words_filtered.csv' : 'kotoba_master_words.csv';
        res.writeHead(200, {
          'Content-Type': 'text/csv; charset=utf-8',
          'Content-Disposition': `attachment; filename="${filename}"`,
        });
        return res.end(bom + lines.join('\r\n'));
      }

      if (pathname === '/api/import/json' && method === 'POST') {
        const body = await readJsonBody(req);
        const items = Array.isArray(body) ? body : body.items;
        const dryRun = !Array.isArray(body) && Boolean(body.dryRun);
        const skipDuplicatePairs = !Array.isArray(body) && Boolean(body.skipDuplicatePairs);
        if (!Array.isArray(items) || items.length === 0) {
          return sendError(res, 400, '가져올 단어 배열이 비어 있습니다.');
        }

        const now = Date.now();
        let inserted = 0;
        let updated = 0;
        let unchanged = 0;
        let replacedExampleWordCount = 0;
        const skippedWords = [];
        const skippedExamples = [];
        const warnings = [];
        const changedItems = [];
        let changedItemsTotal = 0;
        const insertedItems = [];
        let insertedItemsTotal = 0;
        const findStmt = db.prepare('SELECT * FROM words WHERE master_id = ?');
        const findExStmt = db.prepare('SELECT example_id, sentence_ruby, translation, sort_order FROM word_examples WHERE master_id = ? ORDER BY sort_order, example_id');
        const findExByIdStmt = db.prepare('SELECT example_id, master_id FROM word_examples WHERE example_id = ?');
        const findPairStmt = db.prepare('SELECT master_id, is_active FROM words WHERE expression = ? AND reading = ?');
        const validPosCodes = new Set(db.prepare('SELECT code FROM pos_codes').all().map(r => r.code));
        const simulatedNewIds = new Set();
        const simulatedWords = new Map();
        const simulatedExamples = new Map();
        const simulatedNewPairs = new Map();
        const claimedExampleIds = new Set();

        const plan = [];
        for (let idx = 0; idx < items.length; idx++) {
          const raw = items[idx] || {};
          const rawId = String(raw.master_id || '').trim();
          const expr = String(raw.expression || '').trim();
          const read = String(raw.reading || '').trim();
          const mean = String(raw.meaning || '').trim();

          if (rawId && !VALID_MASTER_ID_RE.test(rawId)) {
            skippedWords.push({
              index: idx,
              master_id: rawId,
              expression: expr || '-',
              reason: "유효하지 않은 Master ID 형식 (영문·숫자·'_'·'-'만 허용)",
            });
            continue;
          }

          const missing = [];
          if (!expr) missing.push('expression');
          if (!read) missing.push('reading');
          if (!mean) missing.push('meaning');
          if (missing.length > 0) {
            skippedWords.push({
              index: idx,
              master_id: rawId || '(자동 채번)',
              expression: expr || '-',
              reason: `필수값 누락: ${missing.join(', ')}`,
            });
            continue;
          }

          const existingRow = rawId ? (simulatedWords.get(rawId) || findStmt.get(rawId)) : null;
          const existsInSimulated = Boolean(rawId && simulatedNewIds.has(rawId));
          const exists = Boolean(existingRow || existsInSimulated);

          const hasPos = raw.pos_codes !== undefined && raw.pos_codes !== null && String(raw.pos_codes).trim() !== '';
          const rawPos = hasPos
            ? String(raw.pos_codes).trim().toUpperCase()
            : (String(existingRow?.pos_codes || 'OTHER').trim().toUpperCase() || 'OTHER');
          const posList = Array.from(new Set(rawPos.split(',').map(s => s.trim()).filter(Boolean)));
          const invalidPos = posList.filter(c => !validPosCodes.has(c));
          if (invalidPos.length > 0) {
            skippedWords.push({
              index: idx,
              master_id: rawId || '(자동 채번)',
              expression: expr,
              reason: `유효하지 않은 품사 코드: ${invalidPos.join(', ')}`,
            });
            continue;
          }
          const pos = posList.join(',') || 'OTHER';

          const hasJlpt = raw.jlpt_level !== undefined && raw.jlpt_level !== null && String(raw.jlpt_level).trim() !== '';
          const fallbackJlpt = existingRow?.jlpt_level && VALID_JLPT.has(existingRow.jlpt_level) ? existingRow.jlpt_level : 'NONE';
          const rawJlpt = hasJlpt ? String(raw.jlpt_level).trim().toUpperCase() : fallbackJlpt;
          const jlpt = VALID_JLPT.has(rawJlpt) ? rawJlpt : fallbackJlpt;
          if (hasJlpt && !VALID_JLPT.has(rawJlpt)) {
            warnings.push({
              index: idx,
              master_id: rawId || '(자동 채번)',
              expression: expr,
              reason: `유효하지 않은 JLPT 급수('${rawJlpt}')를 '${jlpt}'로 보정합니다.`,
            });
          }

          const pitch = raw.pitch_hint !== undefined
            ? String(raw.pitch_hint || '').trim()
            : String(existingRow?.pitch_hint || '').trim();
          let active = existingRow ? Number(existingRow.is_active) : 1;
          try {
            active = parseActiveFlag(raw.is_active, existingRow ? Number(existingRow.is_active) : 1);
          } catch (err) {
            skippedWords.push({
              index: idx,
              master_id: rawId || '(자동 채번)',
              expression: expr,
              reason: err.message,
            });
            continue;
          }
          const masterId = rawId || `__AUTO_${jlpt}_${idx}`;

          let validExamples = null;
          let skippedExCountForWord = 0;
          if (Array.isArray(raw.examples)) {
            validExamples = [];
            raw.examples.forEach((ex, exIdx) => {
              const sentenceRuby = String(ex?.sentence_ruby || '').trim();
              const translation = String(ex?.translation || '').trim();
              if (!sentenceRuby) {
                skippedExCountForWord++;
                skippedExamples.push({ word_index: idx, master_id: rawId || '(자동 채번)', example_index: exIdx, reason: '예문(sentence_ruby) 누락' });
                return;
              }
              const rubyErr = validateRubySyntax(sentenceRuby);
              if (rubyErr) {
                skippedExCountForWord++;
                skippedExamples.push({ word_index: idx, master_id: rawId || '(자동 채번)', example_index: exIdx, reason: `후리가나 오류: ${rubyErr}` });
                return;
              }
              if (!translation) {
                skippedExCountForWord++;
                skippedExamples.push({ word_index: idx, master_id: rawId || '(자동 채번)', example_index: exIdx, reason: '번역(translation) 누락' });
                return;
              }
              const reqExId = ex?.example_id ? String(ex.example_id).trim() : null;
              if (reqExId) {
                if (claimedExampleIds.has(reqExId)) {
                  skippedExCountForWord++;
                  skippedExamples.push({ word_index: idx, master_id: rawId || '(자동 채번)', example_index: exIdx, reason: `배치 내 중복 example_id: ${reqExId}` });
                  return;
                }
                const existingExOwner = findExByIdStmt.get(reqExId);
                if (existingExOwner && (!rawId || existingExOwner.master_id !== rawId)) {
                  skippedExCountForWord++;
                  skippedExamples.push({ word_index: idx, master_id: rawId || '(자동 채번)', example_index: exIdx, reason: `타 단어(${existingExOwner.master_id})가 이미 사용 중인 example_id: ${reqExId}` });
                  return;
                }
                claimedExampleIds.add(reqExId);
              }
              validExamples.push({
                example_id: reqExId,
                sentence_ruby: sentenceRuby,
                translation,
                sort_order: exIdx,
              });
            });
            if (existingRow && raw.examples.length > 0 && validExamples.length === 0 && skippedExCountForWord > 0) {
              validExamples = null;
              warnings.push({
                index: idx,
                master_id: rawId,
                expression: expr,
                reason: '예문 검증 오류로 모든 예문이 스킵되어 기존 예문을 유지합니다.',
              });
            }
          }

          if (exists && existingRow) {
            const fieldChanges = [];
            if (existingRow.expression !== expr) fieldChanges.push({ field: '표기', before: existingRow.expression, after: expr });
            if (existingRow.reading !== read) fieldChanges.push({ field: '읽기', before: existingRow.reading, after: read });
            if (existingRow.meaning !== mean) fieldChanges.push({ field: '뜻', before: existingRow.meaning, after: mean });
            if (existingRow.jlpt_level !== jlpt) fieldChanges.push({ field: '급수', before: existingRow.jlpt_level, after: jlpt });
            if (String(existingRow.pos_codes || '') !== pos) fieldChanges.push({ field: '품사', before: String(existingRow.pos_codes || ''), after: pos });
            if (String(existingRow.pitch_hint || '') !== pitch) fieldChanges.push({ field: '힌트', before: String(existingRow.pitch_hint || ''), after: pitch });
            if (Number(existingRow.is_active) !== active) fieldChanges.push({ field: '상태', before: Number(existingRow.is_active) ? '활성' : '비활성', after: active ? '활성' : '비활성' });
            const wordChanged = fieldChanges.length > 0;

            let examplesChanged = false;
            if (validExamples !== null) {
              const existingExamples = simulatedExamples.has(rawId) ? simulatedExamples.get(rawId) : findExStmt.all(rawId);
              if (existingExamples.length !== validExamples.length) {
                examplesChanged = true;
              } else {
                for (let i = 0; i < existingExamples.length; i++) {
                  if (
                    existingExamples[i].sentence_ruby !== validExamples[i].sentence_ruby
                    || existingExamples[i].translation !== validExamples[i].translation
                  ) {
                    examplesChanged = true;
                    break;
                  }
                }
              }
            }

            if (!wordChanged && !examplesChanged) {
              unchanged++;
              continue;
            }
            updated++;
            changedItemsTotal++;
            if (examplesChanged) replacedExampleWordCount++;
            if (changedItems.length < 50) {
              changedItems.push({
                master_id: rawId,
                expression: existingRow.expression,
                reading: existingRow.reading,
                changes: fieldChanges,
                examplesReplaced: examplesChanged,
              });
            }
            simulatedWords.set(rawId, {
              master_id: rawId,
              expression: expr,
              reading: read,
              meaning: mean,
              jlpt_level: jlpt,
              pos_codes: pos,
              pitch_hint: pitch,
              is_active: active,
            });
            if (validExamples !== null) {
              simulatedExamples.set(rawId, validExamples);
            }
            plan.push({
              masterId,
              rawId,
              expr,
              read,
              mean,
              jlpt,
              pos,
              pitch,
              active,
              validExamples,
              examplesChanged,
            });
            continue;
          }

          if (exists) {
            updated++;
            if (validExamples !== null) replacedExampleWordCount++;
          } else {
            const pairKey = `${expr}||${read}`;
            const dupPairs = findPairStmt.all(expr, read).filter(d => !rawId || d.master_id !== rawId);
            const batchDupId = simulatedNewPairs.get(pairKey);
            if (skipDuplicatePairs && !rawId && (dupPairs.length > 0 || batchDupId)) {
              const dupLabels = dupPairs.map(d => d.master_id);
              if (batchDupId) dupLabels.push(batchDupId);
              skippedWords.push({
                index: idx,
                master_id: '(자동 채번)',
                expression: expr,
                reason: `중복 자동 스킵: 동일한 표기·읽기 단어(${dupLabels.join(', ')})가 이미 존재합니다.`,
              });
              continue;
            }
            inserted++;
            insertedItemsTotal++;
            if (insertedItems.length < 50) {
              insertedItems.push({
                master_id: rawId || '(자동 채번)',
                expression: expr,
                reading: read,
                meaning: mean,
                jlpt_level: jlpt,
                pos_codes: pos,
                exampleCount: Array.isArray(validExamples) ? validExamples.length : 0,
              });
            }
            if (rawId) {
              simulatedNewIds.add(rawId);
              simulatedWords.set(rawId, {
                master_id: rawId,
                expression: expr,
                reading: read,
                meaning: mean,
                jlpt_level: jlpt,
                pos_codes: pos,
                pitch_hint: pitch,
                is_active: active,
              });
              if (validExamples !== null) {
                simulatedExamples.set(rawId, validExamples);
              }
            }
            simulatedNewPairs.set(pairKey, rawId || `배치 #${idx + 1}`);
            if (dupPairs.length > 0) {
              warnings.push({
                index: idx,
                master_id: rawId || '(자동 채번)',
                expression: expr,
                reason: `동일한 표기·읽기 단어가 이미 DB에 있습니다: ${dupPairs.map(d => d.master_id).join(', ')}`,
              });
            }
          }

          plan.push({
            masterId,
            rawId,
            expr,
            read,
            mean,
            jlpt,
            pos,
            pitch,
            active,
            validExamples,
            examplesChanged: validExamples !== null,
          });
        }

        if (dryRun) {
          return sendJson(res, 200, {
            ok: true,
            dryRun: true,
            total: items.length,
            inserted,
            updated,
            unchanged,
            replacedExampleWordCount,
            changedItems,
            changedItemsTotal,
            insertedItems,
            insertedItemsTotal,
            skippedWords,
            skippedExamples,
            warnings,
          });
        }

        let backupFile = null;
        if (plan.length > 0) {
          backupFile = createDbBackup('import');
        }

        const reservedWordIds = new Set(plan.map(r => r.rawId).filter(Boolean));
        const nextSeqByJlpt = new Map();
        const allocateNextMasterId = jlptLevel => {
          const prefix = VALID_JLPT.has(jlptLevel) ? jlptLevel : 'NONE';
          let seq = nextSeqByJlpt.get(prefix);
          if (seq === undefined) {
            const rows = db.prepare('SELECT master_id FROM words WHERE master_id LIKE ?').all(`${prefix}_%`);
            const re = new RegExp(`^${prefix}_(\\d+)$`);
            let maxNum = 0;
            for (const r of rows) {
              const m = re.exec(r.master_id);
              if (m) {
                const n = Number(m[1]);
                if (n > maxNum) maxNum = n;
              }
            }
            seq = maxNum;
          }
          let candidate;
          do {
            seq += 1;
            candidate = `${prefix}_${String(seq).padStart(4, '0')}`;
          } while (reservedWordIds.has(candidate) || findStmt.get(candidate));
          nextSeqByJlpt.set(prefix, seq);
          reservedWordIds.add(candidate);
          return candidate;
        };

        db.exec('BEGIN TRANSACTION');
        try {
          const insWord = db.prepare(`
            INSERT INTO words (master_id, expression, reading, meaning, jlpt_level, pos_codes, pitch_hint, is_active, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
          `);
          const updWord = db.prepare(`
            UPDATE words SET expression = ?, reading = ?, meaning = ?, jlpt_level = ?, pos_codes = ?, pitch_hint = ?, is_active = ?, updated_at = ?
            WHERE master_id = ?
          `);
          const delEx = db.prepare('DELETE FROM word_examples WHERE master_id = ?');
          const insEx = db.prepare('INSERT INTO word_examples (example_id, master_id, sentence_ruby, translation, sort_order) VALUES (?, ?, ?, ?, ?)');

          for (const row of plan) {
            const actualId = row.rawId || allocateNextMasterId(row.jlpt);
            if (findStmt.get(actualId)) {
              updWord.run(row.expr, row.read, row.mean, row.jlpt, row.pos, row.pitch, row.active, now, actualId);
            } else {
              insWord.run(actualId, row.expr, row.read, row.mean, row.jlpt, row.pos, row.pitch, row.active, now, now);
            }

            if (row.validExamples !== null && row.examplesChanged) {
              delEx.run(actualId);
              const usedExIds = new Set(row.validExamples.map(e => e.example_id).filter(Boolean));
              let seq = 1;
              row.validExamples.forEach((ex, i) => {
                let exId = ex.example_id;
                if (!exId) {
                  while (
                    usedExIds.has(`EX_${actualId}_${seq}`)
                    || claimedExampleIds.has(`EX_${actualId}_${seq}`)
                    || findExByIdStmt.get(`EX_${actualId}_${seq}`)
                  ) {
                    seq++;
                  }
                  exId = `EX_${actualId}_${seq++}`;
                  usedExIds.add(exId);
                  claimedExampleIds.add(exId);
                }
                insEx.run(exId, actualId, ex.sentence_ruby, ex.translation, i);
              });
            }
          }
          if (plan.length > 0) touchAndInvalidate(now);
          db.exec('COMMIT');
        } catch (err) {
          db.exec('ROLLBACK');
          throw err;
        }
        return sendJson(res, 200, {
          ok: true,
          dryRun: false,
          total: items.length,
          inserted,
          updated,
          unchanged,
          replacedExampleWordCount,
          skippedWords,
          skippedExamples,
          warnings,
          backupFile,
        });
      }

      if (pathname === '/api/backups' && method === 'GET') {
        return sendJson(res, 200, { items: listDbBackups() });
      }

      if (pathname === '/api/backups' && method === 'POST') {
        const filename = createDbBackup('manual');
        const created = listDbBackups().find(b => b.filename === filename) || { filename };
        return sendJson(res, 201, { ok: true, filename, backup: created });
      }

      const backupFileMatch = pathname.match(/^\/api\/backups\/([^/]+)$/);
      if (backupFileMatch && method === 'GET' && backupFileMatch[1] !== 'restore') {
        const filename = decodeURIComponent(backupFileMatch[1]);
        if (!/^master_source_[\w-]+\.db$/.test(filename)) {
          return sendError(res, 400, '유효하지 않은 백업 파일명입니다.');
        }
        const sourcePath = path.resolve(backupDir, filename);
        if (!isPathInsideDir(backupDir, sourcePath) || !fs.existsSync(sourcePath)) {
          return sendError(res, 404, '백업 파일을 찾을 수 없습니다.');
        }
        const data = fs.readFileSync(sourcePath);
        res.writeHead(200, {
          'Content-Type': 'application/octet-stream',
          'Content-Disposition': `attachment; filename="${filename}"`,
          'Content-Length': data.length,
        });
        return res.end(data);
      }

      if (pathname === '/api/backups/restore' && method === 'POST') {
        const body = await readJsonBody(req);
        const filename = String(body.filename || '').trim();
        if (!/^master_source_[\w-]+\.db$/.test(filename)) {
          return sendError(res, 400, '유효하지 않은 백업 파일명입니다.');
        }
        const sourcePath = path.resolve(backupDir, filename);
        if (!isPathInsideDir(backupDir, sourcePath) || !fs.existsSync(sourcePath)) {
          return sendError(res, 404, '백업 파일을 찾을 수 없습니다.');
        }
        validateBackupFile(sourcePath);
        let safetyBackup = null;
        let dbClosed = false;
        let overwritten = false;
        try {
          safetyBackup = createDbBackup('before_restore', { preserveFilename: filename });
          if (!fs.existsSync(sourcePath)) {
            return sendError(res, 404, '복원 대상 백업 파일을 찾을 수 없습니다.');
          }
          try { db.close(); } catch {}
          dbClosed = true;
          for (const suffix of ['-wal', '-shm']) {
            const sidecar = `${resolvedDbPath}${suffix}`;
            if (fs.existsSync(sidecar)) {
              try { fs.rmSync(sidecar, { force: true }); } catch {}
            }
          }
          fs.copyFileSync(sourcePath, resolvedDbPath);
          overwritten = true;
          db = new DatabaseSync(resolvedDbPath);
          dbClosed = false;
          db.exec('PRAGMA foreign_keys = ON');
          db.exec('PRAGMA busy_timeout = 5000');
          touchAndInvalidate();
          return sendJson(res, 200, { ok: true, restoredFrom: filename, safetyBackup });
        } catch (err) {
          if (overwritten && safetyBackup) {
            const safetyPath = path.join(backupDir, safetyBackup);
            try {
              if (!dbClosed) {
                try { db.close(); } catch {}
                dbClosed = true;
              }
              if (fs.existsSync(safetyPath)) {
                fs.copyFileSync(safetyPath, resolvedDbPath);
              }
            } catch {}
          }
          if (dbClosed) {
            try {
              db = new DatabaseSync(resolvedDbPath);
              db.exec('PRAGMA foreign_keys = ON');
              db.exec('PRAGMA busy_timeout = 5000');
            } catch {}
          }
          throw err;
        }
      }

      if (pathname === '/api/build-android-assets' && method === 'POST') {
        const body = await readJsonBody(req);
        const bumpVersion = Boolean(body.bumpVersion);
        const result = exportAndroidAssets({ rootDir: baseDir, sourceDbPath: resolvedDbPath, bumpVersion });
        if (bumpVersion) invalidateAuditCache();
        return sendJson(res, 200, { ok: true, meta: result.meta });
      }

      // --- Static Files ---
      if (method === 'GET' && !pathname.startsWith('/api/')) {
        const decodedPathname = decodeURIComponent(pathname);
        let relPath = decodedPathname === '/' ? 'index.html' : decodedPathname.replace(/^\/+/, '');
        const filePath = path.resolve(resolvedPublicDir, relPath);
        if (!isPathInsideDir(resolvedPublicDir, filePath) || !fs.existsSync(filePath) || fs.statSync(filePath).isDirectory()) {
          const fallback = path.join(resolvedPublicDir, 'index.html');
          if (fs.existsSync(fallback)) {
            const html = fs.readFileSync(fallback);
            res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
            return res.end(html);
          }
          return sendError(res, 404, 'Not found');
        }
        const ext = path.extname(filePath).toLowerCase();
        const data = fs.readFileSync(filePath);
        res.writeHead(200, { 'Content-Type': MIME_TYPES[ext] || 'application/octet-stream' });
        return res.end(data);
      }

      sendError(res, 404, 'Endpoint not found');
    } catch (err) {
      if (err instanceof HttpError) {
        return sendError(res, err.status, err.message);
      }
      if (err && Number.isInteger(err.status) && err.status >= 400 && err.status < 500) {
        return sendError(res, err.status, err.message || 'Bad Request');
      }
      if (err instanceof URIError || err instanceof SyntaxError) {
        return sendError(res, 400, err.message || 'Bad Request');
      }
      console.error('[API ERROR]', err);
      sendError(res, 500, err.message || 'Internal Server Error');
    }
  });

  return {
    server,
    close: () => new Promise(resolve => {
      server.close(() => {
        try { db.close(); } catch {}
        resolve();
      });
    }),
  };
}
