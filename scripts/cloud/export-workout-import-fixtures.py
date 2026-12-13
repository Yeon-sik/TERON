"""Run the isolated production exports and collect the strength and cardio documents from an emulator."""
import argparse
import json
import subprocess
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial")
    parser.add_argument("--package", default="com.yeonsik.fitnessapp")
    parser.add_argument("--install", action="store_true", help="Install the current debug and test APKs first")
    args = parser.parse_args()

    def adb(*command):
        return subprocess.check_output(["adb", "-s", args.serial, *command])

    if adb("shell", "getprop", "ro.kernel.qemu").strip() != b"1":
        raise SystemExit("The export fixture requires an emulator")
    if args.install:
        adb("install", "-r", "app/build/outputs/apk/debug/app-debug.apk")
        adb("install", "-r", "app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk")
    suite = "com.yeonsik.fitnessapp.feature.workout.data.AndroidWorkoutExportFixtureTest"
    result = adb("shell", "am", "instrument", "-w", "-e", "class", suite,
                 args.package + ".test/androidx.test.runner.AndroidJUnitRunner").decode("utf-8")
    if "OK (2 tests)" not in result:
        raise RuntimeError(result)
    directory = Path("build/parity")
    directory.mkdir(parents=True, exist_ok=True)
    for activity in ("workout", "cardio"):
        for suffix, expected_format in (("transfer-v2", "yeonsik.workout-transfer"),
                                        ("backup", "fitness-os.local-backup")):
            filename = f"android-{activity}-{suffix}.json"
            raw = adb("exec-out", "run-as", args.package, "cat", "cache/ios-workout-export/" + filename)
            if json.loads(raw)["format"] != expected_format:
                raise ValueError(f"Unexpected export format in {filename}")
            (directory / filename).write_bytes(raw)
            print(f"Collected {filename} ({len(raw)} bytes)")


if __name__ == "__main__":
    main()
