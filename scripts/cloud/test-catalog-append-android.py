"""Exercise the production Android picker across process restarts on the core suite's emulator."""
import json
import os
from pathlib import Path
import sqlite3
import subprocess
import tempfile
from contextlib import closing


def adb(*args):
    return subprocess.check_output(["adb", "-s", os.environ["ANDROID_SERIAL"], *args])


app = "com.yeonsik.fitnessapp"
if adb("shell", "getprop", "ro.kernel.qemu").strip() != b"1":
    raise SystemExit("This regression requires a disposable emulator")


def run_case(method):
    result = adb("shell", "am", "instrument", "-w", "-e", "catalogFixture", "true", "-e", "class",
                 "com.yeonsik.fitnessapp.feature.routine.ui.CatalogAppendFlowTest#" + method,
                 app + ".test/androidx.test.runner.AndroidJUnitRunner").decode()
    if "OK (1 test)" not in result:
        raise RuntimeError(result)


def snapshot():
    adb("shell", "am", "force-stop", app)
    with tempfile.TemporaryDirectory() as temp:
        path = Path(temp, "fitness_mvp.db")
        for suffix in ("", "-wal"):
            remote = "databases/" + path.name + suffix
            if suffix and path.name + suffix not in adb("shell", "run-as", app, "ls", "databases").decode().split():
                continue
            Path(str(path) + suffix).write_bytes(adb("exec-out", "run-as", app, "cat", remote))
        with closing(sqlite3.connect(path)) as con:
            con.row_factory = sqlite3.Row
            def rows(sql, args):
                return [dict(row) for row in con.execute(sql, args)]
            routine, = rows("SELECT id FROM routines WHERE name=? AND user_id=?", ("CatalogBench", "local-user"))
            definitions = rows("SELECT * FROM routine_exercises WHERE routine_id=? ORDER BY order_index", (routine["id"],))
            record, = rows("SELECT * FROM workout_records WHERE json_extract(metadata,'$.routine_id')=? AND json_extract(metadata,'$.status')='completed'", (routine["id"],))
            exercise, = rows("SELECT * FROM workout_exercises WHERE record_id=?", (record["id"],))
            logged_set, = rows("SELECT * FROM workout_sets WHERE workout_exercise_id=?", (exercise["id"],))
            return definitions, (record, exercise, logged_set)


adb("install", "-r", "app/build/outputs/apk/debug/app-debug.apk")
adb("install", "-r", "app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk")
run_case("prepareCompletedWorkout")
original, history = snapshot()
run_case("selectOneCatalogExercise")
adb("shell", "am", "force-stop", app)
run_case("reopenEditedRoutine")
edited, after_history = snapshot()
assert len(original) == 1 and len(edited) == 2 and edited[:-1] == original
assert history == after_history, "Completed Android workout, exercise or set changed"
result = [{"id": row["exercise_id"], "name": row["name_ko"], "order": row["order_index"]} for row in edited]
Path("build/parity").mkdir(parents=True, exist_ok=True)
Path("build/parity/catalog-android.json").write_text(json.dumps(result, ensure_ascii=False), encoding="utf-8")
print("Android persisted catalog after restart:", result)
