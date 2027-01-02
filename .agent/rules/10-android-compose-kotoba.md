---
trigger: glob
globs: app/src/**
---

# Android · Compose · Kotoba 도메인 실전 규칙

## AGP 9.x & Kotlin 2.2 컴파일 규칙
- AGP `9.5.3`의 내장 Kotlin 지원을 사용하므로 `app/build.gradle.kts`에 `org.jetbrains.kotlin.android` 플러그인을 중복 선언하지 않습니다.
- Kotlin 2.2 생성자 프로퍼티 어노테이션 경고(KT-73255)를 막기 위해 `@param:` 타깃을 명시합니다. (예: `@param:ApplicationContext private val context: Context`)
- Material 아이콘은 deprecated 경고가 없는 `Icons.AutoMirrored.Outlined.*` 버전을 우선 사용합니다.

## 마스터 DB 증분 동기화 및 사용자 데이터 보호 규칙
- 단일 Room DB(`KotobaDatabase`)에서 기본 단어(`source = "MASTER"`, 불변 `master_id`)와 사용자 등록 단어(`source = "USER"`, `master_id = null`)를 엄격히 분리합니다.
- `MasterDbSyncManager.syncIfNeeded()`(로컬 assets) 및 `syncFromRemoteIfNeeded()`(GitHub Pages 원격 DB)는 `Mutex` 직렬화 + 트랜잭션 Upsert로 `source = "MASTER"` 레코드만 갱신합니다. 원격 업데이트는 `isNetworkAvailable()` 확인 후 스플래시에서 2초 타임아웃으로 비차단/하이브리드 체크하며, `schemaVersion` 호환성과 **SHA-256 무결성 검증** 통과 시에만 병합합니다.
  - 기존 마스터 단어의 로컬 `id`를 유지한 채 내용만 갱신해 `user_study_state`, `wordbook_items`, `study_logs` 외래키를 100% 보존합니다.
  - `source = "USER"` 단어와 사용자 예문(`word_examples.source = "USER"`)은 절대 수정·삭제하지 않으며, 제거된 마스터 단어는 `is_active = false`로 소프트 비활성화합니다.
- 기본 단어 삭제 동작은 물리 삭제가 아닌 `user_study_state.is_hidden = true` 숨김 처리(설정에서 복원 가능)로 유지하고, `source = "USER"` 단어만 완전 삭제를 허용합니다.

## 핵심 도메인 로직 규칙
- **후리가나 마크업**: 예문은 `{漢字|かんじ}` 문법을 사용합니다. `FuriganaParser.parse()`는 잘못되거나 중첩된 중괄호가 들어와도 예외 없이 일반 텍스트로 폴백해야 하며, TTS 재생 시 반드시 `FuriganaParser.toPlainJapanese()`를 거칩니다.
- **품사 · SRS · 퀴즈**:
  - `PartOfSpeech` 12종(`NOUN`~`OTHER`)은 단어장 필터 및 단어 편집 화면에서 누락 없이 일관되게 노출합니다.
  - `Sm2Scheduler`의 `easeFactor`는 최소 `1.3f` 하한을 유지하며, `SrsRating.AGAIN`은 반복 횟수를 초기화하고 미암기 상태로 되돌립니다.
  - `QuizGenerator`는 동일 JLPT 급수 오답을 우선 추출하되 보기 라벨 중복이 없도록 보장합니다.
- **로컬 백업 · 동시성 가드**:
  - `BackupCodec.buildWordKeyMap()`으로 안정적 키(`MASTER:<master_id>`, `USER:<expression>|<reading>`, 동음이의어 충돌 시 `USER:<expression>|<reading>|<meaning>` 및 `#N`)를 부여해 기기 변경 및 동음이의어 유실을 방지합니다.
  - 병합 복원 시 `BackupStudyStateMerger`로 기존 최신 학습 기록·개인 메모가 기본값으로 덮어써지지 않게 보호합니다.
  - `SettingsViewModel`에서 백업/복원(`isBackupBusy`)과 원격 DB 업데이트(`isCheckingDbUpdate`)가 동시에 실행되지 않도록 상호 배타 가드를 유지합니다.

## Compose · Activity · WorkManager · TTS · 리소스 패턴
- 모든 화면의 `StateFlow` 구독은 `collectAsStateWithLifecycle()`을 사용합니다.
- `JapaneseTtsManager`는 단일 백그라운드 스레드(`kotoba-tts`)에서 `TextToSpeech` 생성·`setLanguage`·`speak` Binder IPC를 직렬화하므로 메인 스레드에서 직접 호출·블로킹하지 않습니다.
- `MainActivity`는 복습 알림 딥링크(`EXTRA_OPEN_SRS_DUE`) 소비 시 `intent.removeExtra()`와 `onSaveInstanceState`로 구성 변경 중복 트리거를 막고, `onResume()`에서 `kotobaRepository.refreshTodayDate()`를 호출합니다.
- `KotobaApplication`이 `Configuration.Provider`로 `HiltWorkerFactory`를 제공하므로 `AndroidManifest.xml`에서 기본 `WorkManagerInitializer` 제거 설정(`tools:node="remove"`), `android:allowBackup="false"`, `TTS_SERVICE` `<queries>` 선언을 유지합니다.
- Android 13+ 알림은 설정 토글 시점에만 `POST_NOTIFICATIONS` 권한을 요청하며, 문자열 추가 시 한국어 기본(`res/values/strings.xml`)과 영어(`res/values-en/strings.xml`)를 함께 관리합니다.
