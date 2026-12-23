import Foundation
import XCTest
@testable import YeonsikIosProof

final class SettingsFileTests: XCTestCase {
    private func fixture() throws -> LoggedWorkout {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: "android-workout-transfer-v2",
            withExtension: "json", subdirectory: "Fixtures"))
        return try XCTUnwrap(AndroidWorkoutImport.read(Data(contentsOf: url)).workouts.first)
    }

    func testTransferV2RoundTripPreservesProvenanceAndCountsOmissions() throws {
        let workout = try fixture()
        let missing = LoggedWorkout(id: UUID(), routineID: nil, title: "수기 종목",
            startedAt: workout.startedAt, completedAt: workout.completedAt, exercises: [
                LoggedExercise(id: UUID(), routineExerciseID: nil, name: "직접 추가", catalog: nil)
            ])
        let cardio = CardioLog(activityID: "walking", environmentID: "outdoor", title: "걷기",
            startedAt: workout.startedAt, status: "completed", durationMillis: 75_000)
        let output = try SettingsTransfer.encode(history: [workout, missing], cardio: [cardio], importedCardio: [])
        XCTAssertTrue(output.summary.contains("근력 1건은 제외"))
        let imported = try AndroidWorkoutImport.read(output.bytes)
        XCTAssertEqual(imported.workouts.map(\.id), [workout.id])
        XCTAssertEqual(imported.cardio.first?.record.durationMillis, 75_000)
        let sets = try XCTUnwrap(imported.workouts.first).exercises.flatMap(\.sets)
        XCTAssertEqual(sets.first?.unit, .lb)
        XCTAssertEqual(sets.first?.inputWeight, 100)
        let original = try XCTUnwrap(workout.exercises.flatMap(\.sets).last?.assistedWeightKg)
        let assisted = try XCTUnwrap(sets.last)
        XCTAssertEqual(assisted.unit, .lb)
        XCTAssertEqual(assisted.inputWeight, 35)
        // The Android fixture stores the binary Double product of 35 lb and 0.45359237.
        XCTAssertEqual(try XCTUnwrap(assisted.assistedWeightKg), original)
        XCTAssertEqual(original, 15.87573295, accuracy: original.ulp)
        XCTAssertThrowsError(try SettingsTransfer.encode(history: [missing], cardio: [], importedCardio: []))
    }

    func testReexportKeepsNonUuidCardioReceiptAndUsesCurrentMeasurementsOnly() throws {
        let source: AndroidRow = ["format": "yeonsik.workout-transfer", "formatVersion": 2,
            "sourceApp": "yeonsik.fitnessapp",
            "workouts": [["sourceApp": "legacy.runner", "sourceRecordId": "session-071",
                           "date": "2026-10-02", "workoutType": "cardio", "category": "walking",
                           "durationSeconds": 19, "exercises": [AndroidRow]()] as AndroidRow]]
        let first = try AndroidWorkoutImport.read(JSONSerialization.data(withJSONObject: source))
        let receipt = try XCTUnwrap(first.cardio.first)
        var log = receipt.record
        log.durationMillis = 87_000
        let strength = try fixture()
        let output = try SettingsTransfer.encode(history: [strength], cardio: [log], importedCardio: [receipt])
        let document = try XCTUnwrap(JSONSerialization.jsonObject(with: output.bytes) as? AndroidRow)
        let exported = try XCTUnwrap(try document.objects("workouts").last)
        XCTAssertEqual(try exported.string("sourceApp"), "legacy.runner")
        XCTAssertEqual(try exported.string("sourceRecordId"), "session-071")
        XCTAssertEqual(try exported.integer("durationSeconds"), 87)
        XCTAssertEqual(try exported.string("date"), "2026-10-02")
        XCTAssertNil(exported["startedAt"])
        XCTAssertNil(exported["sourceOwnerID"])
        XCTAssertNil(exported["user_id"])
        let received = try AndroidWorkoutImport.read(output.bytes)
        XCTAssertEqual(received.cardio.first?.id, receipt.id)
        XCTAssertEqual(received.cardio.first?.record.activityID, "walking")
        XCTAssertEqual(received.workouts.first?.importSource?.recordID, strength.importSource?.recordID)
        XCTAssertEqual(received.workouts.first?.importSource?.app, strength.importSource?.app)
        var local = WorkoutData()
        _ = try received.merge(into: &local, cardioCanStart: true)
        XCTAssertEqual(try received.merge(into: &local, cardioCanStart: true).duplicates, 2)
        let wrong = ImportedCardioWorkout(sourceRecordID: receipt.sourceRecordID, sourceOwnerID: "other",
            sourceApp: receipt.sourceApp, record: log, points: [])
        XCTAssertThrowsError(try SettingsTransfer.encode(history: [], cardio: [log], importedCardio: [wrong]))
        XCTAssertThrowsError(try SettingsTransfer.encode(history: [], cardio: [log], importedCardio: [receipt, receipt]))
    }

    @MainActor
    func testAndroidEchoOfNativeIosRecordsDoesNotDuplicateEitherStore() async throws {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: directory) }
        let file = WorkoutFileRepository(url: directory.appendingPathComponent("workouts.json"))
        var strength = try fixture()
        strength.importSource = nil
        var local = WorkoutData()
        local.history = [strength]
        try await file.save(local)
        let tracker = CardioTracker(databaseDirectory: directory)
        let store = WorkoutStore(repository: file, cardio: tracker)
        await store.load()
        let walking = CardioLog(activityID: "walking", environmentID: "outdoor", title: "걷기",
            startedAt: strength.startedAt, status: "completed", durationMillis: 90_000)
        let saved = await tracker.savePast(walking)
        XCTAssertTrue(saved)
        let payload = try SettingsTransfer.encode(history: [strength], cardio: [walking], importedCardio: [])
        var echo = try XCTUnwrap(JSONSerialization.jsonObject(with: payload.bytes) as? AndroidRow)
        echo["sourceApp"] = "yeonsik.fitnessapp"
        let returned = try AndroidWorkoutImport.read(JSONSerialization.data(withJSONObject: echo))
        XCTAssertEqual(returned.cardio.first?.record.activityID, "walking")
        XCTAssertEqual(try store.preview(returned).duplicates, 2)
        let result = try await store.importWorkouts(returned)
        XCTAssertFalse(result.changed)
        XCTAssertEqual(store.data?.history.map(\.id), [strength.id])
        XCTAssertEqual(tracker.records.history.map(\.id), [walking.id])
    }

    func testCsvProtectsFormulaAndIncludesWeightAndCardio() throws {
        let day = try XCTUnwrap(AndroidWorkoutImport.calendarDay("2026-12-22"))
        let log = CardioLog(title: "\u{FEFF}=1+2", startedAt: day, status: "completed",
                            durationMillis: 93_000, averageBpm: 110, sourceDate: "2026-12-22")
        let csv = SettingsTransfer.csv(history: [try fixture()], cardio: [log], weights: "체중,2026-12-22,,,실험\r\n")
        XCTAssertTrue(csv.starts(with: [0xef, 0xbb, 0xbf]))
        let text = String(decoding: csv, as: UTF8.self)
        XCTAssertTrue(text.contains("운동,2026-12-22,'\u{FEFF}=1+2,cardio/other,93,"))
        XCTAssertTrue(text.contains("평균 심박수\r\n"))
        XCTAssertTrue(text.hasSuffix("체중,2026-12-22,,,실험\r\n"))
    }

    func testFleekCanBeImportedTwiceWithoutReplacingLocalSets() throws {
        let raw = "date,exercise,reps,weight(kg),rpe\n2026-12-22,벤치,8,55,7\n2026-12-22,벤치,7,55,8"
        let batch = try SettingsTransfer.fleek(Data(raw.utf8))
        var local = WorkoutData()
        XCTAssertEqual(try batch.merge(into: &local, cardioCanStart: true).workouts, 1)
        XCTAssertEqual(local.history.first?.exercises.first?.sets.last?.rpe, 8)
        let duplicate = try SettingsTransfer.fleek(Data(raw.utf8))
        XCTAssertEqual(try duplicate.merge(into: &local, cardioCanStart: true).duplicates, 1)
        XCTAssertEqual(local.history.count, 1)
    }

    func testBackupPreservesNativeIDsAndRejectsDuplicateDataBeforeRestore() async throws {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: directory) }
        let repository = WorkoutFileRepository(url: directory.appendingPathComponent("workouts.json"))
        let routine = WorkoutRoutine(name: "원래 루틴", exercises: [])
        let workout = LoggedWorkout(id: UUID(), routineID: routine.id, title: "오늘 운동",
            startedAt: Date(), completedAt: nil, exercises: [])
        var original = WorkoutData()
        original.routines = [routine]
        original.inProgress = workout
        original.removedImportedWorkouts = [UUID()]
        let archive = SettingsBackup(workouts: original, body: "{}", development: #"{"target":null,"daily":{}}"#,
                                     information: InformationLedger([]))
        let bytes = try archive.encoded()
        let batch = try JSONDecoder().decode(SettingsBackup.self, from: bytes).batch()
        var local = WorkoutData()
        _ = try batch.merge(into: &local, cardioCanStart: true)
        local.routines[0].name = "로컬에서 변경"
        try await repository.save(local)
        var reloaded = try await repository.load()
        XCTAssertEqual(reloaded.inProgress?.id, workout.id)
        XCTAssertEqual(reloaded.removedImportedWorkouts, original.removedImportedWorkouts)
        XCTAssertFalse(try batch.merge(into: &reloaded, cardioCanStart: true).changed)
        XCTAssertEqual(reloaded.routines.first?.name, "로컬에서 변경")
        original.routines.append(routine)
        XCTAssertThrowsError(try SettingsBackup(workouts: original, body: "{}", development: "{}",
                                               information: InformationLedger([])).batch())
    }

    func testBackupRejectsMissingDamagedOrForeignLedgerAndIdentifiesLegacyFormat() throws {
        let ledger = InformationLedger([InformationLedger.token(root: "fixture")])
        let archive = SettingsBackup(workouts: WorkoutData(), body: "{}", development: "{}", information: ledger)
        let bytes = try archive.encoded()
        var root = try XCTUnwrap(JSONSerialization.jsonObject(with: bytes) as? [String: Any])
        let saved = try XCTUnwrap(root["information"] as? [String: Any])
        func batch(_ object: [String: Any]) throws -> WorkoutImportBatch {
            try JSONDecoder().decode(SettingsBackup.self, from: JSONSerialization.data(withJSONObject: object)).batch()
        }
        let invalidChanges: [(String, Any)] = [
            ("owner", "other"), ("checksum", "broken"),
            ("tokens", ledger.tokens + ledger.tokens), ("tokens", [String]())
        ]
        for (key, value) in invalidChanges {
            var bad = saved
            bad[key] = value
            root["information"] = bad
            XCTAssertThrowsError(try batch(root))
        }
        root["information"] = nil
        XCTAssertThrowsError(try batch(root))
        root["version"] = 1
        XCTAssertNil(try batch(root).information)
        root["information"] = saved
        XCTAssertThrowsError(try batch(root))
    }

    func testSnapshotDoesNotPauseLiveCardioOrProjectAwayGpsData() async throws {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: folder) }
        let db = CardioDatabase(directory: folder)
        _ = try await db.load(imported: [])
        let start = Date(timeIntervalSince1970: 1700000000)
        let row = CardioLog(activityID: "walking", environmentID: "outdoor", title: "실외 걷기",
            startedAt: start, status: "tracking", resumedAt: start, durationMillis: 0, gpsMeters: 0)
        try await db.insert(row)
        let fix = CardioFix(millis: start.cardioMillis, latitude: 37, longitude: 127, accuracy: 4, speed: nil)
        _ = try await db.accept(row.id, fixes: [fix])
        let snapshot = try await db.backup(imported: [], now: start.addingTimeInterval(12))
        XCTAssertEqual(snapshot.first?.record.status, "paused")
        XCTAssertEqual(snapshot.first?.record.durationMillis, 12_000)
        XCTAssertEqual(snapshot.first?.points.first?.millis, fix.millis)
        let live = try await db.records()
        XCTAssertEqual(live.active?.status, "tracking")
        let target = CardioDatabase(directory: folder.appendingPathComponent("destination"))
        let restored = try await target.load(imported: snapshot)
        XCTAssertEqual(restored.active?.pointCount, 1)
    }
}
