import Foundation

extension AndroidWorkoutImport {
    static func backup(_ root: AndroidRow) throws -> WorkoutImportBatch {
        guard let version = try root.integer("databaseVersion"), (1...62).contains(version),
              let tables = root["tables"] as? AndroidRow else { throw WorkoutImportError("지원하지 않는 Android DB 버전입니다.") }
        _ = try root.required("exportedAt")
        // The Android exporter selects one owner then removes user_id from every workout table.
        func table(_ name: String, optional: Bool = false) throws -> [AndroidRow] {
            if optional && tables[name] == nil { return [] }
            let rows = try tables.objects(name)
            for row in rows where row["user_id"] != nil || row["owner_id"] != nil {
                throw WorkoutImportError("소유자가 섞인 백업입니다. Android 앱에서 사용자별로 다시 내보내 주세요.")
            }
            return try rows.filter { try $0.string("deleted_at") == nil }
        }
        let records = try table("workout_records")
        let exercises = try table("workout_exercises")
        let sets = try table("workout_sets")
        let routines = try table("routines")
        let routineRows = try table("routine_exercises")
        let links = try table("workout_manual_exercise_links", optional: true)
        let notes = try table("workout_setup_notes", optional: true)
        let tombstones = try Set(tables.objects("workout_records").compactMap { record -> String? in
            guard try record.string("deleted_at") != nil else { return nil }
            return try record.required("id")
        })
        let cardioSessions = try table("cardio_sessions", optional: true).filter { try !tombstones.contains($0.required("record_id")) }
        let points = try table("cardio_route_points", optional: true).filter { try !tombstones.contains($0.required("record_id")) }
        let all = [records, exercises, sets, routines, routineRows, links, notes, cardioSessions, points]
        guard all.reduce(0, { $0 + $1.count }) <= 250_000 else { throw WorkoutImportError("백업 행 수가 너무 많습니다.") }

        let exercisesByRecord = try Dictionary(grouping: exercises) { try $0.required("record_id") }
        let setsByExercise = try Dictionary(grouping: sets) { try $0.required("workout_exercise_id") }
        let rowsByRoutine = try Dictionary(grouping: routineRows) { try $0.required("routine_id") }
        let linksByExercise = try Dictionary(grouping: links) { try $0.required("id") }
        var batch = WorkoutImportBatch()
        batch.cardio = try AndroidCardioImport.backup(records: records, sessions: cardioSessions, points: points, ownerID: owner)
        let cardioIDs = Set(batch.cardio.map(\.sourceRecordID))
        let visibleRecords = try records.filter { try ["fitness", "both"].contains($0.string("scope") ?? "fitness") }
        var noteKeys: [String: String] = [:]

        for routine in routines {
            let key = try routine.required("id")
            let rows = try ordered(rowsByRoutine[key] ?? [], keys: ["order_index"], required: true)
            let converted = try rows.map { row -> RoutineExercise in
                let uuid = try id("routine-exercise", row.required("id"), in: key)
                let refs = try row.required("exercise_id")
                let name = try row.required("name_ko")
                let type = try row.string("record_type")
                let catalog = try snapshot(row, name: name)
                var exercise = RoutineExercise(id: uuid, name: name, catalog: catalog, manualRecordType: type, sourceExerciseID: refs)
                if refs == "manual" {
                    exercise.manualBodyPartID = try row.string("ui_part")
                    exercise.manualEquipmentID = try row.string("equipment")
                }
                return exercise
            }
            var copied = try WorkoutRoutine(id: id("routine", key), name: routine.required("name"), exercises: converted)
            copied.importedID = key
            batch.routines.append(copied)
        }

        for record in visibleRecords {
            let key = try record.required("id")
            if cardioIDs.contains(key) { continue }
            let rawMetadata = try record.string("metadata")
            var metadata: AndroidRow = [:]
            if let rawMetadata {
                guard let decoded = try JSONSerialization.jsonObject(with: Data(rawMetadata.utf8)) as? AndroidRow else {
                    throw WorkoutImportError("운동 메타데이터를 읽지 못했습니다.")
                }
                metadata = decoded
            }
            let structure = metadata["workout_structure_v1"] as? AndroidRow ?? [:]
            let annotations = structure["sets"] as? [String: AndroidRow] ?? [:]
            let groups = structure["supersets"] as? [String: String] ?? [:]
            let types = structure["group_types"] as? [String: String] ?? [:]
            let setup = structure["setup_notes"] as? [String: String] ?? [:]
            let rest = metadata["exercise_rest_seconds"] as? AndroidRow ?? [:]
            var normalized = record.renaming(["id": "sourceRecordId", "date": "date", "exercise_name": "title",
                "workout_type": "workoutType", "category": "category", "duration_seconds": "durationSeconds"])
            for (from, to) in [("started_at", "startedAt"), ("ended_at", "endedAt"), ("status", "status"), ("memo", "memo")] {
                normalized[to] = metadata[from]
            }
            let rows = try ordered(exercisesByRecord[key] ?? [], keys: ["order_index"], required: true)
            let sessionApp = try record.string("source_app") ?? "fitness"
            let visibleSets = try rows.map { row -> [AndroidRow] in
                let occurrence = try row.required("id")
                return try ordered(setsByExercise[occurrence] ?? [], keys: ["set_index"], required: true)
            }
            normalized["exercises"] = rows.enumerated().map { offset, row -> AndroidRow in
                var current = row.renaming(["id": "occurrenceID", "exercise_id": "storageExerciseId", "preset_id": "presetId",
                    "exercise_name_snapshot": "nameSnapshot", "record_type": "recordType", "ui_part": "defaultUiPart",
                    "equipment_snapshot": "equipmentSnapshot", "order_index": "orderIndex"])
                current["sets"] = visibleSets[offset].map { $0.renaming(Self.setKeys) }
                return current
            }
            var workout = try Self.workout(normalized, sourceApp: sessionApp, version: 0)
            workout.routineID = try metadata.string("routine_id").map { id("routine", $0) }
            workout.sessionNote = try structure.string("condition_note")
            if workout.completedAt == nil, try record.flag("is_backfilled") {
                workout.plannedEnd = try instant(metadata.string("ended_at"))
            }
            for index in rows.indices {
                let row = rows[index]
                let occurrence = try row.required("id")
                var item = workout.exercises[index]
                item.catalog = try snapshot(row, name: item.name)
                item.setupNote = setup[occurrence]
                item.restSeconds = try rest.integer(occurrence)
                if let group = groups[occurrence] {
                    item.groupID = id("group", group, in: workout.id.uuidString)
                    item.groupTypeID = types[group] ?? "superset"
                }
                if let link = linksByExercise[occurrence]?.first { item.linkedCatalogID = try link.required("canonical_preset_id") }
                if let catalog = item.catalog, let key = item.setupKey {
                    let family = try row.string("family_id"), variant = try row.string("canonical_variant_key")
                    let androidKey = family.flatMap { f in variant.map { ["variant", f, $0, item.recordTypeID] } }
                        ?? ["legacy", item.sourceExerciseID ?? catalog.id, item.recordTypeID]
                    noteKeys[androidKey.joined(separator: "\u{1f}")] = key
                }
                for setIndex in item.sets.indices {
                    if let setKey = item.sets[setIndex].sourceSetID, let note = annotations[setKey] {
                        item.sets[setIndex].setTypeID = try note.string("type")
                        item.sets[setIndex].dropParentSetID = try note.string("parent_set_id").map { id("set", $0, in: item.id.uuidString) }
                    }
                }
                workout.exercises[index] = item
            }
            batch.workouts.append(workout)
        }
        for note in notes {
            let raw = try note.required("exercise_key")
            guard let parts = try JSONSerialization.jsonObject(with: Data(raw.utf8)) as? [String] else {
                throw WorkoutImportError("종목 설정 메모의 식별자를 읽지 못했습니다.")
            }
            if let key = noteKeys[parts.joined(separator: "\u{1f}")] ?? OrdinaryExerciseCatalog.setupNoteKey(parts) {
                batch.setupNotes[key] = try note.string("note") ?? ""
            }
        }
        batch.bodyPayload = try SettingsBackup.androidBody(
            weights: table("weight_records", optional: true), profiles: table("body_profiles", optional: true)
        )
        return try batch.validated()
    }

    private static let setKeys = ["id": "sourceSetId", "set_index": "setIndex", "target_reps": "targetReps",
        "actual_reps": "reps", "weight_kg": "weightKg", "assisted_weight_kg": "assistedWeightKg",
        "added_weight_kg": "addedWeightKg", "input_load_unit": "inputLoadUnit", "input_load_value": "inputLoadValue",
        "volume_kg": "volumeKg", "load_state": "loadState", "duration_seconds": "durationSeconds",
        "distance_meters": "distanceMeters", "rest_seconds": "restSeconds", "rir": "rir", "rpe": "rpe",
        "memo": "memo", "is_completed": "completed"]

    private static func snapshot(_ row: AndroidRow, name: String) throws -> OrdinaryExerciseMetadata? {
        let raw = try row.required("exercise_id")
        guard raw != "manual" else { return nil }
        let preset = try row.string("preset_id")
        let known = (preset.flatMap { OrdinaryExerciseCatalog.byID[$0] }) ?? OrdinaryExerciseCatalog.byID[raw]
        return try OrdinaryExerciseMetadata(id: known?.id ?? preset ?? raw, canonicalName: name,
            bodyPart: row.string("ui_part") ?? known?.bodyPart ?? "", primaryPart: row.string("primary_sub_part_snapshot", "primary_sub_part") ?? known?.primaryPart ?? "",
            equipment: row.string("equipment_snapshot", "equipment") ?? known?.equipment ?? "",
            recordType: row.string("record_type"), defaultLoadState: known?.defaultLoadState,
            allowedLoadStates: known?.allowedLoadStates, laterality: known?.laterality, implementMultiplier: known?.implementMultiplier)
    }
}

private extension Dictionary where Key == String, Value == Any {
    func renaming(_ keys: [String: String]) -> AndroidRow {
        var result: AndroidRow = [:]
        for (key, destination) in keys { result[destination] = self[key] }
        return result
    }
}
