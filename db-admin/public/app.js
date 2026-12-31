const state = {
  posCodes: [],
  posMap: {},
  wordsPage: 1,
  hanjaPage: 1,
  editingWordId: null,
  editingHanjaChar: null,
};

async function api(url, options = {}) {
  const res = await fetch(url, {
    headers: { 'Content-Type': 'application/json', ...(options.headers || {}) },
    ...options,
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(data.error || `HTTP ${res.status}`);
  return data;
}

function showToast(msg, isError = false) {
  const el = document.getElementById('toast');
  el.textContent = msg;
  el.className = `toast ${isError ? 'error' : ''}`;
  clearTimeout(showToast._t);
  showToast._t = setTimeout(() => el.classList.add('hidden'), 3000);
}

function escapeHtml(str) {
  return String(str ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

function renderRubyHtml(text) {
  if (!text) return '<span class="muted">후리가나 예문을 입력하면 여기에 미리보기가 표시됩니다.</span>';
  let depth = 0;
  for (const ch of text) {
    if (ch === '{') { if (depth > 0) return '<span class="badge badge-warn">중괄호 중첩 오류</span>'; depth = 1; }
    else if (ch === '}') { if (depth !== 1) return '<span class="badge badge-warn">닫는 중괄호 짝 오류</span>'; depth = 0; }
  }
  if (depth !== 0) return '<span class="badge badge-warn">열린 중괄호가 닫히지 않았습니다</span>';
  const safe = escapeHtml(text);
  return safe.replace(/\{([^|{}]+)\|([^|{}]+)\}/g, '<ruby>$1<rt>$2</rt></ruby>');
}

async function loadMeta() {
  const data = await api('/api/meta');
  state.posCodes = data.posCodes;
  state.posMap = Object.fromEntries(data.posCodes.map(p => [p.code, p.name_ko]));

  document.getElementById('statWords').textContent = `${data.counts.activeWords.toLocaleString()}개`;
  document.getElementById('statExamples').textContent = `${data.counts.examples.toLocaleString()}개`;
  document.getElementById('statHanja').textContent = `${data.counts.hanja.toLocaleString()}자`;
  document.getElementById('statVersion').textContent = `v${data.masterMeta.version || 1}`;

  // Populate POS filter once
  const posFilter = document.getElementById('wordPosFilter');
  if (posFilter.options.length <= 1) {
    for (const p of data.posCodes) {
      const opt = document.createElement('option');
      opt.value = p.code;
      opt.textContent = `${p.name_ko} (${p.code})`;
      posFilter.appendChild(opt);
    }
  }

  // Populate POS chips in drawer
  const chipBox = document.getElementById('fPosChips');
  if (!chipBox.children.length) {
    for (const p of data.posCodes) {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = 'pos-chip';
      btn.dataset.code = p.code;
      btn.textContent = p.name_ko;
      btn.addEventListener('click', () => btn.classList.toggle('selected'));
      chipBox.appendChild(btn);
    }
  }

  // Deploy tab meta box
  const aMeta = data.androidAssetsMeta;
  document.getElementById('deployMetaBox').innerHTML = `
    <div><strong>마스터 원본 DB 버전:</strong> v${escapeHtml(data.masterMeta.version || 1)} (활성 단어 ${data.counts.activeWords.toLocaleString()}개, 예문 ${data.counts.examples.toLocaleString()}개)</div>
    <div><strong>현재 Android 시드 DB:</strong> ${
      aMeta
        ? `v${aMeta.version} · 단어 ${aMeta.wordCount.toLocaleString()}개 · ${(aMeta.sizeBytes / 1024 / 1024).toFixed(2)} MB · 빌드 ${new Date(aMeta.builtAt).toLocaleString()}`
        : '<span class="badge badge-warn">아직 추출되지 않음</span>'
    }</div>
  `;
}

// --- Words Tab ---
async function loadWords() {
  const params = new URLSearchParams({
    q: document.getElementById('wordSearchInput').value.trim(),
    jlpt: document.getElementById('wordJlptFilter').value,
    pos: document.getElementById('wordPosFilter').value,
    active: document.getElementById('wordActiveFilter').value,
    sort: document.getElementById('wordSortSelect').value,
    noExample: document.getElementById('wordNoExampleCheck').checked ? '1' : '0',
    page: String(state.wordsPage),
    pageSize: '50',
  });

  const data = await api(`/api/words?${params}`);
  document.getElementById('wordCountLabel').textContent = `검색 결과 ${data.total.toLocaleString()}개 (${data.page} / ${data.totalPages} 페이지)`;

  const tbody = document.getElementById('wordsTableBody');
  tbody.innerHTML = data.items.map(w => {
    const posText = (w.pos_codes || '').split(',').map(c => state.posMap[c] || c).join(', ');
    return `
      <tr data-id="${escapeHtml(w.master_id)}">
        <td><code>${escapeHtml(w.master_id)}</code></td>
        <td><span class="badge badge-${escapeHtml(w.jlpt_level)}">${escapeHtml(w.jlpt_level)}</span></td>
        <td class="expr-cell">${escapeHtml(w.expression)}</td>
        <td>${escapeHtml(w.reading)}</td>
        <td>${escapeHtml(w.meaning)}</td>
        <td>${escapeHtml(posText)}</td>
        <td>${w.example_count > 0 ? `<span class="badge badge-ok">${w.example_count}</span>` : '<span class="badge badge-warn">0</span>'}</td>
        <td>${w.is_active ? '<span class="badge badge-ok">활성</span>' : '<span class="badge badge-off">비활성</span>'}</td>
      </tr>
    `;
  }).join('');

  tbody.querySelectorAll('tr').forEach(tr => {
    tr.addEventListener('click', () => openWordDrawer(tr.dataset.id));
  });

  renderPagination('wordPagination', data.page, data.totalPages, p => {
    state.wordsPage = p;
    loadWords();
  });
}

function renderPagination(elId, page, totalPages, onPage) {
  const box = document.getElementById(elId);
  box.innerHTML = `
    <button class="btn btn-secondary btn-sm" ${page <= 1 ? 'disabled' : ''} data-p="${page - 1}">이전</button>
    <span>${page} / ${totalPages}</span>
    <button class="btn btn-secondary btn-sm" ${page >= totalPages ? 'disabled' : ''} data-p="${page + 1}">다음</button>
  `;
  box.querySelectorAll('button').forEach(b => {
    b.addEventListener('click', () => onPage(Number(b.dataset.p)));
  });
}

// --- Word Drawer ---
async function openWordDrawer(masterId = null) {
  state.editingWordId = masterId;
  document.getElementById('wordDrawerBackdrop').classList.remove('hidden');
  document.getElementById('wordDrawer').classList.remove('hidden');

  const fMasterId = document.getElementById('fMasterId');
  const btnDelete = document.getElementById('btnDeleteWord');
  const examplesSection = document.getElementById('examplesSection');

  if (!masterId) {
    document.getElementById('drawerTitle').textContent = '새 단어 등록';
    fMasterId.value = '';
    fMasterId.disabled = false;
    document.getElementById('fJlpt').value = 'N5';
    document.getElementById('fExpression').value = '';
    document.getElementById('fReading').value = '';
    document.getElementById('fMeaning').value = '';
    document.getElementById('fPitchHint').value = '';
    document.getElementById('fIsActive').value = '1';
    selectPosChips(['NOUN']);
    btnDelete.classList.add('hidden');
    examplesSection.classList.add('hidden');
    document.getElementById('drawerHanjaPreview').innerHTML = '<span class="muted">단어 표기를 입력하면 포함된 한자가 자동 풀이됩니다.</span>';
    return;
  }

  document.getElementById('drawerTitle').textContent = `단어 편집 · ${masterId}`;
  const word = await api(`/api/words/${encodeURIComponent(masterId)}`);
  fMasterId.value = word.master_id;
  fMasterId.disabled = true;
  document.getElementById('fJlpt').value = word.jlpt_level;
  document.getElementById('fExpression').value = word.expression;
  document.getElementById('fReading').value = word.reading;
  document.getElementById('fMeaning').value = word.meaning;
  document.getElementById('fPitchHint').value = word.pitch_hint || '';
  document.getElementById('fIsActive').value = String(word.is_active);
  selectPosChips((word.pos_codes || '').split(',').map(s => s.trim()));
  btnDelete.classList.remove('hidden');
  btnDelete.textContent = word.is_active ? '비활성화' : '완전 삭제';
  examplesSection.classList.remove('hidden');

  renderHanjaPreview(word.hanja);
  renderExamples(word.examples);
  document.getElementById('fNewExJa').value = '';
  document.getElementById('fNewExKo').value = '';
  document.getElementById('newExRubyPreview').innerHTML = renderRubyHtml('');
}

function closeWordDrawer() {
  document.getElementById('wordDrawerBackdrop').classList.add('hidden');
  document.getElementById('wordDrawer').classList.add('hidden');
}

function selectPosChips(codes) {
  const set = new Set(codes);
  document.querySelectorAll('#fPosChips .pos-chip').forEach(btn => {
    btn.classList.toggle('selected', set.has(btn.dataset.code));
  });
}

function getSelectedPosCodes() {
  const list = [];
  document.querySelectorAll('#fPosChips .pos-chip.selected').forEach(btn => list.push(btn.dataset.code));
  return list.length ? list.join(',') : 'OTHER';
}

function renderHanjaPreview(items) {
  const box = document.getElementById('drawerHanjaPreview');
  if (!items || items.length === 0) {
    box.innerHTML = '<span class="muted">포함된 한자가 없습니다.</span>';
    return;
  }
  box.innerHTML = items.map(h => h.found ? `
    <div class="hanja-mini">
      <strong>${escapeHtml(h.character)}</strong> (${escapeHtml(h.korean_meaning)})<br/>
      <span class="muted">음: ${escapeHtml(h.on_reading || '-')} · 훈: ${escapeHtml(h.kun_reading || '-')}</span>
    </div>
  ` : `
    <div class="hanja-mini missing" data-add-hanja="${escapeHtml(h.character)}">
      <strong>${escapeHtml(h.character)}</strong> <span class="badge badge-warn">미등록 (클릭 등록)</span>
    </div>
  `).join('');

  box.querySelectorAll('[data-add-hanja]').forEach(el => {
    el.addEventListener('click', () => openHanjaModal({ character: el.dataset.addHanja, isNew: true }));
  });
}

function renderExamples(examples) {
  const box = document.getElementById('examplesList');
  if (!examples || examples.length === 0) {
    box.innerHTML = '<p class="muted" style="margin-bottom:10px">등록된 예문이 없습니다.</p>';
    return;
  }
  box.innerHTML = examples.map(ex => `
    <div class="example-item" data-ex-id="${escapeHtml(ex.example_id)}">
      <div class="ruby-render">${renderRubyHtml(ex.sentence_ruby)}</div>
      <div class="example-ko">${escapeHtml(ex.translation)}</div>
      <div class="example-actions">
        <button type="button" class="btn btn-secondary btn-sm btn-edit-ex">수정</button>
        <button type="button" class="btn btn-danger btn-sm btn-del-ex">삭제</button>
      </div>
    </div>
  `).join('');

  box.querySelectorAll('.example-item').forEach((el, idx) => {
    const ex = examples[idx];
    el.querySelector('.btn-del-ex').addEventListener('click', async () => {
      if (!confirm('이 예문을 삭제할까요?')) return;
      await api(`/api/examples/${encodeURIComponent(ex.example_id)}`, { method: 'DELETE' });
      showToast('예문을 삭제했습니다.');
      await openWordDrawer(state.editingWordId);
      await loadWords();
      await loadMeta();
    });
    el.querySelector('.btn-edit-ex').addEventListener('click', async () => {
      const nextJa = prompt('후리가나 예문 ({漢字|かんじ} 형식):', ex.sentence_ruby);
      if (nextJa === null) return;
      const nextKo = prompt('한국어 번역:', ex.translation);
      if (nextKo === null) return;
      try {
        await api(`/api/examples/${encodeURIComponent(ex.example_id)}`, {
          method: 'PUT',
          body: JSON.stringify({ sentence_ruby: nextJa, translation: nextKo }),
        });
        showToast('예문을 수정했습니다.');
        await openWordDrawer(state.editingWordId);
      } catch (e) {
        showToast(e.message, true);
      }
    });
  });
}

// --- Hanja Tab ---
async function loadHanja() {
  const params = new URLSearchParams({
    q: document.getElementById('hanjaSearchInput').value.trim(),
    jlpt: document.getElementById('hanjaJlptFilter').value,
    page: String(state.hanjaPage),
    pageSize: '60',
  });
  const data = await api(`/api/hanja?${params}`);
  document.getElementById('hanjaCountLabel').textContent = `총 ${data.total.toLocaleString()}자 (${data.page} / ${data.totalPages} 페이지)`;

  const grid = document.getElementById('hanjaGrid');
  grid.innerHTML = data.items.map(h => `
    <div class="hanja-card" data-char="${escapeHtml(h.character)}">
      <div class="hanja-card-top">
        <span class="hanja-char">${escapeHtml(h.character)}</span>
        <span class="badge badge-${escapeHtml(h.jlpt_level)}">${escapeHtml(h.jlpt_level)}</span>
      </div>
      <div class="hanja-ko">${escapeHtml(h.korean_meaning || '-')}</div>
      <div class="hanja-readings">음독: ${escapeHtml(h.on_reading || '-')}<br/>훈독: ${escapeHtml(h.kun_reading || '-')}</div>
    </div>
  `).join('');

  grid.querySelectorAll('.hanja-card').forEach((card, i) => {
    card.addEventListener('click', () => openHanjaModal({ ...data.items[i], isNew: false }));
  });

  renderPagination('hanjaPagination', data.page, data.totalPages, p => {
    state.hanjaPage = p;
    loadHanja();
  });
}

function openHanjaModal(item = null) {
  const isNew = !item || item.isNew;
  state.editingHanjaChar = isNew ? null : item.character;
  document.getElementById('hanjaModalTitle').textContent = isNew ? '새 한자 등록' : `한자 수정 · ${item.character}`;
  const hChar = document.getElementById('hChar');
  hChar.value = item?.character || '';
  hChar.disabled = !isNew;
  document.getElementById('hJlpt').value = item?.jlpt_level || 'NONE';
  document.getElementById('hKorean').value = item?.korean_meaning || '';
  document.getElementById('hOn').value = item?.on_reading || '';
  document.getElementById('hKun').value = item?.kun_reading || '';
  document.getElementById('btnDeleteHanja').classList.toggle('hidden', isNew);
  document.getElementById('hanjaModalBackdrop').classList.remove('hidden');
}

function closeHanjaModal() {
  document.getElementById('hanjaModalBackdrop').classList.add('hidden');
}

// --- Audit Tab ---
async function loadAudit() {
  const data = await api('/api/audit/summary');
  const maxJlpt = Math.max(1, ...data.jlptCounts.map(j => j.cnt));
  const jlptBars = data.jlptCounts.map(j => `
    <div class="bar-row">
      <span class="bar-label">${escapeHtml(j.jlpt_level)}</span>
      <div class="bar-track"><div class="bar-fill" style="width:${(j.cnt / maxJlpt * 100).toFixed(1)}%"></div></div>
      <span class="bar-val">${j.cnt}개</span>
    </div>
  `).join('');

  const posEntries = Object.entries(data.posStats || {}).sort((a, b) => b[1] - a[1]);
  const maxPos = Math.max(1, ...posEntries.map(x => x[1]));
  const posBars = posEntries.map(([code, cnt]) => `
    <div class="bar-row">
      <span class="bar-label" style="width:82px">${escapeHtml(state.posMap[code] || code)}</span>
      <div class="bar-track"><div class="bar-fill" style="width:${(cnt / maxPos * 100).toFixed(1)}%;background:#2d6f63"></div></div>
      <span class="bar-val">${cnt}개</span>
    </div>
  `).join('');

  document.getElementById('auditContent').innerHTML = `
    <div class="card">
      <h3>무결성 검수 결과 ${data.ok ? '<span class="badge badge-ok">PASS</span>' : '<span class="badge badge-warn">ERROR</span>'}</h3>
      <div class="meta-box">
        <div>활성 단어: <strong>${data.activeWords.toLocaleString()}개</strong> · 예문: <strong>${data.examples.toLocaleString()}개</strong> · 한자: <strong>${data.hanja.toLocaleString()}자</strong></div>
        <div>오류: <strong>${data.errors.length}건</strong> · 경고: <strong>${data.warnings.length}건</strong> · 미등록 한자: <strong>${data.missingKanjiCount}자</strong></div>
      </div>
      ${data.errors.length ? `<pre class="code-log">${escapeHtml(data.errors.slice(0, 30).join('\n'))}</pre>` : ''}
      ${data.missingKanjiSample.length ? `
        <div style="margin-top:10px">
          <strong>미등록 한자 (클릭하여 등록):</strong>
          <div class="hanja-mini-list" style="margin-top:6px">
            ${data.missingKanjiSample.map(ch => `<button class="btn btn-secondary btn-sm" data-quick-hanja="${escapeHtml(ch)}">${escapeHtml(ch)}</button>`).join('')}
          </div>
        </div>
      ` : '<p class="muted" style="margin-top:8px">모든 단어 내 한자가 한자 사전에 100% 등록되어 있습니다.</p>'}
    </div>
    <div class="card">
      <h3>JLPT 급수별 분포</h3>
      ${jlptBars}
    </div>
    <div class="card">
      <h3>품사별 분포</h3>
      ${posBars}
    </div>
  `;

  document.querySelectorAll('[data-quick-hanja]').forEach(btn => {
    btn.addEventListener('click', () => openHanjaModal({ character: btn.dataset.quickHanja, isNew: true }));
  });
}

// --- Event Wiring ---
document.querySelectorAll('.nav-item').forEach(btn => {
  btn.addEventListener('click', () => {
    document.querySelectorAll('.nav-item').forEach(b => b.classList.remove('active'));
    document.querySelectorAll('.tab-panel').forEach(p => p.classList.remove('active'));
    btn.classList.add('active');
    document.getElementById(`tab-${btn.dataset.tab}`).classList.add('active');
    if (btn.dataset.tab === 'hanja') loadHanja();
    if (btn.dataset.tab === 'audit') loadAudit();
    if (btn.dataset.tab === 'deploy') loadMeta();
  });
});

let searchTimer;
document.getElementById('wordSearchInput').addEventListener('input', () => {
  clearTimeout(searchTimer);
  searchTimer = setTimeout(() => { state.wordsPage = 1; loadWords(); }, 200);
});
['wordJlptFilter', 'wordPosFilter', 'wordActiveFilter', 'wordSortSelect', 'wordNoExampleCheck'].forEach(id => {
  document.getElementById(id).addEventListener('change', () => { state.wordsPage = 1; loadWords(); });
});

let hanjaTimer;
document.getElementById('hanjaSearchInput').addEventListener('input', () => {
  clearTimeout(hanjaTimer);
  hanjaTimer = setTimeout(() => { state.hanjaPage = 1; loadHanja(); }, 200);
});
document.getElementById('hanjaJlptFilter').addEventListener('change', () => { state.hanjaPage = 1; loadHanja(); });

document.getElementById('btnNewWord').addEventListener('click', () => openWordDrawer(null));
document.getElementById('btnCloseDrawer').addEventListener('click', closeWordDrawer);
document.getElementById('wordDrawerBackdrop').addEventListener('click', closeWordDrawer);

document.getElementById('fExpression').addEventListener('input', async e => {
  const res = await api(`/api/hanja/lookup?text=${encodeURIComponent(e.target.value)}`);
  renderHanjaPreview(res.items);
});

document.getElementById('fNewExJa').addEventListener('input', e => {
  document.getElementById('newExRubyPreview').innerHTML = renderRubyHtml(e.target.value);
});

document.getElementById('wordForm').addEventListener('submit', async e => {
  e.preventDefault();
  const payload = {
    master_id: document.getElementById('fMasterId').value.trim(),
    jlpt_level: document.getElementById('fJlpt').value,
    expression: document.getElementById('fExpression').value.trim(),
    reading: document.getElementById('fReading').value.trim(),
    meaning: document.getElementById('fMeaning').value.trim(),
    pos_codes: getSelectedPosCodes(),
    pitch_hint: document.getElementById('fPitchHint').value.trim(),
    is_active: Number(document.getElementById('fIsActive').value),
  };
  try {
    if (state.editingWordId) {
      await api(`/api/words/${encodeURIComponent(state.editingWordId)}`, { method: 'PUT', body: JSON.stringify(payload) });
      showToast('단어를 수정했습니다.');
    } else {
      const created = await api('/api/words', { method: 'POST', body: JSON.stringify(payload) });
      showToast(`단어 등록 완료 (${created.master_id})`);
      await openWordDrawer(created.master_id);
    }
    await loadWords();
    await loadMeta();
  } catch (err) {
    showToast(err.message, true);
  }
});

document.getElementById('btnDeleteWord').addEventListener('click', async () => {
  if (!state.editingWordId) return;
  const isActive = document.getElementById('fIsActive').value === '1';
  const msg = isActive ? '이 단어를 비활성화(소프트 삭제)할까요?' : '비활성 단어를 DB에서 완전히 삭제할까요?';
  if (!confirm(msg)) return;
  try {
    await api(`/api/words/${encodeURIComponent(state.editingWordId)}${isActive ? '' : '?hard=1'}`, { method: 'DELETE' });
    showToast(isActive ? '단어를 비활성화했습니다.' : '단어를 완전히 삭제했습니다.');
    closeWordDrawer();
    await loadWords();
    await loadMeta();
  } catch (err) {
    showToast(err.message, true);
  }
});

document.getElementById('btnAddExample').addEventListener('click', async () => {
  if (!state.editingWordId) return;
  const sentence_ruby = document.getElementById('fNewExJa').value.trim();
  const translation = document.getElementById('fNewExKo').value.trim();
  try {
    await api(`/api/words/${encodeURIComponent(state.editingWordId)}/examples`, {
      method: 'POST',
      body: JSON.stringify({ sentence_ruby, translation }),
    });
    showToast('예문을 추가했습니다.');
    await openWordDrawer(state.editingWordId);
    await loadWords();
    await loadMeta();
  } catch (err) {
    showToast(err.message, true);
  }
});

document.getElementById('btnNewHanja').addEventListener('click', () => openHanjaModal({ isNew: true }));
document.getElementById('btnCloseHanjaModal').addEventListener('click', closeHanjaModal);

document.getElementById('hanjaForm').addEventListener('submit', async e => {
  e.preventDefault();
  const payload = {
    character: document.getElementById('hChar').value.trim(),
    jlpt_level: document.getElementById('hJlpt').value,
    korean_meaning: document.getElementById('hKorean').value.trim(),
    on_reading: document.getElementById('hOn').value.trim(),
    kun_reading: document.getElementById('hKun').value.trim(),
  };
  try {
    if (state.editingHanjaChar) {
      await api(`/api/hanja/${encodeURIComponent(state.editingHanjaChar)}`, { method: 'PUT', body: JSON.stringify(payload) });
      showToast('한자를 수정했습니다.');
    } else {
      await api('/api/hanja', { method: 'POST', body: JSON.stringify(payload) });
      showToast('한자를 등록했습니다.');
    }
    closeHanjaModal();
    await loadMeta();
    if (document.getElementById('tab-hanja').classList.contains('active')) await loadHanja();
    if (document.getElementById('tab-audit').classList.contains('active')) await loadAudit();
    if (state.editingWordId) {
      const expr = document.getElementById('fExpression').value;
      const res = await api(`/api/hanja/lookup?text=${encodeURIComponent(expr)}`);
      renderHanjaPreview(res.items);
    }
  } catch (err) {
    showToast(err.message, true);
  }
});

document.getElementById('btnDeleteHanja').addEventListener('click', async () => {
  if (!state.editingHanjaChar || !confirm(`한자 '${state.editingHanjaChar}'를 삭제할까요?`)) return;
  await api(`/api/hanja/${encodeURIComponent(state.editingHanjaChar)}`, { method: 'DELETE' });
  showToast('한자를 삭제했습니다.');
  closeHanjaModal();
  await loadHanja();
  await loadMeta();
});

document.getElementById('btnRefreshAudit').addEventListener('click', loadAudit);

async function triggerBuild(bumpVersion) {
  try {
    const res = await api('/api/build-android-assets', { method: 'POST', body: JSON.stringify({ bumpVersion }) });
    const logEl = document.getElementById('buildOutputLog');
    logEl.textContent = JSON.stringify(res.meta, null, 2);
    logEl.classList.remove('hidden');
    showToast(`Android 시드 DB 빌드 완료 (v${res.meta.version})`);
    await loadMeta();
  } catch (err) {
    showToast(err.message, true);
  }
}

document.getElementById('btnBuildKeepVersion').addEventListener('click', () => triggerBuild(false));
document.getElementById('btnBuildBumpVersion').addEventListener('click', () => triggerBuild(true));

document.getElementById('btnImportJson').addEventListener('click', async () => {
  const input = document.getElementById('importJsonFile');
  if (!input.files.length) return showToast('먼저 JSON 파일을 선택하세요.', true);
  try {
    const text = await input.files[0].text();
    const parsed = JSON.parse(text);
    const res = await api('/api/import/json', { method: 'POST', body: JSON.stringify(parsed) });
    showToast(`가져오기 완료: 신규 ${res.inserted}건, 갱신 ${res.updated}건`);
    await loadMeta();
    await loadWords();
  } catch (err) {
    showToast(err.message, true);
  }
});

// Init
(async () => {
  await loadMeta();
  await loadWords();
})();
