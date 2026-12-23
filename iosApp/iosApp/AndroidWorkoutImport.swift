import CoreFoundation
import CryptoKit
import Foundation

struct WorkoutImportSource: Codable, Hashable, Sendable {
    let owner: String
    let app: String
    let recordID: String
    var day: String?
    var memo: String?
    var startText: String?
    var endText: String?
    var durationSeconds: Int?
    var workoutType: String?
    var category: String?
    var detailLevel: Int?
    var importedAsActive: Bool?
}

struct WorkoutImportError: LocalizedError {
    let message: String
    init(_ message: String) { self.message = message }
    var errorDescription: String? { message }
}

typealias AndroidRow = [String: Any]

extension Dictionary where Key == String, Value == Any {
    func value(_ keys: [String]) throws -> Any? {
        let values = keys.compactMap { self[$0] }.filter { !($0 is NSNull) }
        guard let first = values.first else { return nil }
        if values.dropFirst().contains(where: { (first as? NSObject)?.isEqual($0) != true }) {
            throw WorkoutImportError("\(keys[0])의 두 값이 서로 다릅니다.")
        }
        return first
    }

    func string(_ keys: String...) throws -> String? {
        guard let item = try value(keys) else { return nil }
        guard let text = item as? String else { throw WorkoutImportError("\(keys[0]) 문자열을 확인해 주세요.") }
        return text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : text
    }

    func required(_ keys: String...) throws -> String {
        guard let text = try value(keys) as? String, !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else {
            throw WorkoutImportError("\(keys[0]) 식별자나 이름이 없습니다.")
        }
        return text
    }

    func number(_ keys: String...) throws -> Double? {
        guard let value = try value(keys) else { return nil }
        let result: Double?
        if let n = value as? NSNumber, CFGetTypeID(n) != CFBooleanGetTypeID() { result = n.doubleValue }
        else if let text = value as? String { result = Double(text) }
        else { result = nil }
        guard let result, result.isFinite, result >= 0 else { throw WorkoutImportError("\(keys[0]) 값이 잘못되었습니다.") }
        return result
    }

    func integer(_ keys: String...) throws -> Int? {
        guard let item = try value(keys) else { return nil }
        let raw = try ["value": item].number("value")
        guard let raw, let n = Int32(exactly: raw) else { throw WorkoutImportError("\(keys[0]) 정수 범위를 확인해 주세요.") }
        return Int(n)
    }

    func flag(_ keys: String...) throws -> Bool {
        guard let v = try value(keys) else { return false }
        if let n = v as? NSNumber, n.doubleValue == 0 || n.doubleValue == 1 { return n.boolValue }
        if let s = v as? String {
            if ["true", "1"].contains(s.lowercased()) { return true }
            if ["false", "0"].contains(s.lowercased()) { return false }
        }
        throw WorkoutImportError("\(keys[0]) 완료 상태를 읽지 못했습니다.")
    }

    func objects(_ keys: String...) throws -> [AndroidRow] {
        guard let rows = try value(keys) as? [AndroidRow] else { throw WorkoutImportError("\(keys[0]) 목록을 읽지 못했습니다.") }
        return rows
    }
}

enum AndroidWorkoutImport {
    static let owner = "ios-local"
    static let maxBytes = 32 * 1024 * 1024

    // Keep Android UUIDs intact. Older imports also allow non-UUID record and set keys.
    static func id(_ kind: String, _ raw: String, in namespace: String = "") -> UUID {
        if let uuid = UUID(uuidString: raw) { return uuid }
        let parts = [owner, kind, namespace, raw].map { "\($0.utf8.count):\($0)" }.joined()
        var bytes = Array(SHA256.hash(data: Data(parts.utf8)).prefix(16))
        bytes[6] = bytes[6] & 0x0f | 0x80
        bytes[8] = bytes[8] & 0x3f | 0x80
        return NSUUID(uuidBytes: bytes) as UUID
    }

    static func instant(_ raw: String?) throws -> Date? {
        guard let raw else { return nil }
        // Java OffsetDateTime.toString() elides :00 seconds on an exact minute.
        let stamp = raw.replacingOccurrences(of: #"^(\d{4}-\d{2}-\d{2}T\d{2}:\d{2})(Z|[+-]\d{2}:\d{2})$"#,
                                             with: "$1:00$2", options: .regularExpression)
        let format = ISO8601DateFormatter()
        format.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        if let date = format.date(from: stamp) { return date }
        format.formatOptions = [.withInternetDateTime]
        guard let date = format.date(from: stamp) else { throw WorkoutImportError("운동 시각의 시간대를 확인해 주세요.") }
        return date
    }

    static func calendarDay(_ raw: String?) throws -> Date? {
        guard let raw else { return nil }
        let format = DateFormatter()
        format.locale = Locale(identifier: "en_US_POSIX")
        format.calendar = Calendar(identifier: .gregorian)
        format.timeZone = TimeZone(identifier: "Asia/Seoul")
        format.dateFormat = "yyyy-MM-dd"
        format.isLenient = false
        guard let result = format.date(from: raw), format.string(from: result) == raw else {
            throw WorkoutImportError("운동 날짜를 확인해 주세요.")
        }
        return result
    }

    static func transferDay(for timestamp: Date) -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Asia/Seoul")!
        let parts = calendar.dateComponents([.year, .month, .day], from: timestamp)
        return String(format: "%04d-%02d-%02d", parts.year!, parts.month!, parts.day!)
    }

    static func readFile(_ url: URL) throws -> WorkoutImportBatch {
        try read(fileContents(url))
    }

    static func fileContents(_ url: URL) throws -> Data {
        let accessed = url.startAccessingSecurityScopedResource()
        defer { if accessed { url.stopAccessingSecurityScopedResource() } }
        var coordinationError: NSError?
        var contents: Result<Data, Error> = .failure(CocoaError(.fileReadUnknown))
        NSFileCoordinator().coordinate(readingItemAt: url, options: .withoutChanges, error: &coordinationError) { readable in
            contents = Result {
                let handle = try FileHandle(forReadingFrom: readable)
                defer { try? handle.close() }
                var bytes = Data()
                while bytes.count <= maxBytes {
                    let remaining = min(256 * 1024, maxBytes + 1 - bytes.count)
                    guard let chunk = try handle.read(upToCount: remaining), !chunk.isEmpty else { break }
                    bytes.append(chunk)
                }
                return bytes
            }
        }
        if let coordinationError { throw coordinationError }
        let data = try contents.get()
        guard data.count <= maxBytes else { throw WorkoutImportError("32 MiB 이하의 파일을 선택해 주세요.") }
        return data
    }

    static func read(_ data: Data) throws -> WorkoutImportBatch {
        guard data.count <= maxBytes else { throw WorkoutImportError("32 MiB 이하의 Android JSON 파일을 선택해 주세요.") }
        guard let root = try JSONSerialization.jsonObject(with: data) as? AndroidRow else {
            throw WorkoutImportError("운동 기록 JSON 파일을 읽지 못했습니다.")
        }
        let version = try root.integer("formatVersion", "version")
        let format = try root.required("format")
        if format == "fitness-os.local-backup", version == 1 { return try backup(root) }
        guard format == "yeonsik.workout-transfer", let version, (1...2).contains(version) else {
            throw WorkoutImportError("지원하는 형식은 Android 로컬 백업 v1 또는 운동 전송 v1·v2입니다.")
        }
        let source = try root.required("sourceApp")
        var result = WorkoutImportBatch()
        for row in try root.objects("workouts", "sessions") {
            let app = try row.string("sourceApp") ?? source
            if let cardio = try AndroidCardioImport.transfer(row, sourceApp: app, ownerID: owner) {
                result.cardio.append(cardio)
            } else {
                result.workouts.append(try workout(row, sourceApp: app, version: version))
            }
        }
        return try result.validated()
    }

    static func workout(_ row: AndroidRow, sourceApp: String, version: Int) throws -> LoggedWorkout {
        let key = try row.required("sourceRecordId", "recordId")
        let app = sourceApp == "yeonsik.fitnessapp" ? "fitness" : sourceApp
        let startText = try row.string("startedAt"), endText = try row.string("endedAt")
        let day = try row.string("date")
        let dayStart = try calendarDay(day)
        guard let start = try instant(startText) ?? dayStart else { throw WorkoutImportError("운동 시작 시각 또는 날짜가 없습니다.") }
        let duration = try row.integer("durationSeconds")
        let end = try instant(endText) ?? start.addingTimeInterval(Double(duration ?? 0))
        guard end >= start else { throw WorkoutImportError("운동 종료 시각이 시작보다 빠릅니다.") }
        let status = try row.string("status") ?? "completed"
        guard ["completed", "in_progress"].contains(status) else { throw WorkoutImportError("지원하지 않는 운동 상태입니다 · \(status)") }
        let uuid = id("record", key, in: app)
        let original = try row.objects("exercises", "workoutExercises")
        let entries = try ordered(original, keys: ["orderIndex", "order"], required: false)
        var session = LoggedWorkout(id: uuid, routineID: nil, title: try row.string("title", "exerciseName") ?? "가져온 운동",
                                    startedAt: start, completedAt: status == "in_progress" ? nil : end,
                                    exercises: try entries.enumerated().map { index, entry in
                                        try exercise(entry, sessionID: uuid, position: index + 1, version: version)
                                    })
        if status == "in_progress", endText != nil { session.plannedEnd = end }
        session.importSource = WorkoutImportSource(owner: owner, app: app, recordID: key, day: day ?? transferDay(for: start),
                                                  memo: try row.string("memo"), startText: startText, endText: endText,
                                                  durationSeconds: duration, workoutType: try row.string("workoutType"),
                                                  category: try row.string("category"), detailLevel: version == 0 ? 3 : version,
                                                  importedAsActive: status == "in_progress")
        return session
    }

    static func ordered(_ rows: [AndroidRow], keys: [String], required: Bool) throws -> [AndroidRow] {
        let indices = try rows.enumerated().map { index, row -> (Int, Int, AndroidRow) in
            let value = try row.value(keys)
            guard !required || value != nil else { throw WorkoutImportError("세트 순서가 없습니다.") }
            let order = try value.flatMap { try ["index": $0].integer("index") } ?? (index + 1)
            guard order > 0 else { throw WorkoutImportError("종목과 세트 순서는 1부터 시작합니다.") }
            return (order, index, row)
        }
        return indices.sorted { $0.0 != $1.0 ? $0.0 < $1.0 : $0.1 < $1.1 }.map { $0.2 }
    }

    static func exercise(_ row: AndroidRow, sessionID: UUID, position: Int, version: Int) throws -> LoggedExercise {
        let raw = try row.required("storageExerciseId", "exerciseId", "id")
        let occurrence = try row.string("occurrenceID")
        let uuid = id("occurrence", occurrence ?? String(position), in: sessionID.uuidString)
        let known = try [row.string("canonicalPresetId"), row.string("presetId"), row.string("canonicalExerciseId"), raw]
            .compactMap { $0 }.compactMap { OrdinaryExerciseCatalog.byID[$0] }
        guard Set(known.map(\.id)).count <= 1 else { throw WorkoutImportError("서로 다른 카탈로그 종목 ID가 있습니다.") }
        let name = try row.string("nameSnapshot", "exerciseName", "name") ?? known.first?.canonicalName ?? raw
        var result = LoggedExercise(id: uuid, routineExerciseID: nil, name: name, catalog: known.first)
        let type = try row.string("recordType")
        result.sourceRecordType = type
        let normalized = type == "sets_reps_weight" ? "weight_reps" : type
        result.manualRecordType = version == 0 ? normalized : known.first?.recordType ?? normalized
        if version != 0, let catalog = known.first {
            result.catalog = try OrdinaryExerciseMetadata(id: catalog.id, canonicalName: name,
                bodyPart: row.string("defaultUiPart", "uiPart") ?? catalog.bodyPart, primaryPart: catalog.primaryPart,
                equipment: row.string("equipmentSnapshot", "equipment") ?? catalog.equipment,
                recordType: catalog.recordType, defaultLoadState: catalog.defaultLoadState,
                allowedLoadStates: catalog.allowedLoadStates, laterality: catalog.laterality, implementMultiplier: catalog.implementMultiplier)
        }
        result.sourceExerciseID = raw
        if raw == "manual" {
            result.manualBodyPartID = try row.string("defaultUiPart", "uiPart")
            result.manualEquipmentID = try row.string("equipmentSnapshot", "equipment")
        }
        result.sourceOccurrenceID = occurrence
        let rows = try ordered(row.objects("sets"), keys: ["setIndex", "index"], required: true)
        result.sets = try rows.enumerated().map { index, set in
            try loggedSet(set, exerciseID: uuid, position: index + 1, version: version)
        }
        return result
    }

    static func loggedSet(_ row: AndroidRow, exerciseID: UUID, position: Int, version: Int) throws -> LoggedSet {
        let rawID = try row.string("sourceSetId")
        var weight = try row.number("weightKg")
        let added = try row.number("addedWeightKg"), assisted = try row.number("assistedWeightKg")
        let state = try row.string("loadState")?.lowercased()
        var input = version != 1 ? try row.number("inputLoadValue") : nil
        var unitID = version != 1 ? try row.string("inputLoadUnit")?.lowercased() : nil
        if state == "bodyweight", added == nil, assisted == nil {
            if weight == 0 { weight = nil }
            if (input ?? 0) == 0, ["kg", "lb"].contains(unitID ?? "") { input = nil; unitID = nil }
        }
        let unit = unitID.flatMap(WorkoutWeightUnit.init(rawValue:))
        let canonical = [weight, added, assisted].compactMap { $0 }
        guard canonical.count <= 1, (input == nil) == (unitID == nil), unitID == nil || unit != nil else {
            throw WorkoutImportError("중량과 입력 단위가 서로 맞지 않습니다.")
        }
        if let state, version != 0 {
            let valid: Bool
            switch state {
            case "external_load": valid = weight != nil
            case "added_weight": valid = added != nil
            case "assisted": valid = assisted != nil
            case "bodyweight", "band_resisted", "band_assisted": valid = canonical.isEmpty
            default: valid = false
            }
            guard valid else { throw WorkoutImportError("세트의 부하 방식과 중량이 맞지 않습니다.") }
        }
        if let input, let unit {
            let kg = unit == .lb ? input * 0.45359237 : input
            guard let actual = canonical.first, abs(kg - actual) <= max(0.01, max(kg, actual) * 0.0001) else {
                throw WorkoutImportError("입력 중량이 원본 kg 값과 일치하지 않습니다.")
            }
        }
        let rir = try row.integer("rir"), rpe = try row.integer("rpe")
        guard (rir ?? 0) <= 5, (rpe ?? 0) <= 10 else { throw WorkoutImportError("세트의 RIR 또는 RPE 범위를 확인해 주세요.") }
        var set = LoggedSet(id: id("set", rawID ?? "row-\(position)", in: exerciseID.uuidString),
                            unit: unit ?? .kg, inputWeight: input, weightKg: weight,
                            reps: try row.integer("reps", "actualReps").map(Int32.init),
                            rir: rir, completed: try row.flag("completed", "isCompleted"),
                            durationSeconds: try row.integer("durationSeconds").map(Int32.init),
                            assistedWeightKg: assisted, addedWeightKg: added, loadStateID: state,
                            distanceMeters: try row.number("distanceMeters"),
                            restSeconds: try row.integer("restSeconds").map(Int32.init),
                            inputUnitMissing: unit == nil ? true : nil, storedVolumeKg: try row.number("volumeKg"))
        set.sourceSetID = rawID
        set.sourceIndex = try row.integer("setIndex", "index")
        set.targetReps = try row.integer("targetReps")
        set.rpe = rpe
        set.memo = try row.string("memo")
        return set
    }
}
