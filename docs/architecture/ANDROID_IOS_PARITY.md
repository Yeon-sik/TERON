# Android 기준 iOS 기능 및 검증 대조표

[공통 개발 기준](ANDROID_IOS_DEVELOPMENT.md)과 [Android 화면 목록](../../app/src/main/java/com/yeonsik/fitnessapp/state/FitnessScreen.java)을 함께 본다. Android 기준은 `27ce362f`와 이 브랜치에서 양쪽에 반영한 공통 수정이다. 식단의 작성·영양·상품·가격 연결은 이번 범위에서 제외했다. 기존 식단 읽기와 기록 원문은 유지한다.

## 화면별 수용 조건

아래 18행은 진입점 목록이다. 행 수로 기능 완성도나 검증 통과율을 계산하지 않는다. Android의 `ComposeAppScreen`에 연결된 동작, 실제 저장 경로와 iOS의 대응 진입점을 나란히 확인한다. 각 행에는 소스가 구현해야 하는 동작과 기기나 환경에 따라 확인할 지점을 적었다. 새 화면을 추가하거나 이름을 바꾸면 [경계 테스트](../../scripts/tests/platform-boundaries.test.mjs)가 이 표의 누락과 중복을 검사한다.

| 화면 | 같은 입력에서 확인할 결과 | 공통 기준과 iOS 진입점 | 남은 확인 또는 차이 |
| --- | --- | --- | --- |
| `HOME` | 진행 운동 복귀, 체중 바로 입력, 활동 기간 이동, 날짜 팝업에서 해당 기록 열기 | HomeContent, HomeActivityPreview, ContentView | 자정 전환, 날짜별 빈 값과 흐린 화면 대비 |
| `WORKOUT` | 무산소·유산소 구분, 진행 운동 중복 시작 차단, 체중과 하루 운동 열기 | DashboardController, DailyWorkoutView | 재진입, 권한 복귀 및 탭 제스처 |
| `STRENGTH` | 루틴·자유 운동, 과거 날짜와 시작·종료 시각, 기존 세션 복귀 | ManualPastPeriod, StrengthEntryViews, StrengthSession | 날짜가 바뀌는 세션과 중복 터치 |
| `CARDIO` | 최근 종목, 검색, 실내·실외와 과거 운동 입력 | CardioWorkoutView, IosCardioHost | 실내에서 위치 권한을 요청하지 않는지 확인 |
| `ROUTINE_ADD` | 한글·영문 검색, 최근 사용순·이름순, 기구·부위, 근육 지도, 변형 선택과 추가 대기 | CatalogIndex, CatalogFilterRows, CatalogMuscleMap, IosCatalogPicker | 실제 기기에서 앞·뒷면 터치와 경계선 hit test |
| `ROUTINE_DETAIL` | 복제·이름 변경·삭제, 이력, 추가, 빈 루틴 시작 차단 | RoutinePreview, RoutineView, IosExerciseHistory | 자유 운동과 저장 루틴 구분, 원본 ID와 순서 보존 |
| `WORKOUT_SESSION` | 진행 중 쓰기, 종목 이동·추가, 메모, 휴식, 워치 검토, 완료·취소 | ActiveWorkoutView, WorkoutStore, RecordWatchPanel | 강제 종료 후 재개, 빠른 저장 순서 |
| `WORKOUT_EXERCISE_DETAIL` | 단위·횟수·시간·RIR, 드롭·그룹, 직전 세트 참조, 교체, 메모 | IosSetEditor, SetTableController, WorkoutSetGuidance | 부하 불일치와 포커스, 운동 중에만 검수 프레임을 재생하고 목록·기록과 iOS 동작 줄이기에서는 정지 |
| `WORKOUT_EXERCISE_ADD` | 추가·교체·수동 종목 연결 구분, 동일 preset 처리 | CatalogBrowser, CatalogSelection, RoutineCatalogController | 취소 시 원본과 작성 중인 세트 보존 |
| `WORKOUT_SUMMARY` | 부위·세트·볼륨·시간, 이전 루틴 비교, 상세 열기·루틴 저장 | CompletedWorkoutSummary, WorkoutCompletionSummaryView | 완료 직후와 재조회 합계 대조 |
| `CARDIO_SESSION` | 실내 거리·심박, GPS, 일시정지·재개·취소와 완료 | CardioSessionSnapshot, CardioTracking, IosCardioHost | Android 서비스 알림과 iOS 백그라운드 위치 수명·복귀는 별도 검증 |
| `CARDIO_SUMMARY` | 완료 기록, 경로 구간·누락, 재조회, 경로와 함께 삭제 | IosCardioSummary, CardioSummaryView | Android 지도와 MapKit에서 실제 좌표·끊긴 구간 대조 |
| `MEALS` | 식단 작성·수정·영양·가격 | 이번 요청 제외 | 기존 조회 데이터 보존 |
| `SUPPLEMENTS` | 일반 진입을 찾지 못한 잔존 화면 | Android LegacyHealthSupplementReader와 HealthTrace 이관 | 식단과 구별한다. iOS에는 Android 이전 건강 6개 테이블과 전용 내보내기가 없다. 신규 복용 기록 소유자는 HealthTrace다. |
| `RECORDS` | 월요일 시작 42칸, 선택일 운동·부위·체중, 시트 닫고 상세 이동, 체중 수정·삭제 | RecordPresentation, WorkoutHistoryView, BodyMetricsEditorDialog | 같은 날짜 ID, 시간대·윤년, Memo 읽기 전용 행 |
| `STATISTICS` | 7·30·90일, 이전 기간, 일부 주, 실제 0과 미기록, 체중·종목별 변화와 수치 선택 | StatisticsTrends, StatisticsChartProjection, RecordInsightsView | 운동 원본과 서버 요약의 필드 차이, 단위 변경 |
| `DEVELOPMENT` | 신체·목표·수분·준비도, 같은 조건의 최근 수행 비교, 세트 제안·운동 진입, 근거 상세 | TrainingProgressAnalyzer, TrainingEvidenceRules, ProgressReportView, DevelopmentSettings | 수면 등 소유하지 않은 항목은 추정하지 않는다. 기존 규칙과 출처의 이식이며 의학적 검증은 별도다. |
| `SETTINGS` | 테마·단위, 계정, 수동 동기화, 백업·복원, 전송·CSV·FLEEK, 활동 검토함 | IosDisplaySettings, SettingsFiles, WorkoutCloudSession, InformationInboxView | 아래의 계정·파일·원본 소유권 확인 |

## 소유권과 병렬 작업

| 범위 | 수정 위치와 책임 | 다른 담당자와 합의할 지점 |
| --- | --- | --- |
| 공통 | `shared/src/commonMain`의 Kotlin 모델, 검증, 상태 전이, 조회 계산 및 공용 Compose 화면. 과거 패키지명 `fitnessapp`도 이 소스 세트 안이면 공통이다. | 입력과 결과, 누락·취소·재시도, 오류와 이벤트를 먼저 공통 테스트에 고정한다. |
| Android | `app/src/main`, `shared/src/androidMain`에서 Room·기존 SQLite, Keystore, Activity, 권한·서비스·파일 선택, 지도, Compose 호스트를 담당한다. | 기존 DB·마이그레이션·소유자·등록 ID를 유지한다. |
| iOS | `shared/src/iosMain`의 KMP 연결과 `iosApp/iosApp`의 SwiftUI, UIKit, Keychain, 파일·SQLite, Core Location과 MapKit을 담당한다. | `NativeProductTabs`가 탭과 제스처를, `WorkoutHistoryView`가 달력과 상세 이동을 담당한다. 새 Swift 파일은 앱·단위·UI 대상 중 해당하는 곳에 한 번만 등록한다. |
| 워치 | 공통 `dailyworkout`에서 후보·시간 겹침·수동 연결·해제·원본 보존을 처리한다. Android는 HealthConnectWorkoutReader와 HealthConnectDailyWorkoutReader, iOS는 AppleHealthWorkoutReader가 OS 접근을 담당한다. | 두 쪽 모두 휴대폰 건강 저장소에서 읽는다. 기록 제공 앱과 워치 모델을 동일시하지 않는다. 별도 watchOS·Wear OS 앱과 직접 페어링은 현재 Android 기준에도 없다. |

한 기능의 두 호스트가 공통 함수를 함께 호출할 때만 그 동작을 공통화로 본다. 화면을 열고 닫는 방식, 권한 위임과 지도 렌더링은 플랫폼별로 개발한다. 상위 탭·기록에서의 연결, Xcode 프로젝트 등록, 파일 포맷 버전은 통합 담당자가 한 번에 검토한다. SwiftUI와 Android가 따로 조립하는 화면, Java의 Android 전송 코드와 Swift 변환기는 같은 합성 입력과 결과를 회귀 검사해야 한다.

## 저장과 복원 경계

- 로컬 원본, Memo 조회본, 완료 근력 운동 동기화와 개발용 SOMA 계정을 구분한다. iOS Memo 프로젝트는 기존 지정 대상에 한정한다. iOS SOMA는 명시적으로 활성화한 Debug 시뮬레이터 개발 경로다. 연결 저장·가입과 운영 계정 격리 검증을 구분한다.
- iOS 전용 백업과 Android Room 백업, 운동 전송 v2, 요약 CSV는 서로 다른 형식이다. iOS 백업에는 경로가 포함될 수 있다. 내보내기 전 포함 범위와 평문 파일임을 표시한다. 저장소별로 적용하므로 일부 단계가 실패하면 같은 파일로 재시도한다. 진행 중 유산소는 일시 정지로 복원한다.
- iOS 백업 v2는 반영된 원문의 중복 방지 식별자만 포함한다. 원문·초안·승인 양식, 계정, 건강 앱 원본과 하루 운동 검토 내역은 제외한다. v1과 Android 파일에 없는 승인 이력, 원본 출처가 사라진 과거 전송 ID는 복구할 수 없다. 수동 종목만 있어 v2로 표현할 수 없는 세션은 생략 건수를 보여 준다.
- 활동 검토함은 사용자 검토 후 원문과 정정을 구분해 운동·체중만 반영한다. 파일로 받는 경로와 Android 전용 앱 간 전달은 별개다. 이전 건강 자료는 해당 원본이 남은 Android에서 HealthTrace 이관 절차를 사용한다. 빈 iOS 테이블을 만들어 이전 완료로 처리하지 않는다.

## 검증 기록

- [홈 공통 화면](https://github.com/Yeon-sik/TERON/actions/runs/50982881026)과 [체중 수정·재실행](https://github.com/Yeon-sik/TERON/actions/runs/51246995801)은 각각 `deeb3615`, `f4c2ebb3`의 결과다. 후속 커밋은 해당 SHA의 Actions 결과를 별도로 확인한다.
- `node --test scripts/tests/platform-boundaries.test.mjs`는 소스 의존성, 화면 목록 및 Xcode 대상 누락을 검사한다. `testDebugUnitTest assembleDebug :shared:testAndroid :app:assembleDebugAndroidTest`는 호스트 테스트와 빌드를 확인한다. APK 생성은 기기 실행 증거에 포함하지 않는다.
- Android는 연결된 실기기의 분리된 테스트 패키지로만 검증한다. iOS는 GitHub Actions의 Simulator에서 합성 기록으로 실행한다. 재실행과 덮어 설치, 권한 거절·부분 읽기, 실제 워치·GPS, 운영 서버·서명 검증은 관측한 항목만 완료로 표시한다.
