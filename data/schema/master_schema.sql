-- Kotoba Master Vocabulary Database Schema (SQLite)
-- 개발자 관리용 원본 DB (data/master_source.db) 및 앱 번들용 시드 DB (app/src/main/assets/master_vocab.db) 공용 스키마

PRAGMA foreign_keys = ON;

-- 1. 마스터 DB 메타데이터
CREATE TABLE IF NOT EXISTS master_meta (
    key         TEXT PRIMARY KEY NOT NULL,
    value       TEXT NOT NULL
);

-- 2. 품사 코드 마스터 테이블
CREATE TABLE IF NOT EXISTS pos_codes (
    code        TEXT PRIMARY KEY NOT NULL, -- NOUN, VERB_1, VERB_5, VERB_IRR, ADJ_I, ADJ_NA, ADV, PARTICLE, CONJ, INTERJ, PRON, PREFIX_SUFFIX, EXPR, OTHER
    name_ko     TEXT NOT NULL,
    name_ja     TEXT NOT NULL,
    sort_order  INTEGER NOT NULL DEFAULT 0
);

INSERT OR IGNORE INTO pos_codes (code, name_ko, name_ja, sort_order) VALUES
    ('NOUN',          '명사',       '名詞',     1),
    ('VERB',          '동사',       '動詞',     2),
    ('ADJ_I',         'い형용사',   'い形容詞', 3),
    ('ADJ_NA',        'な형용사',   'な形容詞', 4),
    ('ADV',           '부사',       '副詞',     5),
    ('PRON',          '대명사',     '代名詞',   6),
    ('PARTICLE',      '조사',       '助詞',     7),
    ('CONJ',          '접속사',     '接続詞',   8),
    ('INTERJ',        '감동사',     '感動詞',   9),
    ('PREFIX_SUFFIX', '접두/접미사','接辞',    10),
    ('EXPR',          '관용/표현',  '表現',    11),
    ('OTHER',         '기타',       'その他',  12);

-- 3. 마스터 단어 테이블
CREATE TABLE IF NOT EXISTS words (
    master_id   TEXT PRIMARY KEY NOT NULL,          -- 불변 고유 키 (예: N5_0001). 절대 재사용 금지
    expression  TEXT NOT NULL,                      -- 일본어 표기 (한자/단어)
    reading     TEXT NOT NULL,                      -- 읽기 (히라가나/가타카나)
    meaning     TEXT NOT NULL,                      -- 한국어 뜻
    jlpt_level  TEXT NOT NULL DEFAULT 'NONE',       -- N5, N4, N3, N2, N1, NONE
    pos_codes   TEXT NOT NULL DEFAULT 'NOUN',       -- 콤마 구분 품사 코드 (예: NOUN,VERB)
    pitch_hint  TEXT NOT NULL DEFAULT '',           -- 선택적 발음/억양 또는 뉘앙스 힌트
    is_active   INTEGER NOT NULL DEFAULT 1,         -- 1: 활성, 0: 비활성(소프트 삭제)
    created_at  INTEGER NOT NULL,
    updated_at  INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_words_jlpt ON words(jlpt_level);
CREATE INDEX IF NOT EXISTS idx_words_expr_read ON words(expression, reading);
CREATE INDEX IF NOT EXISTS idx_words_active ON words(is_active);

-- 4. 마스터 예문 테이블
-- sentence_ruby 형식: 중괄호 후리가나 마크업 (예: {今日|きょう}はいい{天気|てんき}ですね。)
CREATE TABLE IF NOT EXISTS word_examples (
    example_id    TEXT PRIMARY KEY NOT NULL,        -- 불변 고유 키 (예: EX_N5_0001_1)
    master_id     TEXT NOT NULL,                    -- words.master_id FK
    sentence_ruby TEXT NOT NULL,                    -- 후리가나 마크업 예문
    translation   TEXT NOT NULL,                    -- 한국어 번역
    sort_order    INTEGER NOT NULL DEFAULT 0,
    FOREIGN KEY (master_id) REFERENCES words(master_id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_word_examples_master_id ON word_examples(master_id);

-- 5. 상용한자 사전 테이블
CREATE TABLE IF NOT EXISTS hanja (
    character       TEXT PRIMARY KEY NOT NULL,      -- 단일 일본어 한자 (예: 今)
    on_reading      TEXT NOT NULL DEFAULT '',       -- 음독 (가타카나/히라가나, 중점 구분)
    kun_reading     TEXT NOT NULL DEFAULT '',       -- 훈독 (히라가나, 중점 구분)
    korean_meaning  TEXT NOT NULL DEFAULT '',       -- 한국어 훈음 (예: 이제 금)
    stroke_count    INTEGER NOT NULL DEFAULT 0,     -- 획수
    jlpt_level      TEXT NOT NULL DEFAULT 'NONE'    -- N5, N4, N3, N2, N1, NONE
);

CREATE INDEX IF NOT EXISTS idx_hanja_jlpt ON hanja(jlpt_level);
