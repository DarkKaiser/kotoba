# Kotoba (일본어 단어 암기 - 코토바)

JLPT N5~N1 표준 핵심 어휘 **3,596단어**, 상용·비상용 한자 풀이 **2,443자**, 후리가나 예문 **3,596개**를 오프라인으로 학습하고, 나만의 단어·단어장까지 함께 관리할 수 있는 네이티브 Android 앱 및 개발자용 마스터 DB 관리 도구입니다.

- **Package / Application ID**: `com.darkkaiser.kotoba`
- **Min / Target SDK**: Android 8.0 (API 26) / Android 16 (API 36)
- **오프라인 우선 · 무광고**: 모든 학습 기능은 오프라인으로 동작하며, 네트워크 권한(`INTERNET`, `ACCESS_NETWORK_STATE`)은 읽기 전용 마스터 단어장 DB 업데이트 확인·다운로드에만 사용

## 주요 기능

### 1. Android 앱 (`app/`)
- **암기 (플래시카드 · SRS 간격 반복)**
  - 한자/가나 표시 전환, 뜻 가리기/탭 공개, 페이드·좌우 스와이프·진동 피드백
  - 무작위순·한자순·가나순·뜻순(순차 모드 시 SeekBar 빠른 탐색 및 마지막 위치 자동 저장)
  - 학습 범위 선택: 전체 암기대상 / 오늘의 SRS 복습 / JLPT 급수별(N5~N1) / 나만의 단어장
  - SM-2 기반 SRS 4단계 평가(`다시`/`어려움`/`알아요`/`완벽해요`) 및 롱프레스 간편 암기완료
  - 원어민 일본어 TTS 발음 재생 및 재생 속도 조절
- **단어장 · 통합 검색 & 사용자 단어 CRUD**
  - 한자·가나·뜻·개인 메모 통합 검색, JLPT(복수)·품사·암기상태·출처 필터, 정렬 4종
  - 검색 결과 일괄 상태 변경(일괄 재암기 / 암기완료 / 암기대상 설정·해제 / 단어장 담기)
  - **나만의 단어장(폴더)** 생성·수정·삭제
  - **앱 내 사용자 단어 등록/수정/삭제** (기본 마스터 단어는 개인 메모·숨김/복원 지원 — 앱 업데이트로 마스터 DB가 갱신되어도 사용자 등록 단어와 학습 기록 100% 보존)
- **단어 상세**
  - 단어 내 한자 글자별 음독·훈독·한국어 뜻 자동 분해 풀이
  - `{漢字|かんじ}` 후리가나 예문 렌더링(후리가나 ON/OFF 토글) 및 예문별 TTS 듣기, 사용자 예문 추가
- **퀴즈**
  - 4가지 유형(`한자 → 뜻`, `뜻 → 일본어`, `가나 → 뜻`, `듣기(TTS) → 뜻`)
  - 오답 자동 집계, 틀린 단어 일괄 미암기(복습) 전환, 틀린 문제만 다시 풀기
- **통계 & 설정**
  - 연속 학습일(스트릭), 일일 목표 달성률, 최근 7일 학습량 차트, JLPT 급수별 암기율, SRS 복습 예정 현황
  - 라이트/다크(쪽빛 Indigo & 웜 페이퍼 팔레트), 일본어 글꼴(고딕/명조)·글자 크기
  - WorkManager 기반 매일 SRS 복습 리마인더 알림
  - Android SAF 기반 **로컬 JSON 백업/복원** (병합/덮어쓰기 선택)
  - GitHub Pages 기반 **마스터 단어 DB 원격 업데이트** (스플래시 2초 하이브리드 자동 확인 + 설정 수동 확인, SHA-256 무결성 검증)

### 2. 개발자용 마스터 DB 관리 도구 (`db-admin/`, `data/`)
- 외부 패키지 설치 없는 제로 의존성 Node.js 웹 어드민 (`node:http` + `node:sqlite`)
- 단어·예문·한자 검색/등록/수정/삭제, 포함 한자 실시간 분해, `{漢字|かんじ}` → `<ruby>` 실시간 미리보기
- 데이터 무결성 검수 대시보드, JSON 입출력(단어·한자)·단어 CSV 내보내기, 마스터 DB 로컬 스냅샷 백업/복원, 원클릭 Android 시드 DB(`app/src/main/assets/master_vocab.db`) 추출 (`main` 푸시 시 GitHub Pages `/db/` 경로로 자동 배포)

```powershell
# 로컬 웹 DB 관리 도구 실행 (기본 http://127.0.0.1:4173 · 환경변수: HOST, PORT)
# Windows 탐색기에서는 루트의 start-kotoba-db-admin.bat 더블클릭으로 바로 실행 가능
npm --prefix db-admin start

# 마스터 DB 전수 무결성 검증
npm --prefix db-admin run validate

# Android 앱 번들용 시드 DB 추출 (버전 유지 / 버전 +1 증가)
npm --prefix db-admin run export-android
npm --prefix db-admin run export-android:bump

# db-admin API 자동 테스트
npm --prefix db-admin test
```

## 빌드 및 테스트

- **사전 요구사항**: JDK 17+ (Android Studio JBR 권장, Gradle 9.6.0), Android SDK (API 36), Node.js 22+
- **브랜치 전략**: `develop` 브랜치에서 개발 후 배포 시 `main`으로 병합
- **저장소 클론 (서브모듈 포함)**:
  ```powershell
  git clone --recursive git@github.com:DarkKaiser/kotoba.git
  # 이미 클론한 경우 서브모듈 초기화
  git submodule update --init --recursive
  ```
- **초기 설정**: Android Studio로 프로젝트를 열거나 루트에 `local.properties`(`sdk.dir=<Android SDK 경로>`) 또는 `ANDROID_HOME` 환경변수를 설정합니다.
- **Release 서명 설정 (선택)**: `local.properties` → `secrets/android/local.secrets.properties`(Private 서브모듈 `kotoba-secrets`) → 환경변수 순으로 `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`를 읽어 `assembleRelease` 및 `bundleRelease` 시 자동 서명됩니다.
- **산출물 경로/파일명**: `kotoba-v<versionName>-b<versionCode>-<debug|release>.apk/.aab` (`app/build/outputs/apk/debug/`, `app/build/outputs/apk/release/`, `app/build/outputs/bundle/release/`)

```powershell
# 단위 테스트
.\gradlew.bat testDebugUnitTest

# Debug APK 빌드
.\gradlew.bat assembleDebug

# Release APK / Google Play용 AAB 빌드
.\gradlew.bat assembleRelease
.\gradlew.bat bundleRelease
```

## 데이터 라이선스

기본 마스터 단어장 및 상용한자 사전의 원천 데이터 출처와 라이선스는 [data/LICENSES.md](data/LICENSES.md)를 참고해 주세요.
