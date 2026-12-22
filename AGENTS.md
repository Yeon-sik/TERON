# AGENTS.md

## 작업 원칙

- Android 구조·저장소·기록 호환성의 필수 기준은 [정돈 리팩터링 규칙](docs/FitnessApp_정돈_리팩터링_규칙.md)이다. 관련 작업 전에 문서 전체를 읽고 현재 구현과 이행 목표를 구분한다.
- Android와 iOS가 제공할 화면·동작·저장 계약은 [공통 개발 기준](docs/architecture/ANDROID_IOS_DEVELOPMENT.md)을 적용한다. 공통 UI와 동작은 한 번 구현하고 플랫폼 호스트에서 OS 입력과 저장 구현을 연결한다.
- 양쪽에 제공하는 기능의 UX 기준은 Android다. 정보 순서, 계산·표시 기준, 선택·팝업 내용, 이동과 복귀 결과는 `shared/src/commonMain`에서 한 번 구현한다. 호스트는 네이티브 외형·제스처와 데이터·OS 연결을 맡는다. 미지원 기능은 별도로 명시하고 같은 입력으로 두 플랫폼을 검증한다.
- 과거 전환 계획, 탐사 보고서와 기기별 결과는 각각의 기준 커밋에 적용한다. 현재 구현은 대상 브랜치의 코드와 검증 결과를 확인한다.
- 현재 요청의 최소 동작 단위를 먼저 구현하고 검증한다.
- Android 기록 흐름은 입력 → repository → SQLite 순서로 추적한다.
- 로컬 기록을 원격 동기화보다 우선하며, 미검증 Supabase 동작을 완료로 표현하지 않는다.
- 테스트·빌드·실기기·운영 검증 상태를 각각 구분한다.
- `main`에서 직접 개발하지 않고 기능 브랜치와 작은 커밋을 사용한다.

## 프로젝트 경계

- 현재 저장소는 JVM target 17의 Java·Kotlin, Compose·Room과 `shared` KMP 모듈을 함께 사용한다. 실제 구조는 현재 소스와 Gradle 설정을 확인한다.
- Android `fitness_mvp.db`의 기존 데이터와 지원하는 migration·백업·전송 계약을 보존한다. iOS 호스트와 사이드로드 MVP의 검증 결과는 해당 소스·빌드 범위로 기록한다.
- Kotlin·Compose·Room 전면 재작성은 명시적 요청과 별도 마이그레이션 계획 없이 진행하지 않는다.
- 상세 운동·종목·세트는 Fitness App이 소유하고 Personal OS에는 완료 요약만 공유한다.
- `.understand-anything/`와 생성 그래프 산출물은 제품 코드 근거에서 제외한다.

## 운동 해부학 이미지

- `model_image/` 아래의 이미지·레이어·장면을 생성하거나 수정하기 전에 반드시 `model_image/AGENTS.md`와 `model_image/IMAGE_GENERATION_STANDARD.md`를 읽는다. 여러 운동의 카탈로그·재사용·커버리지를 다루면 `model_image/EXERCISE_IMAGE_CATALOG_STANDARD.md`도 읽는다.
- 운동 이미지의 제품 소스는 `model_image/exercise-images/scenes/*.scene.json`과 그 manifest가 참조하는 `final/` PNG다. 생성된 Android drawable 또는 생성 Java 카탈로그를 직접 편집하지 않는다.
- 새 장면을 만들기 전에 `model_image/equipment/equipment-catalog.json`과 `model_image/style-4/muscle-layers.json`을 조회한다. 이미 있는 기구·시점·근육 ID를 새로 그리거나 새 이름으로 복제하지 않는다.
- 2프레임 이상에서 고정 기구·카메라·인체 비율이 흔들리면 애니메이션으로 승인하지 않는다. 일관성을 확보할 수 없으면 검수된 정적 1프레임을 우선한다.
- 근육 활성 부위는 `Fitness_Weight.json`의 운동 분류를 제품 기준으로 삼고, 실제 위치·형태·동작 기여도는 복수의 해부학·운동역학 자료로 교차 검증한다.

## 검증

기능 변경 후 최소 검증은 다음과 같다.

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

release 완료를 주장하려면 서명, 운영 RLS, 두 계정 격리, 실기기 검증을 별도로 수행한다.

공통 화면 변경은 Android·iOS의 같은 시나리오를 검증한다. iOS Simulator 실행, ARM64 IPA, iPhone 설치·실행, 재실행·덮어 설치 후 기록 보존은 각각 관측한 근거를 남긴다.

Linux 원격 환경 준비와 검증은 `docs/CLOUD_DEVELOPMENT.md` 및 `scripts/cloud/`를 따른다. 클라우드 설정 파일 추가를 실제 Codex Cloud·Claude Cloud 실행 증거로 간주하지 않는다.

## 프로젝트 문서와 Notion

- 프로젝트 소개·상세 문서의 생성, 감사, 갱신 요청에는 설치된 `maintain-project-docs` 스킬을 사용한다.
- Git의 `docs/Project_Intro.md`와 `docs/Project_Detail.md`가 원본이며 Notion은 생성 미러다.
- 문서 변경 후 아래 명령을 순서대로 실행한다.

```powershell
node .github/project-docs/validate-project-docs.mjs --config project-docs.config.json --require-tracked
node .github/project-docs/sync-project-docs-to-notion.mjs --config project-docs.config.json
```

- 로컬에서는 Notion 쓰기 옵션을 사용하지 않는다.
- GitHub Environment 이름은 `notion-production`이며 secret은 `NOTION_TOKEN`, `NOTION_PAGE_IDS_JSON` 두 개다.
- `main`에 검토된 문서 변경이 반영되면 GitHub Actions가 자동 발행한다.
- `PUBLISH` workflow dispatch는 첫 발행과 장애 복구에만 사용한다.
- token과 page ID는 저장소, 문서, 로그에 기록하지 않는다.
