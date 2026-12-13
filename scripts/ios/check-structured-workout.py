"""Check the persisted synthetic workout created by the advanced iOS UI scenario."""
import json
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path


def check_structure(data):
    workout = next(item for item in data["history"] if item["title"].startswith("StructureLab-"))
    assert workout["sessionNote"] == "Training day" and workout.get("restEndsAt") is None
    first, partner = workout["exercises"]
    root, child = first["sets"][:2]
    assert first["setupNote"] == "Seat 4" and partner.get("setupNote") is None
    assert first["groupID"] == partner["groupID"] and first["groupTypeID"] == partner["groupTypeID"] == "compound"
    assert root["setTypeID"] == child["setTypeID"] == "drop" and root.get("dropParentSetID") is None
    assert root["id"] == child["dropParentSetID"] and root["id"] != child["id"]
    assert root["isCompleted"] and child["isCompleted"] and partner["sets"][0]["isCompleted"]
    assert partner["restSeconds"] == 600
    assert any(value == "Seat 4" for value in data["savedSetupNotes"].values())


def check_past(data):
    past = next(item for item in data["history"] if any(row["name"] == "StructurePastManual" for row in item["exercises"]))
    day = past["manualDay"]
    epoch = datetime(2001, 1, 1, tzinfo=timezone.utc)  # Foundation Codable Date reference
    start = (epoch + timedelta(seconds=past["startedAt"])).astimezone(timezone(timedelta(hours=9)))
    assert start.isoformat() == day + "T18:00:00+09:00" and past["completedAt"] - past["startedAt"] == 3600
    manual, = past["exercises"]
    assert manual.get("catalog") is None and manual["manualRecordType"] == "reps_only"
    assert manual["manualBodyPartID"] == "legs" and manual["manualEquipmentID"] == "kettlebell"
    assert manual["sets"][0]["isCompleted"] and manual["sets"][0]["reps"] == 12


if __name__ == "__main__":
    checks = {"structure": check_structure, "past": check_past}
    checks[sys.argv[1]](json.loads(Path(sys.argv[2]).read_text(encoding="utf-8")))
