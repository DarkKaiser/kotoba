const state = {
  activeTab: 'words',
  posCodes: [],
  posMap: {},
  wordsPage: 1,
  wordsPageSize: 50,
  wordsTotal: 0,
  wordsTotalPages: 1,
  wordSortDir: 'asc',
  wordItems: [],
  selectedWordIds: new Set(),
  lastCheckedWordId: null,
  showBulkList: false,
  bulkFailedItems: [],
  hanjaPage: 1,
  hanjaTotalPages: 1,
  hanjaItems: [],
  editingWordId: null,
  editingWordActive: null,
  editingWordExamples: [],
  drawerNavIds: [],
  drawerNavIndex: -1,
  drawerNavSource: null,
  drawerFocusExamples: false,
  drawerVisitedIds: new Set(),
  currentWordDuplicates: [],
  currentWordDupKey: '',
  wordFormSnapshot: null,
  editingExampleId: null,
  editingHanjaChar: null,
  hanjaNavChars: [],
  hanjaNavIndex: -1,
  hanjaNavSource: null,
  hanjaVisitedChars: new Set(),
  hanjaFormSnapshot: null,
  hanjaUsageCount: 0,
  pendingImportData: null,
  pendingImportReport: null,
  importTarget: 'words',
  importSourceLabel: '',
  importLastSource: '',
  showAllMissingKanji: false,
  showAllAuditErrors: false,
  showAllAuditWarnings: false,
  isBuilding: false,
  isImporting: false,
  isRestoringBackup: false,
  isSubmittingBulk: false,
  isSavingWord: false,
  isSavingHanja: false,
  isSavingExample: false,
  keepMovingNextAfterExample: false,
  lastMeta: null,
  seq: {
    meta: 0,
    audit: 0,
    words: 0,
    hanja: 0,
    drawer: 0,
    hanjaModal: 0,
    dup: 0,
    hanjaDup: 0,
    hanjaLookup: 0,
    importPreview: 0,
    backups: 0,
  },
};

const MASTER_ID_RE = /\b((?:N[1-5]|NONE)_\d+)\b/g;

function extractMasterIdsFromMessage(msg) {
  const s = String(msg || '');
  const found = [];
  const seen = new Set();
  const addId = raw => {
    const id = String(raw || '').trim();
    if (!id || id.startsWith('EX_') || !/^[A-Za-z0-9_-]+$/.test(id)) return;
    if (!seen.has(id)) {
      seen.add(id);
      found.push(id);
    }
  };

  // 1) 표준 형식: (MASTER_ID) — 예문 오류, 후리가나 누락 등
  const parenMatches = s.matchAll(/\(([A-Za-z0-9_-]+)\)/g);
  for (const m of parenMatches) addId(m[1]);

  // 2) 중복 경고: (ID1 & ID2)
  const dupMatches = s.matchAll(/\(([A-Za-z0-9_-]+)\s*&\s*([A-Za-z0-9_-]+)\)/g);
  for (const m of dupMatches) {
    addId(m[1]);
    addId(m[2]);
  }

  // 3) 검증 실패 콜론 접두사: "CUSTOM_001: 표기 누락"
  const prefixMatch = /^([A-Za-z0-9_-]+):\s/.exec(s);
  if (prefixMatch) addId(prefixMatch[1]);

  // 4) 기본 JLPT ID 패턴 (빌드 실패 로그 등 자유 텍스트 대비)
  MASTER_ID_RE.lastIndex = 0;
  let stdMatch;
  while ((stdMatch = MASTER_ID_RE.exec(s)) !== null) {
    addId(stdMatch[1]);
  }

  return found;
}

async function api(url, options = {}) {
  const res = await fetch(url, {
    headers: { 'Content-Type': 'application/json', ...(options.headers || {}) },
    ...options,
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(data.error || `HTTP ${res.status}`);
  return data;
}

function showToast(msg, isError = false, options = {}) {
  const { actionLabel = '', onAction = null, duration = actionLabel ? 5500 : 3200 } = options;
  const el = document.getElementById('toast');
  el.innerHTML = '';
  const textSpan = document.createElement('span');
  textSpan.textContent = msg;
  el.appendChild(textSpan);

  if (actionLabel && typeof onAction === 'function') {
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'toast-action';
    btn.textContent = actionLabel;
    btn.addEventListener('click', () => {
      clearTimeout(showToast._t);
      el.classList.add('hidden');
      onAction();
    });
    el.appendChild(btn);
  }

  el.className = `toast ${isError ? 'error' : ''}`;
  clearTimeout(showToast._t);
  showToast._t = setTimeout(() => el.classList.add('hidden'), duration);
}

// --- In-App Confirm Modal (replaces native confirm/prompt) ---
let activeConfirmResolver = null;
function openConfirmModal({
  title = '확인',
  message = '',
  warningNote = '',
  confirmLabel = '확인',
  cancelLabel = '취소',
  danger = false,
  requireText = '',
} = {}) {
  if (activeConfirmResolver) {
    activeConfirmResolver(false);
    activeConfirmResolver = null;
  }
  const backdrop = document.getElementById('confirmModalBackdrop');
  const titleEl = document.getElementById('confirmModalTitle');
  const msgEl = document.getElementById('confirmModalMessage');
  const warnEl = document.getElementById('confirmModalWarning');
  const reqWrap = document.getElementById('confirmModalRequireWrap');
  const reqTextEl = document.getElementById('confirmModalRequireText');
  const inputEl = document.getElementById('confirmModalInput');
  const okBtn = document.getElementById('btnConfirmModalOk');
  const cancelBtn = document.getElementById('btnConfirmModalCancel');
  const closeBtn = document.getElementById('btnConfirmModalClose');

  titleEl.textContent = title;
  msgEl.textContent = message;
  if (warningNote) {
    warnEl.textContent = warningNote;
    warnEl.classList.remove('hidden');
  } else {
    warnEl.textContent = '';
    warnEl.classList.add('hidden');
  }

  okBtn.textContent = confirmLabel;
  okBtn.className = `btn ${danger ? 'btn-danger' : 'btn-primary'}`;
  cancelBtn.textContent = cancelLabel;

  const hasRequire = Boolean(requireText);
  if (hasRequire) {
    reqTextEl.textContent = requireText;
    inputEl.value = '';
    reqWrap.classList.remove('hidden');
    okBtn.disabled = true;
  } else {
    reqTextEl.textContent = '';
    inputEl.value = '';
    reqWrap.classList.add('hidden');
    okBtn.disabled = false;
  }

  backdrop.classList.remove('hidden');

  return new Promise(resolve => {
    const cleanup = result => {
      backdrop.classList.add('hidden');
      okBtn.removeEventListener('click', onOk);
      cancelBtn.removeEventListener('click', onCancel);
      closeBtn.removeEventListener('click', onCancel);
      backdrop.removeEventListener('click', onBackdrop);
      inputEl.removeEventListener('input', onInput);
      inputEl.removeEventListener('keydown', onInputKey);
      activeConfirmResolver = null;
      resolve(result);
    };
    const onOk = () => {
      if (hasRequire && inputEl.value !== requireText) return;
      cleanup(true);
    };
    const onCancel = () => cleanup(false);
    const onBackdrop = e => {
      if (e.target === backdrop) cleanup(false);
    };
    const onInput = () => {
      okBtn.disabled = inputEl.value !== requireText;
    };
    const onInputKey = e => {
      if (e.key === 'Enter' && !e.isComposing && inputEl.value === requireText) {
        e.preventDefault();
        cleanup(true);
      }
    };

    activeConfirmResolver = cleanup;
    okBtn.addEventListener('click', onOk);
    cancelBtn.addEventListener('click', onCancel);
    closeBtn.addEventListener('click', onCancel);
    backdrop.addEventListener('click', onBackdrop);
    if (hasRequire) {
      inputEl.addEventListener('input', onInput);
      inputEl.addEventListener('keydown', onInputKey);
      requestAnimationFrame(() => inputEl.focus());
    } else if (danger) {
      requestAnimationFrame(() => cancelBtn.focus());
    } else {
      requestAnimationFrame(() => okBtn.focus());
    }
  });
}

function escapeHtml(str) {
  return String(str ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

function getRubyValidationError(text) {
  if (!text || typeof text !== 'string') return '예문을 입력하세요.';
  let depth = 0;
  let pipeCount = 0;
  let leftLen = 0;
  let rightLen = 0;
  let inRight = false;

  for (let i = 0; i < text.length; i++) {
    const ch = text[i];
    if (ch === '{') {
      if (depth > 0) return `중괄호가 중첩되었습니다 (${i + 1}번째 글자).`;
      depth = 1;
      pipeCount = 0;
      leftLen = 0;
      rightLen = 0;
      inRight = false;
    } else if (ch === '}') {
      if (depth !== 1) return `짝이 맞지 않는 '}'입니다 (${i + 1}번째 글자).`;
      if (pipeCount !== 1) return `'{}' 안에 '|' 구분자는 정확히 1개여야 합니다.`;
      if (leftLen === 0 || rightLen === 0) return `빈 후리가나 구간('{|}' 형태)이 있습니다.`;
      depth = 0;
    } else if (ch === '|' && depth === 1) {
      pipeCount++;
      inRight = true;
    } else if (depth === 1) {
      if (inRight) rightLen++;
      else leftLen++;
    }
  }
  if (depth !== 0) return "열린 '{'가 닫히지 않았습니다.";
  return null;
}

function extractUnmarkedKanji(text) {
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

function renderRubyHtml(text, { showUnmarkedWarn = false, interactiveUnmarked = false } = {}) {
  if (!text) return '<span class="muted">후리가나 예문을 입력하면 여기에 미리보기가 표시됩니다.</span>';
  const err = getRubyValidationError(text);
  if (err) return `<span class="badge badge-warn">${escapeHtml(err)}</span>`;
  const safe = escapeHtml(text);
  const rendered = safe.replace(/\{([^|{}]+)\|([^|{}]+)\}/g, '<ruby>$1<rt>$2</rt></ruby>');
  if (!showUnmarkedWarn) return rendered;
  const unmarked = extractUnmarkedKanji(text);
  if (unmarked.length === 0) return rendered;
  if (!interactiveUnmarked) {
    return `${rendered}<div><span class="ruby-missing-warn">⚠ 후리가나 미적용 한자: ${escapeHtml(unmarked.join(', '))}</span></div>`;
  }
  const chips = unmarked.map(ch =>
    `<button type="button" class="ruby-missing-chip" data-wrap-kanji="${escapeHtml(ch)}" title="클릭하여 본문의 '${escapeHtml(ch)}'를 {${escapeHtml(ch)}|}로 감싸기">${escapeHtml(ch)}</button>`
  ).join('');
  return `${rendered}<div><span class="ruby-missing-warn">⚠ 후리가나 미적용 한자 (클릭 시 감싸기): ${chips}</span></div>`;
}

function wrapFirstUnmarkedKanji(inputEl, kanjiChar) {
  if (!inputEl || !kanjiChar) return;
  const text = inputEl.value;
  let inRuby = false;
  let targetIdx = -1;
  for (let i = 0; i < text.length; i++) {
    const ch = text[i];
    if (ch === '{') inRuby = true;
    else if (ch === '}') inRuby = false;
    else if (!inRuby && ch === kanjiChar) {
      targetIdx = i;
      break;
    }
  }
  if (targetIdx === -1) return;
  const wrapped = `{${kanjiChar}|}`;
  inputEl.value = text.slice(0, targetIdx) + wrapped + text.slice(targetIdx + kanjiChar.length);
  const caret = targetIdx + kanjiChar.length + 2;
  inputEl.focus();
  inputEl.setSelectionRange(caret, caret);
  inputEl.dispatchEvent(new Event('input', { bubbles: true }));
}

function bindUnmarkedKanjiChips(containerEl, inputEl) {
  if (!containerEl || !inputEl) return;
  containerEl.querySelectorAll('[data-wrap-kanji]').forEach(btn => {
    btn.addEventListener('click', () => wrapFirstUnmarkedKanji(inputEl, btn.dataset.wrapKanji));
  });
}

function updateReadingWarning() {
  const el = document.getElementById('fReadingWarnHint');
  if (!el) return;
  const val = document.getElementById('fReading').value.trim();
  if (!val) {
    el.classList.add('hidden');
    el.textContent = '';
    return;
  }
  const hasNonKana = /[^\u3040-\u309f\u30a0-\u30ffー・\s()（）〜~、,\/]/u.test(val);
  if (hasNonKana) {
    el.textContent = '⚠ 읽기란에 히라가나/가타카나 외 문자가 포함되어 있습니다.';
    el.classList.remove('hidden');
  } else {
    el.classList.add('hidden');
    el.textContent = '';
  }
}

function formatRelativeTime(ms) {
  const n = Number(ms || 0);
  if (!Number.isFinite(n) || n <= 0) return '';
  const diffSec = Math.max(0, Math.floor((Date.now() - n) / 1000));
  if (diffSec < 60) return '방금 전';
  const diffMin = Math.floor(diffSec / 60);
  if (diffMin < 60) return `${diffMin}분 전`;
  const diffHr = Math.floor(diffMin / 60);
  if (diffHr < 24) return `${diffHr}시간 전`;
  const diffDay = Math.floor(diffHr / 24);
  if (diffDay < 30) return `${diffDay}일 전`;
  return new Date(n).toLocaleDateString();
}

function formatAuditMessage(msg) {
  let s = String(msg || '');
  s = s.replace(/^Validation failed with (\d+) error\(s\): /, '검증 실패 (오류 $1건): ');
  s = s.replace(/^Duplicate \(expression, reading\): (.+?)\|\|(.+?) \((.+?) & (.+?)\)$/, '표기·읽기 중복: $1 ($2) — $3, $4');
  s = s.replace(/^Active words without examples: (\d+)$/, '예문 누락 활성 단어: $1개');
  s = s.replace(/^Unmarked kanji in example \(([^)]+)\): (.+)$/, '예문 후리가나 누락 ($1): $2');
  s = s.replace(/ruby error - Nested '\{' at index (\d+)/g, "후리가나 문법 오류 — 중괄호 '{' 중첩 ($1번째 글자)");
  s = s.replace(/ruby error - Unmatched '\}' at index (\d+)/g, "후리가나 문법 오류 — 짝이 맞지 않는 '}' ($1번째 글자)");
  s = s.replace(/ruby error - Expected single '\|' inside \{\} before index (\d+)/g, "후리가나 문법 오류 — '{}' 안의 '|' 구분자 오류 ($1번째 글자 부근)");
  s = s.replace(/ruby error - Empty ruby segment before index (\d+)/g, '후리가나 문법 오류 — 빈 후리가나 구간 ($1번째 글자 부근)');
  s = s.replace(/ruby error - Unclosed '\{'/g, "후리가나 문법 오류 — 닫히지 않은 '{'");
  s = s.replace(/ruby error - Empty sentence/g, '후리가나 문법 오류 — 빈 예문');
  s = s.replace(/: blank expression\b/g, ': 표기 누락');
  s = s.replace(/: blank reading\b/g, ': 읽기 누락');
  s = s.replace(/: blank meaning\b/g, ': 뜻 누락');
  s = s.replace(/: blank translation\b/g, ': 예문 번역 누락');
  s = s.replace(/: empty pos_codes\b/g, ': 품사 누락');
  s = s.replace(/: unknown pos '([^']+)'/g, ": 알 수 없는 품사 '$1'");
  s = s.replace(/: invalid jlpt_level '([^']+)'/g, ": 유효하지 않은 JLPT 급수 '$1'");
  s = s.replace(/^Blank master_id$/, 'Master ID 누락');
  return s;
}

function linkifyMasterIds(text, extraIds = []) {
  const ids = Array.from(new Set([...extractMasterIdsFromMessage(text), ...extraIds]));
  let escaped = escapeHtml(text);
  if (ids.length === 0) return escaped;
  const sortedIds = ids.slice().sort((a, b) => b.length - a.length);
  const tokens = [];
  for (const id of sortedIds) {
    const escapedId = id.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
    const re = new RegExp(`(?<![A-Za-z0-9_-])${escapedId}(?![A-Za-z0-9_-])`, 'g');
    escaped = escaped.replace(re, match => {
      const idx = tokens.length;
      tokens.push(`<button type="button" class="id-link-btn" data-open-word="${escapeHtml(match)}">${escapeHtml(match)}</button>`);
      return `\u0000LINK_${idx}\u0000`;
    });
  }
  return escaped.replace(/\u0000LINK_(\d+)\u0000/g, (_, idx) => tokens[Number(idx)] || '');
}

function updateFilterActiveIndicators() {
  const wordChecks = [
    ['wordSearchInput', document.getElementById('wordSearchInput').value.trim() !== ''],
    ['wordJlptFilter', document.getElementById('wordJlptFilter').value !== ''],
    ['wordPosFilter', document.getElementById('wordPosFilter').value !== ''],
    ['wordActiveFilter', document.getElementById('wordActiveFilter').value !== '1'],
    ['wordSortSelect', document.getElementById('wordSortSelect').value !== 'id'],
    ['wordIncludeExamplesCheck', document.getElementById('wordIncludeExamplesCheck').checked],
    ['wordNoExampleCheck', document.getElementById('wordNoExampleCheck').checked],
    ['wordUnmarkedRubyCheck', document.getElementById('wordUnmarkedRubyCheck').checked],
    ['wordRubyErrorCheck', Boolean(document.getElementById('wordRubyErrorCheck')?.checked)],
    ['wordChangedOnlyCheck', document.getElementById('wordChangedOnlyCheck').checked],
  ];
  let wordActiveCount = 0;
  for (const [id, active] of wordChecks) {
    const el = document.getElementById(id);
    if (!el) continue;
    const target = el.type === 'checkbox' ? el.closest('.checkbox-inline') : el;
    if (target) target.classList.toggle('is-filter-active', active);
    if (active) wordActiveCount++;
  }
  const resetWordBtn = document.getElementById('btnResetWordFilters');
  if (resetWordBtn) {
    resetWordBtn.textContent = wordActiveCount > 0 ? `초기화 (${wordActiveCount})` : '초기화';
    resetWordBtn.disabled = wordActiveCount === 0;
  }

  const sortDirBtn = document.getElementById('btnWordSortDir');
  if (sortDirBtn) {
    sortDirBtn.textContent = state.wordSortDir === 'desc' ? '▼' : '▲';
    sortDirBtn.title = state.wordSortDir === 'desc'
      ? '현재 내림차순 (클릭 시 오름차순 전환)'
      : '현재 오름차순 (클릭 시 내림차순 전환)';
  }

  const hanjaChecks = [
    ['hanjaSearchInput', document.getElementById('hanjaSearchInput').value.trim() !== ''],
    ['hanjaJlptFilter', document.getElementById('hanjaJlptFilter').value !== ''],
    ['hanjaUsageFilter', document.getElementById('hanjaUsageFilter').value !== ''],
    ['hanjaMissingFilter', document.getElementById('hanjaMissingFilter').value !== ''],
    ['hanjaSortSelect', (document.getElementById('hanjaSortSelect')?.value || 'jlpt') !== 'jlpt'],
  ];
  let hanjaActiveCount = 0;
  for (const [id, active] of hanjaChecks) {
    const el = document.getElementById(id);
    if (el) el.classList.toggle('is-filter-active', active);
    if (active) hanjaActiveCount++;
  }
  const resetHanjaBtn = document.getElementById('btnResetHanjaFilters');
  if (resetHanjaBtn) {
    resetHanjaBtn.textContent = hanjaActiveCount > 0 ? `초기화 (${hanjaActiveCount})` : '초기화';
    resetHanjaBtn.disabled = hanjaActiveCount === 0;
  }
}

// --- TTS (Web Speech API) ---
function rubyToReadingText(text) {
  return String(text || '').replace(/\{([^|{}]+)\|([^|{}]+)\}/g, '$2').trim();
}

function getJapaneseTtsStatus() {
  if (!('speechSynthesis' in window) || typeof SpeechSynthesisUtterance === 'undefined') {
    return { supported: false, reason: '이 브라우저는 음성 합성(TTS)을 지원하지 않습니다.' };
  }
  const voices = window.speechSynthesis.getVoices();
  if (voices.length > 0 && !voices.some(v => (v.lang || '').toLowerCase().startsWith('ja'))) {
    return { supported: false, reason: '브라우저에 일본어(ja-JP) 음성이 설치되어 있지 않습니다.' };
  }
  return { supported: true, reason: '일본어 발음 듣기' };
}

function speakJapanese(text) {
  const status = getJapaneseTtsStatus();
  if (!status.supported) {
    showToast(status.reason, true);
    return;
  }
  const clean = String(text || '').trim();
  if (!clean) {
    showToast('읽을 일본어 텍스트가 없습니다.', true);
    return;
  }
  try {
    window.speechSynthesis.cancel();
    const utter = new SpeechSynthesisUtterance(clean);
    utter.lang = 'ja-JP';
    const jaVoice = window.speechSynthesis.getVoices().find(v => (v.lang || '').toLowerCase().startsWith('ja'));
    if (jaVoice) utter.voice = jaVoice;
    utter.rate = 0.95;
    window.speechSynthesis.speak(utter);
  } catch (err) {
    showToast(`발음 재생 실패: ${err.message}`, true);
  }
}

function applyTtsButtonState(btn) {
  if (!btn) return;
  const status = getJapaneseTtsStatus();
  btn.disabled = !status.supported;
  btn.title = status.reason;
}

// --- Ruby Input Helpers ---
const KANA_CHAR_RE = /^[\u3040-\u309f\u30a0-\u30ff]$/;

function buildWordRubySnippet(expr, read) {
  const e = String(expr || '').trim();
  const r = String(read || '').trim();
  if (!e) return '';
  if (!r || e === r) return e;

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

function normalizeSingleLineRuby(text) {
  return String(text || '').replace(/\r?\n+/g, ' ').trim();
}

function attachRubyTextareaHandlers(textareaEl, { submitOnEnter = false } = {}) {
  if (!textareaEl || textareaEl.dataset.rubyBound === '1') return;
  textareaEl.dataset.rubyBound = '1';
  textareaEl.addEventListener('keydown', e => {
    if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
      e.preventDefault();
      if (submitOnEnter) {
        const form = textareaEl.closest('form');
        if (form) form.requestSubmit();
      }
    }
  });
  textareaEl.addEventListener('paste', e => {
    const pasted = e.clipboardData?.getData('text/plain');
    if (pasted && /[\r\n]/.test(pasted)) {
      e.preventDefault();
      const cleaned = pasted.replace(/\r?\n+/g, ' ');
      const start = textareaEl.selectionStart ?? textareaEl.value.length;
      const end = textareaEl.selectionEnd ?? textareaEl.value.length;
      textareaEl.value = textareaEl.value.slice(0, start) + cleaned + textareaEl.value.slice(end);
      const caret = start + cleaned.length;
      textareaEl.setSelectionRange(caret, caret);
      textareaEl.dispatchEvent(new Event('input', { bubbles: true }));
    }
  });
}

function insertWordRubyIntoInput(inputEl) {
  const expr = document.getElementById('fExpression').value.trim();
  const read = document.getElementById('fReading').value.trim();
  if (!expr) {
    showToast('먼저 단어의 표기를 입력하세요.', true);
    return;
  }
  const snippet = buildWordRubySnippet(expr, read);
  const start = inputEl.selectionStart ?? inputEl.value.length;
  const end = inputEl.selectionEnd ?? inputEl.value.length;
  inputEl.value = inputEl.value.slice(0, start) + snippet + inputEl.value.slice(end);
  const caret = start + snippet.length;
  inputEl.focus();
  inputEl.setSelectionRange(caret, caret);
  inputEl.dispatchEvent(new Event('input', { bubbles: true }));
}

function wrapSelectedRubyInInput(inputEl) {
  const start = inputEl.selectionStart ?? 0;
  const end = inputEl.selectionEnd ?? 0;
  const selected = inputEl.value.slice(start, end);
  if (selected) {
    const wrapped = `{${selected}|}`;
    inputEl.value = inputEl.value.slice(0, start) + wrapped + inputEl.value.slice(end);
    const caret = start + selected.length + 2;
    inputEl.focus();
    inputEl.setSelectionRange(caret, caret);
  } else {
    const placeholder = '{|}';
    inputEl.value = inputEl.value.slice(0, start) + placeholder + inputEl.value.slice(end);
    const caret = start + 1;
    inputEl.focus();
    inputEl.setSelectionRange(caret, caret);
  }
  inputEl.dispatchEvent(new Event('input', { bubbles: true }));
}

async function suggestAndApplyRuby(inputEl, triggerBtn = null) {
  const original = inputEl.value;
  if (!original.trim()) {
    showToast('먼저 예문 텍스트를 입력하세요.', true);
    inputEl.focus();
    return;
  }
  const prevLabel = triggerBtn ? triggerBtn.textContent : '';
  if (triggerBtn) {
    triggerBtn.disabled = true;
    triggerBtn.textContent = '변환 중...';
  }
  try {
    const res = await api('/api/ruby/suggest', {
      method: 'POST',
      body: JSON.stringify({
        text: original,
        currentExpression: document.getElementById('fExpression').value.trim(),
        currentReading: document.getElementById('fReading').value.trim(),
      }),
    });
    if (!res.changed) {
      showToast('새로 채울 수 있는 후리가나 후보를 찾지 못했습니다.');
      return;
    }
    inputEl.value = res.suggested;
    inputEl.dispatchEvent(new Event('input', { bubbles: true }));
    inputEl.focus();
    showToast(`후리가나 초안 ${res.replacedCount}곳을 채웠습니다. 문맥 읽기를 확인하세요.`, false, {
      actionLabel: '원문 되돌리기',
      onAction: () => {
        inputEl.value = original;
        inputEl.dispatchEvent(new Event('input', { bubbles: true }));
        inputEl.focus();
      },
    });
  } catch (err) {
    showToast(`후리가나 자동 채우기 실패: ${err.message}`, true);
  } finally {
    if (triggerBtn) {
      triggerBtn.disabled = false;
      triggerBtn.textContent = prevLabel;
    }
  }
}

// --- URL State Sync ---
function syncUrlState({ push = false } = {}) {
  const params = new URLSearchParams();
  if (state.activeTab && state.activeTab !== 'words') params.set('tab', state.activeTab);

  const wq = document.getElementById('wordSearchInput').value.trim();
  const wj = document.getElementById('wordJlptFilter').value;
  const wp = document.getElementById('wordPosFilter').value;
  const wa = document.getElementById('wordActiveFilter').value;
  const ws = document.getElementById('wordSortSelect').value;
  const wi = document.getElementById('wordIncludeExamplesCheck').checked;
  const wn = document.getElementById('wordNoExampleCheck').checked;
  const wu = document.getElementById('wordUnmarkedRubyCheck').checked;
  const we = Boolean(document.getElementById('wordRubyErrorCheck')?.checked);
  const wc = document.getElementById('wordChangedOnlyCheck').checked;
  if (wq) params.set('q', wq);
  if (wj) params.set('jlpt', wj);
  if (wp) params.set('pos', wp);
  if (wa && wa !== '1') params.set('active', wa);
  if (ws && ws !== 'id') params.set('sort', ws);
  if (state.wordSortDir && state.wordSortDir !== (ws === 'updated' ? 'desc' : 'asc')) params.set('dir', state.wordSortDir);
  if (wi) params.set('includeExamples', '1');
  if (wn) params.set('noExample', '1');
  if (wu) params.set('unmarkedRuby', '1');
  if (we) params.set('rubyError', '1');
  if (wc) params.set('changed', '1');
  if (state.wordsPage > 1) params.set('page', String(state.wordsPage));
  if (state.wordsPageSize !== 50) params.set('pageSize', String(state.wordsPageSize));

  const hq = document.getElementById('hanjaSearchInput').value.trim();
  const hj = document.getElementById('hanjaJlptFilter').value;
  const hu = document.getElementById('hanjaUsageFilter').value;
  const hm = document.getElementById('hanjaMissingFilter').value;
  const hs = document.getElementById('hanjaSortSelect')?.value || 'jlpt';
  if (hq) params.set('hq', hq);
  if (hj) params.set('hjlpt', hj);
  if (hu) params.set('husage', hu);
  if (hm) params.set('hmissing', hm);
  if (hs && hs !== 'jlpt') params.set('hsort', hs);
  if (state.hanjaPage > 1) params.set('hpage', String(state.hanjaPage));

  const qs = params.toString();
  const nextUrl = qs ? `${window.location.pathname}?${qs}` : window.location.pathname;
  const currentUrl = `${window.location.pathname}${window.location.search}`;
  if (push && nextUrl !== currentUrl) {
    history.pushState({ tab: state.activeTab }, '', nextUrl);
  } else {
    history.replaceState({ tab: state.activeTab }, '', nextUrl);
  }
}

function restoreUrlState() {
  const params = new URLSearchParams(window.location.search);
  const tab = params.get('tab');
  state.activeTab = (tab && ['words', 'hanja', 'audit', 'deploy'].includes(tab)) ? tab : 'words';

  document.getElementById('wordSearchInput').value = params.get('q') || '';
  document.getElementById('wordJlptFilter').value = params.get('jlpt') || '';
  document.getElementById('wordPosFilter').value = params.get('pos') || '';
  document.getElementById('wordActiveFilter').value = params.get('active') || '1';
  const restoredSort = params.get('sort') || 'id';
  document.getElementById('wordSortSelect').value = restoredSort;
  const restoredDir = params.get('dir');
  state.wordSortDir = (restoredDir === 'asc' || restoredDir === 'desc')
    ? restoredDir
    : (restoredSort === 'updated' ? 'desc' : 'asc');
  document.getElementById('wordIncludeExamplesCheck').checked = params.get('includeExamples') === '1';
  document.getElementById('wordNoExampleCheck').checked = params.get('noExample') === '1';
  document.getElementById('wordUnmarkedRubyCheck').checked = params.get('unmarkedRuby') === '1';
  const rubyErrEl = document.getElementById('wordRubyErrorCheck');
  if (rubyErrEl) rubyErrEl.checked = params.get('rubyError') === '1';
  document.getElementById('wordChangedOnlyCheck').checked = params.get('changed') === '1';

  const page = Number(params.get('page') || 1);
  state.wordsPage = Number.isFinite(page) && page >= 1 ? Math.floor(page) : 1;
  const pageSize = Number(params.get('pageSize') || 50);
  if ([50, 100, 200].includes(pageSize)) {
    state.wordsPageSize = pageSize;
    document.getElementById('wordPageSize').value = String(pageSize);
  }

  document.getElementById('hanjaSearchInput').value = params.get('hq') || '';
  document.getElementById('hanjaJlptFilter').value = params.get('hjlpt') || '';
  document.getElementById('hanjaUsageFilter').value = params.get('husage') || '';
  document.getElementById('hanjaMissingFilter').value = params.get('hmissing') || '';
  const hsortEl = document.getElementById('hanjaSortSelect');
  if (hsortEl) hsortEl.value = params.get('hsort') || 'jlpt';
  const hpage = Number(params.get('hpage') || 1);
  state.hanjaPage = Number.isFinite(hpage) && hpage >= 1 ? Math.floor(hpage) : 1;
}

function switchTab(tabName, { pushHistory = true } = {}) {
  state.activeTab = tabName;
  document.querySelectorAll('.nav-item').forEach(b => b.classList.toggle('active', b.dataset.tab === tabName));
  document.querySelectorAll('.tab-panel').forEach(p => p.classList.toggle('active', p.id === `tab-${tabName}`));
  syncUrlState({ push: pushHistory });
  if (tabName === 'words') loadWords();
  if (tabName === 'hanja') loadHanja();
  if (tabName === 'audit') loadAudit();
  if (tabName === 'deploy') {
    loadMeta();
    loadBackups();
  }
}

function navigateToWordsWithFilter({
  q = '',
  jlpt = '',
  pos = '',
  active = '1',
  includeExamples = false,
  noExample = false,
  unmarkedRuby = false,
  rubyError = false,
  changedSinceBuild = false,
  sort = 'id',
  dir = null,
} = {}) {
  document.getElementById('wordSearchInput').value = q;
  document.getElementById('wordJlptFilter').value = jlpt;
  document.getElementById('wordPosFilter').value = pos;
  document.getElementById('wordActiveFilter').value = active;
  document.getElementById('wordIncludeExamplesCheck').checked = Boolean(includeExamples);
  document.getElementById('wordNoExampleCheck').checked = Boolean(noExample);
  document.getElementById('wordUnmarkedRubyCheck').checked = Boolean(unmarkedRuby);
  const rubyErrEl = document.getElementById('wordRubyErrorCheck');
  if (rubyErrEl) rubyErrEl.checked = Boolean(rubyError);
  document.getElementById('wordChangedOnlyCheck').checked = Boolean(changedSinceBuild);
  document.getElementById('wordSortSelect').value = sort;
  state.wordSortDir = (dir === 'asc' || dir === 'desc') ? dir : (sort === 'updated' ? 'desc' : 'asc');
  state.wordsPage = 1;
  switchTab('words', { pushHistory: true });
}

function navigateToHanjaWithFilter({
  q = '',
  jlpt = '',
  usage = '',
  missing = '',
} = {}) {
  document.getElementById('hanjaSearchInput').value = q;
  document.getElementById('hanjaJlptFilter').value = jlpt;
  document.getElementById('hanjaUsageFilter').value = usage;
  document.getElementById('hanjaMissingFilter').value = missing;
  state.hanjaPage = 1;
  switchTab('hanja', { pushHistory: true });
}

// --- Dirty State Helpers ---
function captureWordFormSnapshot() {
  return JSON.stringify({
    master_id: document.getElementById('fMasterId').value.trim(),
    jlpt_level: document.getElementById('fJlpt').value,
    expression: document.getElementById('fExpression').value.trim(),
    reading: document.getElementById('fReading').value.trim(),
    meaning: document.getElementById('fMeaning').value.trim(),
    pos_codes: getSelectedPosCodes(),
    pitch_hint: document.getElementById('fPitchHint').value.trim(),
    is_active: document.getElementById('fIsActive').value,
    create_ex_ja: state.editingWordId ? '' : document.getElementById('fCreateExJa').value.trim(),
    create_ex_ko: state.editingWordId ? '' : document.getElementById('fCreateExKo').value.trim(),
  });
}

function isEditingExampleDirty() {
  if (state.editingExampleId === null) return false;
  const form = document.querySelector(`.example-edit-form[data-ex-id="${CSS.escape(state.editingExampleId)}"]`);
  const orig = state.editingWordExamples.find(ex => ex.example_id === state.editingExampleId);
  if (!form || !orig) return false;
  const curJa = form.querySelector('.edit-ex-ja')?.value.trim() ?? '';
  const curKo = form.querySelector('.edit-ex-ko')?.value.trim() ?? '';
  return curJa !== String(orig.sentence_ruby || '').trim() || curKo !== String(orig.translation || '').trim();
}

async function confirmDiscardExampleEdit() {
  if (!isEditingExampleDirty()) return true;
  return openConfirmModal({
    title: '예문 수정 취소',
    message: '수정 중인 예문 내용을 버리고 취소할까요?',
    confirmLabel: '버리고 취소',
    danger: true,
  });
}

function hasUnsavedExampleDraft() {
  if (isEditingExampleDirty()) return true;
  const newExJa = document.getElementById('fNewExJa').value.trim();
  const newExKo = document.getElementById('fNewExKo').value.trim();
  return Boolean(newExJa || newExKo);
}

function isWordFormDirty() {
  if (document.getElementById('wordDrawer').classList.contains('hidden')) return false;
  return state.wordFormSnapshot !== null && captureWordFormSnapshot() !== state.wordFormSnapshot;
}

function isWordDrawerDirty() {
  if (document.getElementById('wordDrawer').classList.contains('hidden')) return false;
  return isWordFormDirty() || hasUnsavedExampleDraft();
}

function syncWordSaveButtonState() {
  const saveBtn = document.getElementById('btnSaveWord');
  if (!saveBtn) return;
  if (state.isSavingWord) {
    saveBtn.disabled = true;
    return;
  }
  if (!state.editingWordId) {
    saveBtn.disabled = false;
    saveBtn.title = '새 단어 저장 (Ctrl+S)';
    return;
  }
  const dirty = isWordFormDirty();
  saveBtn.disabled = !dirty;
  saveBtn.title = dirty ? '변경된 단어 정보 저장 (Ctrl+S)' : '변경된 내용이 없습니다';
}

function syncHanjaSaveButtonState() {
  const saveBtn = document.getElementById('btnSaveHanja');
  if (!saveBtn) return;
  if (state.isSavingHanja) {
    saveBtn.disabled = true;
    return;
  }
  if (!state.editingHanjaChar) {
    saveBtn.disabled = false;
    saveBtn.title = '새 한자 등록 (Ctrl+S)';
    return;
  }
  const dirty = isHanjaModalDirty();
  saveBtn.disabled = !dirty;
  saveBtn.title = dirty ? '변경된 한자 정보 저장 (Ctrl+S)' : '변경된 내용이 없습니다';
}

function updateDirtyBadge() {
  const badge = document.getElementById('drawerDirtyBadge');
  const formDirty = isWordFormDirty();
  const exDirty = hasUnsavedExampleDraft();
  syncWordSaveButtonState();
  if (!formDirty && !exDirty) {
    badge.classList.add('hidden');
    badge.textContent = '미저장';
    return;
  }
  if (formDirty && exDirty) badge.textContent = '단어·예문 미저장';
  else if (formDirty) badge.textContent = '단어 미저장';
  else badge.textContent = '예문 미저장';
  badge.classList.remove('hidden');
}

async function confirmDiscardIfDirty() {
  if (!isWordDrawerDirty()) return true;
  return openConfirmModal({
    title: '미저장 변경사항',
    message: '저장하지 않은 단어/예문 수정 내용이 있습니다.\n변경 내용을 버리고 이동할까요?',
    confirmLabel: '버리고 이동',
    danger: true,
  });
}

function captureHanjaFormSnapshot() {
  return JSON.stringify({
    character: document.getElementById('hChar').value.trim(),
    jlpt_level: document.getElementById('hJlpt').value,
    korean_meaning: document.getElementById('hKorean').value.trim(),
    on_reading: document.getElementById('hOn').value.trim(),
    kun_reading: document.getElementById('hKun').value.trim(),
    stroke_count: String(document.getElementById('hStroke').value || '0').trim(),
  });
}

function isHanjaModalDirty() {
  if (document.getElementById('hanjaModalBackdrop').classList.contains('hidden')) return false;
  if (state.hanjaFormSnapshot === null) return false;
  return captureHanjaFormSnapshot() !== state.hanjaFormSnapshot;
}

function updateHanjaDirtyBadge() {
  document.getElementById('hanjaDirtyBadge').classList.toggle('hidden', !isHanjaModalDirty());
  syncHanjaSaveButtonState();
}

// --- Meta ---
async function loadMeta() {
  const reqSeq = ++state.seq.meta;
  try {
    const data = await api('/api/meta');
    if (reqSeq !== state.seq.meta) return;
    state.lastMeta = data;
    state.posCodes = data.posCodes;
    state.posMap = Object.fromEntries(data.posCodes.map(p => [p.code, p.name_ko]));

    document.getElementById('statWords').textContent = `${data.counts.activeWords.toLocaleString()}개`;
    const activeExamples = data.counts.activeExamples ?? data.counts.examples;
    const statExamplesEl = document.getElementById('statExamples');
    statExamplesEl.textContent = `${activeExamples.toLocaleString()}개`;
    statExamplesEl.title = data.counts.examples !== activeExamples
      ? `활성 단어 예문 ${activeExamples.toLocaleString()}개 (비활성 포함 전체 ${data.counts.examples.toLocaleString()}개)`
      : '';
    document.getElementById('statHanja').textContent = `${data.counts.hanja.toLocaleString()}자`;
    document.getElementById('statVersion').textContent = `v${data.masterMeta.version || 1}`;

    document.getElementById('navDeployBadge').classList.toggle('hidden', !data.hasUnbuiltChanges);
    const navDeployBtn = document.querySelector('.nav-item[data-tab="deploy"]');
    if (navDeployBtn) {
      navDeployBtn.title = data.hasUnbuiltChanges
        ? 'Android DB 빌드 · 입출력 (미빌드 변경사항 있음)'
        : 'Android DB 빌드 · 입출력';
    }

    const navAuditBadge = document.getElementById('navAuditBadge');
    const navAuditBtn = document.querySelector('.nav-item[data-tab="audit"]');
    if (navAuditBadge) {
      const aSum = data.auditSummary;
      if (aSum && aSum.errorCount > 0) {
        navAuditBadge.textContent = `오류 ${aSum.errorCount}`;
        navAuditBadge.className = 'nav-badge badge-error';
        if (navAuditBtn) navAuditBtn.title = `품질 검수 · 통계 (오류 ${aSum.errorCount}건)`;
      } else if (aSum && aSum.missingKanjiCount > 0) {
        navAuditBadge.textContent = `한자 ${aSum.missingKanjiCount}`;
        navAuditBadge.className = 'nav-badge badge-warn-soft';
        if (navAuditBtn) navAuditBtn.title = `품질 검수 · 통계 (미등록 한자 ${aSum.missingKanjiCount}자)`;
      } else {
        navAuditBadge.textContent = '';
        navAuditBadge.className = 'nav-badge hidden';
        if (navAuditBtn) navAuditBtn.title = '품질 검수 · 통계';
      }
    }

    const posFilter = document.getElementById('wordPosFilter');
    if (posFilter.options.length <= 1) {
      const prevVal = new URLSearchParams(window.location.search).get('pos') || '';
      for (const p of data.posCodes) {
        const opt = document.createElement('option');
        opt.value = p.code;
        opt.textContent = `${p.name_ko} (${p.code})`;
        posFilter.appendChild(opt);
      }
      if (prevVal) posFilter.value = prevVal;
    }

    const bulkPosChips = document.getElementById('bulkPosChips');
    if (bulkPosChips && !bulkPosChips.children.length) {
      for (const p of data.posCodes) {
        const btn = document.createElement('button');
        btn.type = 'button';
        btn.className = 'pos-chip';
        btn.dataset.code = p.code;
        btn.textContent = p.name_ko;
        btn.addEventListener('click', () => {
          btn.classList.toggle('selected');
          updateBulkPosSummary();
        });
        bulkPosChips.appendChild(btn);
      }
      updateBulkPosSummary();
    }

    const chipBox = document.getElementById('fPosChips');
    if (!chipBox.children.length) {
      for (const p of data.posCodes) {
        const btn = document.createElement('button');
        btn.type = 'button';
        btn.className = 'pos-chip';
        btn.dataset.code = p.code;
        btn.textContent = p.name_ko;
        btn.addEventListener('click', () => {
          btn.classList.toggle('selected');
          updatePosValidationHint();
          updateDirtyBadge();
        });
        chipBox.appendChild(btn);
      }
    }

    const aMeta = data.androidAssetsMeta;
    const recent = data.recentChanges || { totalCount: 0, items: [] };
    const unbuiltReason = data.hasUnbuiltChanges && recent.totalCount === 0
      ? ' (한자 사전 또는 메타 정보 변경)'
      : '';
    const unbuiltHtml = data.hasUnbuiltChanges
      ? `<div class="unbuilt-banner">⚠ 원본 DB에 미빌드 변경사항이 있습니다${unbuiltReason}. 앱 반영 전 아래 빌드 버튼을 실행하세요.</div>`
      : '<div style="margin-top:6px"><span class="badge badge-ok">최신 빌드 반영됨</span></div>';

    const formatDeltaBadge = (label, diff) => {
      const cls = diff === 0 ? 'is-zero' : (diff < 0 ? 'is-neg' : '');
      const text = diff === 0 ? `${label} ±0` : `${label} ${diff > 0 ? `+${diff.toLocaleString()}` : diff.toLocaleString()}`;
      return `<span class="delta-badge ${cls}">${escapeHtml(text)}</span>`;
    };
    const activeExCount = data.counts.activeExamples ?? data.counts.examples;
    const expectedDeltaHtml = aMeta ? `
      <div class="deploy-delta-row">
        <strong>빌드 예상 증감(Δ):</strong>
        ${formatDeltaBadge('단어', data.counts.activeWords - aMeta.wordCount)}
        ${formatDeltaBadge('예문', activeExCount - (aMeta.exampleCount ?? 0))}
        ${formatDeltaBadge('한자', data.counts.hanja - (aMeta.hanjaCount ?? 0))}
      </div>
    ` : '';

    document.getElementById('deployMetaBox').innerHTML = `
      <div><strong>마스터 원본 DB 버전:</strong> v${escapeHtml(data.masterMeta.version || 1)} (활성 단어 ${data.counts.activeWords.toLocaleString()}개, 활성 예문 ${activeExCount.toLocaleString()}개, 한자 ${data.counts.hanja.toLocaleString()}자)</div>
      <div><strong>현재 Android 시드 DB:</strong> ${
        aMeta
          ? `v${aMeta.version} · 단어 ${aMeta.wordCount.toLocaleString()}개 · 예문 ${(aMeta.exampleCount ?? 0).toLocaleString()}개 · 한자 ${(aMeta.hanjaCount ?? 0).toLocaleString()}자 · ${(aMeta.sizeBytes / 1024 / 1024).toFixed(2)} MB · 빌드 ${new Date(aMeta.builtAt).toLocaleString()}`
          : '<span class="badge badge-warn">아직 추출되지 않음</span>'
      }</div>
      ${expectedDeltaHtml}
      ${unbuiltHtml}
    `;

    const previewBox = document.getElementById('deployPreviewBox');
    const auditSum = data.auditSummary;
    if (auditSum || recent.totalCount > 0) {
      const auditHtml = auditSum ? `
        <div class="deploy-audit-row">
          <div class="deploy-audit-badges">
            <strong>사전 검수:</strong>
            ${auditSum.errorCount > 0
              ? `<span class="badge badge-warn">오류 ${auditSum.errorCount}건</span>`
              : '<span class="badge badge-ok">오류 0건</span>'}
            ${auditSum.warningCount > 0
              ? `<span class="badge badge-N3">경고 ${auditSum.warningCount}건</span>`
              : '<span class="badge badge-ok">경고 0건</span>'}
            ${auditSum.missingKanjiCount > 0
              ? `<span class="badge badge-warn">미등록 한자 ${auditSum.missingKanjiCount}자</span>`
              : '<span class="badge badge-ok">한자 100%</span>'}
          </div>
          <button type="button" class="btn btn-secondary btn-sm" id="btnDeployGoAudit">품질 검수 탭에서 확인</button>
        </div>
      ` : '';

      const recentHtml = recent.totalCount > 0 ? `
        <details class="recent-changes-details">
          <summary>마지막 빌드 이후 변경된 단어 (${recent.totalCount.toLocaleString()}건${recent.totalCount > 20 ? ' 중 최근 20건' : ''})</summary>
          <div style="margin-top:6px">
            <button type="button" class="btn btn-secondary btn-sm" id="btnViewAllRecentChanges">전체 변경 단어 목록에서 보기</button>
          </div>
          <div class="recent-changes-list">
            ${recent.items.map(item => `
              <div class="recent-change-item">
                <button type="button" class="id-link-btn" data-open-word="${escapeHtml(item.master_id)}">${escapeHtml(item.master_id)}</button>
                <span class="badge badge-${escapeHtml(item.jlpt_level)}">${escapeHtml(item.jlpt_level)}</span>
                <strong>${escapeHtml(item.expression)}</strong>
                <span class="muted">(${escapeHtml(item.reading)}) · ${escapeHtml(item.meaning)}</span>
                ${item.is_active ? '' : '<span class="badge badge-off">비활성</span>'}
              </div>
            `).join('')}
          </div>
        </details>
      ` : '';

      previewBox.innerHTML = `${auditHtml}${recentHtml}`;
      previewBox.classList.remove('hidden');
      document.getElementById('btnDeployGoAudit')?.addEventListener('click', () => switchTab('audit'));
      document.getElementById('btnViewAllRecentChanges')?.addEventListener('click', () => {
        navigateToWordsWithFilter({ active: 'all', changedSinceBuild: true, sort: 'updated', dir: 'desc' });
      });
      const recentIds = recent.items.map(i => i.master_id);
      previewBox.querySelectorAll('[data-open-word]').forEach(btn => {
        btn.addEventListener('click', () => openWordDrawer(btn.dataset.openWord, { navIds: recentIds }));
      });
    } else {
      previewBox.classList.add('hidden');
    }

    syncBuildButtonsState();
  } catch (err) {
    if (reqSeq !== state.seq.meta) return;
    showToast(`메타 정보 조회 실패: ${err.message}`, true);
  }
}

function isDeployBusy() {
  return state.isBuilding || state.isImporting || state.isRestoringBackup;
}

function syncDeployBusyState() {
  const busy = isDeployBusy();
  const controlIds = [
    'importTargetSelect',
    'importSkipDuplicatePairs',
    'importJsonFile',
    'importJsonText',
    'btnPreviewImportJson',
    'btnPreviewPasteJson',
    'btnCreateManualBackup',
    'btnRefreshBackups',
  ];
  for (const id of controlIds) {
    const el = document.getElementById(id);
    if (el) el.disabled = busy;
  }
  const confirmBtn = document.getElementById('btnConfirmImportJson');
  if (confirmBtn) {
    const rep = state.pendingImportReport || {};
    const validTotal = (rep.inserted || 0) + (rep.updated || 0);
    confirmBtn.disabled = busy || validTotal === 0;
  }
  document.querySelectorAll('#backupListBox [data-restore-backup]').forEach(btn => {
    btn.disabled = busy;
  });
  syncBuildButtonsState();
}

function syncBuildButtonsState() {
  const keepBtn = document.getElementById('btnBuildKeepVersion');
  const bumpBtn = document.getElementById('btnBuildBumpVersion');
  const hint = document.getElementById('buildBlockedHint');
  const staleBanner = document.getElementById('buildLogStaleBanner');
  const logEl = document.getElementById('buildOutputLog');
  const currentVersion = Number(state.lastMeta?.masterMeta?.version || 1);
  if (!state.isBuilding) {
    keepBtn.textContent = `v${currentVersion} 유지 재빌드 (테스트용)`;
    bumpBtn.textContent = `v${currentVersion} → v${currentVersion + 1} 빌드 (앱 업데이트용)`;
  }
  const hasUnbuilt = Boolean(state.lastMeta?.hasUnbuiltChanges);
  if (staleBanner && logEl) {
    const showStale = hasUnbuilt && !logEl.classList.contains('hidden') && logEl.dataset.buildOk === '1';
    staleBanner.classList.toggle('hidden', !showStale);
  }
  const errCount = state.lastMeta?.auditSummary?.errorCount || 0;
  const blocked = errCount > 0;
  keepBtn.disabled = isDeployBusy() || blocked;
  bumpBtn.disabled = isDeployBusy() || blocked;
  if (blocked) {
    hint.innerHTML = `<span>검수 오류 ${errCount}건을 먼저 해결해야 빌드할 수 있습니다.</span><button type="button" class="btn btn-secondary btn-sm" id="btnBlockedGoAudit">품질 검수 탭으로 이동</button>`;
    hint.classList.remove('hidden');
    document.getElementById('btnBlockedGoAudit')?.addEventListener('click', () => switchTab('audit'));
  } else {
    hint.classList.add('hidden');
    hint.innerHTML = '';
  }
}

// --- Words Tab ---
function buildWordFilterQueryParams({ includeIds = false } = {}) {
  const params = new URLSearchParams();
  if (includeIds) {
    params.set('ids', Array.from(state.selectedWordIds).join(','));
    params.set('active', 'all');
    return params;
  }
  const q = document.getElementById('wordSearchInput').value.trim();
  const jlpt = document.getElementById('wordJlptFilter').value;
  const pos = document.getElementById('wordPosFilter').value;
  const active = document.getElementById('wordActiveFilter').value;
  const includeExamples = document.getElementById('wordIncludeExamplesCheck').checked;
  const noExample = document.getElementById('wordNoExampleCheck').checked;
  const unmarkedRuby = document.getElementById('wordUnmarkedRubyCheck').checked;
  const rubyError = Boolean(document.getElementById('wordRubyErrorCheck')?.checked);
  const changed = document.getElementById('wordChangedOnlyCheck').checked;
  if (q) params.set('q', q);
  if (jlpt) params.set('jlpt', jlpt);
  if (pos) params.set('pos', pos);
  params.set('active', active);
  if (includeExamples) params.set('includeExamples', '1');
  if (noExample) params.set('noExample', '1');
  if (unmarkedRuby) params.set('unmarkedRuby', '1');
  if (rubyError) params.set('rubyError', '1');
  if (changed) params.set('changedSinceBuild', '1');
  return params;
}

function updateBulkBar() {
  const count = state.selectedWordIds.size;
  const failedCount = state.bulkFailedItems.length;
  const bar = document.getElementById('wordBulkBar');
  bar.classList.toggle('hidden', count === 0 && failedCount === 0);

  const currentIds = state.wordItems.map(w => w.master_id);
  const currentIdSet = new Set(currentIds);
  const visibleSelectedCount = Array.from(state.selectedWordIds).filter(id => currentIdSet.has(id)).length;
  const hiddenSelectedCount = Math.max(0, count - visibleSelectedCount);

  document.getElementById('bulkSelectedCount').textContent = hiddenSelectedCount > 0
    ? `총 ${count}개 선택됨 (다른 페이지/필터 ${hiddenSelectedCount}개 포함)`
    : `${count}개 선택됨`;

  const selectAllFilteredBtn = document.getElementById('btnBulkSelectAllFiltered');
  if (selectAllFilteredBtn) {
    const showAllFilteredBtn = count > 0 && state.wordsTotal > count;
    selectAllFilteredBtn.classList.toggle('hidden', !showAllFilteredBtn);
    if (showAllFilteredBtn) {
      selectAllFilteredBtn.textContent = `현재 필터 결과 전체 ${state.wordsTotal.toLocaleString()}개 선택`;
    }
  }

  const toggleBtn = document.getElementById('btnToggleBulkList');
  const listBox = document.getElementById('bulkSelectedList');
  if (count === 0) state.showBulkList = false;
  toggleBtn.textContent = state.showBulkList ? '선택 목록 숨기기' : '선택 목록 보기';
  toggleBtn.classList.toggle('hidden', count === 0);
  listBox.classList.toggle('hidden', !state.showBulkList || count === 0);
  if (state.showBulkList && count > 0) {
    const ids = Array.from(state.selectedWordIds);
    listBox.innerHTML = ids.slice(0, 100).map(id => `
      <span class="bulk-chip">
        <span>${escapeHtml(id)}</span>
        <button type="button" class="bulk-chip-remove" data-uncheck-id="${escapeHtml(id)}" title="선택 해제">✕</button>
      </span>
    `).join('') + (ids.length > 100 ? `<span class="muted">... 외 ${ids.length - 100}개</span>` : '');
    listBox.querySelectorAll('[data-uncheck-id]').forEach(btn => {
      btn.addEventListener('click', () => {
        state.selectedWordIds.delete(btn.dataset.uncheckId);
        updateBulkBar();
        updateSelectedRowHighlight();
      });
    });
  }

  const failedBox = document.getElementById('bulkFailedBox');
  if (failedCount > 0) {
    failedBox.innerHTML = `
      <div class="bulk-failed-head">
        <strong>일괄 처리 실패 ${failedCount}건 (실패 항목은 선택 상태로 유지됨)</strong>
        <button type="button" class="btn btn-secondary btn-sm" id="btnDismissBulkFailed">닫기</button>
      </div>
      <div class="bulk-failed-list">
        ${state.bulkFailedItems.map(f => `<div><code>${escapeHtml(f.masterId)}</code> — ${escapeHtml(f.reason)}</div>`).join('')}
      </div>
    `;
    failedBox.classList.remove('hidden');
    document.getElementById('btnDismissBulkFailed')?.addEventListener('click', () => {
      state.bulkFailedItems = [];
      updateBulkBar();
    });
  } else {
    failedBox.classList.add('hidden');
    failedBox.innerHTML = '';
  }

  const allCheck = document.getElementById('wordSelectAll');
  const allChecked = currentIds.length > 0 && currentIds.every(id => state.selectedWordIds.has(id));
  const someChecked = currentIds.some(id => state.selectedWordIds.has(id));
  allCheck.checked = allChecked;
  allCheck.indeterminate = !allChecked && someChecked;
}

function syncSortHeaderIndicators() {
  const activeSort = document.getElementById('wordSortSelect').value;
  document.querySelectorAll('.sortable-th').forEach(th => {
    const ind = th.querySelector('.sort-ind');
    if (ind) ind.textContent = th.dataset.sort === activeSort ? (state.wordSortDir === 'desc' ? '▼' : '▲') : '';
  });
}

function updateSelectedRowHighlight({ scroll = false } = {}) {
  let selectedTr = null;
  document.querySelectorAll('#wordsTableBody tr[data-id]').forEach(tr => {
    const isSel = tr.dataset.id === state.editingWordId;
    tr.classList.toggle('is-selected', isSel);
    tr.classList.toggle('is-checked', state.selectedWordIds.has(tr.dataset.id));
    const chk = tr.querySelector('.row-check');
    if (chk) chk.checked = state.selectedWordIds.has(tr.dataset.id);
    if (isSel) selectedTr = tr;
  });
  if (scroll && selectedTr) {
    selectedTr.scrollIntoView({ block: 'nearest' });
  }
}

function renderPagination(elId, page, totalPages, onPage) {
  const box = document.getElementById(elId);
  box.innerHTML = `
    <button type="button" class="btn btn-secondary btn-sm" ${page <= 1 ? 'disabled' : ''} data-p="1" title="첫 페이지">«</button>
    <button type="button" class="btn btn-secondary btn-sm" ${page <= 1 ? 'disabled' : ''} data-p="${page - 1}">이전</button>
    <input type="number" class="page-jump-input" min="1" max="${totalPages}" value="${page}" aria-label="페이지 번호" title="페이지 번호 입력 후 Enter" />
    <span>/ ${totalPages}</span>
    <button type="button" class="btn btn-secondary btn-sm" ${page >= totalPages ? 'disabled' : ''} data-p="${page + 1}">다음</button>
    <button type="button" class="btn btn-secondary btn-sm" ${page >= totalPages ? 'disabled' : ''} data-p="${totalPages}" title="마지막 페이지">»</button>
  `;
  box.querySelectorAll('button').forEach(b => {
    b.addEventListener('click', () => onPage(Number(b.dataset.p)));
  });
  const jumpInput = box.querySelector('.page-jump-input');
  const commitJump = () => {
    const parsed = Math.floor(Number(jumpInput.value));
    if (!Number.isFinite(parsed)) { jumpInput.value = String(page); return; }
    const target = Math.max(1, Math.min(totalPages, parsed));
    if (target !== page) onPage(target);
    else jumpInput.value = String(page);
  };
  jumpInput.addEventListener('keydown', e => {
    if (e.key === 'Enter') {
      e.preventDefault();
      commitJump();
    }
  });
  jumpInput.addEventListener('blur', commitJump);
}

async function loadWords() {
  const reqSeq = ++state.seq.words;
  syncUrlState();
  syncSortHeaderIndicators();
  updateFilterActiveIndicators();
  const tbody = document.getElementById('wordsTableBody');
  tbody.innerHTML = '<tr><td colspan="9" class="table-empty-cell">단어 목록을 불러오는 중...</td></tr>';

  try {
    const params = buildWordFilterQueryParams();
    params.set('sort', document.getElementById('wordSortSelect').value);
    params.set('dir', state.wordSortDir);
    params.set('page', String(state.wordsPage));
    params.set('pageSize', String(state.wordsPageSize));

    const data = await api(`/api/words?${params}`);
    if (reqSeq !== state.seq.words) return;

    state.wordsPage = data.page;
    state.wordItems = data.items;
    state.wordsTotal = data.total;
    state.wordsTotalPages = data.totalPages;
    syncUrlState();
    const summary = `검색 결과 ${data.total.toLocaleString()}개 (${data.page} / ${data.totalPages} 페이지)`;
    document.getElementById('wordCountLabel').textContent = summary;
    document.getElementById('wordCountLabelBottom').textContent = summary;

    if (data.items.length === 0) {
      tbody.innerHTML = `
        <tr>
          <td colspan="9" class="table-empty-cell">
            <div>조건에 맞는 단어가 없습니다.</div>
            <button type="button" class="btn btn-secondary btn-sm" id="btnEmptyResetWord" style="margin-top:8px">필터 초기화</button>
          </td>
        </tr>
      `;
      document.getElementById('btnEmptyResetWord')?.addEventListener('click', resetWordFilters);
    } else {
      const showUpdatedHint = document.getElementById('wordSortSelect').value === 'updated'
        || document.getElementById('wordChangedOnlyCheck').checked;
      tbody.innerHTML = data.items.map(w => {
        const posText = (w.pos_codes || '').split(',').map(c => state.posMap[c] || c).join(', ');
        const checked = state.selectedWordIds.has(w.master_id);
        const selected = w.master_id === state.editingWordId;
        const updatedLabel = showUpdatedHint && w.updated_at ? formatRelativeTime(w.updated_at) : '';
        const updatedTitle = w.updated_at ? `수정: ${new Date(w.updated_at).toLocaleString()}` : '';
        return `
          <tr data-id="${escapeHtml(w.master_id)}" class="${selected ? 'is-selected' : ''} ${checked ? 'is-checked' : ''}">
            <td class="check-cell"><input type="checkbox" class="row-check" data-id="${escapeHtml(w.master_id)}" ${checked ? 'checked' : ''} /></td>
            <td title="${escapeHtml(updatedTitle)}"><code>${escapeHtml(w.master_id)}</code>${updatedLabel ? `<span class="row-updated-sub">${escapeHtml(updatedLabel)}</span>` : ''}</td>
            <td><span class="badge badge-${escapeHtml(w.jlpt_level)}">${escapeHtml(w.jlpt_level)}</span></td>
            <td class="expr-cell" title="${escapeHtml(w.expression)}">${escapeHtml(w.expression)}</td>
            <td title="${escapeHtml(w.reading)}">${escapeHtml(w.reading)}</td>
            <td title="${escapeHtml(w.meaning)}">${escapeHtml(w.meaning)}</td>
            <td title="${escapeHtml(posText)}">${escapeHtml(posText)}</td>
            <td class="col-num">${
              w.example_count <= 0
                ? '<span class="badge badge-warn">0</span>'
                : w.ruby_status === 'error'
                  ? `<span class="badge badge-ruby-err" title="후리가나 문법 오류 예문 ${w.ruby_error_count}건">${w.example_count} !</span>`
                  : w.ruby_status === 'unmarked'
                    ? `<span class="badge badge-ruby-warn" title="후리가나 누락 예문 ${w.unmarked_ruby_count}건">${w.example_count} ⚠</span>`
                    : `<span class="badge badge-ok">${w.example_count}</span>`
            }</td>
            <td>${w.is_active ? '<span class="badge badge-ok">활성</span>' : '<span class="badge badge-off">비활성</span>'}</td>
          </tr>
        `;
      }).join('');

      tbody.querySelectorAll('tr[data-id]').forEach(tr => {
        tr.addEventListener('click', e => {
          if (e.target.closest('.check-cell')) return;
          openWordDrawer(tr.dataset.id, { navSource: 'words' });
        });
      });

      tbody.querySelectorAll('.row-check').forEach(chk => {
        chk.addEventListener('click', e => {
          const id = chk.dataset.id;
          const isChecked = chk.checked;
          if (e.shiftKey && state.lastCheckedWordId && state.lastCheckedWordId !== id) {
            const startIdx = state.wordItems.findIndex(w => w.master_id === state.lastCheckedWordId);
            const endIdx = state.wordItems.findIndex(w => w.master_id === id);
            if (startIdx !== -1 && endIdx !== -1) {
              const [from, to] = startIdx < endIdx ? [startIdx, endIdx] : [endIdx, startIdx];
              for (let i = from; i <= to; i++) {
                const targetId = state.wordItems[i].master_id;
                if (isChecked) state.selectedWordIds.add(targetId);
                else state.selectedWordIds.delete(targetId);
              }
            } else {
              if (isChecked) state.selectedWordIds.add(id);
              else state.selectedWordIds.delete(id);
            }
          } else {
            if (isChecked) state.selectedWordIds.add(id);
            else state.selectedWordIds.delete(id);
          }
          state.lastCheckedWordId = id;
          updateBulkBar();
          updateSelectedRowHighlight();
        });
      });
    }

    const onPage = p => {
      state.wordsPage = p;
      loadWords();
    };
    renderPagination('wordPagination', data.page, data.totalPages, onPage);
    renderPagination('wordPaginationBottom', data.page, data.totalPages, onPage);
    updateBulkBar();
    updateDrawerNav();
  } catch (err) {
    if (reqSeq !== state.seq.words) return;
    tbody.innerHTML = `<tr><td colspan="9" class="table-empty-cell">조회 실패: ${escapeHtml(err.message)}</td></tr>`;
    showToast(`단어 목록 조회 실패: ${err.message}`, true);
  }
}

async function resetWordFilters() {
  document.getElementById('wordSearchInput').value = '';
  document.getElementById('wordJlptFilter').value = '';
  document.getElementById('wordPosFilter').value = '';
  document.getElementById('wordActiveFilter').value = '1';
  document.getElementById('wordSortSelect').value = 'id';
  state.wordSortDir = 'asc';
  document.getElementById('wordIncludeExamplesCheck').checked = false;
  document.getElementById('wordNoExampleCheck').checked = false;
  document.getElementById('wordUnmarkedRubyCheck').checked = false;
  const rubyErrEl = document.getElementById('wordRubyErrorCheck');
  if (rubyErrEl) rubyErrEl.checked = false;
  document.getElementById('wordChangedOnlyCheck').checked = false;
  state.wordsPage = 1;
  if (state.selectedWordIds.size > 0) {
    const clearSelected = await openConfirmModal({
      title: '선택 항목 해제',
      message: `선택되어 있는 ${state.selectedWordIds.size}개 항목도 함께 해제할까요?`,
      confirmLabel: '함께 해제',
      cancelLabel: '선택 유지',
    });
    if (clearSelected) {
      state.selectedWordIds.clear();
      state.bulkFailedItems = [];
    }
  }
  loadWords();
}

// --- Word Drawer ---
function getActiveDrawerNavList() {
  if (state.drawerNavIds && state.drawerNavIds.length > 0) {
    return state.drawerNavIds;
  }
  return [];
}

function canMoveNextDrawerWord() {
  const navList = getActiveDrawerNavList();
  if (!state.editingWordId || navList.length === 0) return false;
  let idx = navList.indexOf(state.editingWordId);
  if (idx === -1 && state.drawerNavIndex >= 0 && state.drawerNavIndex < navList.length) {
    idx = state.drawerNavIndex;
  }
  if (idx === -1) return false;
  if (state.drawerNavSource === 'custom') {
    return idx < navList.length - 1;
  }
  const hasUnvisitedInCurrentPage = state.wordItems.some(
    w => w.master_id !== state.editingWordId && !state.drawerVisitedIds.has(w.master_id)
  );
  return idx < navList.length - 1 || hasUnvisitedInCurrentPage || state.wordsPage < state.wordsTotalPages;
}

function updateDrawerNav() {
  const navGroup = document.getElementById('drawerNavGroup');
  const excludedBadge = document.getElementById('drawerNavExcluded');
  const saveAndNextBtn = document.getElementById('btnSaveAndNextWord');
  const addExAndNextBtn = document.getElementById('btnAddExampleAndNext');
  const navList = getActiveDrawerNavList();
  if (!state.editingWordId || navList.length === 0) {
    navGroup.classList.add('hidden');
    if (excludedBadge) excludedBadge.classList.add('hidden');
    if (saveAndNextBtn) saveAndNextBtn.classList.add('hidden');
    if (addExAndNextBtn) addExAndNextBtn.classList.add('hidden');
    return;
  }
  let idx = navList.indexOf(state.editingWordId);
  if (idx === -1 && state.drawerNavIndex >= 0 && state.drawerNavIndex < navList.length) {
    idx = state.drawerNavIndex;
  }
  if (idx === -1 || (state.drawerNavSource === 'custom' && navList.length <= 1)) {
    navGroup.classList.add('hidden');
    if (excludedBadge) excludedBadge.classList.add('hidden');
    if (saveAndNextBtn) saveAndNextBtn.classList.add('hidden');
    if (addExAndNextBtn) addExAndNextBtn.classList.add('hidden');
    return;
  }
  state.drawerNavIndex = idx;
  navGroup.classList.remove('hidden');
  const isExcluded = state.drawerNavSource === 'words'
    && !state.wordItems.some(w => w.master_id === state.editingWordId);
  if (excludedBadge) excludedBadge.classList.toggle('hidden', !isExcluded);
  document.getElementById('drawerNavPos').textContent = `${idx + 1} / ${navList.length}`;
  let nextDisabled = false;
  if (state.drawerNavSource === 'custom') {
    document.getElementById('btnPrevWord').disabled = idx <= 0;
    nextDisabled = idx >= navList.length - 1;
    document.getElementById('btnNextWord').disabled = nextDisabled;
  } else {
    const hasUnvisitedInCurrentPage = state.wordItems.some(
      w => w.master_id !== state.editingWordId && !state.drawerVisitedIds.has(w.master_id)
    );
    document.getElementById('btnPrevWord').disabled = idx <= 0 && state.wordsPage <= 1;
    nextDisabled = idx >= navList.length - 1 && !hasUnvisitedInCurrentPage && state.wordsPage >= state.wordsTotalPages;
    document.getElementById('btnNextWord').disabled = nextDisabled;
  }
  if (saveAndNextBtn) {
    saveAndNextBtn.classList.remove('hidden');
    saveAndNextBtn.disabled = nextDisabled || state.isSavingWord;
  }
  if (addExAndNextBtn) {
    addExAndNextBtn.classList.toggle('hidden', nextDisabled);
    const baseAddBtn = document.getElementById('btnAddExample');
    addExAndNextBtn.disabled = nextDisabled || state.isSavingExample || Boolean(baseAddBtn?.disabled);
  }
  document.querySelectorAll('.btn-save-ex-next').forEach(btn => {
    btn.classList.toggle('hidden', nextDisabled);
    const form = btn.closest('.example-edit-form');
    const saveBtn = form?.querySelector('.btn-save-ex');
    btn.disabled = nextDisabled || state.isSavingExample || Boolean(saveBtn?.disabled);
  });
}

async function moveDrawerWord(delta, { skipDirtyCheck = false } = {}) {
  const navList = getActiveDrawerNavList();
  if (!state.editingWordId || navList.length === 0) return;
  let idx = navList.indexOf(state.editingWordId);
  if (idx === -1) idx = state.drawerNavIndex;
  if (idx === -1) return;
  const nextIdx = idx + delta;
  if (nextIdx >= 0 && nextIdx < navList.length) {
    await openWordDrawer(navList[nextIdx], { keepNavContext: true, skipDirtyCheck });
    return;
  }
  if (state.drawerNavSource !== 'words') return;
  if (!skipDirtyCheck && !(await confirmDiscardIfDirty())) return;

  // 필터 해소(예: 예문 누락/후리가나 누락 해결)로 다음 페이지 항목이 현재 페이지로 밀려 올라온 경우 건너뛰지 않도록 우선 이동
  if (delta > 0) {
    const shiftedNext = state.wordItems.find(w => !state.drawerVisitedIds.has(w.master_id) && !navList.includes(w.master_id));
    if (shiftedNext) {
      state.drawerNavIds = Array.from(new Set([...navList, ...state.wordItems.map(w => w.master_id)]));
      await openWordDrawer(shiftedNext.master_id, { keepNavContext: true, skipDirtyCheck: true });
      return;
    }
    if (state.wordsPage < state.wordsTotalPages) {
      state.wordsPage += 1;
      await loadWords();
      if (state.wordItems.length > 0) {
        const nextWord = state.wordItems.find(w => !state.drawerVisitedIds.has(w.master_id)) || state.wordItems[0];
        await openWordDrawer(nextWord.master_id, { skipDirtyCheck: true, navSource: 'words', keepNavContext: false });
      }
    }
  } else if (delta < 0 && state.wordsPage > 1) {
    state.wordsPage -= 1;
    await loadWords();
    if (state.wordItems.length > 0) {
      await openWordDrawer(state.wordItems[state.wordItems.length - 1].master_id, { skipDirtyCheck: true, navSource: 'words' });
    }
  }
}

let dupCheckTimer;
function scheduleDuplicateCheck() {
  clearTimeout(dupCheckTimer);
  dupCheckTimer = setTimeout(checkDuplicateWord, 250);
}

async function fetchDuplicateWords(expression, reading, excludeId = '') {
  const params = new URLSearchParams({ expression, reading, excludeId });
  const res = await api(`/api/words/check-duplicate?${params}`);
  return Array.isArray(res.duplicates) ? res.duplicates : [];
}

async function checkDuplicateWord() {
  const reqSeq = ++state.seq.dup;
  const banner = document.getElementById('duplicateWarningBanner');
  if (document.getElementById('wordDrawer').classList.contains('hidden')) {
    banner.classList.add('hidden');
    state.currentWordDuplicates = [];
    state.currentWordDupKey = '';
    return;
  }
  const expression = document.getElementById('fExpression').value.trim();
  const reading = document.getElementById('fReading').value.trim();
  if (!expression || !reading) {
    banner.classList.add('hidden');
    state.currentWordDuplicates = [];
    state.currentWordDupKey = '';
    return;
  }
  const dupKey = `${expression}||${reading}||${state.editingWordId || ''}`;
  try {
    const duplicates = await fetchDuplicateWords(expression, reading, state.editingWordId || '');
    if (reqSeq !== state.seq.dup) return;
    state.currentWordDuplicates = duplicates;
    state.currentWordDupKey = dupKey;
    if (duplicates.length === 0) {
      banner.classList.add('hidden');
      return;
    }
    banner.innerHTML = `
      <div><strong>⚠ 동일한 표기·읽기 단어가 이미 존재합니다 (${duplicates.length}건):</strong></div>
      ${duplicates.map(d => `
        <div class="dup-warning-row">
          <span><code>${escapeHtml(d.master_id)}</code> [${escapeHtml(d.jlpt_level)}] ${escapeHtml(d.meaning)} ${d.is_active ? '' : '(비활성)'}</span>
          <button type="button" class="btn btn-secondary btn-sm" data-open-dup="${escapeHtml(d.master_id)}">기존 단어 열기</button>
        </div>
      `).join('')}
    `;
    banner.classList.remove('hidden');
    banner.querySelectorAll('[data-open-dup]').forEach(btn => {
      btn.addEventListener('click', () => openWordDrawer(btn.dataset.openDup));
    });
  } catch {
    if (reqSeq !== state.seq.dup) return;
    banner.classList.add('hidden');
    state.currentWordDuplicates = [];
    state.currentWordDupKey = '';
  }
}

function hasActiveExampleAuditFilter() {
  return Boolean(
    document.getElementById('wordNoExampleCheck')?.checked
    || document.getElementById('wordUnmarkedRubyCheck')?.checked
    || document.getElementById('wordRubyErrorCheck')?.checked
  );
}

async function openWordDrawer(
  masterId = null,
  { skipDirtyCheck = false, presetJlpt = null, navIds = null, navSource = null, keepNavContext = false, focusExamples = null } = {}
) {
  if (!skipDirtyCheck && !(await confirmDiscardIfDirty())) return;

  if (!keepNavContext) {
    state.drawerVisitedIds = new Set();
    if (Array.isArray(navIds) && navIds.length > 0) {
      state.drawerNavSource = 'custom';
      state.drawerNavIds = Array.from(new Set(navIds));
      state.drawerNavIndex = masterId ? state.drawerNavIds.indexOf(masterId) : -1;
      state.drawerFocusExamples = Boolean(focusExamples);
    } else if (navSource === 'words' || (navSource === null && state.activeTab === 'words')) {
      state.drawerNavSource = 'words';
      state.drawerNavIds = state.wordItems.map(w => w.master_id);
      state.drawerNavIndex = masterId ? state.drawerNavIds.indexOf(masterId) : -1;
      state.drawerFocusExamples = focusExamples !== null ? Boolean(focusExamples) : hasActiveExampleAuditFilter();
    } else {
      state.drawerNavSource = null;
      state.drawerNavIds = [];
      state.drawerNavIndex = -1;
      state.drawerFocusExamples = Boolean(focusExamples);
    }
  } else {
    if (masterId && state.drawerNavIds.length > 0) {
      const foundIdx = state.drawerNavIds.indexOf(masterId);
      if (foundIdx !== -1) state.drawerNavIndex = foundIdx;
    }
    if (focusExamples !== null) {
      state.drawerFocusExamples = Boolean(focusExamples);
    }
  }
  if (masterId) state.drawerVisitedIds.add(masterId);

  const reqSeq = ++state.seq.drawer;
  state.editingExampleId = null;
  state.currentWordDuplicates = [];
  state.currentWordDupKey = '';
  const fMasterId = document.getElementById('fMasterId');
  const btnDelete = document.getElementById('btnDeleteWord');
  const btnNewInDrawer = document.getElementById('btnNewWordInDrawer');
  const btnSaveAndNew = document.getElementById('btnSaveAndNewWord');
  const btnCopyId = document.getElementById('btnCopyMasterId');
  const createExBlock = document.getElementById('newWordExampleBlock');
  const examplesSection = document.getElementById('examplesSection');
  const dupBanner = document.getElementById('duplicateWarningBanner');
  dupBanner.classList.add('hidden');

  document.getElementById('wordDrawerBackdrop').classList.remove('hidden');
  document.getElementById('wordDrawer').classList.remove('hidden');
  applyTtsButtonState(document.getElementById('btnSpeakReading'));

  if (!masterId) {
    state.editingWordId = null;
    state.editingWordActive = null;
    document.getElementById('drawerTitle').textContent = '새 단어 등록';
    fMasterId.value = '';
    fMasterId.disabled = false;
    btnCopyId.classList.add('hidden');
    document.getElementById('fJlpt').value = presetJlpt || 'N5';
    document.getElementById('fExpression').value = '';
    document.getElementById('fReading').value = '';
    updateReadingWarning();
    document.getElementById('fMeaning').value = '';
    document.getElementById('fPitchHint').value = '';
    document.getElementById('fIsActive').value = '1';
    document.getElementById('fCreateExJa').value = '';
    document.getElementById('fCreateExKo').value = '';
    updateCreateExampleValidation();
    document.getElementById('fNewExJa').value = '';
    document.getElementById('fNewExKo').value = '';
    selectPosChips(['NOUN']);
    btnDelete.classList.add('hidden');
    btnNewInDrawer.classList.add('hidden');
    btnSaveAndNew.classList.remove('hidden');
    createExBlock.classList.remove('hidden');
    examplesSection.classList.add('hidden');
    document.getElementById('drawerHanjaPreview').innerHTML = '<span class="muted">단어 표기를 입력하면 포함된 한자가 자동 풀이됩니다.</span>';
    state.wordFormSnapshot = captureWordFormSnapshot();
    updateDirtyBadge();
    updateSelectedRowHighlight();
    updateDrawerNav();
    const drawerBody = document.querySelector('#wordDrawer .drawer-body');
    if (drawerBody) drawerBody.scrollTop = 0;
    requestAnimationFrame(() => document.getElementById('fExpression').focus());
    return;
  }

  try {
    const word = await api(`/api/words/${encodeURIComponent(masterId)}`);
    if (reqSeq !== state.seq.drawer || document.getElementById('wordDrawer').classList.contains('hidden')) return;
    state.editingWordId = word.master_id;
    state.editingWordActive = Number(word.is_active);

    document.getElementById('drawerTitle').textContent = `단어 편집 · ${word.master_id}`;
    fMasterId.value = word.master_id;
    fMasterId.disabled = true;
    btnCopyId.classList.remove('hidden');
    document.getElementById('fJlpt').value = word.jlpt_level;
    document.getElementById('fExpression').value = word.expression;
    document.getElementById('fReading').value = word.reading;
    updateReadingWarning();
    document.getElementById('fMeaning').value = word.meaning;
    document.getElementById('fPitchHint').value = word.pitch_hint || '';
    document.getElementById('fIsActive').value = String(word.is_active);
    selectPosChips((word.pos_codes || '').split(',').map(s => s.trim()));

    btnDelete.classList.remove('hidden');
    btnDelete.textContent = state.editingWordActive === 1 ? '비활성화' : '완전 삭제';
    btnNewInDrawer.classList.remove('hidden');
    btnSaveAndNew.classList.add('hidden');
    createExBlock.classList.add('hidden');
    examplesSection.classList.remove('hidden');

    const shouldFocusExamples = focusExamples !== null ? Boolean(focusExamples) : state.drawerFocusExamples;
    let autoEditExampleId = null;
    if (shouldFocusExamples && Array.isArray(word.examples) && word.examples.length > 0) {
      const targetEx = word.examples.find(ex => getRubyValidationError(ex.sentence_ruby) || !String(ex.translation || '').trim())
        || word.examples.find(ex => extractUnmarkedKanji(ex.sentence_ruby).length > 0);
      if (targetEx) {
        autoEditExampleId = targetEx.example_id;
        state.editingExampleId = autoEditExampleId;
      }
    }

    renderHanjaPreview(word.hanja);
    renderExamples(word.examples);
    document.getElementById('fNewExJa').value = '';
    document.getElementById('fNewExKo').value = '';
    updateNewExampleValidation();

    state.wordFormSnapshot = captureWordFormSnapshot();
    updateDirtyBadge();
    updateSelectedRowHighlight({ scroll: true });
    updateDrawerNav();
    scheduleDuplicateCheck();
    if (shouldFocusExamples) {
      requestAnimationFrame(() => {
        document.getElementById('examplesSection')?.scrollIntoView({ behavior: 'smooth', block: 'start' });
        if (autoEditExampleId) {
          document.querySelector('.example-edit-form .edit-ex-ja')?.focus({ preventScroll: true });
        } else if (!word.examples || word.examples.length === 0) {
          document.getElementById('fNewExJa')?.focus({ preventScroll: true });
        }
      });
    } else {
      const drawerBody = document.querySelector('#wordDrawer .drawer-body');
      if (drawerBody) drawerBody.scrollTop = 0;
    }
  } catch (err) {
    if (reqSeq !== state.seq.drawer) return;
    showToast(`단어 조회 실패: ${err.message}`, true);
    closeWordDrawer({ force: true });
  }
}

async function refreshExamplesOnly() {
  const targetId = state.editingWordId;
  if (!targetId) return;
  const reqSeq = state.seq.drawer;
  try {
    const word = await api(`/api/words/${encodeURIComponent(targetId)}`);
    if (reqSeq !== state.seq.drawer || state.editingWordId !== targetId) return;
    if (document.getElementById('wordDrawer').classList.contains('hidden')) return;
    renderExamples(word.examples);
  } catch (err) {
    if (reqSeq !== state.seq.drawer || state.editingWordId !== targetId) return;
    showToast(`예문 목록 새로고침 실패: ${err.message}`, true);
  }
}

async function closeWordDrawer({ force = false } = {}) {
  if (!force && !(await confirmDiscardIfDirty())) return;
  state.seq.drawer++;
  document.getElementById('wordDrawerBackdrop').classList.add('hidden');
  document.getElementById('wordDrawer').classList.add('hidden');
  state.editingWordId = null;
  state.editingWordActive = null;
  state.wordFormSnapshot = null;
  state.editingExampleId = null;
  updateDirtyBadge();
  updateSelectedRowHighlight();
}

function selectPosChips(codes) {
  const set = new Set(codes.filter(Boolean));
  document.querySelectorAll('#fPosChips .pos-chip').forEach(btn => {
    btn.classList.toggle('selected', set.has(btn.dataset.code));
  });
  updatePosValidationHint();
}

function getSelectedPosCodes() {
  const list = [];
  document.querySelectorAll('#fPosChips .pos-chip.selected').forEach(btn => list.push(btn.dataset.code));
  return list.join(',');
}

function updatePosValidationHint() {
  const hint = document.getElementById('fPosErrorHint');
  if (!hint) return;
  const hasPos = document.querySelectorAll('#fPosChips .pos-chip.selected').length > 0;
  hint.classList.toggle('hidden', hasPos);
}

function renderHanjaPreview(items) {
  const box = document.getElementById('drawerHanjaPreview');
  if (!items || items.length === 0) {
    box.innerHTML = '<span class="muted">포함된 한자가 없습니다.</span>';
    return;
  }
  box.innerHTML = items.map(h => h.found ? `
    <div class="hanja-mini" data-edit-hanja="${escapeHtml(h.character)}" title="클릭하여 한자 정보 수정">
      <strong>${escapeHtml(h.character)}</strong> (${escapeHtml(h.korean_meaning)})<br/>
      <span class="muted">음: ${escapeHtml(h.on_reading || '-')} · 훈: ${escapeHtml(h.kun_reading || '-')}</span>
    </div>
  ` : `
    <div class="hanja-mini missing" data-add-hanja="${escapeHtml(h.character)}" title="클릭하여 한자 등록">
      <strong>${escapeHtml(h.character)}</strong> <span class="badge badge-warn">미등록 (클릭 등록)</span>
    </div>
  `).join('');

  const missingChars = items.filter(h => !h.found).map(h => h.character);
  const allChars = items.map(h => h.character);

  box.querySelectorAll('[data-add-hanja]').forEach(el => {
    el.addEventListener('click', () => openHanjaModal(
      { character: el.dataset.addHanja, isNew: true },
      missingChars.length > 1 ? { navChars: missingChars, navSource: 'custom' } : {}
    ));
  });
  box.querySelectorAll('[data-edit-hanja]').forEach(el => {
    const item = items.find(h => h.character === el.dataset.editHanja);
    if (item) {
      el.addEventListener('click', () => openHanjaModal(
        { ...item, isNew: false },
        allChars.length > 1 ? { navChars: allChars, navSource: 'custom' } : {}
      ));
    }
  });
}

function updateCreateExampleValidation() {
  const jaInput = document.getElementById('fCreateExJa');
  const ja = jaInput.value.trim();
  const ko = document.getElementById('fCreateExKo').value.trim();
  const preview = document.getElementById('createExRubyPreview');
  const errText = document.getElementById('createExErrorText');

  preview.innerHTML = renderRubyHtml(ja, { showUnmarkedWarn: true, interactiveUnmarked: true });
  bindUnmarkedKanjiChips(preview, jaInput);

  if (!ja && !ko) {
    errText.textContent = '';
    return true;
  }
  if (!ja) {
    errText.textContent = '후리가나 예문을 입력하세요.';
    return false;
  }
  const rubyErr = getRubyValidationError(ja);
  if (rubyErr) {
    errText.textContent = rubyErr;
    return false;
  }
  if (!ko) {
    errText.textContent = '한국어 번역을 입력하세요.';
    return false;
  }
  errText.textContent = '';
  return true;
}

function updateNewExampleValidation() {
  const jaInput = document.getElementById('fNewExJa');
  const ja = jaInput.value.trim();
  const ko = document.getElementById('fNewExKo').value.trim();
  const preview = document.getElementById('newExRubyPreview');
  const errText = document.getElementById('newExErrorText');
  const btn = document.getElementById('btnAddExample');
  const nextBtn = document.getElementById('btnAddExampleAndNext');
  const canNext = canMoveNextDrawerWord();

  preview.innerHTML = renderRubyHtml(ja, { showUnmarkedWarn: true, interactiveUnmarked: true });
  bindUnmarkedKanjiChips(preview, jaInput);

  if (!ja && !ko) {
    errText.textContent = '';
    btn.disabled = true;
    btn.title = '예문과 번역을 모두 입력하면 활성화됩니다 (Ctrl+S)';
    if (nextBtn) {
      nextBtn.classList.toggle('hidden', !canNext);
      nextBtn.disabled = true;
    }
    return;
  }
  const rubyErr = getRubyValidationError(ja);
  if (rubyErr) {
    errText.textContent = rubyErr;
    btn.disabled = true;
    btn.title = rubyErr;
    if (nextBtn) {
      nextBtn.classList.toggle('hidden', !canNext);
      nextBtn.disabled = true;
    }
    return;
  }
  if (!ko) {
    errText.textContent = '한국어 번역을 입력하세요.';
    btn.disabled = true;
    btn.title = '한국어 번역을 입력하면 활성화됩니다';
    if (nextBtn) {
      nextBtn.classList.toggle('hidden', !canNext);
      nextBtn.disabled = true;
    }
    return;
  }
  errText.textContent = '';
  btn.disabled = false;
  btn.title = '예문 추가 (Ctrl+S)';
  if (nextBtn) {
    nextBtn.classList.toggle('hidden', !canNext);
    nextBtn.disabled = false;
  }
}

async function moveExampleOrder(examples, idx, delta, triggerBtn = null) {
  if (!(await confirmDiscardExampleEdit())) return;
  if (!state.editingWordId) return;
  const targetIdx = idx + delta;
  if (targetIdx < 0 || targetIdx >= examples.length) return;
  const reordered = examples.slice();
  const [moved] = reordered.splice(idx, 1);
  reordered.splice(targetIdx, 0, moved);
  const allBtns = document.querySelectorAll('#examplesList button');
  allBtns.forEach(b => { b.disabled = true; });
  if (triggerBtn) triggerBtn.textContent = '이동 중...';
  try {
    const res = await api(`/api/words/${encodeURIComponent(state.editingWordId)}/examples/reorder`, {
      method: 'PUT',
      body: JSON.stringify({ exampleIds: reordered.map(item => item.example_id) }),
    });
    showToast('예문 순서를 변경했습니다.');
    if (Array.isArray(res.examples)) renderExamples(res.examples);
    else await refreshExamplesOnly();
    await loadWords();
    await loadMeta();
    if (state.activeTab === 'audit') await loadAudit();
  } catch (err) {
    showToast(`예문 순서 변경 실패: ${err.message}`, true);
    allBtns.forEach(b => { b.disabled = false; });
    if (triggerBtn) triggerBtn.textContent = delta < 0 ? '↑ 위로' : '↓ 아래로';
  }
}

function renderExamples(examples) {
  state.editingWordExamples = Array.isArray(examples) ? examples : [];
  const box = document.getElementById('examplesList');
  if (!examples || examples.length === 0) {
    box.innerHTML = '<p class="muted" style="margin-bottom:10px">등록된 예문이 없습니다.</p>';
    return;
  }

  const ttsStatus = getJapaneseTtsStatus();
  box.innerHTML = examples.map((ex, idx) => {
    if (state.editingExampleId === ex.example_id) {
      return `
        <form class="example-item example-edit-form" data-ex-id="${escapeHtml(ex.example_id)}">
          <div class="field" style="margin-bottom:4px">
            <div class="label-with-tools">
              <label>후리가나 예문 ({漢字|かんじ})</label>
              <div class="ruby-toolbar">
                <button type="button" class="btn btn-secondary btn-sm btn-edit-auto-ruby" title="기존 마스터 DB 단어 기준으로 후리가나 초안을 자동 생성">후리가나 자동 채우기</button>
                <button type="button" class="btn btn-secondary btn-sm btn-edit-insert-ruby" title="현재 단어의 {표기|읽기} 삽입">{표기|읽기} 삽입</button>
                <button type="button" class="btn btn-secondary btn-sm btn-edit-wrap-ruby" title="선택 텍스트를 {선택|}로 감싸기">{선택|} 감싸기</button>
              </div>
            </div>
            <textarea class="edit-ex-ja ruby-textarea" rows="2">${escapeHtml(ex.sentence_ruby)}</textarea>
          </div>
          <div class="ruby-preview-box" style="margin-bottom:4px">
            <span class="preview-tag">미리보기</span>
            <div class="ruby-render edit-ex-preview">${renderRubyHtml(ex.sentence_ruby)}</div>
          </div>
          <div class="field" style="margin-bottom:4px">
            <label>한국어 번역</label>
            <input type="text" class="edit-ex-ko" value="${escapeHtml(ex.translation)}" />
          </div>
          <div class="inline-form-footer">
            <button type="submit" class="btn btn-primary btn-sm btn-save-ex" title="예문 저장 (Ctrl+S)">저장 (Ctrl+S)</button>
            <button type="button" class="btn btn-secondary btn-sm btn-save-ex-next ${canMoveNextDrawerWord() ? '' : 'hidden'}" title="예문 저장 후 다음 단어로 이동 (Ctrl+Shift+S)">저장 후 다음 →</button>
            <button type="button" class="btn btn-secondary btn-sm btn-cancel-ex">취소</button>
            <span class="form-error-hint edit-ex-err"></span>
          </div>
        </form>
      `;
    }
    return `
      <div class="example-item" data-ex-id="${escapeHtml(ex.example_id)}">
        <div class="ruby-render">${renderRubyHtml(ex.sentence_ruby, { showUnmarkedWarn: true })}</div>
        <div class="example-ko">${escapeHtml(ex.translation)}</div>
        <div class="example-actions">
          <button type="button" class="btn btn-secondary btn-sm btn-speak-ex" ${ttsStatus.supported ? '' : 'disabled'} title="${escapeHtml(ttsStatus.reason)}">🔊 듣기</button>
          ${examples.length > 1 ? `
            <button type="button" class="btn btn-secondary btn-sm btn-move-ex-up" ${idx === 0 ? 'disabled' : ''} title="대표 예문 쪽으로 위로 이동">↑ 위로</button>
            <button type="button" class="btn btn-secondary btn-sm btn-move-ex-down" ${idx === examples.length - 1 ? 'disabled' : ''} title="아래로 이동">↓ 아래로</button>
          ` : ''}
          <button type="button" class="btn btn-secondary btn-sm btn-edit-ex">수정</button>
          <button type="button" class="btn btn-danger btn-sm btn-del-ex">삭제</button>
        </div>
      </div>
    `;
  }).join('');

  box.querySelectorAll('.example-item').forEach((el, idx) => {
    const ex = examples[idx];
    if (state.editingExampleId === ex.example_id) {
      const jaInput = el.querySelector('.edit-ex-ja');
      const koInput = el.querySelector('.edit-ex-ko');
      const preview = el.querySelector('.edit-ex-preview');
      const errEl = el.querySelector('.edit-ex-err');
      const saveBtn = el.querySelector('.btn-save-ex');
      const saveNextBtn = el.querySelector('.btn-save-ex-next');

      const syncValidation = () => {
        const ja = jaInput.value.trim();
        const ko = koInput.value.trim();
        preview.innerHTML = renderRubyHtml(ja, { showUnmarkedWarn: true, interactiveUnmarked: true });
        bindUnmarkedKanjiChips(preview, jaInput);
        const rubyErr = getRubyValidationError(ja);
        const canNext = canMoveNextDrawerWord();
        if (rubyErr) {
          errEl.textContent = rubyErr;
          saveBtn.disabled = true;
          if (saveNextBtn) saveNextBtn.disabled = true;
        } else if (!ko) {
          errEl.textContent = '한국어 번역을 입력하세요.';
          saveBtn.disabled = true;
          if (saveNextBtn) saveNextBtn.disabled = true;
        } else {
          errEl.textContent = '';
          saveBtn.disabled = false;
          if (saveNextBtn) {
            saveNextBtn.classList.toggle('hidden', !canNext);
            saveNextBtn.disabled = !canNext;
          }
        }
      };
      jaInput.addEventListener('input', () => { syncValidation(); updateDirtyBadge(); });
      koInput.addEventListener('input', () => { syncValidation(); updateDirtyBadge(); });
      attachRubyTextareaHandlers(jaInput, { submitOnEnter: true });
      el.querySelector('.btn-edit-auto-ruby').addEventListener('click', ev => suggestAndApplyRuby(jaInput, ev.currentTarget));
      el.querySelector('.btn-edit-insert-ruby').addEventListener('click', () => insertWordRubyIntoInput(jaInput));
      el.querySelector('.btn-edit-wrap-ruby').addEventListener('click', () => wrapSelectedRubyInInput(jaInput));
      syncValidation();
      jaInput.focus();

      saveNextBtn?.addEventListener('click', () => {
        state.keepMovingNextAfterExample = true;
        el.requestSubmit();
      });

      el.querySelector('.btn-cancel-ex').addEventListener('click', async () => {
        if (!(await confirmDiscardExampleEdit())) return;
        state.editingExampleId = null;
        updateDirtyBadge();
        renderExamples(examples);
      });

      el.addEventListener('submit', async e => {
        e.preventDefault();
        const shouldMoveNext = state.keepMovingNextAfterExample;
        state.keepMovingNextAfterExample = false;
        if (state.isSavingExample) return;
        const sentence_ruby = normalizeSingleLineRuby(jaInput.value);
        const translation = koInput.value.trim();
        const rubyErr = getRubyValidationError(sentence_ruby);
        if (rubyErr) {
          errEl.textContent = rubyErr;
          saveBtn.disabled = true;
          jaInput.focus();
          return;
        }
        if (!translation) {
          errEl.textContent = '한국어 번역을 입력하세요.';
          saveBtn.disabled = true;
          koInput.focus();
          return;
        }
        let wordPayload = null;
        if (shouldMoveNext && isWordFormDirty() && state.editingWordId) {
          wordPayload = collectCurrentWordPayload();
          if (!wordPayload || !wordPayload.expression || !wordPayload.reading || !wordPayload.meaning) {
            if (wordPayload) showToast('상단 단어의 표기, 읽기, 뜻을 모두 입력하세요.', true);
            return;
          }
        }
        state.isSavingExample = true;
        saveBtn.disabled = true;
        if (saveNextBtn) saveNextBtn.disabled = true;
        try {
          const exRes = await api(`/api/examples/${encodeURIComponent(ex.example_id)}`, {
            method: 'PUT',
            body: JSON.stringify({ sentence_ruby, translation }),
          });
          state.editingExampleId = null;
          updateDirtyBadge();

          let wordSaved = false;
          if (wordPayload) {
            try {
              await api(`/api/words/${encodeURIComponent(state.editingWordId)}`, {
                method: 'PUT',
                body: JSON.stringify(wordPayload),
              });
              state.wordFormSnapshot = captureWordFormSnapshot();
              updateDirtyBadge();
              wordSaved = true;
            } catch (wordErr) {
              showToast(`예문은 수정되었으나 단어 본문 저장 실패: ${wordErr.message}`, true);
              await refreshExamplesOnly();
              await loadWords();
              await loadMeta();
              if (state.activeTab === 'audit') await loadAudit();
              return;
            }
          }

          if (exRes.unchanged && !wordSaved) {
            showToast('변경된 내용이 없습니다.');
            renderExamples(examples);
          } else {
            const msg = wordSaved
              ? '단어와 예문을 함께 저장했습니다.'
              : (!shouldMoveNext && isWordFormDirty()
                ? '예문을 수정했습니다. 상단 단어 본문 변경사항도 저장하세요.'
                : '예문을 수정했습니다.');
            showToast(msg);
            await refreshExamplesOnly();
            await loadWords();
            await loadMeta();
            if (state.activeTab === 'audit') await loadAudit();
          }
          if (shouldMoveNext) {
            if (hasUnsavedExampleDraft()) {
              const discardDraft = await openConfirmModal({
                title: '미저장 예문 확인',
                message: '수정 중인 예문은 저장되었습니다.\n작성 중인 새 예문 초안은 아직 저장되지 않았습니다. 버리고 다음 단어로 이동할까요?',
                confirmLabel: '버리고 이동',
                danger: true,
              });
              if (discardDraft) {
                await moveDrawerWord(1, { skipDirtyCheck: true });
              }
            } else {
              await moveDrawerWord(1, { skipDirtyCheck: true });
            }
          }
        } catch (err) {
          showToast(err.message, true);
          syncValidation();
        } finally {
          state.isSavingExample = false;
        }
      });
      return;
    }

    el.querySelector('.btn-speak-ex').addEventListener('click', () => {
      speakJapanese(rubyToReadingText(ex.sentence_ruby));
    });
    el.querySelector('.btn-move-ex-up')?.addEventListener('click', e => moveExampleOrder(examples, idx, -1, e.currentTarget));
    el.querySelector('.btn-move-ex-down')?.addEventListener('click', e => moveExampleOrder(examples, idx, 1, e.currentTarget));

    el.querySelector('.btn-del-ex').addEventListener('click', async e => {
      const delBtn = e.currentTarget;
      if (state.isSavingExample) return;
      if (!(await confirmDiscardExampleEdit())) return;
      const confirmed = await openConfirmModal({
        title: '예문 삭제',
        message: '이 예문을 삭제할까요?',
        confirmLabel: '삭제',
        danger: true,
      });
      if (!confirmed || state.isSavingExample) return;
      const undoSnapshot = {
        master_id: ex.master_id || state.editingWordId,
        sentence_ruby: ex.sentence_ruby,
        translation: ex.translation,
        sort_order: Number(ex.sort_order ?? idx),
      };
      state.isSavingExample = true;
      try {
        delBtn.disabled = true;
        delBtn.textContent = '삭제 중...';
        await api(`/api/examples/${encodeURIComponent(ex.example_id)}`, { method: 'DELETE' });
        showToast('예문을 삭제했습니다.', false, {
          actionLabel: '되돌리기',
          onAction: async () => {
            try {
              await api(`/api/words/${encodeURIComponent(undoSnapshot.master_id)}/examples`, {
                method: 'POST',
                body: JSON.stringify({
                  sentence_ruby: undoSnapshot.sentence_ruby,
                  translation: undoSnapshot.translation,
                  sort_order: undoSnapshot.sort_order,
                }),
              });
              showToast('예문을 복원했습니다.');
              if (state.editingWordId === undoSnapshot.master_id && !document.getElementById('wordDrawer').classList.contains('hidden')) {
                await refreshExamplesOnly();
              }
              await loadWords();
              await loadMeta();
              if (state.activeTab === 'audit') await loadAudit();
            } catch (undoErr) {
              showToast(`되돌리기 실패: ${undoErr.message}`, true);
            }
          },
        });
        await refreshExamplesOnly();
        await loadWords();
        await loadMeta();
        if (state.activeTab === 'audit') await loadAudit();
      } catch (err) {
        showToast(`예문 삭제 실패: ${err.message}`, true);
        delBtn.disabled = false;
        delBtn.textContent = '삭제';
      } finally {
        state.isSavingExample = false;
      }
    });

    el.querySelector('.btn-edit-ex').addEventListener('click', async () => {
      if (state.editingExampleId !== ex.example_id && !(await confirmDiscardExampleEdit())) return;
      state.editingExampleId = ex.example_id;
      updateDirtyBadge();
      renderExamples(examples);
    });
  });
}

// --- Hanja Tab ---
async function loadHanja() {
  const reqSeq = ++state.seq.hanja;
  syncUrlState();
  updateFilterActiveIndicators();
  const grid = document.getElementById('hanjaGrid');
  grid.innerHTML = '<div class="empty-state">한자 사전을 불러오는 중...</div>';
  try {
    const params = new URLSearchParams({
      q: document.getElementById('hanjaSearchInput').value.trim(),
      jlpt: document.getElementById('hanjaJlptFilter').value,
      usage: document.getElementById('hanjaUsageFilter').value,
      missing: document.getElementById('hanjaMissingFilter').value,
      sort: document.getElementById('hanjaSortSelect')?.value || 'jlpt',
      page: String(state.hanjaPage),
      pageSize: '60',
    });
    const data = await api(`/api/hanja?${params}`);
    if (reqSeq !== state.seq.hanja) return;
    state.hanjaPage = data.page;
    state.hanjaTotalPages = data.totalPages;
    state.hanjaItems = data.items;
    syncUrlState();
    const summary = `총 ${data.total.toLocaleString()}자 (${data.page} / ${data.totalPages} 페이지)`;
    document.getElementById('hanjaCountLabel').textContent = summary;
    document.getElementById('hanjaCountLabelBottom').textContent = summary;

    if (data.items.length === 0) {
      grid.innerHTML = `
        <div class="empty-state" style="grid-column:1 / -1">
          <div>조건에 맞는 한자가 없습니다.</div>
          <button type="button" class="btn btn-secondary btn-sm" id="btnEmptyResetHanja" style="margin-top:8px">필터 초기화</button>
        </div>
      `;
      document.getElementById('btnEmptyResetHanja')?.addEventListener('click', resetHanjaFilters);
    } else {
      grid.innerHTML = data.items.map(h => {
        const usageCount = Number(h.usage_count || 0);
        return `
        <div class="hanja-card ${h.character === state.editingHanjaChar ? 'is-selected' : ''}" data-char="${escapeHtml(h.character)}">
          <div class="hanja-card-top">
            <span class="hanja-char">${escapeHtml(h.character)}</span>
            <span class="badge badge-${escapeHtml(h.jlpt_level)}">${escapeHtml(h.jlpt_level)}</span>
          </div>
          <div class="hanja-ko">${escapeHtml(h.korean_meaning || '-')}</div>
          <div class="hanja-readings">음독: ${escapeHtml(h.on_reading || '-')}<br/>훈독: ${escapeHtml(h.kun_reading || '-')}${h.stroke_count ? ` · ${h.stroke_count}획` : ''}</div>
          <div class="hanja-card-foot">
            <span class="hanja-usage-pill ${usageCount > 0 ? '' : 'is-unused'}">${usageCount > 0 ? `단어 ${usageCount.toLocaleString()}개` : '미사용'}</span>
          </div>
        </div>
      `;
      }).join('');

      grid.querySelectorAll('.hanja-card').forEach((card, i) => {
        card.addEventListener('click', () => openHanjaModal({ ...data.items[i], isNew: false }, { navSource: 'hanja' }));
      });
    }

    const onPage = p => {
      state.hanjaPage = p;
      loadHanja();
    };
    renderPagination('hanjaPagination', data.page, data.totalPages, onPage);
    renderPagination('hanjaPaginationBottom', data.page, data.totalPages, onPage);
    updateSelectedHanjaHighlight();
    updateHanjaModalNav();
  } catch (err) {
    if (reqSeq !== state.seq.hanja) return;
    grid.innerHTML = `<div class="empty-state">조회 실패: ${escapeHtml(err.message)}</div>`;
    showToast(`한자 목록 조회 실패: ${err.message}`, true);
  }
}

function resetHanjaFilters() {
  document.getElementById('hanjaSearchInput').value = '';
  document.getElementById('hanjaJlptFilter').value = '';
  document.getElementById('hanjaUsageFilter').value = '';
  document.getElementById('hanjaMissingFilter').value = '';
  const hsortEl = document.getElementById('hanjaSortSelect');
  if (hsortEl) hsortEl.value = 'jlpt';
  state.hanjaPage = 1;
  loadHanja();
}

function updateSelectedHanjaHighlight({ scroll = false } = {}) {
  const modalOpen = !document.getElementById('hanjaModalBackdrop').classList.contains('hidden');
  const activeChar = modalOpen ? state.editingHanjaChar : null;
  let selectedCard = null;
  document.querySelectorAll('#hanjaGrid .hanja-card[data-char]').forEach(card => {
    const isSel = Boolean(activeChar && card.dataset.char === activeChar);
    card.classList.toggle('is-selected', isSel);
    if (isSel) selectedCard = card;
  });
  if (scroll && selectedCard) {
    selectedCard.scrollIntoView({ block: 'nearest' });
  }
}

function updateHanjaModalNav() {
  const navGroup = document.getElementById('hanjaModalNavGroup');
  const saveAndNextBtn = document.getElementById('btnSaveAndNextHanja');
  if (!navGroup) return;
  const navList = state.hanjaNavChars || [];
  const currentChar = state.editingHanjaChar || document.getElementById('hChar').value.trim();
  if (!currentChar || navList.length === 0) {
    navGroup.classList.add('hidden');
    if (saveAndNextBtn) saveAndNextBtn.classList.add('hidden');
    return;
  }
  let idx = navList.indexOf(currentChar);
  if (idx === -1 && state.hanjaNavIndex >= 0 && state.hanjaNavIndex < navList.length) {
    idx = state.hanjaNavIndex;
  }
  if (idx === -1 || (state.hanjaNavSource === 'custom' && navList.length <= 1)) {
    navGroup.classList.add('hidden');
    if (saveAndNextBtn) saveAndNextBtn.classList.add('hidden');
    return;
  }
  state.hanjaNavIndex = idx;
  navGroup.classList.remove('hidden');
  document.getElementById('hanjaModalNavPos').textContent = `${idx + 1} / ${navList.length}`;
  const isCustom = state.hanjaNavSource === 'custom';
  const hasUnvisitedInCurrentPage = !isCustom && state.hanjaItems.some(
    h => h.character !== currentChar && !state.hanjaVisitedChars.has(h.character)
  );
  const prevDisabled = isCustom ? idx <= 0 : (idx <= 0 && state.hanjaPage <= 1);
  const nextDisabled = isCustom
    ? idx >= navList.length - 1
    : (idx >= navList.length - 1 && !hasUnvisitedInCurrentPage && state.hanjaPage >= state.hanjaTotalPages);
  document.getElementById('btnPrevHanja').disabled = prevDisabled;
  document.getElementById('btnNextHanja').disabled = nextDisabled;
  if (saveAndNextBtn) {
    saveAndNextBtn.classList.remove('hidden');
    saveAndNextBtn.disabled = nextDisabled;
  }
}

async function moveHanjaModal(delta, { skipDirtyCheck = false } = {}) {
  const navList = state.hanjaNavChars || [];
  if (navList.length === 0) return;
  const currentChar = state.editingHanjaChar || document.getElementById('hChar').value.trim();
  let idx = navList.indexOf(currentChar);
  if (idx === -1) idx = state.hanjaNavIndex;
  if (idx === -1) return;
  const reqSeq = ++state.seq.hanjaModal;
  if (!skipDirtyCheck && isHanjaModalDirty()) {
    const discard = await openConfirmModal({
      title: '미저장 변경사항',
      message: '저장하지 않은 한자 수정 내용이 있습니다.\n변경 내용을 버리고 이동할까요?',
      confirmLabel: '버리고 이동',
      danger: true,
    });
    if (!discard) return;
    if (reqSeq !== state.seq.hanjaModal || document.getElementById('hanjaModalBackdrop').classList.contains('hidden')) return;
  }
  const nextIdx = idx + delta;
  if (nextIdx >= 0 && nextIdx < navList.length) {
    const targetChar = navList[nextIdx];
    const inPage = state.hanjaItems.find(h => h.character === targetChar);
    if (inPage) {
      openHanjaModal({ ...inPage, isNew: false }, { keepNavContext: true });
      return;
    }
    try {
      const res = await fetch(`/api/hanja/${encodeURIComponent(targetChar)}`);
      if (reqSeq !== state.seq.hanjaModal || document.getElementById('hanjaModalBackdrop').classList.contains('hidden')) return;
      if (res.ok) {
        const existing = await res.json();
        if (reqSeq !== state.seq.hanjaModal || document.getElementById('hanjaModalBackdrop').classList.contains('hidden')) return;
        openHanjaModal({ ...existing, isNew: false }, { keepNavContext: true });
        return;
      }
      if (res.status === 404) {
        openHanjaModal({ character: targetChar, isNew: true }, { keepNavContext: true });
        return;
      }
      const errData = await res.json().catch(() => ({}));
      if (reqSeq !== state.seq.hanjaModal || document.getElementById('hanjaModalBackdrop').classList.contains('hidden')) return;
      showToast(`한자 조회 실패: ${errData.error || `HTTP ${res.status}`}`, true);
    } catch (err) {
      if (reqSeq !== state.seq.hanjaModal || document.getElementById('hanjaModalBackdrop').classList.contains('hidden')) return;
      showToast(`한자 조회 실패: ${err.message}`, true);
    }
    return;
  }
  if (state.hanjaNavSource !== 'hanja') return;
  if (delta > 0) {
    const shiftedNext = state.hanjaItems.find(h => !state.hanjaVisitedChars.has(h.character) && !navList.includes(h.character));
    if (shiftedNext) {
      state.hanjaNavChars = Array.from(new Set([...navList, ...state.hanjaItems.map(h => h.character)]));
      openHanjaModal({ ...shiftedNext, isNew: false }, { keepNavContext: true });
      return;
    }
    if (state.hanjaPage < state.hanjaTotalPages) {
      state.hanjaPage += 1;
      await loadHanja();
      if (reqSeq !== state.seq.hanjaModal || document.getElementById('hanjaModalBackdrop').classList.contains('hidden')) return;
      if (state.hanjaItems.length > 0) {
        const nextHanja = state.hanjaItems.find(h => !state.hanjaVisitedChars.has(h.character)) || state.hanjaItems[0];
        openHanjaModal({ ...nextHanja, isNew: false }, { navSource: 'hanja', keepNavContext: false });
      }
    }
  } else if (delta < 0 && state.hanjaPage > 1) {
    state.hanjaPage -= 1;
    await loadHanja();
    if (reqSeq !== state.seq.hanjaModal || document.getElementById('hanjaModalBackdrop').classList.contains('hidden')) return;
    if (state.hanjaItems.length > 0) {
      openHanjaModal({ ...state.hanjaItems[state.hanjaItems.length - 1], isNew: false }, { navSource: 'hanja' });
    }
  }
}

async function loadHanjaUsage(character) {
  const box = document.getElementById('hanjaUsageBox');
  state.hanjaUsageCount = 0;
  if (!character || [...character].length !== 1) {
    box.classList.add('hidden');
    return;
  }
  box.innerHTML = '<span class="muted">이 한자를 사용하는 단어를 조회하는 중...</span>';
  box.classList.remove('hidden');
  try {
    const res = await api(`/api/hanja/${encodeURIComponent(character)}/usage`);
    const currentChar = document.getElementById('hChar').value.trim();
    if (currentChar !== character) return;
    state.hanjaUsageCount = res.count || 0;
    const sampleLinks = res.samples?.length
      ? res.samples.map(s => `<button type="button" class="id-link-btn" data-open-hanja-word="${escapeHtml(s.master_id)}" title="${escapeHtml(s.meaning || '')}">${escapeHtml(s.expression)}(${escapeHtml(s.reading)})</button>`).join('')
      : '';
    box.innerHTML = `
      <div class="hanja-usage-row">
        <span>이 한자가 포함된 활성 단어: <strong>${res.count.toLocaleString()}개</strong></span>
        ${res.count > 0 ? `<button type="button" class="btn btn-secondary btn-sm" id="btnHanjaViewWords">단어 목록에서 보기</button>` : ''}
      </div>
      ${sampleLinks ? `<div class="hanja-usage-samples"><span>예:</span>${sampleLinks}${res.count > res.samples.length ? '<span>외</span>' : ''}</div>` : ''}
    `;
    box.querySelectorAll('[data-open-hanja-word]').forEach(btn => {
      btn.addEventListener('click', async () => {
        if (isHanjaModalDirty()) {
          const discard = await openConfirmModal({
            title: '미저장 변경사항',
            message: '저장하지 않은 한자 수정 내용이 있습니다.\n변경 내용을 버리고 해당 단어로 이동할까요?',
            confirmLabel: '버리고 이동',
            danger: true,
          });
          if (!discard) return;
        }
        const targetId = btn.dataset.openHanjaWord;
        closeHanjaModal({ force: true });
        openWordDrawer(targetId, { navIds: res.samples.map(s => s.master_id) });
      });
    });
    document.getElementById('btnHanjaViewWords')?.addEventListener('click', async () => {
      if (isHanjaModalDirty()) {
        const discard = await openConfirmModal({
          title: '미저장 변경사항',
          message: '저장하지 않은 한자 수정 내용이 있습니다.\n변경 내용을 버리고 단어 목록으로 이동할까요?',
          confirmLabel: '버리고 이동',
          danger: true,
        });
        if (!discard) return;
      }
      if (!document.getElementById('wordDrawer').classList.contains('hidden')) {
        if (!(await confirmDiscardIfDirty())) return;
        closeWordDrawer({ force: true });
      }
      closeHanjaModal({ force: true });
      navigateToWordsWithFilter({ q: character, active: '1' });
    });
  } catch {
    box.classList.add('hidden');
  }
}

async function checkDuplicateHanja() {
  const reqSeq = ++state.seq.hanjaDup;
  const banner = document.getElementById('hanjaDupWarningBanner');
  if (state.editingHanjaChar || document.getElementById('hanjaModalBackdrop').classList.contains('hidden')) {
    banner.classList.add('hidden');
    return;
  }
  const ch = document.getElementById('hChar').value.trim();
  if ([...ch].length !== 1) {
    banner.classList.add('hidden');
    return;
  }
  try {
    const res = await fetch(`/api/hanja/${encodeURIComponent(ch)}`);
    if (reqSeq !== state.seq.hanjaDup) return;
    if (!res.ok) {
      banner.classList.add('hidden');
      return;
    }
    const existing = await res.json();
    banner.innerHTML = `
      <div class="dup-warning-row">
        <span><strong>⚠ 이미 등록된 한자입니다:</strong> ${escapeHtml(existing.character)} (${escapeHtml(existing.korean_meaning || '-')}) [${escapeHtml(existing.jlpt_level)}]</span>
        <button type="button" class="btn btn-secondary btn-sm" id="btnSwitchEditExistingHanja">기존 한자 수정으로 전환</button>
      </div>
    `;
    banner.classList.remove('hidden');
    document.getElementById('btnSwitchEditExistingHanja')?.addEventListener('click', () => {
      openHanjaModal({ ...existing, isNew: false });
    });
  } catch {
    if (reqSeq !== state.seq.hanjaDup) return;
    banner.classList.add('hidden');
  }
}

function openHanjaModal(item = null, { navChars = null, navSource = null, keepNavContext = false } = {}) {
  state.seq.hanjaModal++;
  const isNew = !item || item.isNew;
  const targetChar = item?.character || '';
  if (!keepNavContext) {
    state.hanjaVisitedChars = new Set();
    if (Array.isArray(navChars) && navChars.length > 0) {
      state.hanjaNavSource = 'custom';
      state.hanjaNavChars = Array.from(new Set(navChars));
      state.hanjaNavIndex = targetChar ? state.hanjaNavChars.indexOf(targetChar) : -1;
    } else if (navSource === 'hanja' || (navSource === null && state.activeTab === 'hanja' && !isNew)) {
      state.hanjaNavSource = 'hanja';
      state.hanjaNavChars = state.hanjaItems.map(h => h.character);
      state.hanjaNavIndex = targetChar ? state.hanjaNavChars.indexOf(targetChar) : -1;
    } else {
      state.hanjaNavSource = null;
      state.hanjaNavChars = [];
      state.hanjaNavIndex = -1;
    }
  } else if (targetChar && state.hanjaNavChars.length > 0) {
    const foundIdx = state.hanjaNavChars.indexOf(targetChar);
    if (foundIdx !== -1) state.hanjaNavIndex = foundIdx;
  }
  if (targetChar) state.hanjaVisitedChars.add(targetChar);

  state.editingHanjaChar = isNew ? null : item.character;
  state.hanjaUsageCount = 0;
  document.getElementById('hanjaModalTitle').textContent = isNew ? '새 한자 등록' : `한자 수정 · ${item.character}`;
  document.getElementById('hanjaDupWarningBanner').classList.add('hidden');
  const hChar = document.getElementById('hChar');
  hChar.value = targetChar;
  hChar.disabled = !isNew;
  document.getElementById('hJlpt').value = item?.jlpt_level || 'NONE';
  document.getElementById('hKorean').value = item?.korean_meaning || '';
  document.getElementById('hOn').value = item?.on_reading || '';
  document.getElementById('hKun').value = item?.kun_reading || '';
  document.getElementById('hStroke').value = item?.stroke_count ? String(item.stroke_count) : '0';
  document.getElementById('btnDeleteHanja').classList.toggle('hidden', isNew);
  document.getElementById('hanjaModalBackdrop').classList.remove('hidden');
  state.hanjaFormSnapshot = captureHanjaFormSnapshot();
  updateHanjaDirtyBadge();
  updateSelectedHanjaHighlight({ scroll: true });
  updateHanjaModalNav();

  if (hChar.value.trim() && [...hChar.value.trim()].length === 1) {
    loadHanjaUsage(hChar.value.trim());
    if (isNew) checkDuplicateHanja();
    requestAnimationFrame(() => document.getElementById('hKorean').focus());
  } else {
    document.getElementById('hanjaUsageBox').classList.add('hidden');
    requestAnimationFrame(() => document.getElementById('hChar').focus());
  }
}

async function closeHanjaModal({ force = false } = {}) {
  if (!force && isHanjaModalDirty()) {
    const discard = await openConfirmModal({
      title: '미저장 변경사항',
      message: '저장하지 않은 한자 수정 내용이 있습니다.\n변경 내용을 버리고 닫을까요?',
      confirmLabel: '버리고 닫기',
      danger: true,
    });
    if (!discard) return;
  }
  state.seq.hanjaModal++;
  document.getElementById('hanjaModalBackdrop').classList.add('hidden');
  state.hanjaFormSnapshot = null;
  updateHanjaDirtyBadge();
  updateSelectedHanjaHighlight();
}

// --- Audit Tab ---
async function loadAudit() {
  const reqSeq = ++state.seq.audit;
  const box = document.getElementById('auditContent');
  const refreshBtn = document.getElementById('btnRefreshAudit');
  const lastCheckedEl = document.getElementById('auditLastChecked');
  if (refreshBtn) {
    refreshBtn.disabled = true;
    refreshBtn.textContent = '검수 중...';
  }
  const mainEl = document.querySelector('.main-content');
  const prevMainScroll = mainEl ? mainEl.scrollTop : 0;
  const prevListScrolls = Array.from(box.querySelectorAll('.audit-issue-list')).map(el => el.scrollTop);
  const prevOpenWarnGroups = new Map();
  box.querySelectorAll('details[data-warn-group]').forEach(d => {
    prevOpenWarnGroups.set(d.dataset.warnGroup, d.open);
  });
  const isInitialEmpty = !box.children.length;
  if (isInitialEmpty) {
    box.innerHTML = '<div class="card">품질 검수를 실행하는 중...</div>';
  }
  try {
    const data = await api('/api/audit/summary');
    if (reqSeq !== state.seq.audit) return;
    const maxJlpt = Math.max(1, ...data.jlptCounts.map(j => j.cnt));
    const jlptBars = data.jlptCounts.map(j => `
      <div class="bar-row clickable" data-filter-jlpt="${escapeHtml(j.jlpt_level)}" title="클릭하여 ${escapeHtml(j.jlpt_level)} 단어 보기">
        <span class="bar-label">${escapeHtml(j.jlpt_level)}</span>
        <div class="bar-track"><div class="bar-fill" style="width:${(j.cnt / maxJlpt * 100).toFixed(1)}%"></div></div>
        <span class="bar-val">${j.cnt.toLocaleString()}개</span>
      </div>
    `).join('');

    const posEntries = Object.entries(data.posStats || {}).sort((a, b) => b[1] - a[1]);
    const maxPos = Math.max(1, ...posEntries.map(x => x[1]));
    const posBars = posEntries.map(([code, cnt]) => `
      <div class="bar-row clickable" data-filter-pos="${escapeHtml(code)}" title="클릭하여 ${escapeHtml(state.posMap[code] || code)} 단어 보기">
        <span class="bar-label" style="width:82px">${escapeHtml(state.posMap[code] || code)}</span>
        <div class="bar-track"><div class="bar-fill" style="width:${(cnt / maxPos * 100).toFixed(1)}%;background:#2d6f63"></div></div>
        <span class="bar-val">${cnt.toLocaleString()}개</span>
      </div>
    `).join('');

    const extractIdsFromMessages = messages => {
      const ids = [];
      const seen = new Set();
      for (const msg of (messages || [])) {
        for (const id of extractMasterIdsFromMessage(msg)) {
          if (!seen.has(id)) {
            seen.add(id);
            ids.push(id);
          }
        }
      }
      return ids;
    };
    const errorWordIds = extractIdsFromMessages(data.errors);

    const visibleErrors = state.showAllAuditErrors ? data.errors : data.errors.slice(0, 50);
    const hasRubyError = data.errors.some(msg => /ruby error/i.test(msg));
    const errorHtml = data.errors.length ? `
      <div class="audit-issue-section" data-audit-section="errors">
        <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap;margin-bottom:6px">
          <h4 style="margin:0">오류 목록 (${data.errors.length}건${!state.showAllAuditErrors && data.errors.length > 50 ? ' 중 상위 50건' : ''})</h4>
          <div style="display:flex;gap:6px;flex-wrap:wrap">
            ${hasRubyError ? '<button type="button" class="btn btn-secondary btn-sm" id="btnFilterRubyError">후리가나 오류 단어만 보기</button>' : ''}
            ${data.errors.length > 50 ? `<button type="button" class="btn btn-secondary btn-sm" id="btnToggleAllAuditErrors">${state.showAllAuditErrors ? '50건만 보기' : `전체 ${data.errors.length}건 펼치기`}</button>` : ''}
          </div>
        </div>
        <div class="audit-issue-list">
          ${visibleErrors.map(msg => `<div class="audit-issue-item error">${linkifyMasterIds(formatAuditMessage(msg), extractMasterIdsFromMessage(msg))}</div>`).join('')}
        </div>
      </div>
    ` : '';

    const hasUnmarkedRubyWarn = (data.unmarkedRubyCount || 0) > 0;
    const warnGroups = {
      duplicate: [],
      unmarkedRuby: [],
      noExample: [],
      other: [],
    };
    let noExampleWordCount = 0;
    for (const msg of (data.warnings || [])) {
      if (msg.startsWith('Duplicate (expression, reading):')) warnGroups.duplicate.push(msg);
      else if (msg.startsWith('Unmarked kanji in example')) warnGroups.unmarkedRuby.push(msg);
      else if (msg.startsWith('Active words without examples:')) {
        warnGroups.noExample.push(msg);
        const cntMatch = msg.match(/(\d+)/);
        if (cntMatch) noExampleWordCount = Number(cntMatch[1]);
      } else warnGroups.other.push(msg);
    }

    const warnGroupIds = {
      unmarkedRuby: extractIdsFromMessages(warnGroups.unmarkedRuby),
      duplicate: extractIdsFromMessages(warnGroups.duplicate),
      other: extractIdsFromMessages(warnGroups.other),
    };

    const renderWarnGroup = (groupKey, title, list, { open = false, actionHtml = '' } = {}) => {
      if (list.length === 0) return '';
      const isOpen = prevOpenWarnGroups.has(groupKey) ? prevOpenWarnGroups.get(groupKey) : open;
      const visible = state.showAllAuditWarnings ? list : list.slice(0, 50);
      return `
        <details class="audit-warn-group" data-warn-group="${escapeHtml(groupKey)}" ${isOpen ? 'open' : ''}>
          <summary>
            <span>${escapeHtml(title)} (${list.length}건${!state.showAllAuditWarnings && list.length > 50 ? ' 중 상위 50건' : ''})</span>
            ${actionHtml}
          </summary>
          <div class="audit-issue-list">
            ${visible.map(msg => {
              if (msg.startsWith('Active words without examples:')) {
                return `<div class="audit-issue-item warn">${escapeHtml(formatAuditMessage(msg))} <button type="button" class="id-link-btn" id="btnFilterNoExample">예문 누락만 보기</button></div>`;
              }
              return `<div class="audit-issue-item warn">${linkifyMasterIds(formatAuditMessage(msg), extractMasterIdsFromMessage(msg))}</div>`;
            }).join('')}
          </div>
        </details>
      `;
    };

    const warnSummaryChips = [];
    if (warnGroups.duplicate.length > 0) warnSummaryChips.push(`<span class="audit-warn-chip">중복 ${warnGroups.duplicate.length}건</span>`);
    if (noExampleWordCount > 0) warnSummaryChips.push(`<button type="button" class="audit-warn-chip clickable" id="btnChipFilterNoExample">예문 누락 ${noExampleWordCount}개 ↗</button>`);
    if (hasUnmarkedRubyWarn) warnSummaryChips.push(`<button type="button" class="audit-warn-chip clickable" id="btnChipFilterUnmarkedRuby">후리가나 누락 ${data.unmarkedRubyCount}개 ↗</button>`);
    if (warnGroups.other.length > 0) warnSummaryChips.push(`<span class="audit-warn-chip">기타 ${warnGroups.other.length}건</span>`);

    const hasTruncatedWarnGroup = warnGroups.duplicate.length > 50 || warnGroups.unmarkedRuby.length > 50 || warnGroups.other.length > 50;
    const warnHtml = data.warnings.length ? `
      <div class="audit-issue-section" data-audit-section="warnings">
        <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap;margin-bottom:6px">
          <h4 style="margin:0">경고 목록 (${data.warnings.length}건)</h4>
          <div style="display:flex;gap:6px;flex-wrap:wrap">
            ${hasUnmarkedRubyWarn ? `<button type="button" class="btn btn-secondary btn-sm" id="btnFilterUnmarkedRuby">후리가나 누락 예문만 보기 (${data.unmarkedRubyCount}개)</button>` : ''}
            ${hasTruncatedWarnGroup ? `<button type="button" class="btn btn-secondary btn-sm" id="btnToggleAllAuditWarnings">${state.showAllAuditWarnings ? '그룹별 50건만 보기' : '전체 건수 펼치기'}</button>` : ''}
          </div>
        </div>
        ${warnSummaryChips.length ? `<div class="audit-warn-summary">${warnSummaryChips.join('')}</div>` : ''}
        ${renderWarnGroup('noExample', '예문 누락', warnGroups.noExample, { open: true })}
        ${renderWarnGroup('unmarkedRuby', '예문 후리가나 누락', warnGroups.unmarkedRuby, { open: warnGroups.unmarkedRuby.length <= 20 })}
        ${renderWarnGroup('duplicate', '표기·읽기 중복 (동형이의어 확인)', warnGroups.duplicate, { open: warnGroups.duplicate.length <= 20 })}
        ${renderWarnGroup('other', '기타 경고', warnGroups.other, { open: true })}
      </div>
    ` : '';

    const hs = data.hanjaStats;
    const hanjaStatsHtml = hs ? `
      <div class="card">
        <h3>한자 사전 결손 현황 <span class="hint">(카드 클릭 시 해당 필터로 이동)</span></h3>
        <div class="hanja-stats-grid">
          <button type="button" class="hanja-stat-chip ${hs.noOn > 0 ? 'has-gap' : ''}" data-hanja-missing="on">
            <span class="stat-chip-label">음독 누락</span>
            <span class="stat-chip-val">${hs.noOn.toLocaleString()}자</span>
          </button>
          <button type="button" class="hanja-stat-chip ${hs.noKun > 0 ? 'has-gap' : ''}" data-hanja-missing="kun">
            <span class="stat-chip-label">훈독 누락</span>
            <span class="stat-chip-val">${hs.noKun.toLocaleString()}자</span>
          </button>
          <button type="button" class="hanja-stat-chip ${hs.noMeaning > 0 ? 'has-gap' : ''}" data-hanja-missing="meaning">
            <span class="stat-chip-label">한국어 뜻 누락</span>
            <span class="stat-chip-val">${hs.noMeaning.toLocaleString()}자</span>
          </button>
          <button type="button" class="hanja-stat-chip ${hs.noStroke > 0 ? 'has-gap' : ''}" data-hanja-missing="stroke">
            <span class="stat-chip-label">획수 미입력(0)</span>
            <span class="stat-chip-val">${hs.noStroke.toLocaleString()}자</span>
          </button>
          <button type="button" class="hanja-stat-chip" data-hanja-usage="unused">
            <span class="stat-chip-label">단어 미사용 한자</span>
            <span class="stat-chip-val">${hs.unused.toLocaleString()}자</span>
          </button>
        </div>
      </div>
    ` : '';

    const missingList = Array.isArray(data.missingKanjiList) ? data.missingKanjiList : (data.missingKanjiSample || []);
    const visibleMissing = state.showAllMissingKanji ? missingList : missingList.slice(0, 30);

    box.innerHTML = `
      <div class="card">
        <h3>무결성 검수 결과 ${data.ok ? '<span class="badge badge-ok">PASS</span>' : '<span class="badge badge-warn">ERROR</span>'}</h3>
        <div class="meta-box">
          <div>활성 단어: <strong>${data.activeWords.toLocaleString()}개</strong> · 예문: <strong>${data.examples.toLocaleString()}개</strong> · 한자: <strong>${data.hanja.toLocaleString()}자</strong></div>
          <div>오류: <strong>${data.errors.length}건</strong> · 경고: <strong>${data.warnings.length}건</strong> · 후리가나 누락: <strong>${data.unmarkedRubyCount || 0}개</strong> · 미등록 한자: <strong>${data.missingKanjiCount}자</strong></div>
        </div>
        ${errorHtml}
        ${warnHtml}
        ${missingList.length ? `
          <div style="margin-top:12px">
            <div style="display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap">
              <strong>미등록 한자 (클릭하여 등록, 총 ${data.missingKanjiCount}자):</strong>
              ${missingList.length > 30 ? `<button type="button" class="btn btn-secondary btn-sm" id="btnToggleAllMissingKanji">${state.showAllMissingKanji ? '30자만 보기' : `전체 ${missingList.length}자 펼치기`}</button>` : ''}
            </div>
            <div class="hanja-mini-list" style="margin-top:6px">
              ${visibleMissing.map(ch => `<button class="btn btn-secondary btn-sm" data-quick-hanja="${escapeHtml(ch)}">${escapeHtml(ch)}</button>`).join('')}
            </div>
          </div>
        ` : '<p class="muted" style="margin-top:10px">모든 단어 내 한자가 한자 사전에 100% 등록되어 있습니다.</p>'}
      </div>
      ${hanjaStatsHtml}
      <div class="card">
        <h3>JLPT 급수별 분포 <span class="hint">(막대 클릭 시 조회)</span></h3>
        ${jlptBars}
      </div>
      <div class="card">
        <h3>품사별 분포 <span class="hint">(막대 클릭 시 조회)</span></h3>
        ${posBars}
      </div>
    `;

    document.getElementById('btnToggleAllAuditErrors')?.addEventListener('click', () => {
      state.showAllAuditErrors = !state.showAllAuditErrors;
      loadAudit();
    });
    document.getElementById('btnToggleAllAuditWarnings')?.addEventListener('click', () => {
      state.showAllAuditWarnings = !state.showAllAuditWarnings;
      loadAudit();
    });
    document.getElementById('btnToggleAllMissingKanji')?.addEventListener('click', () => {
      state.showAllMissingKanji = !state.showAllMissingKanji;
      loadAudit();
    });

    box.querySelectorAll('[data-quick-hanja]').forEach(btn => {
      btn.addEventListener('click', () => openHanjaModal({ character: btn.dataset.quickHanja, isNew: true }, { navChars: missingList, navSource: 'custom' }));
    });
    box.querySelectorAll('[data-audit-section="errors"] [data-open-word]').forEach(btn => {
      const itemText = btn.closest('.audit-issue-item')?.textContent || '';
      const isExampleErr = /ruby|후리가나|translation|번역|EX_/i.test(itemText);
      btn.addEventListener('click', () => openWordDrawer(btn.dataset.openWord, { navIds: errorWordIds, focusExamples: isExampleErr }));
    });
    box.querySelectorAll('[data-warn-group]').forEach(groupEl => {
      const groupKey = groupEl.dataset.warnGroup;
      const groupIds = warnGroupIds[groupKey] || [];
      const focusExamples = groupKey === 'unmarkedRuby';
      groupEl.querySelectorAll('[data-open-word]').forEach(btn => {
        btn.addEventListener('click', () => openWordDrawer(btn.dataset.openWord, { navIds: groupIds, focusExamples }));
      });
    });
    box.querySelectorAll('[data-filter-jlpt]').forEach(row => {
      row.addEventListener('click', () => {
        navigateToWordsWithFilter({ jlpt: row.dataset.filterJlpt, active: '1' });
      });
    });
    box.querySelectorAll('[data-filter-pos]').forEach(row => {
      row.addEventListener('click', () => {
        navigateToWordsWithFilter({ pos: row.dataset.filterPos, active: '1' });
      });
    });
    box.querySelectorAll('[data-hanja-missing]').forEach(btn => {
      btn.addEventListener('click', () => {
        navigateToHanjaWithFilter({ missing: btn.dataset.hanjaMissing });
      });
    });
    box.querySelectorAll('[data-hanja-usage]').forEach(btn => {
      btn.addEventListener('click', () => {
        navigateToHanjaWithFilter({ usage: btn.dataset.hanjaUsage });
      });
    });
    document.getElementById('btnFilterNoExample')?.addEventListener('click', () => {
      navigateToWordsWithFilter({ noExample: true, active: '1' });
    });
    document.getElementById('btnChipFilterNoExample')?.addEventListener('click', () => {
      navigateToWordsWithFilter({ noExample: true, active: '1' });
    });
    document.getElementById('btnFilterUnmarkedRuby')?.addEventListener('click', () => {
      navigateToWordsWithFilter({ unmarkedRuby: true, active: '1' });
    });
    document.getElementById('btnChipFilterUnmarkedRuby')?.addEventListener('click', () => {
      navigateToWordsWithFilter({ unmarkedRuby: true, active: '1' });
    });
    document.getElementById('btnFilterRubyError')?.addEventListener('click', () => {
      navigateToWordsWithFilter({ rubyError: true, active: '1' });
    });

    if (!isInitialEmpty) {
      if (mainEl) mainEl.scrollTop = prevMainScroll;
      box.querySelectorAll('.audit-issue-list').forEach((el, idx) => {
        if (typeof prevListScrolls[idx] === 'number') el.scrollTop = prevListScrolls[idx];
      });
    }
    if (lastCheckedEl) {
      lastCheckedEl.textContent = `마지막 검수: ${new Date().toLocaleTimeString('ko-KR')}`;
      lastCheckedEl.classList.remove('hidden');
    }
  } catch (err) {
    if (reqSeq !== state.seq.audit) return;
    box.innerHTML = `<div class="card">검수 실행 실패: ${escapeHtml(err.message)}</div>`;
    showToast(`품질 검수 실패: ${err.message}`, true);
  } finally {
    if (reqSeq === state.seq.audit && refreshBtn) {
      refreshBtn.disabled = false;
      refreshBtn.textContent = '검수 새로고침';
    }
  }
}

// --- JSON Import Preview & Execute ---
function renderImportReport(res, modeLabel, sourceItemsSnapshot = null) {
  const box = document.getElementById('importPreviewBox');
  const isHanja = res.target === 'hanja' || state.importTarget === 'hanja';
  const skipWords = res.skippedWords || [];
  const skipEx = res.skippedExamples || [];
  const warnings = res.warnings || [];
  const changedItems = Array.isArray(res.changedItems) ? res.changedItems : [];
  const changedItemsTotal = res.changedItemsTotal ?? changedItems.length;
  const insertedItems = Array.isArray(res.insertedItems) ? res.insertedItems : [];
  const insertedItemsTotal = res.insertedItemsTotal ?? insertedItems.length;
  const unchanged = res.unchanged || 0;
  const hasWarn = skipWords.length > 0 || skipEx.length > 0 || warnings.length > 0 || (res.replacedExampleWordCount || 0) > 0;
  const validTotal = (res.inserted || 0) + (res.updated || 0);
  const targetLabel = isHanja ? '한자 사전' : '단어';
  const sourceBadge = state.importSourceLabel ? ` <span class="badge badge-NONE">${escapeHtml(state.importSourceLabel)}</span>` : '';

  box.className = `import-report ${res.dryRun ? (hasWarn ? 'has-warn' : '') : 'is-done'}`;
  box.innerHTML = `
    <div><strong>${escapeHtml(modeLabel)}</strong> [${targetLabel}]${sourceBadge} (총 ${res.total.toLocaleString()}건)</div>
    <div>신규 등록: <strong>${res.inserted}건</strong> · 실제 변경: <strong>${res.updated}건</strong> · 변경 없음: <strong>${unchanged}건</strong> · 스킵(${isHanja ? '한자' : '단어'}): <strong>${skipWords.length}건</strong>${isHanja ? '' : ` · 스킵(예문): <strong>${skipEx.length}건</strong>`}${warnings.length > 0 ? ` · 주의: <strong>${warnings.length}건</strong>` : ''}</div>
    ${res.dryRun && validTotal === 0 ? `<div style="color:var(--danger);font-weight:600;margin-top:4px">${unchanged > 0 ? '변경된 항목이 없어 반영할 내용이 없습니다.' : `반영 가능한 유효 ${isHanja ? '한자' : '단어'}가 0건이므로 가져오기를 실행할 수 없습니다.`}</div>` : ''}
    ${!isHanja && res.replacedExampleWordCount > 0 ? `<div style="color:#8c5a00;margin-top:4px">⚠ 기존 단어 <strong>${res.replacedExampleWordCount}건</strong>의 예문이 파일의 예문으로 교체됩니다.</div>` : ''}
    ${res.dryRun && insertedItems.length > 0 ? `
      <details class="import-diff-details" ${insertedItems.length <= 10 ? 'open' : ''}>
        <summary>신규 등록 예정 항목 (${insertedItemsTotal.toLocaleString()}건${insertedItemsTotal > insertedItems.length ? ` 중 상위 ${insertedItems.length}건` : ''})</summary>
        <div class="import-skip-list">
          ${insertedItems.map(item => isHanja ? `
            <div class="import-diff-item">
              <div class="import-diff-head">
                <strong>${escapeHtml(item.character)}</strong>
                <span class="badge badge-${escapeHtml(item.jlpt_level)}">${escapeHtml(item.jlpt_level)}</span>
                <span>${escapeHtml(item.korean_meaning || '-')}</span>
                <span class="hint">음:${escapeHtml(item.on_reading || '-')} · 훈:${escapeHtml(item.kun_reading || '-')} · ${item.stroke_count || 0}획</span>
              </div>
            </div>
          ` : `
            <div class="import-diff-item">
              <div class="import-diff-head">
                <code>${escapeHtml(item.master_id)}</code>
                <span class="badge badge-${escapeHtml(item.jlpt_level)}">${escapeHtml(item.jlpt_level)}</span>
                <strong>${escapeHtml(item.expression)}</strong>
                <span class="muted">(${escapeHtml(item.reading)}) · ${escapeHtml(item.meaning)}</span>
                <span class="hint">[${escapeHtml(item.pos_codes)}] 예문 ${item.exampleCount || 0}건</span>
              </div>
            </div>
          `).join('')}
          ${insertedItemsTotal > insertedItems.length ? `<div class="muted" style="margin-top:4px">... 외 ${(insertedItemsTotal - insertedItems.length).toLocaleString()}건</div>` : ''}
        </div>
      </details>
    ` : ''}
    ${res.dryRun && changedItems.length > 0 ? `
      <details class="import-diff-details" ${changedItems.length <= 10 ? 'open' : ''}>
        <summary>실제 변경(덮어쓰기) 예정 항목 (${changedItemsTotal.toLocaleString()}건${changedItemsTotal > changedItems.length ? ` 중 상위 ${changedItems.length}건` : ''})</summary>
        <div class="import-skip-list">
          ${changedItems.map(item => isHanja ? `
            <div class="import-diff-item">
              <div class="import-diff-head">
                <strong>${escapeHtml(item.character)}</strong>
              </div>
              ${Array.isArray(item.changes) && item.changes.length > 0 ? `
                <div class="import-diff-changes">
                  ${item.changes.map(c => `<div><span class="diff-field">${escapeHtml(c.field)}:</span> <span class="diff-before">${escapeHtml(c.before || '(비어 있음)')}</span> → <span class="diff-after">${escapeHtml(c.after || '(비어 있음)')}</span></div>`).join('')}
                </div>
              ` : ''}
            </div>
          ` : `
            <div class="import-diff-item">
              <div class="import-diff-head">
                <button type="button" class="id-link-btn" data-open-word="${escapeHtml(item.master_id)}">${escapeHtml(item.master_id)}</button>
                <strong>${escapeHtml(item.expression)}</strong>
                <span class="muted">(${escapeHtml(item.reading)})</span>
                ${item.examplesReplaced ? '<span class="badge badge-warn">예문 교체</span>' : ''}
              </div>
              ${Array.isArray(item.changes) && item.changes.length > 0 ? `
                <div class="import-diff-changes">
                  ${item.changes.map(c => `<div><span class="diff-field">${escapeHtml(c.field)}:</span> <span class="diff-before">${escapeHtml(c.before || '(비어 있음)')}</span> → <span class="diff-after">${escapeHtml(c.after || '(비어 있음)')}</span></div>`).join('')}
                </div>
              ` : ''}
            </div>
          `).join('')}
          ${changedItemsTotal > changedItems.length ? `<div class="muted" style="margin-top:4px">... 외 ${(changedItemsTotal - changedItems.length).toLocaleString()}건</div>` : ''}
        </div>
      </details>
    ` : ''}
    ${warnings.length > 0 ? `
      <div class="import-skip-list">
        <div class="import-skip-head">
          <strong style="color:#8c5a00">사전 검증 주의 (${warnings.length}건)</strong>
        </div>
        ${warnings.slice(0, 30).map(w => `<div class="import-skip-item">#${w.index + 1} <code>${escapeHtml(w.master_id || w.character || '-')}</code>${w.expression ? ` (${escapeHtml(w.expression)})` : ''} — ${isHanja ? escapeHtml(w.reason) : linkifyMasterIds(w.reason)}</div>`).join('')}
        ${warnings.length > 30 ? `<div class="muted">... 외 ${warnings.length - 30}건</div>` : ''}
      </div>
    ` : ''}
    ${skipWords.length > 0 ? `
      <div class="import-skip-list">
        <div class="import-skip-head">
          <strong>스킵된 ${isHanja ? '한자' : '단어'} (${skipWords.length}건)</strong>
          <button type="button" class="btn btn-secondary btn-sm" id="btnCopySkippedWordsJson">스킵 항목 JSON 복사</button>
        </div>
        ${skipWords.slice(0, 30).map(s => `<div class="import-skip-item">#${s.index + 1} <code>${escapeHtml(s.master_id || s.character || '-')}</code>${s.expression ? ` (${escapeHtml(s.expression)})` : ''} — ${isHanja ? escapeHtml(s.reason) : linkifyMasterIds(s.reason)}</div>`).join('')}
        ${skipWords.length > 30 ? `<div class="muted">... 외 ${skipWords.length - 30}건</div>` : ''}
      </div>
    ` : ''}
    ${!isHanja && skipEx.length > 0 ? `
      <div class="import-skip-list">
        <div class="import-skip-head">
          <strong>스킵된 예문 (${skipEx.length}건)</strong>
          <button type="button" class="btn btn-secondary btn-sm" id="btnCopySkippedExamplesJson">스킵 예문 JSON 복사</button>
        </div>
        ${skipEx.slice(0, 30).map(s => `<div class="import-skip-item">단어 #${s.word_index + 1} <code>${escapeHtml(s.master_id)}</code> 예문 #${s.example_index + 1} — ${escapeHtml(s.reason)}</div>`).join('')}
        ${skipEx.length > 30 ? `<div class="muted">... 외 ${skipEx.length - 30}건</div>` : ''}
      </div>
    ` : ''}
  `;

  document.getElementById('btnCopySkippedWordsJson')?.addEventListener('click', async () => {
    try {
      const sourceItems = Array.isArray(sourceItemsSnapshot) ? sourceItemsSnapshot : state.pendingImportData;
      const skippedPayload = skipWords
        .map(s => sourceItems?.[s.index])
        .filter(Boolean);
      await navigator.clipboard.writeText(JSON.stringify(skippedPayload.length ? skippedPayload : skipWords, null, 2));
      showToast(`스킵된 항목 ${skipWords.length}건을 JSON으로 복사했습니다.`);
    } catch (err) {
      showToast(`복사 실패: ${err.message}`, true);
    }
  });
  document.getElementById('btnCopySkippedExamplesJson')?.addEventListener('click', async () => {
    try {
      await navigator.clipboard.writeText(JSON.stringify(skipEx, null, 2));
      showToast(`스킵된 예문 ${skipEx.length}건을 JSON으로 복사했습니다.`);
    } catch (err) {
      showToast(`복사 실패: ${err.message}`, true);
    }
  });
  const diffWordIds = changedItems.map(i => i.master_id).filter(Boolean);
  const diffWordIdSet = new Set(diffWordIds);
  box.querySelectorAll('[data-open-word]').forEach(btn => {
    btn.addEventListener('click', () => {
      const targetId = btn.dataset.openWord;
      if (diffWordIdSet.has(targetId)) {
        openWordDrawer(targetId, { navIds: diffWordIds });
      } else {
        openWordDrawer(targetId);
      }
    });
  });
}

function getSelectedBulkPosCodes() {
  const list = [];
  document.querySelectorAll('#bulkPosChips .pos-chip.selected').forEach(btn => list.push(btn.dataset.code));
  return list;
}

function updateBulkPosSummary() {
  const summaryEl = document.getElementById('bulkPosSummary');
  if (!summaryEl) return;
  const codes = getSelectedBulkPosCodes();
  if (codes.length === 0) {
    summaryEl.textContent = '품사 선택';
  } else if (codes.length === 1) {
    summaryEl.textContent = `품사: ${state.posMap[codes[0]] || codes[0]}`;
  } else {
    summaryEl.textContent = `품사 ${codes.length}개 선택됨`;
  }
}

// --- Bulk Action ---
async function executeBulkAction(action, extra = {}) {
  if (state.isSubmittingBulk) return;
  const masterIds = Array.from(state.selectedWordIds);
  if (masterIds.length === 0) return;

  const previewIds = masterIds.slice(0, 10).join(', ');
  const moreSuffix = masterIds.length > 10 ? ` 외 ${masterIds.length - 10}건` : '';
  const targetSummary = `대상 ID: ${previewIds}${moreSuffix}`;

  let confirmTitle = '일괄 처리 확인';
  let confirmMsg = '';
  let warningNote = '';
  let danger = false;
  let confirmLabel = '실행';
  if (action === 'set_jlpt') {
    confirmTitle = '급수 일괄 변경';
    confirmMsg = `선택한 ${masterIds.length}개 단어의 급수를 '${extra.jlptLevel}'로 일괄 변경할까요?\n\n${targetSummary}`;
  }
  if (action === 'set_pos') {
    const posLabel = String(extra.posCodes || '').split(',').map(c => state.posMap[c] || c).join(', ');
    confirmTitle = '품사 일괄 변경';
    confirmMsg = `선택한 ${masterIds.length}개 단어의 품사를 '${posLabel}'로 일괄 변경할까요?\n\n${targetSummary}`;
    warningNote = '선택한 단어의 기존 품사(복수 품사 포함)가 모두 덮어씌워집니다.';
    danger = true;
  }
  if (action === 'activate') {
    confirmTitle = '일괄 활성화';
    confirmMsg = `선택한 ${masterIds.length}개 단어를 일괄 활성화할까요?\n\n${targetSummary}`;
  }
  if (action === 'deactivate') {
    confirmTitle = '일괄 비활성화';
    confirmMsg = `선택한 ${masterIds.length}개 단어를 일괄 비활성화할까요?\n\n${targetSummary}`;
    danger = true;
    confirmLabel = '비활성화';
  }
  const ok = await openConfirmModal({ title: confirmTitle, message: confirmMsg, warningNote, confirmLabel, danger });
  if (!ok) return;

  state.isSubmittingBulk = true;
  const bulkBtns = document.querySelectorAll('#wordBulkBar .bulk-actions button, #wordBulkBar .bulk-actions select');
  bulkBtns.forEach(el => { el.disabled = true; });

  try {
    const res = await api('/api/words/bulk', {
      method: 'POST',
      body: JSON.stringify({ masterIds, action, ...extra }),
    });
    const failedItems = Array.isArray(res.failed) ? res.failed : [];
    const failedCount = failedItems.length;
    const failedSet = new Set(failedItems.map(f => f.masterId));
    const succeededIds = masterIds.filter(id => !failedSet.has(id));

    state.bulkFailedItems = failedItems;
    state.selectedWordIds = new Set(failedItems.map(f => f.masterId));

    const unchangedCount = Number(res.unchanged || 0);
    const unchangedSuffix = unchangedCount > 0 ? ` (변경 없음 ${unchangedCount}건)` : '';
    if ((action === 'activate' || action === 'deactivate' || action === 'set_jlpt' || action === 'set_pos') && Array.isArray(res.previous) && res.previous.length > 0 && failedCount === 0) {
      const actionLabelMap = {
        activate: '일괄 활성화',
        deactivate: '일괄 비활성화',
        set_jlpt: '급수 일괄 변경',
        set_pos: '품사 일괄 변경',
      };
      const restoreLabelMap = {
        activate: '활성 상태',
        deactivate: '활성 상태',
        set_jlpt: '급수',
        set_pos: '품사',
      };
      showToast(`${actionLabelMap[action]} 완료: ${res.updated}건${unchangedSuffix}`, false, {
        actionLabel: '되돌리기',
        onAction: async () => {
          try {
            await api('/api/words/bulk', {
              method: 'POST',
              body: JSON.stringify({ action: 'restore_fields', previous: res.previous }),
            });
            showToast(`${res.previous.length}개 단어의 이전 ${restoreLabelMap[action]}를 복원했습니다.`);
            await loadWords();
            await loadMeta();
            if (state.activeTab === 'audit') await loadAudit();
          } catch (undoErr) {
            showToast(`되돌리기 실패: ${undoErr.message}`, true);
          }
        },
      });
    } else if (failedCount === 0 && res.updated === 0 && unchangedCount > 0) {
      showToast(`변경된 항목이 없습니다. (이미 동일한 값 ${unchangedCount}건)`);
    } else {
      showToast(
        failedCount > 0
          ? `일괄 처리 완료: 성공 ${res.updated}건, 실패 ${failedCount}건${unchangedSuffix} (실패 항목은 선택 유지됨)`
          : `일괄 처리 완료: ${res.updated}건${unchangedSuffix}`,
        failedCount > 0
      );
    }

    await loadWords();
    await loadMeta();
    if (state.activeTab === 'audit') await loadAudit();
  } catch (err) {
    showToast(`일괄 처리 실패: ${err.message}`, true);
  } finally {
    state.isSubmittingBulk = false;
    bulkBtns.forEach(el => { el.disabled = false; });
    updateBulkBar();
  }
}

// --- Event Wiring ---
document.querySelectorAll('.nav-item').forEach(btn => {
  btn.addEventListener('click', () => switchTab(btn.dataset.tab));
});

let searchTimer;
document.getElementById('wordSearchInput').addEventListener('input', () => {
  clearTimeout(searchTimer);
  searchTimer = setTimeout(() => { state.wordsPage = 1; loadWords(); }, 200);
});
['wordJlptFilter', 'wordPosFilter', 'wordActiveFilter', 'wordIncludeExamplesCheck', 'wordNoExampleCheck', 'wordUnmarkedRubyCheck', 'wordRubyErrorCheck', 'wordChangedOnlyCheck'].forEach(id => {
  document.getElementById(id)?.addEventListener('change', () => { state.wordsPage = 1; loadWords(); });
});
document.getElementById('wordSortSelect').addEventListener('change', e => {
  state.wordSortDir = e.target.value === 'updated' ? 'desc' : 'asc';
  state.wordsPage = 1;
  loadWords();
});
document.getElementById('btnWordSortDir').addEventListener('click', () => {
  state.wordSortDir = state.wordSortDir === 'asc' ? 'desc' : 'asc';
  state.wordsPage = 1;
  loadWords();
});
document.getElementById('wordPageSize').addEventListener('change', e => {
  state.wordsPageSize = Number(e.target.value);
  state.wordsPage = 1;
  loadWords();
});
document.getElementById('btnResetWordFilters').addEventListener('click', resetWordFilters);

document.getElementById('btnExportFilteredJson').addEventListener('click', () => {
  const params = buildWordFilterQueryParams();
  window.location.href = `/api/export/json?${params}`;
});
document.getElementById('btnExportFilteredCsv').addEventListener('click', () => {
  const params = buildWordFilterQueryParams();
  window.location.href = `/api/export/csv?${params}`;
});

document.getElementById('wordSelectAll').addEventListener('change', e => {
  for (const w of state.wordItems) {
    if (e.target.checked) state.selectedWordIds.add(w.master_id);
    else state.selectedWordIds.delete(w.master_id);
  }
  updateBulkBar();
  updateSelectedRowHighlight();
});
document.getElementById('btnBulkSetJlpt').addEventListener('click', () => {
  executeBulkAction('set_jlpt', { jlptLevel: document.getElementById('bulkJlptSelect').value });
});
document.getElementById('btnBulkSetPos').addEventListener('click', () => {
  const selected = getSelectedBulkPosCodes();
  if (selected.length === 0) {
    showToast('변경할 품사를 1개 이상 선택하세요.', true);
    return;
  }
  const picker = document.getElementById('bulkPosPicker');
  if (picker) picker.open = false;
  executeBulkAction('set_pos', { posCodes: selected.join(',') });
});
document.getElementById('btnBulkSelectAllFiltered')?.addEventListener('click', async e => {
  const btn = e.currentTarget;
  btn.disabled = true;
  const prev = btn.textContent;
  btn.textContent = '선택 중...';
  try {
    const params = buildWordFilterQueryParams();
    const res = await api(`/api/words/ids?${params}`);
    const ids = Array.isArray(res.ids) ? res.ids : [];
    for (const id of ids) state.selectedWordIds.add(id);
    updateBulkBar();
    updateSelectedRowHighlight();
    showToast(`현재 필터 결과 ${ids.length.toLocaleString()}개를 모두 선택했습니다.`);
  } catch (err) {
    showToast(`전체 선택 실패: ${err.message}`, true);
  } finally {
    btn.disabled = false;
    btn.textContent = prev;
  }
});

document.getElementById('btnBulkExportJson').addEventListener('click', async () => {
  if (state.selectedWordIds.size === 0) return;
  try {
    const ids = Array.from(state.selectedWordIds);
    const res = await fetch('/api/export/json', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ ids }),
    });
    if (!res.ok) {
      const errData = await res.json().catch(() => ({}));
      throw new Error(errData.error || `HTTP ${res.status}`);
    }
    const blob = await res.blob();
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = 'kotoba_master_words_selected.json';
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
  } catch (err) {
    showToast(`선택 JSON 내보내기 실패: ${err.message}`, true);
  }
});
document.getElementById('btnBulkActivate').addEventListener('click', () => executeBulkAction('activate'));
document.getElementById('btnBulkDeactivate').addEventListener('click', () => executeBulkAction('deactivate'));
document.getElementById('btnBulkClear').addEventListener('click', () => {
  state.selectedWordIds.clear();
  state.bulkFailedItems = [];
  updateBulkBar();
  updateSelectedRowHighlight();
});
document.getElementById('btnToggleBulkList').addEventListener('click', () => {
  state.showBulkList = !state.showBulkList;
  updateBulkBar();
});

document.querySelectorAll('.sortable-th').forEach(th => {
  th.addEventListener('click', () => {
    const sortKey = th.dataset.sort;
    const selectEl = document.getElementById('wordSortSelect');
    if (selectEl.value === sortKey) {
      state.wordSortDir = state.wordSortDir === 'asc' ? 'desc' : 'asc';
    } else {
      selectEl.value = sortKey;
      state.wordSortDir = (sortKey === 'updated' || sortKey === 'example_count') ? 'desc' : 'asc';
    }
    state.wordsPage = 1;
    loadWords();
  });
});

let hanjaTimer;
document.getElementById('hanjaSearchInput').addEventListener('input', () => {
  clearTimeout(hanjaTimer);
  hanjaTimer = setTimeout(() => { state.hanjaPage = 1; loadHanja(); }, 200);
});
document.getElementById('hanjaJlptFilter').addEventListener('change', () => { state.hanjaPage = 1; loadHanja(); });
document.getElementById('hanjaUsageFilter').addEventListener('change', () => { state.hanjaPage = 1; loadHanja(); });
document.getElementById('hanjaMissingFilter').addEventListener('change', () => { state.hanjaPage = 1; loadHanja(); });
document.getElementById('hanjaSortSelect')?.addEventListener('change', () => { state.hanjaPage = 1; loadHanja(); });
document.getElementById('btnExportFilteredHanjaJson')?.addEventListener('click', () => {
  const params = new URLSearchParams();
  const q = document.getElementById('hanjaSearchInput').value.trim();
  const jlpt = document.getElementById('hanjaJlptFilter').value;
  const usage = document.getElementById('hanjaUsageFilter').value;
  const missing = document.getElementById('hanjaMissingFilter').value;
  if (q) params.set('q', q);
  if (jlpt) params.set('jlpt', jlpt);
  if (usage) params.set('usage', usage);
  if (missing) params.set('missing', missing);
  const qs = params.toString();
  window.location.href = qs ? `/api/export/hanja/json?${qs}` : '/api/export/hanja/json';
});
document.getElementById('btnResetHanjaFilters').addEventListener('click', resetHanjaFilters);
document.getElementById('btnPrevHanja').addEventListener('click', () => moveHanjaModal(-1));
document.getElementById('btnNextHanja').addEventListener('click', () => moveHanjaModal(1));

document.getElementById('btnNewWord').addEventListener('click', () => openWordDrawer(null));
document.getElementById('btnNewWordInDrawer').addEventListener('click', () => openWordDrawer(null));
document.getElementById('btnCloseDrawer').addEventListener('click', () => closeWordDrawer());
document.getElementById('wordDrawerBackdrop').addEventListener('click', () => closeWordDrawer());
document.getElementById('btnPrevWord').addEventListener('click', () => moveDrawerWord(-1));
document.getElementById('btnNextWord').addEventListener('click', () => moveDrawerWord(1));
document.getElementById('btnSpeakReading').addEventListener('click', () => {
  speakJapanese(document.getElementById('fReading').value.trim() || document.getElementById('fExpression').value.trim());
});
document.getElementById('btnCopyMasterId').addEventListener('click', async () => {
  const id = state.editingWordId || document.getElementById('fMasterId').value.trim();
  if (!id) return;
  try {
    await navigator.clipboard.writeText(id);
    showToast(`Master ID를 복사했습니다: ${id}`);
  } catch (err) {
    showToast(`복사 실패: ${err.message}`, true);
  }
});

document.getElementById('btnCreateAutoRuby').addEventListener('click', e => {
  suggestAndApplyRuby(document.getElementById('fCreateExJa'), e.currentTarget);
});
document.getElementById('btnCreateInsertWordRuby').addEventListener('click', () => {
  insertWordRubyIntoInput(document.getElementById('fCreateExJa'));
});
document.getElementById('btnCreateWrapSelectedRuby').addEventListener('click', () => {
  wrapSelectedRubyInInput(document.getElementById('fCreateExJa'));
});
document.getElementById('fCreateExJa').addEventListener('input', () => { updateCreateExampleValidation(); updateDirtyBadge(); });
document.getElementById('fCreateExKo').addEventListener('input', () => { updateCreateExampleValidation(); updateDirtyBadge(); });
attachRubyTextareaHandlers(document.getElementById('fCreateExJa'), { submitOnEnter: false });
attachRubyTextareaHandlers(document.getElementById('fNewExJa'), { submitOnEnter: true });

document.getElementById('btnAutoRuby').addEventListener('click', e => {
  suggestAndApplyRuby(document.getElementById('fNewExJa'), e.currentTarget);
});
document.getElementById('btnInsertWordRuby').addEventListener('click', () => {
  insertWordRubyIntoInput(document.getElementById('fNewExJa'));
});
document.getElementById('btnWrapSelectedRuby').addEventListener('click', () => {
  wrapSelectedRubyInInput(document.getElementById('fNewExJa'));
});

['fMasterId', 'fJlpt', 'fExpression', 'fReading', 'fMeaning', 'fPitchHint', 'fIsActive', 'fNewExJa', 'fNewExKo'].forEach(id => {
  const el = document.getElementById(id);
  el.addEventListener('input', updateDirtyBadge);
  el.addEventListener('change', updateDirtyBadge);
});

['hChar', 'hJlpt', 'hKorean', 'hOn', 'hKun', 'hStroke'].forEach(id => {
  const el = document.getElementById(id);
  el.addEventListener('input', updateHanjaDirtyBadge);
  el.addEventListener('change', updateHanjaDirtyBadge);
});

let hanjaCharInputTimer;
document.getElementById('hChar').addEventListener('input', () => {
  clearTimeout(hanjaCharInputTimer);
  hanjaCharInputTimer = setTimeout(() => {
    const ch = document.getElementById('hChar').value.trim();
    if ([...ch].length === 1) {
      loadHanjaUsage(ch);
      if (!state.editingHanjaChar) checkDuplicateHanja();
    } else {
      document.getElementById('hanjaUsageBox').classList.add('hidden');
      document.getElementById('hanjaDupWarningBanner').classList.add('hidden');
    }
  }, 180);
});

let hanjaLookupTimer;
document.getElementById('fExpression').addEventListener('input', e => {
  clearTimeout(hanjaLookupTimer);
  const text = e.target.value;
  const reqSeq = ++state.seq.hanjaLookup;
  hanjaLookupTimer = setTimeout(async () => {
    try {
      const res = await api(`/api/hanja/lookup?text=${encodeURIComponent(text)}`);
      if (reqSeq !== state.seq.hanjaLookup) return;
      if (document.getElementById('wordDrawer').classList.contains('hidden')) return;
      renderHanjaPreview(res.items);
    } catch {}
  }, 200);
  scheduleDuplicateCheck();
});
document.getElementById('fReading').addEventListener('input', () => {
  updateReadingWarning();
  scheduleDuplicateCheck();
});

document.getElementById('fNewExJa').addEventListener('input', updateNewExampleValidation);
document.getElementById('fNewExKo').addEventListener('input', updateNewExampleValidation);

function collectCurrentWordPayload() {
  const manualMasterId = document.getElementById('fMasterId').value.trim();
  if (!state.editingWordId && manualMasterId && !/^[A-Za-z0-9_-]+$/.test(manualMasterId)) {
    showToast("Master ID는 영문, 숫자, '_', '-'만 사용할 수 있습니다.", true);
    document.getElementById('fMasterId').focus();
    return null;
  }
  const selectedPosCodes = getSelectedPosCodes();
  if (!selectedPosCodes) {
    updatePosValidationHint();
    showToast('품사를 1개 이상 선택하세요.', true);
    return null;
  }
  const createExJa = !state.editingWordId ? normalizeSingleLineRuby(document.getElementById('fCreateExJa').value) : '';
  const createExKo = !state.editingWordId ? document.getElementById('fCreateExKo').value.trim() : '';
  return {
    master_id: manualMasterId,
    jlpt_level: document.getElementById('fJlpt').value,
    expression: document.getElementById('fExpression').value.trim(),
    reading: document.getElementById('fReading').value.trim(),
    meaning: document.getElementById('fMeaning').value.trim(),
    pos_codes: selectedPosCodes,
    pitch_hint: document.getElementById('fPitchHint').value.trim(),
    is_active: Number(document.getElementById('fIsActive').value),
    ...(!state.editingWordId && createExJa && createExKo
      ? { examples: [{ sentence_ruby: createExJa, translation: createExKo }] }
      : {}),
  };
}

function validatePendingExampleDraft() {
  if (isEditingExampleDirty()) {
    const form = document.querySelector(`.example-edit-form[data-ex-id="${CSS.escape(state.editingExampleId)}"]`);
    if (form) {
      const jaInput = form.querySelector('.edit-ex-ja');
      const koInput = form.querySelector('.edit-ex-ko');
      const errEl = form.querySelector('.edit-ex-err');
      const sentence_ruby = normalizeSingleLineRuby(jaInput?.value || '');
      const translation = (koInput?.value || '').trim();
      const rubyErr = getRubyValidationError(sentence_ruby);
      if (rubyErr) {
        if (errEl) errEl.textContent = rubyErr;
        jaInput?.focus();
        showToast(`수정 중인 예문 오류: ${rubyErr}`, true);
        return { ok: false };
      }
      if (!translation) {
        if (errEl) errEl.textContent = '한국어 번역을 입력하세요.';
        koInput?.focus();
        showToast('수정 중인 예문의 한국어 번역을 입력하세요.', true);
        return { ok: false };
      }
      return {
        ok: true,
        type: 'edit',
        exampleId: state.editingExampleId,
        sentence_ruby,
        translation,
      };
    }
  }

  const jaEl = document.getElementById('fNewExJa');
  const koEl = document.getElementById('fNewExKo');
  const rawJa = jaEl?.value || '';
  const rawKo = koEl?.value || '';
  if (rawJa.trim() || rawKo.trim()) {
    const sentence_ruby = normalizeSingleLineRuby(rawJa);
    const translation = rawKo.trim();
    const rubyErr = getRubyValidationError(sentence_ruby);
    if (rubyErr) {
      updateNewExampleValidation();
      jaEl?.focus();
      showToast(`새 예문 오류: ${rubyErr}`, true);
      return { ok: false };
    }
    if (!translation) {
      updateNewExampleValidation();
      koEl?.focus();
      showToast('새 예문의 한국어 번역을 입력하세요.', true);
      return { ok: false };
    }
    return {
      ok: true,
      type: 'new',
      sentence_ruby,
      translation,
    };
  }

  return { ok: true, type: 'none' };
}

async function commitPendingExampleDraft(draft) {
  if (!draft || draft.type === 'none' || !state.editingWordId) return false;
  if (draft.type === 'edit') {
    await api(`/api/examples/${encodeURIComponent(draft.exampleId)}`, {
      method: 'PUT',
      body: JSON.stringify({ sentence_ruby: draft.sentence_ruby, translation: draft.translation }),
    });
    state.editingExampleId = null;
    updateDirtyBadge();
    return true;
  }
  if (draft.type === 'new') {
    await api(`/api/words/${encodeURIComponent(state.editingWordId)}/examples`, {
      method: 'POST',
      body: JSON.stringify({ sentence_ruby: draft.sentence_ruby, translation: draft.translation }),
    });
    document.getElementById('fNewExJa').value = '';
    document.getElementById('fNewExKo').value = '';
    updateNewExampleValidation();
    updateDirtyBadge();
    return true;
  }
  return false;
}

let keepCreatingNewWord = false;
let keepMovingNextWord = false;
document.getElementById('btnSaveAndNewWord').addEventListener('click', () => {
  const form = document.getElementById('wordForm');
  if (!form.reportValidity()) return;
  keepCreatingNewWord = true;
  form.requestSubmit();
});
document.getElementById('btnSaveAndNextWord').addEventListener('click', async () => {
  if (state.editingWordId && !isWordFormDirty()) {
    if (hasUnsavedExampleDraft()) {
      const draft = validatePendingExampleDraft();
      if (!draft.ok) return;
      if (draft.type !== 'none') {
        if (state.isSavingExample) return;
        const btn = document.getElementById('btnSaveAndNextWord');
        state.isSavingExample = true;
        if (btn) btn.disabled = true;
        try {
          await commitPendingExampleDraft(draft);
          const hasRemainingDraft = hasUnsavedExampleDraft();
          await loadWords();
          await loadMeta();
          if (state.activeTab === 'audit') await loadAudit();
          if (hasRemainingDraft) {
            const discardRemaining = await openConfirmModal({
              title: '미저장 예문 확인',
              message: '수정 중인 예문은 저장되었습니다.\n작성 중인 새 예문 초안은 아직 저장되지 않았습니다. 버리고 다음 단어로 이동할까요?',
              confirmLabel: '버리고 이동',
              danger: true,
            });
            if (discardRemaining) {
              await moveDrawerWord(1, { skipDirtyCheck: true });
            }
          } else {
            showToast(draft.type === 'edit' ? '예문을 수정하고 다음으로 이동합니다.' : '예문을 추가하고 다음으로 이동합니다.');
            await moveDrawerWord(1, { skipDirtyCheck: true });
          }
        } catch (err) {
          showToast(`예문 저장 실패: ${err.message}`, true);
        } finally {
          state.isSavingExample = false;
          updateDrawerNav();
        }
        return;
      }
    }
    await moveDrawerWord(1, { skipDirtyCheck: true });
    return;
  }
  const form = document.getElementById('wordForm');
  if (!form.reportValidity()) return;
  keepMovingNextWord = true;
  form.requestSubmit();
});

document.getElementById('wordForm').addEventListener('submit', async e => {
  e.preventDefault();
  const shouldCreateNext = keepCreatingNewWord;
  const shouldMoveNext = keepMovingNextWord;
  keepCreatingNewWord = false;
  keepMovingNextWord = false;
  if (state.isSavingWord) return;
  const saveBtn = document.getElementById('btnSaveWord');
  const saveAndNewBtn = document.getElementById('btnSaveAndNewWord');
  const saveAndNextBtn = document.getElementById('btnSaveAndNextWord');

  if (state.editingWordId && !isWordFormDirty()) {
    if (shouldMoveNext) {
      await moveDrawerWord(1);
    } else {
      showToast('변경된 내용이 없습니다.');
    }
    return;
  }

  if (!state.editingWordId && !updateCreateExampleValidation()) {
    showToast('대표 예문 입력 내용을 확인하세요.', true);
    return;
  }

  let pendingExampleDraft = { ok: true, type: 'none' };
  if (state.editingWordId && shouldMoveNext && hasUnsavedExampleDraft()) {
    pendingExampleDraft = validatePendingExampleDraft();
    if (!pendingExampleDraft.ok) return;
  }

  const payload = collectCurrentWordPayload();
  if (!payload) return;

  const delWordBtn = document.getElementById('btnDeleteWord');
  state.isSavingWord = true;
  saveBtn.disabled = true;
  saveAndNewBtn.disabled = true;
  if (saveAndNextBtn) saveAndNextBtn.disabled = true;
  if (delWordBtn) delWordBtn.disabled = true;
  try {
    // 중복 표기·읽기 최종 재확인 안전장치
    const dupKey = `${payload.expression}||${payload.reading}||${state.editingWordId || ''}`;
    let duplicates = state.currentWordDupKey === dupKey ? state.currentWordDuplicates : null;
    if (payload.expression && payload.reading && duplicates === null) {
      try {
        duplicates = await fetchDuplicateWords(payload.expression, payload.reading, state.editingWordId || '');
        state.currentWordDuplicates = duplicates;
        state.currentWordDupKey = dupKey;
      } catch {
        duplicates = [];
      }
    }
    if (Array.isArray(duplicates) && duplicates.length > 0) {
      const dupPreview = duplicates.slice(0, 5).map(d => `- ${d.master_id} [${d.jlpt_level}] ${d.meaning}${d.is_active ? '' : ' (비활성)'}`).join('\n');
      const more = duplicates.length > 5 ? `\n... 외 ${duplicates.length - 5}건` : '';
      const proceed = await openConfirmModal({
        title: '중복 단어 확인',
        message: `동일한 표기·읽기 단어(${payload.expression} / ${payload.reading})가 이미 ${duplicates.length}건 존재합니다.\n\n${dupPreview}${more}\n\n동형이의어 등으로 그대로 저장할까요?`,
        confirmLabel: '그대로 저장',
      });
      if (!proceed) return;
    }

    if (state.editingWordId) {
      const updated = await api(`/api/words/${encodeURIComponent(state.editingWordId)}`, {
        method: 'PUT',
        body: JSON.stringify(payload),
      });
      state.editingWordActive = Number(updated.is_active);
      document.getElementById('btnDeleteWord').textContent = state.editingWordActive === 1 ? '비활성화' : '완전 삭제';
      state.wordFormSnapshot = captureWordFormSnapshot();
      updateDirtyBadge();
      if (shouldMoveNext) {
        let exampleSaved = false;
        if (pendingExampleDraft.type !== 'none') {
          try {
            exampleSaved = await commitPendingExampleDraft(pendingExampleDraft);
          } catch (exErr) {
            showToast(`단어 본문은 저장되었으나 예문 저장 실패: ${exErr.message}`, true);
            await loadWords();
            await loadMeta();
            if (state.activeTab === 'audit') await loadAudit();
            return;
          }
        }
        if (!updated.unchanged || exampleSaved) {
          showToast(
            !updated.unchanged && exampleSaved
              ? '단어와 예문을 함께 저장했습니다.'
              : (exampleSaved ? '예문을 저장했습니다.' : '단어를 수정했습니다.')
          );
          await loadWords();
          await loadMeta();
          if (state.activeTab === 'audit') await loadAudit();
        }
        if (hasUnsavedExampleDraft()) {
          const discardEx = await openConfirmModal({
            title: '미저장 예문 확인',
            message: '단어 본문은 저장되었습니다.\n작성/수정 중인 예문은 아직 저장되지 않았습니다. 버리고 다음 단어로 이동할까요?',
            confirmLabel: '버리고 이동',
            danger: true,
          });
          if (discardEx) {
            await moveDrawerWord(1, { skipDirtyCheck: true });
          }
        } else {
          await moveDrawerWord(1, { skipDirtyCheck: true });
        }
      } else if (updated.unchanged) {
        showToast('변경된 내용이 없습니다.');
      } else {
        if (hasUnsavedExampleDraft()) {
          showToast('단어 본문은 저장했습니다. 작성/수정 중인 예문은 아래에서 별도 저장하세요.');
        } else {
          showToast('단어를 수정했습니다.');
        }
        await loadWords();
        await loadMeta();
        if (state.activeTab === 'audit') await loadAudit();
      }
    } else {
      const created = await api('/api/words', { method: 'POST', body: JSON.stringify(payload) });
      showToast(`단어 등록 완료 (${created.master_id})`);
      await loadWords();
      await loadMeta();
      if (state.activeTab === 'audit') await loadAudit();
      if (shouldCreateNext) {
        await openWordDrawer(null, { skipDirtyCheck: true, presetJlpt: payload.jlpt_level });
        document.getElementById('fExpression').focus();
      } else {
        await openWordDrawer(created.master_id, { skipDirtyCheck: true });
      }
    }
  } catch (err) {
    showToast(err.message, true);
  } finally {
    state.isSavingWord = false;
    saveAndNewBtn.disabled = false;
    if (delWordBtn) delWordBtn.disabled = false;
    syncWordSaveButtonState();
    updateDrawerNav();
  }
});

document.getElementById('btnDeleteWord').addEventListener('click', async e => {
  const delBtn = e.currentTarget;
  if (!state.editingWordId || state.isSavingWord) return;
  const targetId = state.editingWordId;
  const isOriginallyActive = state.editingWordActive === 1;
  const dirtyNote = isWordDrawerDirty()
    ? '저장하지 않은 단어/예문 수정 내용이 있습니다. 계속하면 변경 내용은 버려집니다.'
    : '';
  if (isOriginallyActive) {
    const ok = await openConfirmModal({
      title: '단어 비활성화',
      message: `단어 '${targetId}'를 비활성화(소프트 삭제)할까요?`,
      warningNote: dirtyNote,
      confirmLabel: '비활성화',
      danger: true,
    });
    if (!ok) return;
  } else {
    const ok = await openConfirmModal({
      title: '단어 영구 삭제',
      message: `비활성 단어 '${targetId}'를 DB에서 영구 삭제합니다.\n이 작업은 되돌릴 수 없습니다.`,
      warningNote: dirtyNote,
      confirmLabel: '영구 삭제',
      danger: true,
      requireText: targetId,
    });
    if (!ok) return;
  }
  if (state.isSavingWord) return;
  const saveBtn = document.getElementById('btnSaveWord');
  const saveNextBtn = document.getElementById('btnSaveAndNextWord');
  const prevText = delBtn.textContent;
  state.isSavingWord = true;
  try {
    delBtn.disabled = true;
    if (saveBtn) saveBtn.disabled = true;
    if (saveNextBtn) saveNextBtn.disabled = true;
    delBtn.textContent = '처리 중...';
    await api(`/api/words/${encodeURIComponent(targetId)}${isOriginallyActive ? '' : '?hard=1'}`, { method: 'DELETE' });
    state.selectedWordIds.delete(targetId);
    closeWordDrawer({ force: true });
    if (isOriginallyActive) {
      showToast(`단어 '${targetId}'를 비활성화했습니다.`, false, {
        actionLabel: '되돌리기',
        onAction: async () => {
          try {
            await api(`/api/words/${encodeURIComponent(targetId)}`, {
              method: 'PUT',
              body: JSON.stringify({ is_active: 1 }),
            });
            showToast(`단어 '${targetId}'를 다시 활성화했습니다.`);
            await loadWords();
            await loadMeta();
            if (state.activeTab === 'audit') await loadAudit();
          } catch (undoErr) {
            showToast(`되돌리기 실패: ${undoErr.message}`, true);
          }
        },
      });
    } else {
      showToast('단어를 완전히 삭제했습니다.');
    }
    await loadWords();
    await loadMeta();
    if (state.activeTab === 'audit') await loadAudit();
  } catch (err) {
    showToast(err.message, true);
  } finally {
    state.isSavingWord = false;
    delBtn.disabled = false;
    delBtn.textContent = prevText;
    syncWordSaveButtonState();
    updateDrawerNav();
  }
});

document.getElementById('btnAddExampleAndNext')?.addEventListener('click', () => {
  state.keepMovingNextAfterExample = true;
  document.getElementById('newExampleForm').requestSubmit();
});

document.getElementById('newExampleForm').addEventListener('submit', async e => {
  e.preventDefault();
  const shouldMoveNext = state.keepMovingNextAfterExample;
  state.keepMovingNextAfterExample = false;
  if (!state.editingWordId || state.isSavingExample) return;
  const jaInput = document.getElementById('fNewExJa');
  const koInput = document.getElementById('fNewExKo');
  const sentence_ruby = normalizeSingleLineRuby(jaInput.value);
  const translation = koInput.value.trim();
  const rubyErr = getRubyValidationError(sentence_ruby);
  if (rubyErr) {
    updateNewExampleValidation();
    jaInput.focus();
    return;
  }
  if (!translation) {
    updateNewExampleValidation();
    koInput.focus();
    return;
  }
  let wordPayload = null;
  if (shouldMoveNext && isWordFormDirty()) {
    wordPayload = collectCurrentWordPayload();
    if (!wordPayload || !wordPayload.expression || !wordPayload.reading || !wordPayload.meaning) {
      if (wordPayload) showToast('상단 단어의 표기, 읽기, 뜻을 모두 입력하세요.', true);
      return;
    }
  }
  if (!(await confirmDiscardExampleEdit())) return;
  if (!state.editingWordId || state.isSavingExample) return;
  if (state.editingExampleId !== null) {
    state.editingExampleId = null;
    updateDirtyBadge();
  }
  const btn = document.getElementById('btnAddExample');
  const nextBtn = document.getElementById('btnAddExampleAndNext');
  state.isSavingExample = true;
  btn.disabled = true;
  if (nextBtn) nextBtn.disabled = true;
  try {
    await api(`/api/words/${encodeURIComponent(state.editingWordId)}/examples`, {
      method: 'POST',
      body: JSON.stringify({ sentence_ruby, translation }),
    });
    jaInput.value = '';
    koInput.value = '';
    updateNewExampleValidation();
    updateDirtyBadge();

    let wordSaved = false;
    if (wordPayload) {
      try {
        await api(`/api/words/${encodeURIComponent(state.editingWordId)}`, {
          method: 'PUT',
          body: JSON.stringify(wordPayload),
        });
        state.wordFormSnapshot = captureWordFormSnapshot();
        updateDirtyBadge();
        wordSaved = true;
      } catch (wordErr) {
        showToast(`예문은 추가되었으나 단어 본문 저장 실패: ${wordErr.message}`, true);
        await refreshExamplesOnly();
        await loadWords();
        await loadMeta();
        if (state.activeTab === 'audit') await loadAudit();
        return;
      }
    }

    const toastMsg = wordSaved
      ? '단어와 새 예문을 함께 저장했습니다.'
      : (!shouldMoveNext && isWordFormDirty()
        ? '예문을 추가했습니다. 상단 단어 본문 변경사항도 저장하세요.'
        : '예문을 추가했습니다.');
    showToast(toastMsg);
    await refreshExamplesOnly();
    await loadWords();
    await loadMeta();
    if (state.activeTab === 'audit') await loadAudit();
    if (shouldMoveNext) {
      await moveDrawerWord(1, { skipDirtyCheck: true });
    }
  } catch (err) {
    showToast(err.message, true);
    updateNewExampleValidation();
  } finally {
    state.isSavingExample = false;
    updateDrawerNav();
  }
});

document.getElementById('btnNewHanja').addEventListener('click', () => openHanjaModal({ isNew: true }));
document.getElementById('btnCloseHanjaModal').addEventListener('click', closeHanjaModal);
document.getElementById('hanjaModalBackdrop').addEventListener('click', e => {
  if (e.target.id === 'hanjaModalBackdrop') closeHanjaModal();
});

let keepMovingNextHanja = false;
document.getElementById('btnSaveAndNextHanja').addEventListener('click', async () => {
  if (state.editingHanjaChar && !isHanjaModalDirty()) {
    await moveHanjaModal(1, { skipDirtyCheck: true });
    return;
  }
  const form = document.getElementById('hanjaForm');
  if (!form.reportValidity()) return;
  keepMovingNextHanja = true;
  form.requestSubmit();
});

document.getElementById('hanjaForm').addEventListener('submit', async e => {
  e.preventDefault();
  const shouldMoveNext = keepMovingNextHanja;
  keepMovingNextHanja = false;
  if (state.isSavingHanja) return;
  if (state.editingHanjaChar && !isHanjaModalDirty()) {
    if (shouldMoveNext) await moveHanjaModal(1, { skipDirtyCheck: true });
    else showToast('변경된 내용이 없습니다.');
    return;
  }
  const submitBtn = e.currentTarget.querySelector('button[type="submit"]');
  const nextBtn = document.getElementById('btnSaveAndNextHanja');
  const delBtn = document.getElementById('btnDeleteHanja');
  const payload = {
    character: document.getElementById('hChar').value.trim(),
    jlpt_level: document.getElementById('hJlpt').value,
    korean_meaning: document.getElementById('hKorean').value.trim(),
    on_reading: document.getElementById('hOn').value.trim(),
    kun_reading: document.getElementById('hKun').value.trim(),
    stroke_count: Number(document.getElementById('hStroke').value || 0),
  };
  state.isSavingHanja = true;
  submitBtn.disabled = true;
  if (nextBtn) nextBtn.disabled = true;
  delBtn.disabled = true;
  try {
    const wasNew = !state.editingHanjaChar;
    let unchanged = false;
    if (!wasNew) {
      const updRes = await api(`/api/hanja/${encodeURIComponent(state.editingHanjaChar)}`, { method: 'PUT', body: JSON.stringify(payload) });
      unchanged = Boolean(updRes.unchanged);
      showToast(unchanged ? '변경된 내용이 없습니다.' : '한자를 수정했습니다.');
    } else {
      await api('/api/hanja', { method: 'POST', body: JSON.stringify(payload) });
      showToast('한자를 등록했습니다.');
      state.editingHanjaChar = payload.character;
      document.getElementById('hanjaModalTitle').textContent = `한자 수정 · ${payload.character}`;
      document.getElementById('hChar').disabled = true;
      document.getElementById('btnDeleteHanja').classList.remove('hidden');
      document.getElementById('hanjaDupWarningBanner').classList.add('hidden');
    }
    state.hanjaFormSnapshot = captureHanjaFormSnapshot();
    updateHanjaDirtyBadge();

    if (!unchanged) {
      await loadMeta();
      if (state.activeTab === 'hanja') await loadHanja();
      if (state.activeTab === 'audit') await loadAudit();
      if (!document.getElementById('wordDrawer').classList.contains('hidden')) {
        const expr = document.getElementById('fExpression').value;
        const res = await api(`/api/hanja/lookup?text=${encodeURIComponent(expr)}`);
        renderHanjaPreview(res.items);
      }
    }

    if (shouldMoveNext) {
      await moveHanjaModal(1, { skipDirtyCheck: true });
    } else {
      updateHanjaModalNav();
    }
  } catch (err) {
    if (!state.editingHanjaChar && err.message.includes('이미 등록된 한자')) {
      checkDuplicateHanja();
    }
    showToast(err.message, true);
  } finally {
    state.isSavingHanja = false;
    delBtn.disabled = false;
    syncHanjaSaveButtonState();
    updateHanjaModalNav();
  }
});

document.getElementById('btnDeleteHanja').addEventListener('click', async e => {
  const delBtn = e.currentTarget;
  if (!state.editingHanjaChar || state.isSavingHanja) return;
  const ok = await openConfirmModal({
    title: '한자 삭제',
    message: `한자 '${state.editingHanjaChar}'를 삭제할까요?`,
    warningNote: state.hanjaUsageCount > 0
      ? `이 한자는 현재 활성 단어 ${state.hanjaUsageCount.toLocaleString()}개에서 사용 중입니다.\n삭제 시 해당 단어들이 '미등록 한자'로 표시됩니다.`
      : '',
    confirmLabel: '삭제',
    danger: true,
  });
  if (!ok || state.isSavingHanja) return;
  const delChar = state.editingHanjaChar;
  const undoSnapshot = {
    character: delChar,
    jlpt_level: document.getElementById('hJlpt').value,
    korean_meaning: document.getElementById('hKorean').value.trim(),
    on_reading: document.getElementById('hOn').value.trim(),
    kun_reading: document.getElementById('hKun').value.trim(),
    stroke_count: Number(document.getElementById('hStroke').value || 0),
  };
  const saveBtn = document.getElementById('btnSaveHanja');
  const saveNextBtn = document.getElementById('btnSaveAndNextHanja');
  state.isSavingHanja = true;
  try {
    delBtn.disabled = true;
    if (saveBtn) saveBtn.disabled = true;
    if (saveNextBtn) saveNextBtn.disabled = true;
    delBtn.textContent = '삭제 중...';
    await api(`/api/hanja/${encodeURIComponent(delChar)}`, { method: 'DELETE' });
    showToast(`한자 '${delChar}'를 삭제했습니다.`, false, {
      actionLabel: '되돌리기',
      onAction: async () => {
        try {
          await api('/api/hanja', {
            method: 'POST',
            body: JSON.stringify(undoSnapshot),
          });
          showToast(`한자 '${delChar}'를 복원했습니다.`);
          await loadMeta();
          if (state.activeTab === 'hanja') await loadHanja();
          if (state.activeTab === 'audit') await loadAudit();
          if (!document.getElementById('wordDrawer').classList.contains('hidden')) {
            const expr = document.getElementById('fExpression').value;
            const res = await api(`/api/hanja/lookup?text=${encodeURIComponent(expr)}`);
            renderHanjaPreview(res.items);
          }
        } catch (undoErr) {
          showToast(`되돌리기 실패: ${undoErr.message}`, true);
        }
      },
    });
    closeHanjaModal({ force: true });
    if (state.activeTab === 'hanja') await loadHanja();
    await loadMeta();
    if (state.activeTab === 'audit') await loadAudit();
    if (!document.getElementById('wordDrawer').classList.contains('hidden')) {
      const expr = document.getElementById('fExpression').value;
      const res = await api(`/api/hanja/lookup?text=${encodeURIComponent(expr)}`);
      renderHanjaPreview(res.items);
    }
  } catch (err) {
    showToast(`한자 삭제 실패: ${err.message}`, true);
  } finally {
    state.isSavingHanja = false;
    delBtn.disabled = false;
    delBtn.textContent = '삭제';
    syncHanjaSaveButtonState();
    updateHanjaModalNav();
  }
});

document.getElementById('btnRefreshAudit').addEventListener('click', loadAudit);

async function triggerBuild(bumpVersion) {
  if (isDeployBusy()) return;
  const auditSum = state.lastMeta?.auditSummary;
  if (auditSum?.errorCount > 0) {
    showToast(`검수 오류 ${auditSum.errorCount}건을 먼저 해결하세요.`, true);
    return;
  }
  const currentVersion = Number(state.lastMeta?.masterMeta?.version || 1);
  const aMeta = state.lastMeta?.androidAssetsMeta;
  const activeExCount = state.lastMeta?.counts?.activeExamples ?? state.lastMeta?.counts?.examples ?? 0;
  const fmtSigned = n => (n >= 0 ? `+${n.toLocaleString()}` : n.toLocaleString());
  const deltaSummary = aMeta
    ? `\n예상 증감(Δ): 단어 ${fmtSigned((state.lastMeta?.counts?.activeWords || 0) - aMeta.wordCount)} · 예문 ${fmtSigned(activeExCount - (aMeta.exampleCount ?? 0))} · 한자 ${fmtSigned((state.lastMeta?.counts?.hanja || 0) - (aMeta.hanjaCount ?? 0))}`
    : '';
  const cautionLines = [];
  if (auditSum?.warningCount > 0) cautionLines.push(`- 잔여 경고: ${auditSum.warningCount}건`);
  if (auditSum?.missingKanjiCount > 0) cautionLines.push(`- 미등록 한자: ${auditSum.missingKanjiCount}자`);
  const cautionNote = cautionLines.length > 0 ? `[확인 필요]\n${cautionLines.join('\n')}` : '';

  if (bumpVersion) {
    const ok = await openConfirmModal({
      title: `DB 버전 업 빌드 (v${currentVersion} → v${currentVersion + 1})`,
      message: `마스터 DB 버전을 v${currentVersion} → v${currentVersion + 1}로 올리고 Android 시드 DB를 다시 빌드할까요?\n(app/src/main/assets/master_vocab.db가 덮어씌워집니다.)${deltaSummary}`,
      warningNote: cautionNote,
      confirmLabel: '버전 올리고 빌드',
    });
    if (!ok) return;
  } else {
    const ok = await openConfirmModal({
      title: `DB 재빌드 (v${currentVersion} 유지)`,
      message: `현재 버전(v${currentVersion})을 유지한 채 Android 시드 DB(app/src/main/assets/master_vocab.db)를 덮어쓸까요?${deltaSummary}`,
      warningNote: cautionNote,
      confirmLabel: '현재 버전 빌드',
    });
    if (!ok) return;
  }

  const keepBtn = document.getElementById('btnBuildKeepVersion');
  const bumpBtn = document.getElementById('btnBuildBumpVersion');
  const logEl = document.getElementById('buildOutputLog');
  state.isBuilding = true;
  syncDeployBusyState();
  const activeBtn = bumpVersion ? bumpBtn : keepBtn;
  const prevLabel = activeBtn.textContent;
  activeBtn.textContent = '빌드 중...';

  const prevAssetsMeta = state.lastMeta?.androidAssetsMeta || null;
  try {
    const res = await api('/api/build-android-assets', { method: 'POST', body: JSON.stringify({ bumpVersion }) });
    const nextMeta = res.meta;
    let diffBanner = '';
    if (prevAssetsMeta) {
      const fmtDelta = (n, unit = '') => (n >= 0 ? `+${n.toLocaleString()}${unit}` : `${n.toLocaleString()}${unit}`);
      const dWord = (nextMeta.wordCount || 0) - (prevAssetsMeta.wordCount || 0);
      const dEx = (nextMeta.exampleCount || 0) - (prevAssetsMeta.exampleCount || 0);
      const dHanja = (nextMeta.hanjaCount || 0) - (prevAssetsMeta.hanjaCount || 0);
      const dKb = ((nextMeta.sizeBytes || 0) - (prevAssetsMeta.sizeBytes || 0)) / 1024;
      diffBanner = `직전 시드 DB 대비: 단어 ${fmtDelta(dWord)} · 예문 ${fmtDelta(dEx)} · 한자 ${fmtDelta(dHanja)} · 용량 ${fmtDelta(Number(dKb.toFixed(1)), ' KB')}`;
    } else {
      diffBanner = `신규 시드 DB 생성: 단어 ${nextMeta.wordCount.toLocaleString()} · 예문 ${nextMeta.exampleCount.toLocaleString()} · 한자 ${nextMeta.hanjaCount.toLocaleString()}`;
    }
    logEl.textContent = `[빌드 완료] v${nextMeta.version} | ${diffBanner}\n\n${JSON.stringify(nextMeta, null, 2)}`;
    logEl.dataset.buildOk = '1';
    logEl.classList.remove('hidden');
    document.getElementById('buildLogStaleBanner')?.classList.add('hidden');
    showToast(`Android 시드 DB 빌드 완료 (v${nextMeta.version})`);
    await loadMeta();
  } catch (err) {
    logEl.dataset.buildOk = '0';
    document.getElementById('buildLogStaleBanner')?.classList.add('hidden');
    logEl.innerHTML = `[빌드 실패]\n${linkifyMasterIds(formatAuditMessage(err.message))}`;
    logEl.querySelectorAll('[data-open-word]').forEach(btn => {
      btn.addEventListener('click', () => openWordDrawer(btn.dataset.openWord));
    });
    logEl.classList.remove('hidden');
    showToast(formatAuditMessage(err.message), true);
  } finally {
    state.isBuilding = false;
    activeBtn.textContent = prevLabel;
    syncDeployBusyState();
  }
}

document.getElementById('btnBuildKeepVersion').addEventListener('click', () => triggerBuild(false));
document.getElementById('btnBuildBumpVersion').addEventListener('click', () => triggerBuild(true));

function getBackupTagInfo(filename) {
  if (filename.endsWith('_manual.db')) return { label: '수동 백업', cls: 'tag-manual' };
  if (filename.endsWith('_before_restore.db')) return { label: '복원 직전', cls: 'tag-restore' };
  if (filename.endsWith('_import_hanja.db')) return { label: '한자 가져오기 전', cls: 'tag-import' };
  if (filename.endsWith('_import.db')) return { label: '가져오기 전', cls: 'tag-import' };
  return { label: '백업', cls: '' };
}

async function loadBackups() {
  const reqSeq = ++state.seq.backups;
  const box = document.getElementById('backupListBox');
  if (!box) return;
  try {
    const res = await api('/api/backups');
    if (reqSeq !== state.seq.backups) return;
    const items = Array.isArray(res.items) ? res.items : [];
    if (items.length === 0) {
      box.innerHTML = '<div class="muted" style="font-size:12px">아직 생성된 자동/수동 백업이 없습니다.</div>';
      return;
    }
    const curCounts = state.lastMeta?.counts || null;
    const curActiveEx = curCounts ? (curCounts.activeExamples ?? curCounts.examples ?? 0) : 0;
    const fmtDeltaTag = (label, diff) => {
      if (!diff) return '';
      const cls = diff < 0 ? 'is-neg' : '';
      return `<span class="backup-delta ${cls}">${label} ${diff > 0 ? `+${diff}` : diff}</span>`;
    };
    box.innerHTML = items.map(b => {
      const tag = getBackupTagInfo(b.filename);
      const s = b.summary;
      const summaryHtml = s ? `
        <div class="backup-summary-row">
          <span>v${s.version} · 단어 ${s.activeWords.toLocaleString()} · 예문 ${s.activeExamples.toLocaleString()} · 한자 ${s.hanja.toLocaleString()}</span>
          ${curCounts ? fmtDeltaTag('단어', s.activeWords - curCounts.activeWords) : ''}
          ${curCounts ? fmtDeltaTag('예문', s.activeExamples - curActiveEx) : ''}
          ${curCounts ? fmtDeltaTag('한자', s.hanja - curCounts.hanja) : ''}
        </div>
      ` : '';
      return `
      <div class="backup-item">
        <div class="backup-item-info" title="${escapeHtml(b.filename)}">
          <span class="backup-tag ${tag.cls}">${tag.label}</span><code>${escapeHtml(b.filename)}</code>
          <div class="backup-item-meta">${new Date(b.createdAt).toLocaleString()} · ${(b.sizeBytes / 1024 / 1024).toFixed(2)} MB</div>
          ${summaryHtml}
        </div>
        <div class="backup-item-actions">
          <a class="btn btn-secondary btn-sm" href="/api/backups/${encodeURIComponent(b.filename)}" download title="백업 파일 다운로드">저장</a>
          <button type="button" class="btn btn-secondary btn-sm" data-restore-backup="${escapeHtml(b.filename)}">복원</button>
        </div>
      </div>
    `;
    }).join('');
    box.querySelectorAll('[data-restore-backup]').forEach(btn => {
      btn.disabled = isDeployBusy();
      btn.addEventListener('click', async () => {
        if (isDeployBusy()) return;
        const filename = btn.dataset.restoreBackup;
        const target = items.find(i => i.filename === filename);
        const s = target?.summary;
        const compareText = (s && curCounts)
          ? `\n\n현재 DB → 복원 시점\n- 버전: v${state.lastMeta?.masterMeta?.version || 1} → v${s.version}\n- 활성 단어: ${curCounts.activeWords.toLocaleString()} → ${s.activeWords.toLocaleString()}\n- 활성 예문: ${curActiveEx.toLocaleString()} → ${s.activeExamples.toLocaleString()}\n- 한자 사전: ${curCounts.hanja.toLocaleString()} → ${s.hanja.toLocaleString()}`
          : '';
        const ok = await openConfirmModal({
          title: '백업 시점 복원',
          message: `정말 DB를 '${filename}' 시점으로 복원할까요?${compareText}`,
          warningNote: '현재 DB 상태도 복원 직전에 안전 백업으로 자동 저장됩니다.',
          confirmLabel: '이 시점으로 복원',
          danger: true,
        });
        if (!ok || isDeployBusy()) return;
        state.isRestoringBackup = true;
        btn.textContent = '복원 중...';
        syncDeployBusyState();
        try {
          const restoreRes = await api('/api/backups/restore', {
            method: 'POST',
            body: JSON.stringify({ filename }),
          });
          showToast(`DB를 복원했습니다 (${restoreRes.restoredFrom}).`);
          invalidateImportPreview('DB가 백업 시점으로 복원되었습니다. 다시 미리보기 후 실행하세요.');
          state.selectedWordIds.clear();
          state.bulkFailedItems = [];
          await loadMeta();
          await loadWords();
          await loadBackups();
          if (state.activeTab === 'audit') await loadAudit();
        } catch (err) {
          showToast(`복원 실패: ${err.message}`, true);
          btn.textContent = '복원';
        } finally {
          state.isRestoringBackup = false;
          syncDeployBusyState();
        }
      });
    });
  } catch (err) {
    if (reqSeq !== state.seq.backups) return;
    box.innerHTML = `<div class="muted" style="font-size:12px">백업 목록 조회 실패: ${escapeHtml(err.message)}</div>`;
  }
}

function invalidateImportPreview(reason = '') {
  state.seq.importPreview++;
  const previewBtn = document.getElementById('btnPreviewImportJson');
  const pasteBtn = document.getElementById('btnPreviewPasteJson');
  if (previewBtn) previewBtn.disabled = false;
  if (pasteBtn) pasteBtn.disabled = false;
  const hadPreview = Boolean(state.pendingImportData || state.pendingImportReport);
  state.pendingImportData = null;
  state.pendingImportReport = null;
  const confirmBtn = document.getElementById('btnConfirmImportJson');
  if (confirmBtn) confirmBtn.classList.add('hidden');
  const box = document.getElementById('importPreviewBox');
  if (!box) return;
  if (hadPreview && reason) {
    box.className = 'import-report has-warn';
    box.innerHTML = `<div class="import-stale-banner">${escapeHtml(reason)}</div>`;
    box.classList.remove('hidden');
  } else if (!reason) {
    box.classList.add('hidden');
  }
}

async function runImportPreviewFromRawText(text, sourceLabel = '') {
  if (isDeployBusy()) return;
  const reqSeq = ++state.seq.importPreview;
  const previewBtn = document.getElementById('btnPreviewImportJson');
  const pasteBtn = document.getElementById('btnPreviewPasteJson');
  previewBtn.disabled = true;
  if (pasteBtn) pasteBtn.disabled = true;
  try {
    const parsed = JSON.parse(text);
    const items = Array.isArray(parsed) ? parsed : parsed.items;
    const isHanjaTarget = state.importTarget === 'hanja';
    const endpoint = isHanjaTarget ? '/api/import/hanja/json' : '/api/import/json';
    const skipDuplicatePairs = !isHanjaTarget && Boolean(document.getElementById('importSkipDuplicatePairs')?.checked);
    const res = await api(endpoint, {
      method: 'POST',
      body: JSON.stringify({ items, dryRun: true, ...(isHanjaTarget ? {} : { skipDuplicatePairs }) }),
    });
    if (reqSeq !== state.seq.importPreview) return;
    state.pendingImportData = items;
    state.pendingImportReport = res;
    if (sourceLabel) state.importSourceLabel = sourceLabel;
    renderImportReport(res, '사전 미리보기 결과 (아직 DB에 반영되지 않음)');
    const validTotal = (res.inserted || 0) + (res.updated || 0);
    const confirmBtn = document.getElementById('btnConfirmImportJson');
    confirmBtn.classList.toggle('hidden', validTotal === 0);
    confirmBtn.disabled = isDeployBusy() || validTotal === 0;
  } catch (err) {
    if (reqSeq !== state.seq.importPreview) return;
    state.pendingImportData = null;
    state.pendingImportReport = null;
    document.getElementById('btnConfirmImportJson').classList.add('hidden');
    const box = document.getElementById('importPreviewBox');
    if (box) {
      box.className = 'import-report has-warn';
      box.innerHTML = `<div class="import-stale-banner">미리보기 실패${sourceLabel ? ` (${escapeHtml(sourceLabel)})` : ''}: ${escapeHtml(err.message)}</div>`;
      box.classList.remove('hidden');
    }
    showToast(`미리보기 실패: ${err.message}`, true);
  } finally {
    if (reqSeq === state.seq.importPreview) {
      previewBtn.disabled = isDeployBusy();
      if (pasteBtn) pasteBtn.disabled = isDeployBusy();
    }
  }
}

async function runImportPreview() {
  const input = document.getElementById('importJsonFile');
  const pasteText = document.getElementById('importJsonText')?.value?.trim() || '';
  if (state.importLastSource === 'paste' && pasteText) {
    return runImportPreviewFromRawText(pasteText, '직접 붙여넣기');
  }
  if (input.files.length) {
    const file = input.files[0];
    const text = await file.text();
    return runImportPreviewFromRawText(text, `파일: ${file.name}`);
  }
  if (pasteText) {
    return runImportPreviewFromRawText(pasteText, '직접 붙여넣기');
  }
  return showToast('먼저 JSON 파일을 선택하거나 텍스트를 붙여넣으세요.', true);
}

document.getElementById('btnCreateManualBackup')?.addEventListener('click', async e => {
  if (isDeployBusy()) return;
  const btn = e.currentTarget;
  btn.disabled = true;
  const prev = btn.textContent;
  btn.textContent = '백업 중...';
  try {
    const res = await api('/api/backups', { method: 'POST' });
    showToast(`수동 백업을 생성했습니다: ${res.filename}`);
    await loadBackups();
  } catch (err) {
    showToast(`백업 생성 실패: ${err.message}`, true);
  } finally {
    btn.disabled = isDeployBusy();
    btn.textContent = prev;
  }
});

document.getElementById('btnRefreshBackups')?.addEventListener('click', loadBackups);

document.getElementById('importTargetSelect')?.addEventListener('change', e => {
  state.importTarget = e.target.value === 'hanja' ? 'hanja' : 'words';
  const skipWrap = document.getElementById('importSkipDuplicateWrap');
  if (skipWrap) skipWrap.classList.toggle('hidden', state.importTarget === 'hanja');
  const pasteEl = document.getElementById('importJsonText');
  if (pasteEl) {
    pasteEl.placeholder = state.importTarget === 'hanja'
      ? '[{"character":"会","korean_meaning":"모일 회","on_reading":"カイ·エ","kun_reading":"あ.う","stroke_count":6,"jlpt_level":"N4"}]'
      : '[{"expression":"会う","reading":"あう","meaning":"만나다","jlpt_level":"N5","pos_codes":"VERB"}]';
  }
  invalidateImportPreview('가져오기 대상이 변경되었습니다. 다시 미리보기 후 실행하세요.');
});

document.getElementById('importSkipDuplicatePairs')?.addEventListener('change', () => {
  if (isDeployBusy()) return;
  const hasFile = Boolean(document.getElementById('importJsonFile')?.files?.length);
  const hasPaste = Boolean(document.getElementById('importJsonText')?.value?.trim());
  if (hasFile || hasPaste) {
    runImportPreview();
  }
});

document.getElementById('importJsonFile').addEventListener('change', e => {
  state.importLastSource = 'file';
  invalidateImportPreview('');
  if (e.target.files?.length) {
    runImportPreview();
  }
});

document.getElementById('importJsonText')?.addEventListener('input', () => {
  state.importLastSource = 'paste';
  const fileInput = document.getElementById('importJsonFile');
  if (fileInput && fileInput.value) fileInput.value = '';
  invalidateImportPreview('입력 내용이 변경되었습니다. 다시 미리보기 후 실행하세요.');
});

document.getElementById('btnPreviewPasteJson')?.addEventListener('click', () => {
  const text = document.getElementById('importJsonText')?.value?.trim() || '';
  if (!text) return showToast('붙여넣을 JSON 텍스트를 입력하세요.', true);
  state.importLastSource = 'paste';
  document.getElementById('importJsonFile').value = '';
  runImportPreviewFromRawText(text, '직접 붙여넣기');
});

document.getElementById('btnPreviewImportJson').addEventListener('click', runImportPreview);

document.getElementById('btnConfirmImportJson').addEventListener('click', async () => {
  if (!state.pendingImportData || isDeployBusy()) return;
  const rep = state.pendingImportReport || {};
  const isHanja = state.importTarget === 'hanja' || rep.target === 'hanja';
  const ins = rep.inserted || 0;
  const upd = rep.updated || 0;
  const unch = rep.unchanged || 0;
  const skipW = (rep.skippedWords || []).length;
  const validTotal = ins + upd;
  if (validTotal === 0) return showToast('반영할 신규/변경 항목이 없습니다.', true);
  const targetLabel = isHanja ? '한자 사전' : '단어';
  const ok = await openConfirmModal({
    title: `[${targetLabel}] JSON 일괄 가져오기 실행`,
    message: `미리보기 결과대로 DB에 반영할까요?\n\n신규 등록: ${ins}건 · 실제 변경: ${upd}건\n(변경 없음 ${unch}건, 스킵 ${skipW}건 제외)`,
    warningNote: '적용 직전 자동 백업 스냅샷이 생성됩니다.',
    confirmLabel: '가져오기 실행',
  });
  if (!ok || isDeployBusy()) return;
  const confirmBtn = document.getElementById('btnConfirmImportJson');
  state.isImporting = true;
  syncDeployBusyState();
  try {
    const endpoint = isHanja ? '/api/import/hanja/json' : '/api/import/json';
    const skipDuplicatePairs = !isHanja && Boolean(document.getElementById('importSkipDuplicatePairs')?.checked);
    const importedSnapshot = state.pendingImportData;
    const res = await api(endpoint, {
      method: 'POST',
      body: JSON.stringify({ items: importedSnapshot, dryRun: false, ...(isHanja ? {} : { skipDuplicatePairs }) }),
    });
    state.pendingImportData = null;
    state.pendingImportReport = null;
    state.importSourceLabel = '';
    state.importLastSource = '';
    document.getElementById('importJsonFile').value = '';
    const pasteEl = document.getElementById('importJsonText');
    if (pasteEl) pasteEl.value = '';
    confirmBtn.classList.add('hidden');
    const modeLabel = res.backupFile
      ? `가져오기 완료 (백업 저장됨: ${res.backupFile})`
      : '가져오기 완료';
    renderImportReport(res, modeLabel, importedSnapshot);
    showToast(`[${targetLabel}] 가져오기 완료: 신규 ${res.inserted}건, 변경 ${res.updated}건 (변경 없음 ${res.unchanged || 0}건)`);
    await loadMeta();
    if (isHanja) await loadHanja();
    else await loadWords();
    await loadBackups();
  } catch (err) {
    showToast(`가져오기 실패: ${err.message}`, true);
  } finally {
    state.isImporting = false;
    syncDeployBusyState();
  }
});

// --- Outside click close for bulkPosPicker ---
document.addEventListener('click', e => {
  const picker = document.getElementById('bulkPosPicker');
  if (picker && picker.open && !picker.contains(e.target)) {
    picker.open = false;
  }
});

// --- Keyboard Shortcuts ---
document.addEventListener('keydown', e => {
  const tag = (e.target.tagName || '').toLowerCase();
  const isTyping = tag === 'input' || tag === 'textarea' || tag === 'select';
  const drawerOpen = !document.getElementById('wordDrawer').classList.contains('hidden');
  const hanjaModalOpen = !document.getElementById('hanjaModalBackdrop').classList.contains('hidden');

  const confirmModalOpen = !document.getElementById('confirmModalBackdrop')?.classList.contains('hidden');

  if (e.key === 'Escape') {
    if (confirmModalOpen) {
      e.preventDefault();
      document.getElementById('btnConfirmModalCancel')?.click();
      return;
    }
    const bulkPosPicker = document.getElementById('bulkPosPicker');
    if (bulkPosPicker && bulkPosPicker.open) {
      bulkPosPicker.open = false;
      return;
    }
    if (hanjaModalOpen) { closeHanjaModal(); return; }
    if (drawerOpen) {
      if (state.editingExampleId !== null) {
        confirmDiscardExampleEdit().then(ok => {
          if (!ok) return;
          state.editingExampleId = null;
          updateDirtyBadge();
          renderExamples(state.editingWordExamples);
        });
        return;
      }
      closeWordDrawer();
      return;
    }
  }

  if (confirmModalOpen) return;

  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 's') {
    if (hanjaModalOpen) {
      e.preventDefault();
      if (e.shiftKey) {
        const nextBtn = document.getElementById('btnSaveAndNextHanja');
        if (nextBtn && !nextBtn.classList.contains('hidden') && !nextBtn.disabled) {
          nextBtn.click();
          return;
        }
      }
      document.getElementById('hanjaForm').requestSubmit();
      return;
    }
    if (drawerOpen) {
      e.preventDefault();
      const exEditForm = e.target.closest?.('.example-edit-form');
      if (exEditForm) {
        if (state.isSavingExample) return;
        if (e.shiftKey && canMoveNextDrawerWord()) {
          state.keepMovingNextAfterExample = true;
        }
        exEditForm.requestSubmit();
        return;
      }
      const newExForm = e.target.closest?.('#newExampleForm');
      if (newExForm) {
        if (state.isSavingExample) return;
        const jaEl = document.getElementById('fNewExJa');
        const koEl = document.getElementById('fNewExKo');
        if (!jaEl.value.trim()) {
          showToast('후리가나 예문을 입력하세요.', true);
          jaEl.focus();
          return;
        }
        if (!koEl.value.trim()) {
          showToast('예문 한국어 번역을 입력하세요.', true);
          koEl.focus();
          return;
        }
        if (e.shiftKey && canMoveNextDrawerWord()) {
          state.keepMovingNextAfterExample = true;
        }
        newExForm.requestSubmit();
        return;
      }
      if (e.shiftKey) {
        if (!state.editingWordId) {
          const saveAndNewBtn = document.getElementById('btnSaveAndNewWord');
          if (saveAndNewBtn && !saveAndNewBtn.classList.contains('hidden') && !saveAndNewBtn.disabled) {
            saveAndNewBtn.click();
            return;
          }
        } else {
          const nextBtn = document.getElementById('btnSaveAndNextWord');
          if (nextBtn && !nextBtn.classList.contains('hidden') && !nextBtn.disabled) {
            nextBtn.click();
            return;
          }
        }
      }
      document.getElementById('wordForm').requestSubmit();
      return;
    }
  }

  if (e.key === '?' && !isTyping && !drawerOpen && !hanjaModalOpen) {
    e.preventDefault();
    const details = document.getElementById('sidebarShortcuts');
    if (details) details.open = !details.open;
    return;
  }

  if (e.altKey && e.key.toLowerCase() === 'n' && !isTyping && !drawerOpen && !hanjaModalOpen) {
    if (state.activeTab === 'words') {
      e.preventDefault();
      openWordDrawer(null);
      return;
    }
    if (state.activeTab === 'hanja') {
      e.preventDefault();
      openHanjaModal({ isNew: true });
      return;
    }
  }

  if (e.key === '/' && !isTyping && !drawerOpen && !hanjaModalOpen) {
    if (state.activeTab === 'words') {
      e.preventDefault();
      document.getElementById('wordSearchInput').focus();
    } else if (state.activeTab === 'hanja') {
      e.preventDefault();
      document.getElementById('hanjaSearchInput').focus();
    }
  }

  if (e.altKey && hanjaModalOpen) {
    if (e.key === 'ArrowLeft') { e.preventDefault(); moveHanjaModal(-1); }
    if (e.key === 'ArrowRight') { e.preventDefault(); moveHanjaModal(1); }
    return;
  }

  if (e.altKey && drawerOpen && !hanjaModalOpen) {
    if (e.key === 'ArrowLeft') { e.preventDefault(); moveDrawerWord(-1); }
    if (e.key === 'ArrowRight') { e.preventDefault(); moveDrawerWord(1); }
  }
});

// --- Browser History (Back/Forward) ---
window.addEventListener('popstate', async () => {
  if (!document.getElementById('hanjaModalBackdrop').classList.contains('hidden')) {
    if (isHanjaModalDirty()) {
      const discard = await openConfirmModal({
        title: '미저장 변경사항',
        message: '저장하지 않은 한자 수정 내용이 있습니다.\n변경 내용을 버리고 이전 화면으로 이동할까요?',
        confirmLabel: '버리고 이동',
        danger: true,
      });
      if (!discard) return;
    }
    closeHanjaModal({ force: true });
  }
  if (!document.getElementById('wordDrawer').classList.contains('hidden')) {
    if (!(await confirmDiscardIfDirty())) return;
    closeWordDrawer({ force: true });
  }
  restoreUrlState();
  switchTab(state.activeTab, { pushHistory: false });
});

// --- Unload Guard ---
window.addEventListener('beforeunload', e => {
  if (isWordDrawerDirty() || isHanjaModalDirty()) {
    e.preventDefault();
    e.returnValue = '';
  }
});

// --- Sidebar Toggle ---
const SIDEBAR_STORAGE_KEY = 'kotoba_admin_sidebar_collapsed';
function applySidebarCollapsed(collapsed) {
  const shell = document.querySelector('.app-shell');
  const btn = document.getElementById('btnToggleSidebar');
  const isMobile = window.matchMedia('(max-width: 900px)').matches;
  if (isMobile) {
    shell.classList.toggle('sidebar-expanded-mobile', !collapsed);
    shell.classList.remove('sidebar-collapsed');
  } else {
    shell.classList.toggle('sidebar-collapsed', collapsed);
    shell.classList.remove('sidebar-expanded-mobile');
  }
  if (btn) btn.textContent = collapsed ? '▶' : '◀';
}

document.getElementById('btnToggleSidebar')?.addEventListener('click', () => {
  const shell = document.querySelector('.app-shell');
  const isMobile = window.matchMedia('(max-width: 900px)').matches;
  const currentlyCollapsed = isMobile
    ? !shell.classList.contains('sidebar-expanded-mobile')
    : shell.classList.contains('sidebar-collapsed');
  const next = !currentlyCollapsed;
  applySidebarCollapsed(next);
  try { localStorage.setItem(SIDEBAR_STORAGE_KEY, next ? '1' : '0'); } catch {}
});

// Init
(async () => {
  let savedCollapsed = false;
  try { savedCollapsed = localStorage.getItem(SIDEBAR_STORAGE_KEY) === '1'; } catch {}
  applySidebarCollapsed(savedCollapsed);
  const mobileMq = window.matchMedia('(max-width: 900px)');
  mobileMq.addEventListener?.('change', () => {
    let pref = false;
    try { pref = localStorage.getItem(SIDEBAR_STORAGE_KEY) === '1'; } catch {}
    applySidebarCollapsed(pref);
  });
  if ('speechSynthesis' in window) {
    window.speechSynthesis.addEventListener?.('voiceschanged', () => {
      applyTtsButtonState(document.getElementById('btnSpeakReading'));
    });
  }
  restoreUrlState();
  await loadMeta();
  switchTab(state.activeTab, { pushHistory: false });
})();
