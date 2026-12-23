"""Package the Android runtime catalog's canonical presets and approved exercise frames for iOS."""
import json
import re
import shutil
import sys
from pathlib import Path


def picker_display_name(entry, alias_loads):
    # Mirror RuntimeExercisePreset.pickerDisplayName without changing persisted names.
    name = entry["name"]
    name_key = "".join(name.lower().split())
    labels = {}
    for alias in entry["aliases"]:
        if not re.search("[가-힣]", alias):
            continue
        load = alias_loads.get(alias)
        if load and load != entry["metadata"]["defaultLoadState"]:
            continue
        key = "".join(alias.lower().split())
        if key != name_key:
            labels.setdefault(key, alias)
    return f"{name} ({' / '.join(labels.values())})" if labels else name


def package(assets, destination):
    source = json.loads((assets / "exercise_family_mapping_v1.json").read_text(encoding="utf-8"))
    pictures = assets / "exercise-images"
    images = json.loads((pictures / "manifest.json").read_text(encoding="utf-8"))["exercises"]
    destination.mkdir(parents=True, exist_ok=True)
    muscle_assets = assets / "exercise_muscle"
    muscles = destination / "Muscles"
    muscles.mkdir(exist_ok=True)
    for asset in ("muscle-layers.json", "source/front-master.png", "source/back-master.png"):
        shutil.copyfile(muscle_assets / asset, muscles / Path(asset).name)
    entries = {}
    families = source["families"]
    merges = {item["canonicalPresetId"]: item for item in source["canonicalAliasMerges"]}
    legacy_ids = {}
    alias_loads = {}

    def add(row, identifier, name, english, record_type):
        family = families[row["familyId"]]
        entry = {
            "name": name, "englishName": english or "", "legacyIDs": [], "setupVariants": [],
            "familyID": row["familyId"], "familyName": family.get("nameKo") or family["nameEn"],
            "familyEnglishName": family.get("nameEn") or "", "aliases": [], "exactAliases": [],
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
        if identifier not in entries:
            entry = add(row, identifier, merge.get("nameKo") or row["presetNameKo"],
                        row.get("presetNameEn"), row["legacyRecordType"])
            entry["aliases"].extend([row.get("nameKo"), row.get("nameEn"), entry["name"],
                                     entry["englishName"], identifier, *merge.get("aliases", [])])
        entry = entries[identifier]
        entry["legacyIDs"].append(row["legacyExerciseId"])
        entry["setupVariants"].append([row["familyId"], row["canonicalVariantKey"]])
        legacy_ids[row["legacyExerciseId"]] = identifier
    for row in source["approvedPresets"]:
        if row["presetId"] not in entries:
            entry = add(row, row["presetId"], row["nameKo"], row.get("nameEn"), row["recordType"])
            entry["aliases"].extend([entry["name"], entry["englishName"], row["presetId"], *row.get("aliases", [])])
        entries[row["presetId"]]["setupVariants"].append([row["familyId"], row["canonicalVariantKey"]])
    for alias in source["searchPresetAliases"]:
        target = alias.get("targetPreset")
        identifier = target if target in entries else legacy_ids.get(target) or legacy_ids.get(alias.get("legacyId"))
        if identifier in entries:
            value = alias["alias"].strip()
            entries[identifier]["aliases"].append(value)
            entries[identifier]["exactAliases"].append(value)
            if alias.get("defaultLoadState"):
                alias_loads.setdefault(identifier, {})[value] = alias["defaultLoadState"]
    # Match Android's family preview policy before any search or equipment filtering.
    defaults = {ref["familyId"]: ref.get("illustrationKey") or ref.get("legacyExerciseId")
                for ref in source["imageIdentity"]["familyDefaults"]}
    previews = {}
    for identifier, entry in entries.items():
        # Preserve the Android LinkedHashSet order for Korean labels.
        entry["aliases"] = list(dict.fromkeys(a.strip() for a in entry["aliases"] if a and a.strip()))
        entry["displayName"] = picker_display_name(entry, alias_loads.get(identifier, {}))
        image = next((images[key] for key in [identifier, *entry["legacyIDs"]]
                      if images.get(key, {}).get("frames")), None)
        if image:
            # Lists and completed workouts only read frame zero. No image is regenerated.
            frames = image["frames"]
            entry["frameDurationsMs"] = [max(1, int(frame.get("durationMs", 1000))) for frame in frames]
            for index, frame in enumerate(frames):
                target = destination if index == 0 else destination / "Motion" / str(index)
                target.mkdir(exist_ok=True, parents=True)
                shutil.copyfile(pictures / frame["file"], target / (identifier + ".png"))
            family = entry["familyID"]
            keys = (image["exerciseId"], image["slug"], *image.get("lookupKeys", []))
            if family not in previews or defaults.get(family) in keys:
                previews[family] = identifier
    for identifier in previews.values():
        entries[identifier]["isFamilyPreview"] = True
    (destination / "catalog.json").write_text(json.dumps(list(entries.values()), ensure_ascii=False), encoding="utf-8")


if __name__ == "__main__":
    package(Path(__file__).resolve().parents[2] / "app/src/main/assets-fallback", Path(sys.argv[1]))
