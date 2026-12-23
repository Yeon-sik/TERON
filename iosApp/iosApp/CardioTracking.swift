import CoreLocation
import Foundation
import SQLite3
import SwiftUI
import YeonsikShared

struct CardioFix: Codable, Sendable {
    let millis: Int64
    let latitude: Double
    let longitude: Double
    let accuracy: Double
    let speed: Double?
    var segmentMeters: Double = 0
    var startsSegment = false

    var sample: CardioLocationSample {
        CardioLocationSample(latitude: latitude, longitude: longitude, accuracyMeters: Float(accuracy),
            capturedAtMillis: KotlinLong(value: millis), reportedSpeedMetersPerSecond: speed.map { KotlinFloat(value: Float($0)) })
    }
}

struct CardioLog: Codable, Identifiable, Sendable {
    var id = UUID()
    var activityID: String?
    var environmentID: String?
    var title: String
    var startedAt: Date
    var finishedAt: Date?
    var status: String
    var resumedAt: Date?
    var durationMillis: Int64?
    var gpsMeters: Double?
    var manualMeters: Double?
    var averageBpm: Double?
    var pointCount = 0
    var gpsStatus = "not_used"
    var lastFix: CardioFix?
    var sourceDate: String?
    var reportedMeters: Double?
    var knownStartTime: Bool?

    var isActive: Bool { status != "completed" }
    var activity: CardioActivityType? { IosCardioHostKt.cardioActivity(id: activityID ?? "") }
    var environment: CardioEnvironment? { IosCardioHostKt.cardioEnvironment(id: environmentID ?? "") }
    var usesGPS: Bool {
        guard let activity, let environment else { return false }
        return activity.usesGps(environment: environment)
    }
    var canEnterDistance: Bool { environment == .indoor && activity?.supportsManualDistance == true }
    var recordedMeters: Double? { reportedMeters ?? (usesGPS ? (pointCount == 0 ? nil : gpsMeters) : manualMeters) }

    /// A full Android backup can supply fields absent from a previously imported workout transfer.
    /// Values already present on this device continue to own their fields.
    func fillingMissingValues(from source: CardioLog) -> CardioLog {
        var enriched = self
        enriched.activityID = activityID ?? source.activityID
        enriched.environmentID = environmentID ?? source.environmentID
        enriched.durationMillis = durationMillis ?? source.durationMillis
        enriched.manualMeters = manualMeters ?? source.manualMeters
        enriched.gpsMeters = gpsMeters ?? source.gpsMeters
        enriched.averageBpm = averageBpm ?? source.averageBpm
        enriched.finishedAt = finishedAt ?? source.finishedAt
        // A transfer can infer its day from a timestamp. The local backup includes Android's recorded date.
        enriched.sourceDate = source.sourceDate ?? sourceDate
        enriched.reportedMeters = reportedMeters ?? source.reportedMeters
        if knownStartTime == false && source.knownStartTime != false {
            enriched.startedAt = source.startedAt
            enriched.knownStartTime = true
        }
        if pointCount == 0 && source.pointCount > 0 {
            enriched.pointCount = source.pointCount
            enriched.gpsStatus = source.gpsStatus
        }
        return enriched
    }

    var snapshot: CardioSessionSnapshot? {
        guard let activity, let environment else { return nil }
        return CardioSessionSnapshot(recordId: id.uuidString, activityId: activity.id, activityLabel: title,
            status: status, startedAtEpochMillis: startedAt.cardioMillis,
            lastResumedAtEpochMillis: resumedAt.map { KotlinLong(value: $0.cardioMillis) },
            activeDurationMillis: durationMillis ?? 0, distanceMeters: gpsMeters ?? 0,
            acceptedPointCount: Int32(clamping: pointCount), gpsStatus: gpsStatus,
            averageHeartRateBpm: averageBpm.map { KotlinDouble(value: $0) }, environment: environment,
            manualDistanceMeters: manualMeters.map { KotlinDouble(value: $0) })
    }

    func elapsed(at now: Date) -> Int64 {
        (durationMillis ?? 0) + (status == "tracking" ? resumedAt.map { max(0, now.cardioMillis - $0.cardioMillis) } ?? 0 : 0)
    }
}

extension Date {
    var cardioMillis: Int64 { Int64((timeIntervalSince1970 * 1000).rounded()) }
}

struct CardioError: LocalizedError {
    let errorDescription: String?
    init(_ text: String) { errorDescription = text }
}

struct CardioRecords {
    let active: CardioLog?
    let history: [CardioLog]
}

struct CardioMapPoint {
    let millis: Int64
    let position: CLLocationCoordinate2D
}

/// Session transitions and accepted fixes share a SQLite transaction. GPS samples append independently
/// of workout history so an outdoor session does not rewrite previous routes or any strength records.
actor CardioDatabase {
    private var handle: OpaquePointer?
    private let databaseDirectory: URL?
    private let transient = unsafeBitCast(-1, to: sqlite3_destructor_type.self)
    private enum Value { case text(String), integer(Int64), real(Double), blob(Data) }
    private let decoder = JSONDecoder()
    private let encoder = JSONEncoder()
    private var resetLocationSegmentOnLoad = true

    init(directory: URL? = nil) { databaseDirectory = directory }

    deinit { if let handle { sqlite3_close(handle) } }

    private func open() throws {
        if handle != nil { return }
        let directory: URL
        if let databaseDirectory { directory = databaseDirectory }
        else {
            let support = try FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask,
                appropriateFor: nil, create: true)
            directory = support.appendingPathComponent("FitnessCardio", isDirectory: true)
        }
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true,
            attributes: [.protectionKey: FileProtectionType.completeUntilFirstUserAuthentication])
        var db: OpaquePointer?
        guard sqlite3_open_v2(directory.appendingPathComponent("cardio.sqlite").path, &db,
                SQLITE_OPEN_READWRITE | SQLITE_OPEN_CREATE | SQLITE_OPEN_FULLMUTEX, nil) == SQLITE_OK else {
            if let db { sqlite3_close(db) }
            throw CardioError("유산소 기록 파일을 열지 못했습니다.")
        }
        handle = db
        do {
            let version: [Int32] = try rows("PRAGMA user_version") { sqlite3_column_int($0, 0) }
            guard version == [0] || version == [1] || version == [2] else { throw CardioError("지원하지 않는 유산소 기록 버전입니다.") }
            try run("PRAGMA foreign_keys=ON")
            if version == [0] {
                try transaction {
                    try run("CREATE TABLE sessions(id TEXT PRIMARY KEY,active INTEGER NOT NULL,started REAL NOT NULL,data BLOB NOT NULL)")
                    try run("CREATE UNIQUE INDEX one_active ON sessions(active) WHERE active=1")
                    try run("CREATE TABLE fixes(session TEXT NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,ms INTEGER NOT NULL, data BLOB NOT NULL,PRIMARY KEY(session,ms))")
                    try run("CREATE TABLE imported(id TEXT PRIMARY KEY, quality INTEGER NOT NULL)")
                    try run("PRAGMA user_version=2")
                }
            } else if version == [1] {
                try transaction {
                    try run("ALTER TABLE imported ADD COLUMN quality INTEGER NOT NULL DEFAULT 1")
                    try run("PRAGMA user_version=2")
                }
            }
        } catch {
            sqlite3_close(db)
            handle = nil
            throw error
        }
    }

    private func statement(_ sql: String, _ values: [Value]) throws -> OpaquePointer {
        guard let handle else { throw CardioError("유산소 기록 파일이 닫혔습니다.") }
        var result: OpaquePointer?
        guard sqlite3_prepare_v2(handle, sql, -1, &result, nil) == SQLITE_OK, let result else {
            throw CardioError("유산소 기록을 읽거나 저장하지 못했습니다.")
        }
        for (index, value) in values.enumerated() {
            let i = Int32(index + 1)
            let code: Int32
            switch value {
            case .text(let s): code = sqlite3_bind_text(result, i, s, -1, transient)
            case .integer(let n): code = sqlite3_bind_int64(result, i, n)
            case .real(let n): code = sqlite3_bind_double(result, i, n)
            case .blob(let data):
                code = data.withUnsafeBytes { sqlite3_bind_blob(result, i, $0.baseAddress, Int32($0.count), transient) }
            }
            guard code == SQLITE_OK else {
                sqlite3_finalize(result)
                throw CardioError("유산소 기록 값을 저장하지 못했습니다.")
            }
        }
        return result
    }

    private func run(_ sql: String, _ values: [Value] = []) throws {
        let s = try statement(sql, values)
        defer { sqlite3_finalize(s) }
        guard sqlite3_step(s) == SQLITE_DONE else { throw CardioError("유산소 기록 변경을 저장하지 못했습니다.") }
    }

    private func rows<T>(_ sql: String, _ values: [Value] = [],
                         _ read: (OpaquePointer) throws -> T) throws -> [T] {
        let s = try statement(sql, values)
        defer { sqlite3_finalize(s) }
        var result: [T] = []
        var step = sqlite3_step(s)
        while step == SQLITE_ROW { result.append(try read(s)); step = sqlite3_step(s) }
        guard step == SQLITE_DONE else { throw CardioError("유산소 기록을 읽지 못했습니다.") }
        return result
    }

    private func decoded<T: Decodable>(_ type: T.Type, _ s: OpaquePointer) throws -> T {
        guard let ptr = sqlite3_column_blob(s, 0) else { throw CardioError("저장된 유산소 기록을 읽지 못했습니다.") }
        return try decoder.decode(type, from: Data(bytes: ptr, count: Int(sqlite3_column_bytes(s, 0))))
    }

    private func transaction<T>(_ action: () throws -> T) throws -> T {
        try run("BEGIN IMMEDIATE")
        do { let value = try action(); try run("COMMIT"); return value }
        catch { try? run("ROLLBACK"); throw error }
    }

    private func store(_ session: CardioLog, insert: Bool) throws {
        let data = try encoder.encode(session)
        let active = Value.integer(session.isActive ? 1 : 0)
        if insert {
            try run("INSERT INTO sessions(id,active,started,data) VALUES(?,?,?,?)",
                [.text(session.id.uuidString), active, .real(session.startedAt.timeIntervalSince1970), .blob(data)])
        } else {
            try run("UPDATE sessions SET active=?, started=?, data=? WHERE id=?",
                [active, .real(session.startedAt.timeIntervalSince1970), .blob(data), .text(session.id.uuidString)])
        }
    }

    private func storeFix(_ fix: CardioFix, id: UUID) throws {
        try run("INSERT INTO fixes(session,ms,data) VALUES(?,?,?)",
            [.text(id.uuidString), .integer(fix.millis), .blob(try encoder.encode(fix))])
    }

    func load(imported: [ImportedCardioWorkout], removed: Set<UUID> = []) throws -> CardioRecords {
        try open()
        if !imported.isEmpty || !removed.isEmpty {
            try transaction {
                for id in removed {
                    let key = Value.text(id.uuidString)
                    try run("DELETE FROM sessions WHERE id=? AND EXISTS(SELECT 1 FROM imported WHERE id=?)", [key, key])
                }
                for item in imported where !removed.contains(item.id) {
                    let key = Value.text(item.id.uuidString)
                    let quality = try rows("SELECT quality FROM imported WHERE id=?", [key]) { Int(sqlite3_column_int($0, 0)) }.first
                    if let quality {
                        guard quality < item.quality else { continue }
                        if let local = try rows("SELECT data FROM sessions WHERE id=?", [key], { try decoded(CardioLog.self, $0) }).first,
                           !local.isActive && !item.isActive {
                            try store(local.fillingMissingValues(from: item.record), insert: false)
                            if local.pointCount == 0 {
                                for point in item.points { try storeFix(point, id: item.id) }
                            }
                        }
                        try run("UPDATE imported SET quality=? WHERE id=?", [.integer(Int64(item.quality)), key])
                    } else {
                        try store(item.record, insert: true)
                        for point in item.points { try storeFix(point, id: item.id) }
                        try run("INSERT INTO imported(id,quality) VALUES(?,?)", [key, .integer(Int64(item.quality))])
                    }
                }
            }
        }
        var current = try records()
        if resetLocationSegmentOnLoad {
            if var active = current.active, active.lastFix != nil {
                active.lastFix = nil
                try store(active, insert: false)
                current = CardioRecords(active: active, history: current.history)
            }
            resetLocationSegmentOnLoad = false
        }
        return current
    }

    func records() throws -> CardioRecords {
        let sessions = try rows("SELECT data FROM sessions ORDER BY started DESC,id") { try decoded(CardioLog.self, $0) }
        return CardioRecords(active: sessions.first(where: \.isActive), history: sessions.filter { !$0.isActive })
    }

    func insert(_ row: CardioLog) throws {
        try open()
        try store(row, insert: true)
    }

    func deleteCompleted(_ id: UUID) throws {
        try transaction {
            try run("DELETE FROM sessions WHERE active=0 AND id=?", [.text(id.uuidString)])
            guard sqlite3_changes(handle) == 1 else { throw CardioError("삭제할 완료 기록을 찾을 수 없습니다.") }
        }
    }

    private func active(_ id: UUID) throws -> CardioLog {
        let result = try rows("SELECT data FROM sessions WHERE id=? AND active=1", [.text(id.uuidString)]) {
            try decoded(CardioLog.self, $0)
        }
        guard let current = result.first else { throw CardioError("진행 중인 유산소 기록을 찾을 수 없습니다.") }
        return current
    }

    func edit(_ id: UUID, action: CardioEdit, now: Date) throws {
        try transaction {
            var log = try active(id)
            switch action {
            case .pause:
                guard log.status == "tracking" else { return }
                log.durationMillis = log.elapsed(at: now)
                log.status = "paused"; log.resumedAt = nil; log.lastFix = nil
                if log.usesGPS { log.gpsStatus = "stopped" }
            case .resume:
                guard log.status == "paused" else { return }
                log.status = "tracking"; log.resumedAt = now; log.lastFix = nil
                if log.usesGPS { log.gpsStatus = "searching" }
            case .bpm(let bpm): log.averageBpm = bpm
            case .finish(let bpm, let meters):
                guard meters == nil || log.canEnterDistance else { throw CardioError("이 운동에는 기구 거리를 입력할 수 없습니다.") }
                log.durationMillis = max(1, log.elapsed(at: now) / 1000) * 1000
                log.finishedAt = now; log.resumedAt = nil; log.status = "completed"
                log.averageBpm = bpm; log.manualMeters = meters; log.lastFix = nil
            case .discard:
                try run("DELETE FROM sessions WHERE id=?", [.text(id.uuidString)])
                return
            }
            try store(log, insert: false)
        }
    }

    func accept(_ id: UUID, fixes: [CardioFix], gpsStatus: String? = nil) throws -> CardioLog? {
        try transaction {
            guard var log = try rows("SELECT data FROM sessions WHERE id=? AND active=1", [.text(id.uuidString)],
                { try decoded(CardioLog.self, $0) }).first, log.status == "tracking", log.usesGPS,
                let type = log.activity, let resumed = log.resumedAt else { return nil }
            var updated = false
            if let gpsStatus, gpsStatus != log.gpsStatus { log.gpsStatus = gpsStatus; updated = true }
            for var fix in fixes where fix.millis >= resumed.cardioMillis {
                let result = CardioDistanceFilter.shared.evaluate(activityType: type, previous: log.lastFix?.sample, candidate: fix.sample)
                if !result.accepted {
                    if ["INACCURATE", "TOO_FAST"].contains(result.reason.name) && log.gpsStatus != "weak" {
                        log.gpsStatus = "weak"; updated = true
                    }
                    continue
                }
                fix.segmentMeters = result.segmentDistanceMeters
                fix.startsSegment = log.lastFix == nil
                try storeFix(fix, id: id)
                log.gpsMeters = (log.gpsMeters ?? 0) + fix.segmentMeters
                log.lastFix = fix; log.gpsStatus = "ready"; log.pointCount += 1
                updated = true
            }
            if updated { try store(log, insert: false) }
            return updated ? log : nil
        }
    }

    /// Read raw fixes and the current session in one actor turn. The map projection is intentionally lossy.
    func backup(imported: [ImportedCardioWorkout], now: Date) throws -> [ImportedCardioWorkout] {
        let origins = Dictionary(grouping: imported, by: \.id)
        let snapshot = try records()
        return try (snapshot.history + [snapshot.active].compactMap { $0 }).map { item in
            var row = item
            if row.status == "tracking" {
                row.durationMillis = row.elapsed(at: now)
                row.status = "paused"
                row.resumedAt = nil
                row.lastFix = nil
                if row.usesGPS { row.gpsStatus = "stopped" }
            }
            let points = try rows("SELECT data FROM fixes WHERE session=? ORDER BY ms", [.text(row.id.uuidString)]) {
                try decoded(CardioFix.self, $0)
            }
            guard points.count == row.pointCount else { throw CardioError("저장된 GPS 경로 수를 확인해 주세요.") }
            let source = origins[row.id]?.first
            return ImportedCardioWorkout(sourceRecordID: source?.sourceRecordID ?? row.id.uuidString,
                sourceOwnerID: source?.sourceOwnerID ?? AndroidWorkoutImport.owner,
                sourceApp: source?.sourceApp ?? "teron.ios", record: row, points: points,
                backup: source == nil ? true : source?.backup)
        }
    }

    func route(_ id: UUID, count: Int) throws -> [[CardioMapPoint]] {
        let projection = CardioRouteProjection.companion.builder(rawPointCount: Int32(clamping: count), maxDisplayPoints: 800)
        let s = try statement("SELECT data FROM fixes WHERE session=? ORDER BY ms", [.text(id.uuidString)])
        defer { sqlite3_finalize(s) }
        var step = sqlite3_step(s)
        while step == SQLITE_ROW {
            let fix = try decoded(CardioFix.self, s)
            if fix.startsSegment { projection.startSegment() }
            _ = projection.add(capturedAtMillis: fix.millis, latitude: fix.latitude, longitude: fix.longitude)
            step = sqlite3_step(s)
        }
        guard step == SQLITE_DONE else { throw CardioError("GPS 경로를 읽지 못했습니다.") }
        return projection.build().segments.map { segment in
            segment.map { point in
                CardioMapPoint(millis: point.capturedAtMillis,
                    position: CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude))
            }
        }
    }
}

enum CardioEdit { case pause, resume, bpm(Double?), finish(Double?, Double?), discard }

@MainActor
final class CardioTracker: NSObject, ObservableObject, @preconcurrency CLLocationManagerDelegate {
    @Published private(set) var records = CardioRecords(active: nil, history: [])
    @Published private(set) var ready = false
    @Published private(set) var working = false
    @Published var error: String?
    private let database: CardioDatabase
    private var location: CLLocationManager?
    private var trackingID: UUID?
    private var lastWrite: Task<Void, Never>?
    var canStartStrength: Bool { ready && !working && records.active == nil }

    override init() { database = CardioDatabase(); super.init() }
    init(databaseDirectory: URL) { database = CardioDatabase(directory: databaseDirectory); super.init() }

    func load(imported: [ImportedCardioWorkout] = [], removed: Set<UUID> = []) async {
        do {
            records = try await database.load(imported: imported, removed: removed)
            ready = true
            error = nil
            configureLocation()
        } catch { ready = false; self.error = error.localizedDescription }
    }

    func start(activity: CardioActivityType, environment: CardioEnvironment, strength: WorkoutStore) async -> Bool {
        guard ready && !working && !strength.isWorking && strength.data?.inProgress == nil else {
            error = "진행 중인 운동을 먼저 이어가세요."; return false
        }
        if records.active != nil { return true }
        guard activity.supportsEnvironment(environment: environment) else { error = "운동 환경을 확인해 주세요."; return false }
        let now = Date()
        let gps = activity.usesGps(environment: environment)
        let row = CardioLog(activityID: activity.id, environmentID: environment.id,
            title: activity.sessionLabel(environment: environment), startedAt: now, status: "tracking",
            resumedAt: now, durationMillis: 0, gpsMeters: gps ? 0 : nil, gpsStatus: gps ? "searching" : "not_used")
        return await write { try await self.database.insert(row) }
    }

    func savePast(_ log: CardioLog) async -> Bool { await write { try await self.database.insert(log) } }

    func edit(_ id: UUID, _ action: CardioEdit) async -> Bool {
        await write { try await self.database.edit(id, action: action, now: Date()) }
    }

    func deleteCompleted(_ id: UUID) async -> Bool { await write { try await self.database.deleteCompleted(id) } }

    private func write(_ mutation: () async throws -> Void) async -> Bool {
        guard ready, !working else { return false }
        working = true
        defer { working = false }
        do {
            await lastWrite?.value
            try await mutation()
            records = try await database.records()
            configureLocation()
            return true
        } catch { self.error = error.localizedDescription; return false }
    }

    private func configureLocation() {
        guard let row = records.active, row.usesGPS, row.status == "tracking" else {
            location?.stopUpdatingLocation(); location?.delegate = nil; location = nil; trackingID = nil; return
        }
        if trackingID == row.id && location != nil { return }
        location?.stopUpdatingLocation(); location?.delegate = nil
        let manager = CLLocationManager()
        location = manager; trackingID = row.id; manager.delegate = self
        manager.activityType = .fitness
        manager.desiredAccuracy = kCLLocationAccuracyBest
        manager.distanceFilter = kCLDistanceFilterNone
        manager.pausesLocationUpdatesAutomatically = false
        manager.allowsBackgroundLocationUpdates = true
        manager.showsBackgroundLocationIndicator = true
        updatePermission(manager)
    }

    private func updatePermission(_ manager: CLLocationManager) {
        switch manager.authorizationStatus {
        case .notDetermined: manager.requestWhenInUseAuthorization()
        case .authorizedAlways, .authorizedWhenInUse:
            if manager.accuracyAuthorization == .fullAccuracy {
                manager.startUpdatingLocation()
            } else {
                manager.stopUpdatingLocation()
                enqueue([], status: "permission_missing")
            }
        default: manager.stopUpdatingLocation(); enqueue([], status: "permission_missing")
        }
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        guard manager === location else { return }
        updatePermission(manager)
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard manager === location else { return }
        enqueue(locations.map {
            CardioFix(millis: $0.timestamp.cardioMillis, latitude: $0.coordinate.latitude, longitude: $0.coordinate.longitude,
                accuracy: $0.horizontalAccuracy, speed: $0.speed >= 0 ? $0.speed : nil)
        })
    }

    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        guard manager === location else { return }
        enqueue([], status: (error as? CLError)?.code == .denied ? "permission_missing" : "unavailable")
    }

    private func enqueue(_ fixes: [CardioFix], status: String? = nil) {
        guard let id = trackingID else { return }
        let previous = lastWrite
        lastWrite = Task {
            await previous?.value
            do {
                guard let row = try await database.accept(id, fixes: fixes, gpsStatus: status),
                      records.active?.id == id && !working else { return }
                records = CardioRecords(active: row, history: records.history)
            } catch { self.error = error.localizedDescription }
        }
    }

    func route(_ row: CardioLog) async throws -> [[CardioMapPoint]] {
        try await database.route(row.id, count: row.pointCount)
    }

    func backup(imported: [ImportedCardioWorkout]) async throws -> [ImportedCardioWorkout] {
        guard ready && !working else { throw WorkoutError.dataUnavailable }
        await lastWrite?.value
        return try await database.backup(imported: imported, now: Date())
    }
}

extension WorkoutStore {
    func removeCardio(id: UUID, active: Bool) async throws {
        let exists = active ? cardio.records.active?.id == id : cardio.records.history.contains { $0.id == id }
        guard exists, cardio.ready, !cardio.working, !isWorking else { throw WorkoutError.dataUnavailable }
        if data?.importedCardio?.contains(where: { $0.id == id }) == true {
            // Commit the tombstone and purge the archived route first. Relaunch replays a pending SQLite deletion.
            try await change(afterSave: { saved in
                await self.cardio.load(imported: saved.importedCardio ?? [], removed: saved.removedImportedWorkouts ?? [])
            }) { candidate in
                candidate.importedCardio?.removeAll(where: { $0.id == id })
                if candidate.removedImportedWorkouts == nil { candidate.removedImportedWorkouts = [] }
                candidate.removedImportedWorkouts?.insert(id)
            }
            guard cardio.ready else { throw CardioError("삭제를 저장했습니다. 유산소 화면에서 다시 불러오기를 눌러 주세요.") }
        } else {
            let saved: Bool
            if active { saved = await cardio.edit(id, .discard) }
            else { saved = await cardio.deleteCompleted(id) }
            guard saved else { throw CardioError(cardio.error ?? "유산소 기록을 삭제하지 못했습니다.") }
        }
    }
}
