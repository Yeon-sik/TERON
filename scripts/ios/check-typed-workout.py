"""Verify the on-disk iOS workout produced by the timed and assisted set UI test."""
import json
import math
import sys
from pathlib import Path


def check(data):
    assert data.get("inProgress") is None, "The typed workout is still active"
    workouts = [row for row in data["history"] if row["title"] == "루틴 없이 운동" and [
        (exercise.get("catalog") or {}).get("id") for exercise in row["exercises"]
    ] == ["abs_bodyweight_plank", "back_machine_assisted_pull_up"]]
    assert len(workouts) == 1, "Expected exactly one completed plank and assisted pull-up workout"
    workout = workouts[0]
    assert workout.get("routineID") is None and workout["completedAt"]
    plank, pullup = workout["exercises"]
    assert plank["catalog"]["recordType"] == "time"
    assert pullup["catalog"]["recordType"] == "assisted_weight_reps"
    timed, = plank["sets"]
    assisted, = pullup["sets"]
    assert timed["id"] != assisted["id"] and timed["isCompleted"] and assisted["isCompleted"]
    assert timed["durationSeconds"] == 45 and timed["loadStateID"] == "bodyweight"
    assert all(timed.get(field) is None for field in ("reps", "rir", "inputWeight", "weightKg", "addedWeightKg", "assistedWeightKg"))
    assert assisted["reps"] == 8 and assisted["loadStateID"] == "assisted"
    assert assisted["inputWeight"] == 35 and assisted["unit"] == "lb"
    assert math.isclose(assisted["assistedWeightKg"], 15.87573295, rel_tol=0, abs_tol=1e-9)
    assert all(assisted.get(field) is None for field in ("rir", "durationSeconds", "weightKg", "addedWeightKg"))


if __name__ == "__main__":
    check(json.loads(Path(sys.argv[1]).read_text(encoding="utf-8")))
    print("Verified persisted 45-second plank and 35 lb assisted pull-up (8 reps) in the iOS workout store.")
