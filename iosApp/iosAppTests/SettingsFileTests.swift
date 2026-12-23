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
        let output = try SettingsTransfer.encode(history: [workout, missing], cardio: [cardio])
        XCTAssertTrue(output.summary.contains("근력 1건은 제외"))
        let imported = try AndroidWorkoutImport.read(output.bytes)
        XCTAssertEqual(imported.workouts.map(\.id), [workout.id])
        XCTAssertEqual(imported.cardio.first?.record.durationMillis, 75_000)
        let sets = try XCTUnwrap(imported.workouts.first).exercises.flatMap(\.sets)
        XCTAssertEqual(sets.first?.unit, .lb)
        XCTAssertEqual(sets.first?.inputWeight, 100)
        XCTAssertEqual(sets.last?.assistedWeightKg, 15.87573295)
        XCTAssertThrowsError(try SettingsTransfer.encode(history: [missing], cardio: []))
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
        let archive = SettingsBackup(workouts: original, body: "{}", development: #"{"target":null,"daily":{}}"#)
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
        XCTAssertThrowsError(try SettingsBackup(workouts: original, body: "{}", development: "{}").batch())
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
