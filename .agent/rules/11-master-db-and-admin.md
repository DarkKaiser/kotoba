---
trigger: glob
globs: data/**, db-admin/**
---

# 마스터 단어 DB 및 로컬 웹 어드민 규칙

## 제로 의존성 아키텍처 원칙
- `db-admin/`은 외부 npm 패키지 없이 Node.js 내장 모듈(`node:http`, `node:sqlite`, `node:fs`, `node:crypto`, `node:assert`)만으로 동작하도록 유지합니다. (`package.json`에 dependencies 임의 추가 금지)
- Windows 환경에서 네이티브 C++ 컴파일 의존성(`better-sqlite3` 등)을 도입하지 않습니다.

## 마스터 데이터 무결성 및 ID 불변 규칙
- `words.master_id`(예: `N5_0001`)와 `word_examples.example_id`(예: `EX_N5_0001_1`)는 Android 앱 증분 동기화 및 JSON 백업 복원의 기준 키이므로 **한번 배포된 ID는 절대 변경·재사용하지 않습니다.**
- 배포된 마스터 단어를 제거할 때는 물리 삭제 대신 `is_active = 0` 소프트 비활성화를 기본으로 사용합니다.
- 예문 `sentence_ruby`는 반드시 `{漢字|かんじ}` 문법을 준수해야 합니다(중괄호 중첩 금지, 단일 `|` 구분, 양쪽 비어있음 금지). 서버 API와 `validate_master_db.mjs`에서 `validateRubySyntax()` 검증을 항상 통과해야 합니다.
- 단어 표기(`expression`)에 포함된 모든 한자는 `hanja` 사전에 등록되어 **미등록 한자 0자(`missingKanjiCount = 0`)** 상태를 유지합니다.

## 저작권 및 라이선스 관리
- 외부 상용 포털 사전의 예문·설명을 크롤링하거나 복사해 넣지 않습니다.
- 오픈 라이선스 원천 데이터 변경·추가 시 `data/LICENSES.md`와 Android 앱의 `SettingsScreen` 라이선스 다이얼로그를 함께 갱신합니다.

## Android 시드 DB 추출 및 검증 절차
- `data/master_source.db` 편집 후 앱에 반영할 때는 반드시 아래 순서로 검증·추출합니다:
  1. `npm --prefix db-admin run validate` (`ok: true`, 오류 0건 확인)
  2. 이미 배포된 앱의 마스터 DB를 갱신하는 경우 `npm --prefix db-admin run export-android:bump`로 `master_meta.version`을 증가시켜 추출 (초기 개발 중 동일 버전 재생성은 `export-android`)
  3. `db-admin/server/` 또는 `db-admin/scripts/` 수정 시 `npm --prefix db-admin test`로 임시 복사 DB 대상 10개 API 테스트 통과 확인
