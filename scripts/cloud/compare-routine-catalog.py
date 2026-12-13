"""Compare the persisted ordered routine, including the original exercise."""
import json
import sys
from pathlib import Path

expected = [
    {"id": "chest_barbell_flat_bench_press", "name": "바벨 플랫 벤치 프레스", "order": 1},
    {"id": "chest_machine_decline_chest_press", "name": "머신 디클라인 체스트 프레스", "order": 2},
]
android, ios = (json.loads(Path(path).read_bytes()) for path in sys.argv[1:])
if android != expected or ios != expected:
    raise SystemExit(f"Unexpected persisted routine: Android={android!r}, iOS={ios!r}")
print("Persisted routine matches on both platforms:", expected)
