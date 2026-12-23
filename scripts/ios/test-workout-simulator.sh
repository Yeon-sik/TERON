#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/../.."
output="$PWD/build/ios-sideload"
derived_data="$output/SimulatorDerivedData"
bundle_id='com.yeonsik.fitness.iosproof'
app="$derived_data/Build/Products/Debug-iphonesimulator/YeonsikIosProof.app"
mkdir -p "$output"

simulator="$(xcrun simctl list -j devices available | python3 -c '
import json, sys

iphones = []
for runtime, devices in json.load(sys.stdin)["devices"].items():
    if ".iOS-" not in runtime:
        continue
    version = tuple(int(part) for part in runtime.split(".iOS-", 1)[1].split("-"))
    if version[0] < 16:
        continue
    for device in devices:
        if device["name"].startswith("iPhone"):
            iphones.append((device["state"] == "Booted", version, device["name"], device["udid"]))
if not iphones:
    sys.exit("No available iOS 16+ iPhone simulator")
print(max(iphones)[-1])
')"

# Boot explicitly so XCTest can reuse an already running device.
xcrun simctl bootstatus "$simulator" -b
rename_case='YeonsikIosProofUITests/WorkoutFlowTests/testRoutineRenamePreservesCompletedWorkout'
run_tests() {
    local phase="$1"
    shift
    if ! xcodebuild \
        -project iosApp/iosApp.xcodeproj \
        -scheme YeonsikIosProof \
        -configuration Debug \
        -destination "platform=iOS Simulator,id=$simulator" \
        -derivedDataPath "$derived_data" \
        -resultBundlePath "$output/WorkoutSmoke-$phase-$(date +%s).xcresult" \
        -parallel-testing-enabled NO \
        ARCHS="$(uname -m)" \
        CODE_SIGNING_ALLOWED=NO "$@"; then
        xcrun simctl bootstatus "$simulator" -b || true
        xcrun simctl spawn "$simulator" log show --last 10m --style compact \
            --predicate 'process == "YeonsikIosProof" AND eventMessage CONTAINS "Uncaught Kotlin exception"' || true
        return 1
    fi
}
catalog_case='YeonsikIosProofUITests/WorkoutFlowTests/testCatalogAppendPreservesCompletedWorkout'
development_case='YeonsikIosProofUITests/WorkoutFlowTests/testDevelopmentSettingsPersistAndCancelKeepsTarget'
typed_case='YeonsikIosProofUITests/WorkoutFlowTests/testTimedAndAssistedSetsSurviveRelaunch'
structure_case='YeonsikIosProofUITests/WorkoutFlowTests/testDropGroupsNotesAndRestSurviveRelaunch'
past_case='YeonsikIosProofUITests/WorkoutFlowTests/testPastManualExerciseSurvivesRelaunch'
cardio_case='YeonsikIosProofUITests/CardioRecordingTests'
import_case='YeonsikIosProofUITests/WorkoutFlowTests/testImportAndroidBackupThroughFilesAndReopenHistory'
records_path() {
    local container
    container="$(xcrun simctl get_app_container "$simulator" "$bundle_id" data)" || return
    [[ -n "$container" ]] || return 1
    printf '%s/Library/Application Support/%s\n' "$container" "$1"
}

# Each feature starts from the same synthetic completed session. A failed interaction
# cannot leave an active workout behind for the next XCTest invocation.
checkpoint="$output/workout-after-catalog.json"
run_feature() {
    local phase="$1" selector
    xcrun simctl bootstatus "$simulator" -b || return 1
    xcrun simctl terminate "$simulator" "$bundle_id" >/dev/null 2>&1 || true
    cp "$checkpoint" "$(records_path FitnessWorkout/workouts.json)" || return 1
    case "$phase" in
        import)
            local container documents
            container="$(xcrun simctl get_app_container "$simulator" "$bundle_id" data)" || return 1
            [[ -n "$container" ]] || return 1
            documents="$container/Documents"
            mkdir -p "$documents" || return 1
            cp iosApp/iosAppTests/Fixtures/android-workout-backup.json "$documents/AndroidWorkoutFixture.json" || return 1
            selector="$import_case" ;;
        development) selector="$development_case" ;;
        typed) selector="$typed_case" ;;
        structure) selector="$structure_case" ;;
        past) selector="$past_case" ;;
        cardio) selector="$cardio_case" ;;
        *) echo "Unknown simulator test phase: $phase" >&2; return 2 ;;
    esac
    run_tests "$phase" "-only-testing:$selector" test-without-building || return 1
    xcrun simctl bootstatus "$simulator" -b || return 1
    case "$phase" in
        import)
            local records digest
            records="$(records_path FitnessWorkout/workouts.json)" || return 1
            python3 - "$checkpoint" "$records" iosApp/iosAppTests/Fixtures/android-workout-backup.json <<'PY' || return 1
import json, sys
from pathlib import Path

before, after, backup = (json.loads(Path(path).read_bytes()) for path in sys.argv[1:])
android, = backup["tables"]["workout_records"]
imported, = [row for row in after["history"] if row.get("importSource", {}).get("recordID") == android["id"]]
assert [row for row in after["history"] if row["id"] != imported["id"]] == before["history"]
assert [r for r in after["routines"] if r.get("importedID") is None] == before["routines"]
assert {s["sourceSetID"] for ex in imported["exercises"] for s in ex["sets"]} == {
    s["id"] for s in backup["tables"]["workout_sets"]
}
PY
            digest="$(shasum -a 256 "$records" | cut -d ' ' -f 1)" || return 1
            xcrun simctl install "$simulator" "$app" || return 1
            records="$(records_path FitnessWorkout/workouts.json)" || return 1
            [[ "$digest" == "$(shasum -a 256 "$records" | cut -d ' ' -f 1)" ]] || return 1
            echo 'Verified the Android set identities, original iPhone history and byte-for-byte preservation after reinstall.'
            ;;
        development)
            python3 - "$checkpoint" "$(records_path FitnessWorkout/workouts.json)" <<'PY' || return 1
import json, sys
from pathlib import Path

before, after = (json.loads(Path(path).read_bytes()) for path in sys.argv[1:])
assert before == after, "Discarding the proposed session must preserve all workout history and routine definitions"
PY
            ;;
        typed) python3 scripts/ios/check-typed-workout.py "$(records_path FitnessWorkout/workouts.json)" ;;
        structure|past) python3 scripts/ios/check-structured-workout.py "$phase" "$(records_path FitnessWorkout/workouts.json)" ;;
        cardio) python3 scripts/ios/verify-cardio-recordings.py "$(records_path FitnessCardio/cardio.sqlite)" ;;
    esac
}

phase="${1:-all}"
if [[ "$phase" != baseline && "$phase" != all ]]; then
    run_feature "$phase"
    exit
fi

run_tests workout "-skip-testing:$development_case" "-skip-testing:$rename_case" "-skip-testing:$catalog_case" "-skip-testing:$typed_case" \
    "-skip-testing:$structure_case" "-skip-testing:$past_case" "-skip-testing:$cardio_case" "-skip-testing:$import_case" test

# Xcode can shut down the simulator after testing. Container lookup requires it to be booted.
xcrun simctl bootstatus "$simulator" -b
records="$(records_path FitnessWorkout/workouts.json)"
body_records="$(records_path FitnessBody/body-metrics.json)"
python3 - "$records" "$body_records" "$output/ios.json" <<'PY'
import json
import math
import sys
from pathlib import Path

data = json.loads(Path(sys.argv[1]).read_text())
workout = data["history"][0]
logged_set = workout["exercises"][0]["sets"][0]
assert data["schemaVersion"] == 4 and data.get("inProgress") is None
exercise = workout["exercises"][0]
assert len(exercise["sets"]) == 1 and logged_set["isCompleted"] is True
assert exercise["id"] != exercise["routineExerciseID"]
assert workout["routineID"] in {routine["id"] for routine in data["routines"]}
assert logged_set["unit"] == "lb" and logged_set["inputWeight"] == 100
assert logged_set["reps"] == 10 and logged_set["rir"] == 2
assert math.isclose(logged_set["weightKg"], 45.359237)
completed = [row for item in workout["exercises"] for row in item["sets"] if row["isCompleted"]]
assert workout["completedAt"] is not None
Path(sys.argv[3]).write_text(json.dumps({
    "title": workout["title"], "exercise": exercise["name"], "status": "completed",
    "catalogId": exercise["catalog"]["id"], "primaryPart": exercise["catalog"]["primaryPart"],
    "equipment": exercise["catalog"]["equipment"],
    "completedSets": len(completed), "setIndex": exercise["sets"].index(logged_set) + 1,
    "inputWeight": logged_set["inputWeight"], "unit": logged_set["unit"], "weightKg": logged_set["weightKg"],
    "reps": logged_set["reps"], "rir": logged_set["rir"],
    "volumeKg": sum((row.get("weightKg") or 0) * (row.get("reps") or 0) for row in completed)
}), encoding="utf-8")
body = json.loads(Path(sys.argv[2]).read_text())
assert body["schemaVersion"] == 1
assert math.isclose(body["owners"]["ios-local"]["entries"][0]["weightKg"], 72.75)
PY

before="$(shasum -a 256 "$records" | cut -d ' ' -f 1)"
body_before="$(shasum -a 256 "$body_records" | cut -d ' ' -f 1)"
xcrun simctl install "$simulator" "$app"
reinstalled_records="$(records_path FitnessWorkout/workouts.json)"
reinstalled_body_records="$(records_path FitnessBody/body-metrics.json)"
after="$(shasum -a 256 "$reinstalled_records" | cut -d ' ' -f 1)"
body_after="$(shasum -a 256 "$reinstalled_body_records" | cut -d ' ' -f 1)"
[[ "$before" == "$after" ]]
[[ "$body_before" == "$body_after" ]]
xcrun simctl launch "$simulator" "$bundle_id"
python3 scripts/ios/test-workout-store-migration.py "$simulator" "$bundle_id" "$reinstalled_records"
echo 'Workout and body stores preserved byte-for-byte after simulator install over existing app.'

# The first phase leaves a real completed workout. Compare the entire store across a UI rename.
cp "$reinstalled_records" "$output/workout-before-rename.json"
run_tests rename "-only-testing:$rename_case" test-without-building
xcrun simctl bootstatus "$simulator" -b
python3 - "$output/workout-before-rename.json" "$(records_path FitnessWorkout/workouts.json)" <<'PY'
import json
import sys
from pathlib import Path

before, after = (json.loads(Path(path).read_bytes()) for path in sys.argv[1:])
workout, = [record for record in before["history"] if record["title"] == "ParityBench"]
routine, = [entry for entry in before["routines"] if entry["id"] == workout["routineID"]]
assert routine["name"] == workout["title"] and workout["completedAt"] is not None
routine["name"] = "ParityBench Edited"
assert before == after, "Renaming a routine must change only that routine's name in the stored workout data"
print("Routine rename survived relaunch. All historical workouts, exercise instances and sets matched the pre-edit store.")
PY
cp "$(records_path FitnessWorkout/workouts.json)" "$output/workout-before-catalog.json"
run_tests catalog "-only-testing:$catalog_case" test-without-building
xcrun simctl bootstatus "$simulator" -b
python3 - "$output/workout-before-catalog.json" "$(records_path FitnessWorkout/workouts.json)" "$output/catalog-ios.json" <<'PY'
import json
import sys
from pathlib import Path

before, after = (json.loads(Path(path).read_bytes()) for path in sys.argv[1:3])
routine, = [row for row in before["routines"] if row["name"] == "ParityBench Edited"]
updated, = [row for row in after["routines"] if row["id"] == routine["id"]]
projection = [{"id": row["catalog"]["id"], "name": row["catalog"]["canonicalName"], "order": i}
              for i, row in enumerate(updated["exercises"], start=1)]
added = updated["exercises"].pop()
assert added["catalog"]["id"] == "chest_machine_decline_chest_press"
assert added["id"] not in {row["id"] for row in routine["exercises"]}
assert before == after, "Appending must preserve existing routines, completed exercises and sets"
Path(sys.argv[3]).write_text(json.dumps(projection, ensure_ascii=False), encoding="utf-8")
print("iOS persisted catalog after restart:", projection)
PY
cp "$(records_path FitnessWorkout/workouts.json)" "$checkpoint"
[[ "$phase" == baseline ]] && exit 0
failed=()
for feature in development import typed structure past cardio; do
    run_feature "$feature" || failed+=("$feature")
done
if (( ${#failed[@]} )); then echo "Failed simulator tests: ${failed[*]}" >&2; exit 1; fi
