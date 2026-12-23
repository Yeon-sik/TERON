import CryptoKit
import CoreFoundation
import Foundation
import YeonsikShared

/// These rows are committed alongside strength records in the import transaction. The route store
/// can replay this receipt after interruption. Removing a previously imported session does not
/// re-create it when the app opens again.
struct ImportedCardioWorkout: Codable, Identifiable, Sendable {
    let sourceRecordID: String
    let sourceOwnerID: String
    let sourceApp: String
    let record: CardioLog
    let points: [CardioFix]
    var backup: Bool? = nil
    var id: UUID { record.id }
    var isActive: Bool { record.isActive }
    var quality: Int { backup == true ? 2 : 1 }

    func enrich(with newer: ImportedCardioWorkout) throws -> ImportedCardioWorkout? {
        guard sourceApp == newer.sourceApp, sourceOwnerID == newer.sourceOwnerID, sourceRecordID == newer.sourceRecordID else {
            throw CardioError("기존 유산소 기록과 가져올 기록의 ID가 충돌합니다.")
        }
        guard quality < newer.quality, !isActive, !newer.isActive else { return nil }
        return ImportedCardioWorkout(sourceRecordID: sourceRecordID, sourceOwnerID: sourceOwnerID, sourceApp: sourceApp,
            record: record.fillingMissingValues(from: newer.record), points: points.isEmpty ? newer.points : points, backup: true)
    }
}

enum AndroidCardioImport {
    typealias Row = [String: Any]

    static func backup(records: [Row], sessions: [Row], points: [Row], ownerID: String) throws -> [ImportedCardioWorkout] {
        func requireOwner(_ row: Row) throws {
            for key in ["user_id", "owner_id"] {
                if let value = row[key], !(value is NSNull), (value as? String) != ownerID {
                    throw CardioError("다른 소유자의 유산소 기록이 포함되어 있습니다.")
                }
            }
        }
        var byRecord: [String: Row] = [:]
        var routes: [String: [Row]] = [:]
        let allRecordIDs = Set(records.compactMap { $0["id"] as? String })
        for session in sessions {
            try requireOwner(session)
            let id = try requiredString(session, "record_id")
            guard allRecordIDs.contains(id), byRecord.updateValue(session, forKey: id) == nil else {
                throw CardioError("유산소 세션의 운동 연결이나 중복 ID를 확인해 주세요.")
            }
        }
        for point in points {
            try requireOwner(point)
            let id = try requiredString(point, "record_id")
            guard byRecord[id] != nil else { throw CardioError("GPS 경로가 참조하는 유산소 기록이 없습니다.") }
            routes[id, default: []].append(point)
        }
        var result: [ImportedCardioWorkout] = []
        for row in records {
            let id = try requiredString(row, "id")
            guard byRecord[id] != nil || row["workout_type"] as? String == "cardio" else { continue }
            try requireOwner(row)
            guard row["deleted_at"] == nil || row["deleted_at"] is NSNull else { continue }
            if let scope = row["scope"] as? String, !["fitness", "both"].contains(scope) { continue }
            if byRecord[id] != nil, row["workout_type"] as? String != "cardio" {
                throw CardioError("유산소 세션이 다른 종류의 운동 기록을 참조합니다.")
            }
            let source = normalizedApp(row["source_app"] as? String)
            let date = try requiredString(row, "date")
            let metadata = try object(row["metadata"])
            let activityID = byRecord[id]?["activity_type"] as? String ?? metadata["activity_type"] as? String
            let environmentID = byRecord[id]?["environment"] as? String ?? (byRecord[id] == nil ? nil : "outdoor")
            let type = activityID.flatMap { IosCardioHostKt.cardioActivity(id: $0) }
            let environment = environmentID.flatMap { IosCardioHostKt.cardioEnvironment(id: $0) }
            var route = try (routes[id] ?? []).map { try routePoint($0) }.sorted { $0.millis < $1.millis }
            guard zip(route, route.dropFirst()).allSatisfy({ $0.0.millis < $0.1.millis }) else {
                throw CardioError("동일 시각의 중복 GPS 지점이 있습니다.")
            }
            let session = byRecord[id] ?? [:]
            let startMillis = try integer(session, "started_at_epoch_ms")
            let timestamp = try AndroidWorkoutImport.instant(metadata.string("started_at"))
                ?? AndroidWorkoutImport.instant(row.string("created_at"))
            let sourceDay = try AndroidWorkoutImport.calendarDay(date)
            guard let start = startMillis.map(dateFromMillis) ?? timestamp ?? sourceDay else {
                throw CardioError("유산소 운동의 시작 시각을 읽지 못했습니다.")
            }
            let status = session["status"] as? String ?? metadata["status"] as? String ?? "completed"
            guard ["completed", "tracking", "paused", "in_progress"].contains(status) else {
                throw CardioError("지원하지 않는 유산소 기록 상태입니다.")
            }
            let active = status != "completed"
            if active {
                guard let type, let environment, type.supportsEnvironment(environment: environment) else {
                    throw CardioError("진행 중인 유산소 기록의 종목과 환경을 확인해 주세요.")
                }
            }
            let ended = try AndroidWorkoutImport.instant(metadata.string("ended_at"))
            let recordDuration = try integer(row, "duration_seconds")
            if let duration = recordDuration, duration > Int64.max / 1000 { throw CardioError("유산소 운동 시간이 너무 큽니다.") }
            var duration = try integer(session, "active_duration_ms") ?? recordDuration.map { $0 * 1000 }
            if status == "tracking", let resumed = try integer(session, "last_resumed_at_epoch_ms"),
               let last = try integer(session, "updated_at_epoch_ms"), last >= resumed {
                let (sum, overflow) = (duration ?? 0).addingReportingOverflow(last - resumed)
                guard !overflow else { throw CardioError("유산소 운동 시간이 너무 큽니다.") }
                duration = sum
            }
            let count = try integer(session, "accepted_point_count")
            guard count == nil || count == Int64(route.count) else { throw CardioError("유산소 기록의 GPS 지점 수가 경로와 다릅니다.") }
            if !route.isEmpty { route[0].startsSegment = true }
            let title = (row["exercise_name"] as? String).flatMap { $0.isEmpty ? nil : $0 }
                ?? type?.labelKo ?? "유산소"
            let average = try number(row, "average_heart_rate", positive: true)
            let record = CardioLog(id: stableID(ownerID, source, id), activityID: activityID,
                environmentID: environmentID, title: title, startedAt: start, finishedAt: active ? nil : ended,
                status: active ? "paused" : "completed", durationMillis: duration,
                gpsMeters: try number(session, "distance_meters"), manualMeters: try number(session, "manual_distance_meters"),
                averageBpm: average, pointCount: route.count,
                gpsStatus: active ? "stopped" : session["gps_status"] as? String ?? "not_used",
                sourceDate: date, reportedMeters: byRecord[id] == nil ? try number(metadata, "distance_meters") : nil,
                knownStartTime: startMillis != nil || timestamp != nil)
            result.append(ImportedCardioWorkout(sourceRecordID: id, sourceOwnerID: ownerID, sourceApp: source,
                record: record, points: route, backup: true))
        }
        return result
    }

    /// Android's own writer retains cardio_<activity> and duration even when it omits workoutType.
    static func transfer(_ row: Row, sourceApp: String, ownerID: String) throws -> ImportedCardioWorkout? {
        let exercises = (row["exercises"] ?? row["workoutExercises"]) as? [Row] ?? []
        let exercise = exercises.count == 1 ? exercises.first : nil
        let storageID = (exercise?["storageExerciseId"] ?? exercise?["exerciseId"] ?? exercise?["id"]) as? String
        let marker = storageID.flatMap { $0.hasPrefix("cardio_") ? String($0.dropFirst(7)) : nil }
        let type = marker.flatMap { IosCardioHostKt.cardioActivity(id: $0) }
        let explicitType = try row.string("workoutType")
        let cardioMarker = type != nil && exercise?["recordType"] as? String == "time"
        if let explicitType, explicitType != "cardio" && cardioMarker {
            throw CardioError("유산소 종목과 전송 파일의 운동 유형이 일치하지 않습니다.")
        }
        guard explicitType == "cardio" || cardioMarker else { return nil }
        // iPhone summaries have no synthetic exercise. Only a recognized activity from an
        // explicit cardio row can fill the missing marker, never a strength category.
        let category = explicitType == "cardio" && type == nil ? try row.string("category") : nil
        let activity = type ?? category.flatMap { IosCardioHostKt.cardioActivity(id: $0) }
        let sourceID = try requiredString(["id": row["sourceRecordId"] ?? row["recordId"] ?? NSNull()], "id")
        let source = normalizedApp(row["sourceApp"] as? String ?? sourceApp)
        let status = row["status"] as? String ?? "completed"
        guard status == "completed" else { throw CardioError("진행 중 유산소 기록은 Android 로컬 백업으로 가져오세요.") }
        let timeSets = (exercise?["sets"] as? [Row] ?? []).filter { ($0["completed"] as? Bool) != false }
        let durations = try timeSets.compactMap { try integer($0, "durationSeconds") }
        let elapsed = try integer(row, "durationSeconds") ?? (durations.isEmpty ? nil : try durations.reduce(Int64(0)) { total, value in
            let (result, overflow) = total.addingReportingOverflow(value)
            guard !overflow else { throw CardioError("유산소 운동 시간이 너무 큽니다.") }
            return result
        })
        if let elapsed, elapsed > Int64.max / 1000 { throw CardioError("유산소 운동 시간이 너무 큽니다.") }
        let end = try AndroidWorkoutImport.instant(row.string("endedAt"))
        let rawDate = try row.string("date")
        let preciseStart = try AndroidWorkoutImport.instant(row.string("startedAt"))
        let start = try preciseStart ?? AndroidWorkoutImport.calendarDay(rawDate) ?? end
        guard let start else { throw CardioError("유산소 전송 파일에 운동 일시가 없습니다. 로컬 백업을 사용하세요.") }
        let title = (row["title"] ?? row["exerciseName"] ?? exercise?["nameSnapshot"]) as? String ?? activity?.labelKo ?? "유산소"
        let record = CardioLog(id: stableID(ownerID, source, sourceID), activityID: activity?.id,
            environmentID: nil, title: title, startedAt: start, finishedAt: end, status: "completed",
            durationMillis: elapsed.map { $0 * 1000 }, averageBpm: try number(row, "averageHeartRate", positive: true),
            sourceDate: rawDate ?? AndroidWorkoutImport.transferDay(for: start),
            reportedMeters: try number(row, "distanceMeters") ?? timeSets.first.flatMap { try number($0, "distanceMeters") },
            knownStartTime: preciseStart != nil)
        return ImportedCardioWorkout(sourceRecordID: sourceID, sourceOwnerID: ownerID, sourceApp: source, record: record, points: [])
    }

    private static func requiredString(_ row: Row, _ key: String) throws -> String {
        try row.required(key)
    }

    private static func number(_ row: Row, _ key: String, positive: Bool = false) throws -> Double? {
        guard let value = try row.number(key) else { return nil }
        guard !positive || value > 0 else {
            throw CardioError("유산소 기록의 \(key) 숫자를 읽지 못했습니다.")
        }
        return value
    }

    private static func integer(_ row: Row, _ key: String) throws -> Int64? {
        guard let v = try number(row, key) else { return nil }
        guard let value = Int64(exactly: v) else { throw CardioError("유산소 기록의 \(key) 정수를 읽지 못했습니다.") }
        return value
    }

    private static func routePoint(_ row: Row) throws -> CardioFix {
        guard let time = try integer(row, "captured_at_epoch_ms"), time > 0,
              let lat = row["latitude"] as? NSNumber, CFGetTypeID(lat) != CFBooleanGetTypeID(),
              let lon = row["longitude"] as? NSNumber, CFGetTypeID(lon) != CFBooleanGetTypeID(),
              (-90...90).contains(lat.doubleValue), (-180...180).contains(lon.doubleValue),
              let accuracy = try number(row, "accuracy_meters", positive: true) else {
            throw CardioError("유산소 기록의 GPS 좌표나 정확도를 읽지 못했습니다.")
        }
        return CardioFix(millis: time, latitude: lat.doubleValue, longitude: lon.doubleValue, accuracy: accuracy,
            speed: try number(row, "speed_mps"), segmentMeters: try number(row, "segment_distance_meters") ?? 0)
    }

    private static func object(_ raw: Any?) throws -> Row {
        if let object = raw as? Row { return object }
        guard let text = raw as? String, !text.isEmpty else { return [:] }
        guard let object = try JSONSerialization.jsonObject(with: Data(text.utf8)) as? Row else {
            throw CardioError("유산소 기록 메타데이터를 읽지 못했습니다.")
        }
        return object
    }

    private static func dateFromMillis(_ ms: Int64) -> Date { Date(timeIntervalSince1970: Double(ms) / 1000) }

    private static func normalizedApp(_ app: String?) -> String {
        guard let app, !app.isEmpty else { return "fitness" }
        return ["yeonsik.fitnessapp", "com.yeonsik.fitnessapp"].contains(app) ? "fitness" : app
    }

    private static func stableID(_ owner: String, _ app: String, _ id: String) -> UUID {
        if let uuid = UUID(uuidString: id) { return uuid }
        let parts = [owner, "record", app, id]
        var bytes = Array(SHA256.hash(data: Data(parts.map { "\($0.utf8.count):\($0)" }.joined().utf8)).prefix(16))
        bytes[6] = (bytes[6] & 0x0f) | 0x80
        bytes[8] = (bytes[8] & 0x3f) | 0x80
        return NSUUID(uuidBytes: bytes) as UUID
    }
}
