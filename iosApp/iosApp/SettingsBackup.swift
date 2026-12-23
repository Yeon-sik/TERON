import Foundation
import YeonsikShared

/// iOS-only archive. Never label this as an Android Room backup or a workout transfer.
struct SettingsBackup: Codable, Sendable {
    let format: String
    let version: Int
    let exportedAt: Date
    let workouts: WorkoutData
    let body: String
    let development: String
    let information: InformationLedger?

    init(workouts: WorkoutData, body: String, development: String, information: InformationLedger, now: Date = Date()) {
        format = "teron.ios-local-backup"
        version = 2
        exportedAt = now
        self.workouts = workouts
        self.body = body
        self.development = development
        self.information = information
    }

    func encoded() throws -> Data {
        _ = try batch()
        let bytes = try JSONEncoder().encode(self)
        guard bytes.count <= AndroidWorkoutImport.maxBytes else {
            throw WorkoutImportError("백업이 32 MiB를 넘어 이 버전에서 복원할 수 없습니다. 파일은 만들지 않았습니다.")
        }
        return bytes
    }

    func batch() throws -> WorkoutImportBatch {
        guard format == "teron.ios-local-backup", workouts.schemaVersion == WorkoutData.currentVersion,
              (version == 1 && information == nil) || (version == 2 && information != nil) else {
            throw WorkoutImportError("지원하는 TERON iPhone 백업이 아닙니다. Android 파일은 운동 전송 가져오기에서 선택하세요.")
        }
        try information?.validate()
        let strength = workouts.history + [workouts.inProgress].compactMap { $0 }
        let cardio = workouts.importedCardio ?? []
        let removed = workouts.removedImportedWorkouts ?? []
        guard workouts.history.allSatisfy({ $0.completedAt != nil }), workouts.inProgress?.completedAt == nil,
              cardio.filter(\.isActive).count + (workouts.inProgress == nil ? 0 : 1) <= 1,
              removed.isDisjoint(with: strength.map(\.id) + cardio.map(\.id)) else {
            throw WorkoutImportError("백업의 진행 중 운동 또는 삭제 내역이 일치하지 않습니다.")
        }
        for workout in strength {
            guard workout.importSource.map({ $0.owner == AndroidWorkoutImport.owner }) ?? true,
                  validDate(workout.startedAt), validDate(workout.completedAt), validDate(workout.plannedEnd),
                  validDate(workout.restEndsAt), (workout.completedAt ?? workout.startedAt) >= workout.startedAt else {
                throw WorkoutImportError("운동 소유자 또는 운동 시각이 올바르지 않습니다.")
            }
            _ = try AndroidWorkoutImport.calendarDay(workout.manualDay)
            _ = try AndroidWorkoutImport.calendarDay(workout.importSource?.day)
            for exercise in workout.exercises {
                var seen = Set<UUID>()
                for (index, set) in exercise.sets.enumerated() {
                    if let parent = set.dropParentSetID, !seen.contains(parent) {
                        throw WorkoutImportError("드롭 세트의 앞 세트가 없습니다.")
                    }
                    seen.insert(set.id)
                    // Reuse the same load, unit, non-negative and integer checks as transfer import.
                    _ = try AndroidWorkoutImport.loggedSet(SettingsTransfer.setRow(set, index: index + 1),
                        exerciseID: exercise.id, position: index + 1, version: 2)
                }
            }
        }
        for item in cardio {
            let row = item.record
            guard item.sourceOwnerID == AndroidWorkoutImport.owner, ["paused", "completed"].contains(row.status),
                  validDate(row.startedAt), validDate(row.finishedAt), row.resumedAt == nil,
                  (row.durationMillis ?? 0) >= 0, (row.durationMillis ?? 0) <= Int64.max / 2,
                  [row.gpsMeters, row.manualMeters, row.reportedMeters, row.averageBpm].compactMap({ $0 })
                    .allSatisfy({ $0.isFinite && $0 >= 0 }),
                  row.pointCount == item.points.count,
                  zip(item.points, item.points.dropFirst()).allSatisfy({ $0.millis < $1.millis }),
                  item.points.allSatisfy({ (-90...90).contains($0.latitude) && (-180...180).contains($0.longitude)
                      && $0.millis > 0 && $0.accuracy > 0 && $0.segmentMeters >= 0 }) else {
                throw WorkoutImportError("유산소 기록이나 GPS 경로를 확인해 주세요.")
            }
            _ = try AndroidWorkoutImport.calendarDay(row.sourceDate)
            if row.isActive {
                guard let type = row.activity, let environment = row.environment, type.supportsEnvironment(environment: environment)
                else { throw WorkoutImportError("진행 중인 유산소 기록의 종목과 환경을 확인해 주세요.") }
            }
        }
        return try WorkoutImportBatch(routines: workouts.routines, workouts: strength, cardio: cardio,
            setupNotes: workouts.savedSetupNotes ?? [:], bodyPayload: body, developmentPayload: development,
            isLocalBackup: true, removedIDs: removed, information: information).validated()
    }

    private func validDate(_ date: Date?) -> Bool {
        guard let date else { return true }
        return (-62_135_596_800..<253_402_300_800).contains(date.timeIntervalSince1970)
    }

    static func androidBody(weights: [AndroidRow], profiles: [AndroidRow]) throws -> String? {
        guard profiles.count <= 1 else { throw WorkoutImportError("여러 신체 프로필이 포함되어 있습니다.") }
        var entries: [AndroidRow] = []
        for row in weights {
            guard ["fitness", "both"].contains(try row.string("scope") ?? "fitness") else { continue }
            guard let kg = try row.number("weight_kg"), kg > 0 else { throw WorkoutImportError("체중을 확인해 주세요.") }
            var memo = ""
            if let raw = try row.string("metadata"), !raw.isEmpty {
                guard let metadata = try JSONSerialization.jsonObject(with: Data(raw.utf8)) as? AndroidRow else {
                    throw WorkoutImportError("체중 메모를 읽지 못했습니다.")
                }
                memo = try metadata.string("memo") ?? ""
            }
            entries.append(["id": try row.required("id"), "date": try row.required("date"),
                            "weightKg": kg, "memo": memo, "writeOrder": entries.count + 1])
        }
        guard !entries.isEmpty || !profiles.isEmpty else { return nil }
        var payload: AndroidRow = ["entries": entries]
        if let profile = profiles.first {
            guard let height = try profile.integer("height_cm"), (50...300).contains(height) else {
                throw WorkoutImportError("키를 확인해 주세요.")
            }
            payload["profile"] = ["heightCm": height, "createdAt": try profile.required("created_at"),
                                  "updatedAt": try profile.required("updated_at")] as AndroidRow
        }
        return String(decoding: try JSONSerialization.data(withJSONObject: payload), as: UTF8.self)
    }
}

extension WorkoutImportBatch {
    /// Each repository merges atomically. A later failure is reported with the portion already saved.
    func extraRecords(commit: Bool) throws -> String {
        var lines = [String]()
        do {
            if let bodyPayload {
                lines.append(try SettingsBodyFiles.shared.merge(payload: bodyPayload, commit: commit))
            }
            if let developmentPayload {
                lines.append(try SettingsBodyFiles.shared.mergeDevelopment(payload: developmentPayload, commit: commit))
            }
        } catch {
            let saved = commit && !lines.isEmpty ? lines.joined(separator: "\n") + " 저장됨\n" : ""
            throw WorkoutImportError(saved + "체중·목표·체크인 자료를 확인해 주세요. " + error.localizedDescription)
        }
        return lines.isEmpty ? "" : "\n" + lines.joined(separator: "\n")
    }
}
