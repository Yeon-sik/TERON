import Foundation
import YeonsikShared

enum SettingsTransfer {
    struct Export: Sendable {
        let bytes: Data
        let summary: String
    }

    static func setRow(_ row: LoggedSet, index: Int) -> AndroidRow {
        var item: AndroidRow = ["sourceSetId": row.sourceSetID ?? row.id.uuidString,
                                "setIndex": index, "completed": row.isCompleted]
        item["reps"] = row.reps
        item["targetReps"] = row.targetReps
        item["weightKg"] = row.weightKg
        item["addedWeightKg"] = row.addedWeightKg
        item["assistedWeightKg"] = row.assistedWeightKg
        item["durationSeconds"] = row.durationSeconds
        item["distanceMeters"] = row.distanceMeters
        item["restSeconds"] = row.restSeconds
        item["volumeKg"] = row.storedVolumeKg
        item["loadState"] = row.loadStateID
        item["rir"] = row.rir
        item["rpe"] = row.rpe
        item["memo"] = row.memo
        if let input = row.inputWeight, row.inputUnitMissing != true {
            item["inputLoadValue"] = input
            item["inputLoadUnit"] = row.unit.rawValue
        }
        return item
    }

    static func encode(history: [LoggedWorkout], cardio: [CardioLog],
                       importedCardio: [ImportedCardioWorkout]) throws -> Export {
        let stamp = ISO8601DateFormatter()
        stamp.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        let formatter = WorkoutHistoryRecord.dayFormatter()
        var rows = [AndroidRow]()
        var skipped = 0
        // Android resolves every exercise against the runtime catalog before importing any session.
        // Omit an entire session if a manual exercise is unlinked, never a subset of its sets.
        for workout in history {
            if let origin = workout.importSource, origin.owner != AndroidWorkoutImport.owner {
                throw WorkoutImportError("다른 사용자의 근력 기록은 전송할 수 없습니다.")
            }
            var exercises = [AndroidRow]()
            for (index, exercise) in workout.exercises.enumerated() {
                guard let id = exercise.catalog?.id ?? exercise.linkedCatalogID,
                      let known = OrdinaryExerciseCatalog.byID[id] else { break }
                let metadata = exercise.catalog ?? known
                var item: AndroidRow = ["storageExerciseId": known.id, "presetId": known.id,
                    "canonicalPresetId": known.id, "occurrenceID": exercise.sourceOccurrenceID ?? exercise.id.uuidString,
                    "nameSnapshot": exercise.name, "defaultUiPart": metadata.bodyPart,
                    "equipmentSnapshot": metadata.equipment, "recordType": exercise.recordTypeID,
                    "orderIndex": index + 1]
                item["sets"] = exercise.sets.enumerated().map { setRow($0.element, index: $0.offset + 1) }
                exercises.append(item)
            }
            guard !exercises.isEmpty, exercises.count == workout.exercises.count else { skipped += 1; continue }
            var row: AndroidRow = ["sourceApp": workout.importSource?.app ?? "teron.ios",
                "sourceRecordId": workout.importSource?.recordID ?? workout.id.uuidString,
                "date": workout.formattedRecordDay(formatter), "title": workout.title, "workoutType": "strength",
                "status": "completed", "exercises": exercises]
            row["startedAt"] = workout.recordedStart.map { stamp.string(from: $0) }
            row["endedAt"] = workout.recordedEnd.map { stamp.string(from: $0) }
            row["durationSeconds"] = workout.recordedDurationSeconds
            row["memo"] = workout.sessionNote ?? workout.importSource?.memo
            row["category"] = workout.importSource?.category
            rows.append(row)
        }
        let strengthCount = rows.count
        // Use the live SQLite measurements and only the original identity from the import receipt.
        // Non-UUID source keys cannot be recovered by converting the iPhone's local UUID to text.
        let receipts = Dictionary(grouping: importedCardio, by: \.id)
        for log in cardio {
            let matches = receipts[log.id] ?? []
            guard matches.count <= 1, matches.allSatisfy({ $0.sourceOwnerID == AndroidWorkoutImport.owner }) else {
                throw WorkoutImportError("유산소 기록 소유자와 원본 식별자를 확인해 주세요.")
            }
            let origin = matches.first
            var row: AndroidRow = ["sourceApp": origin?.sourceApp ?? "teron.ios",
                "sourceRecordId": origin?.sourceRecordID ?? log.id.uuidString,
                "date": log.sourceDate ?? formatter.string(from: log.startedAt), "title": log.title,
                "workoutType": "cardio", "category": log.activityID ?? "other",
                "status": "completed", "exercises": [AndroidRow]()]
            if log.knownStartTime != false { row["startedAt"] = stamp.string(from: log.startedAt) }
            row["endedAt"] = log.finishedAt.map { stamp.string(from: $0) }
            row["durationSeconds"] = log.durationMillis.map { $0 / 1000 }
            rows.append(row)
        }
        guard !rows.isEmpty else {
            throw WorkoutImportError("전송할 완료 운동이 없습니다. 미연결 종목이 있거나 종목이 없는 \(skipped)건은 로컬 백업으로 보관하세요.")
        }
        let document: AndroidRow = ["format": "yeonsik.workout-transfer", "formatVersion": 2,
            "sourceApp": "teron.ios", "exportedAt": stamp.string(from: Date()), "workouts": rows]
        let bytes = try JSONSerialization.data(withJSONObject: document, options: [.sortedKeys])
        _ = try AndroidWorkoutImport.read(bytes)
        return Export(bytes: bytes, summary:
            "완료한 근력 \(strengthCount)건 · 유산소 요약 \(cardio.count)건\n" +
            "미연결 종목이 있거나 종목이 없는 근력 \(skipped)건은 제외합니다. 진행 중 운동, 루틴, 그룹·세트 유형, GPS 경로, 거리·심박, 체중·목표는 로컬 백업으로 보관하세요.")
    }

    static func csv(history: [LoggedWorkout], cardio: [CardioLog], weights: String) -> Data {
        let csv = SettingsRecordsCsv.shared
        let formatter = WorkoutHistoryRecord.dayFormatter()
        var rows = [(String, Date, String)]()
        for workout in history {
            let day = workout.formattedRecordDay(formatter)
            let part = workout.importSource?.category ?? workout.exercises.first?.catalog?.bodyPart ?? "other"
            let row = csv.workout(date: day, name: workout.title, category: "strength/" + part,
                seconds: workout.recordedDurationSeconds.map { String($0) } ?? "", kg: String(workout.volumeKg), bpm: "")
            rows.append((day, workout.startedAt, row))
        }
        for record in cardio {
            let day = record.sourceDate ?? formatter.string(from: record.startedAt)
            let row = csv.workout(date: day, name: record.title, category: "cardio/" + (record.activityID ?? "other"),
                seconds: record.durationMillis.map { String($0 / 1000) } ?? "", kg: "",
                bpm: record.averageBpm.map { String($0) } ?? "")
            rows.append((day, record.startedAt, row))
        }
        rows.sort { $0.0 == $1.0 ? $0.1 < $1.1 : $0.0 < $1.0 }
        return Data(("\u{FEFF}" + csv.header + rows.map { $0.2 }.joined() + weights).utf8)
    }

    static func fleek(_ data: Data) throws -> WorkoutImportBatch {
        guard let text = String(data: data, encoding: .utf8) else { throw WorkoutImportError("UTF-8 CSV 파일을 선택하세요.") }
        let parser = SettingsFleek.shared
        let sessions = try parser.sessions(text: text)
        var batch = WorkoutImportBatch()
        for session in sessions {
            var row: AndroidRow = ["sourceRecordId": session.key, "date": session.day, "title": session.title,
                                   "durationSeconds": session.duration, "workoutType": "strength", "status": "completed"]
            if session.hasTime { row["startedAt"] = session.key }
            row["exercises"] = session.exercises.enumerated().map { index, exercise -> AndroidRow in
                let master = OrdinaryExerciseCatalog.byName[exercise.name]
                let normalized = exercise.name.precomposedStringWithCompatibilityMapping.filter { $0.isLetter || $0.isNumber }
                var entry: AndroidRow = ["storageExerciseId": master?.id ?? "manual",
                                         "nameSnapshot": exercise.name, "orderIndex": index + 1]
                let sets = exercise.sets.enumerated().map { position, value -> AndroidRow in
                    let kg = value.weightKg?.doubleValue ?? 0
                    let type = parser.recordType(masterType: master?.recordType ?? "", weighted: kg > 0,
                        timed: value.durationSeconds != nil,
                        assisted: normalized.contains("어시스티드") || normalized.contains("보조머신"))
                    if position == 0 { entry["recordType"] = type }
                    var set: AndroidRow = ["setIndex": position + 1, "completed": true]
                    if kg > 0 {
                        if type == "assisted_weight_reps" { set["assistedWeightKg"] = kg; set["loadState"] = "assisted" }
                        else if type == "bodyweight_added_weight_reps" { set["addedWeightKg"] = kg; set["loadState"] = "added_weight" }
                        else { set["weightKg"] = kg; set["loadState"] = "external_load" }
                        set["inputLoadValue"] = kg
                        set["inputLoadUnit"] = "kg"
                    }
                    set["reps"] = value.reps?.intValue
                    set["rpe"] = value.rpe?.intValue
                    set["durationSeconds"] = value.durationSeconds?.intValue
                    set["distanceMeters"] = value.distanceMeters?.doubleValue
                    set["memo"] = value.setType
                    return set
                }
                entry["sets"] = sets
                return entry
            }
            batch.workouts.append(try AndroidWorkoutImport.workout(row, sourceApp: "fleek", version: 2))
        }
        return try batch.validated()
    }
}
