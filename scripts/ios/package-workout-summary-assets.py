"""Package the Android runtime catalog's canonical presets and matching first frames for iOS."""
import json
import shutil
import sys
from pathlib import Path


def package(assets, destination):
    source = json.loads((assets / "exercise_family_mapping_v1.json").read_text(encoding="utf-8"))
    pictures = assets / "exercise-images"
    images = json.loads((pictures / "manifest.json").read_text(encoding="utf-8"))["exercises"]
    destination.mkdir(parents=True, exist_ok=True)
    entries = {}
    families = source["families"]
    merges = {item["canonicalPresetId"]: item for item in source["canonicalAliasMerges"]}
    legacy_ids = {}

    def add(row, identifier, name, english, record_type):
        family = families[row["familyId"]]
        entry = {
            "name": name, "englishName": english or "", "aliases": [], "legacyIDs": [], "setupVariants": [],
            "primaryPartID": row.get("primarySubPart") or "",
            "equipmentVariant": (row.get("legacyEquipment") if "legacyExerciseId" in row
                                 else row["variant"].get("equipment")) or "",
            "metadata": {"id": identifier, "canonicalName": name, "bodyPart": family["defaultUiPart"],
                         "primaryPart": row.get("primarySubPartNameKo") or "",
                         "equipment": row.get("equipmentNameKo") or "", "recordType": record_type,
                         "defaultLoadState": row.get("defaultLoadState"), "allowedLoadStates": family["allowedLoadStates"],
                         "implementMultiplier": row.get("implementMultiplier", 1), "laterality": row.get("laterality")},
        }
        entries[identifier] = entry
        return entry

    for row in source["legacyExercises"]:
        if row.get("status") != "mapped":
            continue
        identifier = row["canonicalPresetId"]
        merge = merges.get(identifier, {})
        entry = entries.get(identifier) or add(row, identifier, merge.get("nameKo") or row["presetNameKo"],
                                                row.get("presetNameEn"), row["legacyRecordType"])
        entry["aliases"].extend([row.get("nameKo"), row.get("nameEn"), *merge.get("aliases", [])])
        entry["legacyIDs"].append(row["legacyExerciseId"])
        entry["setupVariants"].append([row["familyId"], row["canonicalVariantKey"]])
        legacy_ids[row["legacyExerciseId"]] = identifier
    for row in source["approvedPresets"]:
        if row["presetId"] not in entries:
            entry = add(row, row["presetId"], row["nameKo"], row.get("nameEn"), row["recordType"])
            entry["aliases"].extend(row.get("aliases", []))
        entries[row["presetId"]]["setupVariants"].append([row["familyId"], row["canonicalVariantKey"]])
    for alias in source["searchPresetAliases"]:
        target = alias.get("targetPreset")
        entry = entries.get(target) or entries.get(legacy_ids.get(target))
        if entry:
            entry["aliases"].append(alias["alias"])
    for identifier, entry in entries.items():
        entry["aliases"] = sorted({alias for alias in entry["aliases"] if alias})
        frames = next((images[key]["frames"] for key in [identifier, *entry["legacyIDs"]]
                       if images.get(key, {}).get("frames")), [])
        if frames:
            shutil.copyfile(pictures / frames[0]["file"], destination / (identifier + ".png"))
    (destination / "catalog.json").write_text(json.dumps(list(entries.values()), ensure_ascii=False), encoding="utf-8")


if __name__ == "__main__":
    package(Path(__file__).resolve().parents[2] / "app/src/main/assets-fallback", Path(sys.argv[1]))
