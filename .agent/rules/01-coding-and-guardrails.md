---
trigger: always_on
---

# 공통 코딩 규칙 및 작업 가드레일

## 커뮤니케이션 및 변경 범위
- 모든 설명, 코드 리뷰, 커밋 메시지, 주요 코드 주석은 **한국어**로 작성합니다. (식별자·파일 경로·명령어·API 명칭은 원문 유지)
- 기존 MVVM + `StateFlow` 계층과 모노레포 역할 분리(`app/` vs `data/` vs `db-admin/`)를 유지하며, 요청 범위 밖 대규모 리팩토링은 임의로 진행하지 않습니다.

## 사전 승인 필수 항목
- **외부 의존성 추가·메이저 업그레이드**: `gradle/libs.versions.toml`, `app/build.gradle.kts`, `db-admin/package.json`에 새 라이브러리를 추가하기 전 반드시 승인을 받습니다. (`db-admin/`은 제로 의존성 유지가 기본 원칙)
- **DB 스키마 변경**: `KotobaDatabase` 엔티티/버전·마이그레이션 또는 `data/schema/master_schema.sql` 구조 변경 전 반드시 승인을 받습니다.
- **권한·네트워크·수익화 정책 변경**: 본 앱은 **광고 없는 오프라인 우선 앱**입니다. 광고·분석 SDK나 사용자 데이터 업로드 기능을 임의로 추가하지 않으며, Android 클라우드 자동 백업(`android:allowBackup="false"`) 비활성화 정책을 유지합니다. (허용 권한: `INTERNET`, `ACCESS_NETWORK_STATE`(읽기 전용 마스터 DB 업데이트 다운로드 전용), `VIBRATE`, 선택적 `POST_NOTIFICATIONS`)

## 보안 및 `secrets/` 민감 파일 보호
- `secrets/android/local.secrets.properties`, `secrets/android/release.jks`, `local.properties` 등 민감 파일의 실제 비밀번호·키·별칭·토큰 값을 **채팅·로그에 출력하거나 소스/문서에 하드코딩하지 않습니다.** (설정 확인 시 `secrets/README.md`와 `app/build.gradle.kts`의 키 이름만 참조)
- 서명 키스토어와 비밀번호 파일은 오직 Private 서브모듈 `secrets/` 내부에서만 관리하며, 메인 저장소(`kotoba`) 루트나 `app/`에 복사·커밋하지 않습니다.
- 공개 저장소 워크플로우(`.github/workflows/pages.yml`)에서는 Private 서브모듈 접근 오류가 나지 않도록 `submodules: false` 설정을 유지합니다.
- 개인 PC의 절대 경로를 코드·문서·규칙 파일에 적지 않고 프로젝트 상대 경로와 키 이름(`RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`)만 표기합니다.

## 자동 생성 및 추출 파일 수동 편집 금지
- `build/`, `app/build/`, `.gradle/`, `app/schemas/` 및 KSP·Hilt·Room 생성 코드는 수동 편집하지 않습니다.
- `app/src/main/assets/master_vocab.db`와 `app/src/main/assets/master_meta.json`은 수동 편집하지 않습니다. 반드시 `data/master_source.db`를 수정(또는 `db-admin` 편집)한 뒤 `npm --prefix db-admin run export-android`로 재생성합니다.

## Git 및 검증 규칙
- 기본 개발은 `develop` 브랜치에서 진행하며 `main` 브랜치에 직접 작업 커밋을 쌓지 않습니다.
- `secrets/` 서브모듈 파일이 변경된 경우 `secrets/`(`main`) 푸시 완료 후 메인 저장소(`develop`)의 서브모듈 포인터를 갱신합니다.
- Android 코드 변경 후 `.\gradlew.bat testDebugUnitTest assembleDebug`로 컴파일 경고(0건 유지)와 단위 테스트를 검증하고, 서명·ProGuard·릴리스 관련 변경 시 `bundleRelease`까지 확인합니다.
- `db-admin/` 또는 `data/` 변경 후 `npm --prefix db-admin run validate`와 `npm --prefix db-admin test`를 실행합니다.
- 핵심 도메인 로직(`Sm2Scheduler`, `FuriganaParser`, `MasterDbMergePlanner`, `RemoteDbUpdatePolicy`, `BackupCodec`, `BackupStudyStateMerger`, `QuizGenerator`, `StreakCalculator`, `StudyScope`) 수정 시 대응 단위 테스트를 함께 갱신합니다.
