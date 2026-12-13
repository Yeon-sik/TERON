#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
output="$PWD/build/audit-357"
mkdir -p "$output"
simulator="$(xcrun simctl list -j devices available | python3 -c '
import json, sys
rows = [(tuple(map(int,r.split(".iOS-")[1].split("-"))),d["udid"]) for r,ds in json.load(sys.stdin)["devices"].items() if ".iOS-" in r for d in ds if d["name"].startswith("iPhone")]
matches = [id for runtime,id in rows if runtime == (26, 2)]
print(max(rows)[1])')"
xcrun simctl bootstatus "$simulator" -b
xcrun simctl list devices | grep -E -- "-- iOS|$simulator" > "$output/simulator.txt"
xcodebuild -version >> "$output/simulator.txt"
args=(-project iosApp/iosApp.xcodeproj -scheme YeonsikIosProof -configuration Debug -destination "platform=iOS Simulator,id=$simulator" -derivedDataPath "$output/derived" -parallel-testing-enabled NO "ARCHS=$(uname -m)" CODE_SIGNING_ALLOWED=NO)
xcodebuild "${args[@]}" build-for-testing
run_case() {
    xcodebuild "${args[@]}" -resultBundlePath "$output/$1.xcresult" "-only-testing:YeonsikIosProofUITests/WorkoutFlowTests/$2" test-without-building
}
run_case prepare testPrepareTransfer
container="$(xcrun simctl get_app_container "$simulator" com.yeonsik.fitness.iosproof data)"
mkdir -p "$container/Documents"
cp iosApp/iosAppTests/Fixtures/android-workout-backup.json "$container/Documents/AndroidWorkoutFixture.json"
result=0
run_case import testImportAndroidBackupThroughFilesAndReopenHistory || result=1
run_case structure testDropGroupsNotesAndRestSurviveRelaunch || result=1
exit "$result"
