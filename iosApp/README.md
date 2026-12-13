# TERON iOS

## GitHub Actions에서 iPhone용 IPA 받기

`KMP release readiness` 워크플로가 브랜치 푸시와 수동 실행에서 `macos-15`로 `iphoneos` Release 빌드를 수행한다. `arm64`와 Mach-O의 iOS 플랫폼을 검사하고, `Payload/YeonsikIosProof.app`을 `Yeonsik-Fitness-unsigned.ipa`로 압축한다. 서명이나 프로비저닝 프로파일은 Windows 설치 단계에서 생성한다.

1. GitHub에 로그인하고 [KMP release readiness](https://github.com/Yeon-sik/Yeonsik-Fitness-App/actions/workflows/kmp-release-readiness.yml)에서 원하는 브랜치의 푸시 또는 수동 실행을 연다.
2. **Artifacts**의 `fitness-ios-unsigned-ipa` ZIP을 내려받고 압축을 풀어 `.ipa`를 꺼낸다. 보관 기간은 14일이다. 같은 IPA를 재서명에 쓸 수 있으므로 Windows에 보관한다.
3. 무결성을 확인하려면 다운로드 폴더에서 `Get-FileHash .\Yeonsik-Fitness-unsigned.ipa -Algorithm SHA256`을 실행해 동봉된 `.ipa.sha256`의 해시와 비교한다.

공개 저장소의 표준 GitHub 호스팅 러너, Sideloadly, 무료 Apple 계정을 사용하는 경로다. CI에 Apple 계정, 기기 UDID, 인증서, 개인키를 등록할 필요가 없다. CI 산출물은 ARM64 실기기 빌드 증거다. 설치와 첫 실행은 iPhone에서 확인한다. [GitHub Actions 과금](https://docs.github.com/en/billing/concepts/product-billing/github-actions) · [Artifacts 다운로드](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/download-workflow-artifacts)

## Windows에서 설치와 재서명

1. Windows에 [Sideloadly 공식 다운로드](https://sideloadly.io/)와 공식 페이지에서 안내하는 웹 배포판 iTunes·iCloud를 설치한다.
2. iOS 16 이상 iPhone을 잠금 해제하고 데이터 전송이 되는 USB 케이블로 연결한다. iPhone에서 **이 컴퓨터를 신뢰**하고 Sideloadly에 기기가 표시되는지 확인한다.
3. Sideloadly에 `.ipa`를 끌어 놓는다. `Apple ID Sideload` 모드로 무료 Apple 계정을 입력하고 `Start`를 누른다. 암호와 2단계 인증 코드는 Windows의 Sideloadly에서만 처리한다. 최초 설치 때 사용한 계정과 `Change Bundle ID` 설정을 이후에도 유지한다. IPA의 원본 번들 ID는 `com.yeonsik.fitness.iosproof`다.
4. 필요한 경우 iPhone의 **설정 → 개인정보 보호 및 보안 → 개발자 모드**를 켜고 재시동한 다음 확인한다. 개발자를 신뢰하라는 메시지가 나오면 **설정 → 일반 → VPN 및 기기 관리**에서 해당 개발자 계정을 신뢰한다. 홈 화면에서 **TERON**를 실행한다.
5. 무료 프로비저닝은 발급일로부터 7일간 유효하다. 만료 전에 같은 Apple 계정과 동일한 최종 번들 ID로 앱 위에 다시 설치하거나 Sideloadly 자동 갱신을 사용한다. 갱신 시 iPhone에서 앱을 삭제하지 않는다. 재서명에는 이미 받은 IPA를 다시 사용할 수 있다.

[Sideloadly 설치 및 문제 해결](https://sideloadly.io/faq) · [Apple 개발자 모드](https://developer.apple.com/documentation/xcode/enabling-developer-mode-on-a-device) · [무료 Apple 계정 제한](https://developer.apple.com/help/account/basics/about-your-developer-account/)

## 첫 운동과 데이터 보존 확인

1. **피트니스 → 무산소 운동 → 루틴 만들기**에서 이름과 종목을 등록한다. 루틴을 열고 **운동 시작**을 누른다.
2. 첫 행에 중량·횟수·RIR을 입력하고 완료 칸을 누른다. 세트 번호를 누르면 kg/lb를 바꾸거나 입력을 취소할 수 있다. **세트 추가**로 만든 두 번째 행은 오른쪽 삭제 버튼으로 지운다.
3. 앱 전환기에서 앱을 종료하고 다시 열어 **진행 중**에서 첫 행을 확인한다. **운동 완료**를 누르면 **운동 요약**이 열린다. 예를 들어 100 lb × 10회·RIR 2로 한 세트를 완료했다면 표시 단위가 lb일 때 완료 세트는 1, 총 볼륨은 1,000 lb다. **기록에서 보기**를 누르고 방금 완료한 운동을 열어 원래 입력 단위·횟수·RIR을 확인한다.
4. 같은 Apple 계정과 최종 번들 ID로 Sideloadly에서 덮어 설치한다. 다시 실행해 **기록**에서 위 값을 비교하고, 새 루틴과 세트를 저장해 본다. 무료 프로비저닝 만료 전 갱신과 만료 후 갱신은 실행한 경우에만 각각 확인으로 기록한다.

데이터는 앱 컨테이너에 남는다. iPhone에서 앱을 삭제하면 운동 데이터도 삭제되며, 번들 ID를 변경하면 새 앱의 빈 저장소가 열린다. 설치 오류가 나면 기존 앱을 유지한 상태에서 계정과 번들 ID 설정을 확인한다. [Apple 앱 업그레이드 검증](https://developer.apple.com/library/archive/technotes/tn2319/) · [Sideloadly 자동 갱신](https://sideloadly.io/faq)

## 기존 Android 운동 기록 가져오기

1. Android에서 **설정 → 백업 및 복원 → 로컬 백업**으로 현재 사용자의 JSON을 저장한다. 루틴과 종목 순서, 드롭·슈퍼세트 관계, 운동 메모, 유산소 경로까지 옮길 때 이 파일을 사용한다. **설정 → 파일 내보내기 → 운동 전송 내보내기**에서 만든 v1·v2 JSON도 읽을 수 있다. 이 형식으로 옮길 수 있는 값은 내보낼 때 파일에 포함한 항목까지다.
2. JSON을 iPhone의 **파일** 앱으로 옮긴다. Fitness의 **설정 → 운동 가져오기 → JSON 파일 선택**을 열고 추가할 근력·유산소·루틴 수와 중복 수를 확인한 다음 **가져오기**를 누른다. iPhone에서 진행 중인 운동이 있는데 파일에도 진행 중 운동이 있으면 기존 운동을 먼저 마친 뒤 다시 시도한다.
3. **기록**에서 운동명과 날짜로 내역을 열고 원래 입력한 값과 단위를 확인한다. 이동한 루틴은 **피트니스 → 무산소 운동**, 진행 중 운동은 **피트니스**에서 열 수 있다. 같은 파일을 다시 선택하면 이미 가져온 기록은 중복으로 집계된다. Android에서 종료하지 않은 유산소는 iPhone에서 일시정지 상태로 이어 간다.

케이블로 복사할 때는 Finder 또는 Apple 기기의 **파일 → TERON**에 JSON을 넣는다. iPhone 파일 선택기에서 **나의 iPhone → TERON**를 열면 된다. 앱의 실제 운동 저장소는 별도의 Application Support 디렉터리에 있다.

## 루틴 없이 기록하거나 유산소 시작하기

- **피트니스 → 무산소 운동 → 루틴 없이 운동 시작**에서 카탈로그 종목을 추가하거나 직접 입력한다. 시간형 종목은 초, 보조·추가 중량 종목은 해당 부하 방식과 단위를 저장한다. 종목의 **운동 설정**에서 워밍업·드롭세트, 종목 연결, 기구 메모와 휴식 시간을 설정한다.
- **피트니스 → 유산소 운동**에서 활동·환경을 선택하고 시작한다. 운동 중 일시정지·재개, 실내 기구 거리와 심박 입력을 지원한다. GPS 경로는 위치 권한을 허용한 실외 활동에서 수집한다. 지난 운동은 **기록 → 기록 추가**에서 등록한다.

## iOS 구현 범위

- 루틴을 시작하고 종목을 열면 Android와 같은 Compose 입력 행에서 중량·횟수·RIR을 기록한다. 완료 체크와 세트 메뉴의 입력 저장·취소, 원래 입력 단위, 첫 세트 삭제 보호를 지원한다. iOS 숫자 키보드의 **다음**으로 옆 칸에 이동하고 마지막 칸의 **입력 저장**으로 기록한다. 시작 시 복사한 루틴 이름과 종목은 이후 루틴 편집과 독립적으로 보존한다.
- 기존 `iosArm64`와 `iosSimulatorArm64`가 빌드하는 정적 `YeonsikShared` 프레임워크의 `MassUnit`과 `WorkoutPerformanceCalculator`로 중량 환산과 Epley 추정 1RM을 계산한다. Xcode의 기존 `embedAndSignAppleFrameworkForXcode` 단계가 프레임워크를 연결한다.
- `WorkoutStore`는 `Library/Application Support/FitnessWorkout/workouts.json`에 루틴·진행 중 운동·완료 기록을 저장한다. 형식 v4는 세트 유형·부하·운동 연결과 Android 원본 식별자를 보존한다. v1·v2의 저장된 세트는 완료 상태로 이행하고, v3의 빈 세트와 완료 상태는 그대로 읽는다. v1에서 여러 운동이 공유했던 종목 ID는 세션별로 복원한다. 이행은 파일 전체를 읽고 검증한 뒤 원자적으로 저장한다. 유산소와 경로 지점은 `FitnessCardio/cardio.sqlite`에 저장한다.
- 하단 탭은 **메인·피트니스·기록·설정** 순서다. 체중 편집창·날짜 선택·기록 카드와 표시 설정은 공통 Compose 화면을 사용한다. **설정 → 표시**에서 킬로그램·파운드와 어둡게·밝게·기기 설정을 선택한다. 저장 단위는 kg이고 목록은 최근 20건이다.
- Android 운동 카탈로그와 운동 전송 파일 가져오기, 특수 세트 및 휴식 타이머, 식사·영양·보충제, GPS·지도는 후속 이식 범위다.

`기록 → 하루 운동 기록`에서 날짜를 선택하고 FLEEK CSV와 Apple 건강의 운동·심박을 가져올 수 있다. 같은 운동인지 확인한 뒤 `AI용 JSON 저장`을 누르면 그 날짜의 확정 세션과 확인 대기 건수가 포함된 파일을 저장한다. iPhone에서 Apple 건강을 읽으려면 설치된 앱의 서명에 HealthKit 권한이 포함돼야 한다. 사이드로드 검증에서는 설치 뒤 권한 요청과 실제 운동 조회까지 확인한다.

## 완료 운동 동기화

완료 근력 운동을 두 기기에서 볼 때는 iPhone의 **기록 → 동기화 계정**에서 Android 설정의 **영양 DB**와 같은 Fitness 프로젝트 주소·공개 키·계정으로 로그인한다. 양쪽 **기록 → 하루 운동 기록 → 완료 운동 기기 간 동기화**에서 날짜와 계정을 확인하고 **이 날짜 동기화**를 누른다. 받은 운동은 해당 날짜의 기록에 표시된다. 동기화 메모를 오프라인에서 저장하면 다음 전송에 반영된다. 워치 원본·연결 결정은 기기에서 관리한다. 서버 준비와 AI 조회 범위는 [Supabase 구성](../supabase/README.md)을 따른다.

## 체중 기록과 업데이트 확인

1. iPhone의 **메인 → 체중**, **피트니스 → 체중 기록** 또는 **기록 → 기록 추가 → 체중**에서 입력한다. **기록 → 체중 기록**에서 날짜별 카드를 열어 수정하거나 **이 기록 삭제**를 누를 수 있다.
2. 날짜 선택 중 돌아가면 달력부터 닫히고 편집 중인 값은 그대로 보인다. 편집창에서 취소하거나 돌아가면 저장 전 입력을 버린다.
3. 앱을 완전히 종료한 뒤 **기록 → 체중 기록**에서 값과 표시 단위를 확인한다. 빌드 297 위에 설치할 때는 Sideloadly의 같은 Apple 계정과 최종 번들 ID를 유지한다. **피트니스·기록**에서 진행 중 운동과 완료 이력을 확인한다.

iOS 체중 데이터는 `Library/Application Support/FitnessBody/body-metrics.json`에 저장된다. 같은 날 신규 등록은 가장 최근에 변경한 동일 날짜 기록의 ID를 유지한다. 체중은 기기별 로컬 저장을 사용한다. Android는 기존 `fitness_mvp.db`의 Room 조회·저장·삭제 경로를 사용한다. [공통 개발 기준](../docs/architecture/ANDROID_IOS_DEVELOPMENT.md)

## CI 검증 범위

| 확인 항목 | 확인 방법 |
| --- | --- |
| iPhone ARM64 바이너리 | `bash scripts/ios/package-device-ipa.sh`가 `iphoneos` Release를 빌드하고 패키지를 검사 |
| 시뮬레이터 재실행 | `bash scripts/ios/test-workout-simulator.sh`가 루틴과 테스트 세트를 만든 뒤 진행 중·완료 상태에서 앱을 종료하고 재실행 |
| 시뮬레이터 체중 | 날짜 선택·편집창 닫기, 등록·수정·삭제, 재실행 후 값 확인 |
| 시뮬레이터 덮어 설치 | 같은 iOS 시뮬레이터에서 앱을 덮어 설치하고 운동·체중 저장 파일의 SHA-256을 비교 |
| Android 파일 이관 | Android Room에서 생성한 백업·전송 파일을 XCTest로 가져와 세트와 GPS 경로를 다시 조회하고, 파일 선택기로 백업을 두 번 가져온 뒤 재실행해 이력을 확인 |
| iPhone 설치, 실행, 재서명 | Windows와 iPhone에서 위 설치 및 데이터 보존 절차를 직접 실행 |

Android 검증은 동일 워크플로의 Android 단위·빌드 및 에뮬레이터 작업에서 수행한다.

## 다음 이식 순서

[Android·iOS 공통화 마일스톤](../docs/architecture/KMP_MILESTONES.md)에 Android 설치본과의 통합 순서, 공통 화면·설정·연동의 범위, iPhone에서 확인할 완료 조건을 정리했다. 첫 운동 검증 경로는 피트니스 탭에서 시작해 일반 세트를 기록하고, 앱 재실행 후 운동을 완료한 다음 기록 상세로 돌아오는 흐름이다.
