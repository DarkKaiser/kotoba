---
trigger: always_on
---

# Kotoba 프로젝트 개요

## 목적
JLPT N5~N1 핵심 어휘(6,000단어)·한자 풀이(2,453자)·후리가나 예문(6,000개)을 오프라인으로 암기하고, 사용자 단어장·SRS·퀴즈·통계·로컬 JSON 백업까지 지원하는 네이티브 Android 앱과 개발자용 마스터 DB 관리 도구입니다.

- **프로젝트명 / 패키지**: `Kotoba` / `com.darkkaiser.kotoba`
- **앱 표시명**: 한국어 `일본어 단어 암기 - 코토바` / 영어 `Kotoba` (스토어 영문명 권장: `Japanese Vocabulary - Kotoba`)
- **SDK**: `minSdk = 26` (Android 8.0+), `compileSdk = 36`, `targetSdk = 36`

## 기술 스택
- **Android (`gradle/libs.versions.toml`)**: Gradle `9.6.0`, AGP `9.5.3` (내장 Kotlin), Kotlin Compose/Serialization Plugin `2.2.10`, KSP `2.3.6`, Compose BOM `2025.02.00` (Material 3), Navigation `2.8.7`, Hilt `2.60.1`, Room `2.8.5`, DataStore `1.1.2`, WorkManager `2.10.0`, kotlinx-serialization-json `1.8.0`, JUnit `4.13.2`
- **Master DB & 웹 어드민 (`db-admin/`)**: Node.js `22+` (외부 npm 의존성 0개, 내장 `node:http` + `node:sqlite`), Vanilla ESM/HTML/CSS

## 핵심 디렉토리 구조
- `app/src/main/java/com/darkkaiser/kotoba/`
  - `core/`: `model/`, `furigana/`(`FuriganaParser`), `srs/`(`Sm2Scheduler`), `tts/`(`JapaneseTtsManager`), `notification/`(`ReviewReminderWorker`)
  - `data/`: `local/`(`KotobaDatabase`, `entity/`, `dao/`, `sync/MasterDbSyncManager`), `preferences/`, `backup/`(`LocalBackupManager`), `repository/`(`KotobaRepository`)
  - `di/`: `DatabaseModule`
  - `feature/`: `study/`, `vocabulary/`, `detail/`(`DetailNavigationHolder` 포함), `quiz/`, `stats/`, `settings/`
  - `ui/`: `KotobaApp.kt`, `theme/`, `components/`
- `app/src/main/assets/`: 자동 추출된 시드 DB(`master_vocab.db`) 및 메타(`master_meta.json`)
- `app/src/main/res/`: 한국어 기본(`values/strings.xml`), 영어(`values-en/strings.xml`), Adaptive Icon
- `data/`: 개발자 관리용 원본 마스터 SQLite(`master_source.db`), DDL(`schema/master_schema.sql`), 시드 JSON(`seeds/`), 데이터 출처(`LICENSES.md`)
- `db-admin/`: 로컬 웹 어드민(`server/`, `public/`) 및 검증·추출 스크립트(`scripts/`)
- `docs/` & `.github/workflows/pages.yml`: 개인정보처리방침(`privacy-policy.html`), 스토어 그래픽(`store/`), `main` 푸시 시 `docs/`와 `app/src/main/assets/master_*`(`/db/`)를 합쳐 GitHub Pages 자동 배포 (`submodules: false`)
- `secrets/`: Private Git 서브모듈 (`DarkKaiser/kotoba-secrets`, `branch = main`)
  - `secrets/README.md`: 키스토어 생성 및 설정 템플릿 안내
  - `secrets/android/local.secrets.properties`: Release 서명 키 설정 주입 파일
  - `secrets/android/release.jks`: Android Release 서명 키스토어
- `local.properties`: 로컬 Android SDK 경로 (`.gitignore` 대상, 커밋 금지)

## 빌드 · 테스트 · DB 관리 명령어
Gradle 9.6.0 실행 시 JDK 17+ 환경이 필요합니다. `versionCode`는 `git rev-list --count HEAD`로 자동 산출되며, 산출물 이름은 `kotoba-v<versionName>-b<versionCode>-<debug|release>.apk/.aab`입니다. Release 서명은 `local.properties` → `secrets/android/local.secrets.properties` → 환경변수 순으로 `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`가 모두 있을 때만 활성화되며, `RELEASE_STORE_FILE`은 절대 경로 → `secrets/android/<값>` → 루트 상대 경로 순으로 탐색합니다.

```powershell
# 서브모듈 초기화 (신규 클론 후 secrets/ 누락 시)
git submodule update --init --recursive

# Android 단위 테스트 / Debug APK / Release APK·AAB
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
.\gradlew.bat assembleRelease
.\gradlew.bat bundleRelease

# 로컬 웹 마스터 DB 관리 도구 실행 (http://127.0.0.1:4173 · Windows는 start-kotoba-db-admin.bat 가능)
npm --prefix db-admin start

# 마스터 DB 무결성 검증 / API 테스트 / Android 시드 DB 추출
npm --prefix db-admin run validate
npm --prefix db-admin test
npm --prefix db-admin run export-android
npm --prefix db-admin run export-android:bump
```

## Git 브랜치 및 서브모듈 워크플로우
- **기본 작업 브랜치**: `develop` (모든 개발·수정·커밋은 `develop`에서 수행)
- **배포 브랜치**: `main` (`develop` 검증 완료 후 `main`에 병합·푸시)
- **`secrets/` 서브모듈**: 민감 설정 변경 시 `secrets/` 내부(`main` 브랜치)에서 먼저 커밋·푸시한 뒤, 메인 저장소(`develop`)에서도 서브모듈 포인터 변경을 커밋·푸시합니다.
