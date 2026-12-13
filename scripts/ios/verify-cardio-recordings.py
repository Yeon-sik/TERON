"""Check the synthetic indoor workouts written by CardioRecordingTests in the simulator."""
import json
import sqlite3
import sys
from contextlib import closing
from pathlib import Path


def verify(file: Path) -> None:
    with closing(sqlite3.connect(file.resolve().as_uri() + "?mode=ro", uri=True)) as db:
        assert db.execute("PRAGMA integrity_check").fetchone() == ("ok",)
        assert db.execute("PRAGMA foreign_key_check").fetchall() == []
        rows = [(key, active, json.loads(payload)) for key, active, payload in
                db.execute("SELECT id,active,data FROM sessions")]
        for key, active, row in rows:
            assert key == row["id"] and active == (row["status"] != "completed")
        manual = [row for _, _, row in rows if row.get("activityID") == "rowing"
                  and row.get("durationMillis") == 1_200_000 and row.get("averageBpm") == 145
                  and row.get("manualMeters") == 3250]
        live = [row for _, _, row in rows if row.get("activityID") == "stair_stepper"
                and row["status"] == "completed" and row.get("sourceDate") is None]
        denied = [row for _, _, row in rows if row.get("activityID") == "walking" and
                  row.get("environmentID") == "outdoor" and row.get("gpsStatus") == "permission_missing"]
        assert len(manual) >= 1 and len(live) >= 1, "Missing native manual or completed indoor session"
        assert denied and denied[0]["status"] == "completed" and denied[0]["pointCount"] == 0
        assert db.execute("SELECT count(*) FROM fixes WHERE session=?", (denied[0]["id"],)).fetchone() == (0,)
        for row in [manual[0], live[0]]:
            assert row["status"] == "completed" and row["environmentID"] == "indoor"
            assert row["finishedAt"] >= row["startedAt"] and row["durationMillis"] >= 1000
            assert row.get("gpsMeters") is None and row["pointCount"] == 0
            assert db.execute("SELECT count(*) FROM fixes WHERE session=?", (row["id"],)).fetchone() == (0,)
        assert live[0].get("manualMeters") is None and live[0].get("averageBpm") is None
    print("Verified native cardio pause/resume/finish, missing measurements and 20 minutes / 3.25 km / 145 bpm in SQLite.")


if __name__ == "__main__":
    verify(Path(sys.argv[1]))
