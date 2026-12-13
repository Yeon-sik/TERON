import Foundation
import XCTest
@testable import YeonsikIosProof

final class AndroidWorkoutMigrationTests: XCTestCase {
    private func fixture(_ name: String) throws -> Data {
        let url = try XCTUnwrap(Bundle(for: Self.self).url(forResource: name, withExtension: "json", subdirectory: "Fixtures"))
        return try Data(contentsOf: url)
    }

    func testFileImportReadsMultipleChunksAndRejectsOversizedBackup() throws {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + ".json")
        defer { try? FileManager.default.removeItem(at: url) }
        var document = Data(repeating: 0x20, count: 300 * 1024)
        document.append(try fixture("android-workout-backup"))
        try document.write(to: url)
        let batch = try AndroidWorkoutImport.readFile(url)
        XCTAssertEqual(batch.workouts.map(\.title), ["Android Transfer Strength"])

        let handle = try FileHandle(forWritingTo: url)
        try handle.truncate(atOffset: UInt64(AndroidWorkoutImport.maxBytes) + 1)
        try handle.close()
        XCTAssertThrowsError(try AndroidWorkoutImport.readFile(url)) { error in
            XCTAssertTrue(error.localizedDescription.contains("32 MiB"), error.localizedDescription)
        }
    }

    func testRoomExportSurvivesInstallStoreReopenAndRepeatedImport() async throws {
        for name in ["android-workout-transfer-v2", "android-workout-backup"] {
            let raw = try fixture(name)
            let source = try AndroidWorkoutImport.read(raw)
            let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
            defer { try? FileManager.default.removeItem(at: folder) }
            let fileURL = folder.appendingPathComponent("workouts.json")
            let repository = WorkoutFileRepository(url: fileURL)
            var local = WorkoutData()
            let old = WorkoutRoutine(name: "iPhone에 있던 루틴", exercises: [])
            local.routines.append(old)
            let counts = try source.merge(into: &local, cardioCanStart: true)
            XCTAssertEqual(counts.workouts, 1)
            XCTAssertEqual(counts.routines, name.hasSuffix("backup") ? 1 : 0)
            try await repository.save(local)
            var reopened = try await WorkoutFileRepository(url: fileURL).load()
            let history = try XCTUnwrap(reopened.history.first)
            XCTAssertEqual(history.title, "Android Transfer Strength")
            XCTAssertNotNil(history.completedAt)
            XCTAssertNotNil(history.importSource?.recordID)
            XCTAssertEqual(reopened.routines.first?.id, old.id)
            let exercises = history.exercises
            XCTAssertEqual(exercises.count, 3)
            XCTAssertEqual(exercises[0].catalog?.id, "chest_barbell_flat_bench_press")
            let bench = try XCTUnwrap(exercises[0].sets.first)
            XCTAssertTrue(bench.isCompleted)
            XCTAssertEqual(bench.inputWeight, 100)
            XCTAssertEqual(bench.unit, .lb)
            XCTAssertEqual(try XCTUnwrap(bench.weightKg), 45.359237, accuracy: 1e-7)
            XCTAssertEqual(bench.reps, 10)
            XCTAssertEqual(bench.rir, 2)
            XCTAssertNotNil(bench.sourceSetID)
            let plank = try XCTUnwrap(exercises[1].sets.first)
            XCTAssertEqual(plank.durationSeconds, 45)
            XCTAssertNil(plank.inputWeight)
            let assisted = try XCTUnwrap(exercises[2].sets.first)
            XCTAssertEqual(assisted.inputWeight, 35)
            XCTAssertEqual(assisted.loadStateID, "assisted")
            XCTAssertEqual(try XCTUnwrap(assisted.assistedWeightKg), 15.87573295, accuracy: 1e-7)
            XCTAssertEqual(assisted.reps, 8)
            XCTAssertEqual(assisted.rir, 1)
            XCTAssertEqual(reopened.history.flatMap(\.exercises).flatMap(\.sets).map(\.id),
                           source.workouts.flatMap(\.exercises).flatMap(\.sets).map(\.id))
            if name.hasSuffix("backup") {
                let routine = try XCTUnwrap(reopened.routines.first { $0.name == "Android Transfer Routine" })
                XCTAssertEqual(routine.exercises.count, 3)
            }
            let duplicate = try source.merge(into: &reopened, cardioCanStart: true)
            XCTAssertFalse(duplicate.changed)
            XCTAssertEqual(duplicate.duplicates, counts.workouts + counts.routines + counts.cardio)
            XCTAssertEqual(reopened.history.count, 1)
        }
    }

    func testVersionOneAbsenceAlternateKeysAndInvalidDocumentRollback() throws {
        let raw = try fixture("android-workout-transfer-v2")
        var root = try XCTUnwrap(JSONSerialization.jsonObject(with: raw) as? AndroidRow)
        root["version"] = 1
        root.removeValue(forKey: "formatVersion")
        root["sessions"] = root.removeValue(forKey: "workouts")
        func read(_ root: AndroidRow) throws -> WorkoutImportBatch {
            try AndroidWorkoutImport.read(JSONSerialization.data(withJSONObject: root))
        }
        var data = WorkoutData()
        let v1 = try read(root)
        _ = try v1.merge(into: &data, cardioCanStart: true)
        let original = try XCTUnwrap(data.history.first)
        let set = try XCTUnwrap(original.exercises.first?.sets.first)
        XCTAssertEqual(set.inputUnitMissing, true)
        XCTAssertNil(set.inputWeight)
        XCTAssertEqual(try XCTUnwrap(set.weightKg), 45.359237, accuracy: 1e-7)

        var damaged = try root.objects("sessions")[0]
        damaged["sourceRecordId"] = "invalid"
        damaged["startedAt"] = "잘못된 시각"
        root["sessions"] = try root.objects("sessions") + [damaged]
        XCTAssertThrowsError(try read(root))
        XCTAssertEqual(data.history.map(\.id), [original.id])

        var aliases = try XCTUnwrap(JSONSerialization.jsonObject(with: raw) as? AndroidRow)
        aliases["version"] = 99
        XCTAssertThrowsError(try read(aliases))
        var mixed = try XCTUnwrap(JSONSerialization.jsonObject(with: fixture("android-workout-backup")) as? AndroidRow)
        var tables = try XCTUnwrap(mixed["tables"] as? AndroidRow)
        var records = try tables.objects("workout_records")
        records[0]["user_id"] = "foreign-owner"
        tables["workout_records"] = records
        mixed["tables"] = tables
        XCTAssertThrowsError(try read(mixed))
    }

    @MainActor
    func testPreviewAndConfirmationThroughWorkoutStore() async throws {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: directory) }
        let repository = WorkoutFileRepository(url: directory.appendingPathComponent("workouts.json"))
        let store = WorkoutStore(repository: repository, cardio: CardioTracker(databaseDirectory: directory))
        await store.load()
        try await store.saveRoutine(WorkoutRoutine(name: "이 기기의 루틴", exercises: []))
        let batch = try AndroidWorkoutImport.read(fixture("android-workout-backup"))
        XCTAssertEqual(try store.preview(batch).workouts, 1)
        XCTAssertEqual(store.data?.history.count, 0)
        let saved = try await store.importWorkouts(batch)
        XCTAssertEqual(saved.workouts, 1)
        let reopened = WorkoutStore(repository: repository, cardio: CardioTracker(databaseDirectory: directory))
        await reopened.load()
        XCTAssertEqual(reopened.data?.routines.count, 2)
        XCTAssertEqual(reopened.data?.history.first?.exercises.count, 3)
        let duplicate = try await reopened.importWorkouts(batch)
        XCTAssertEqual(duplicate.duplicates, 2)
        XCTAssertFalse(duplicate.changed)

        let importedRoutine = try XCTUnwrap(reopened.data?.routines.first { $0.importedID != nil })
        let imported = try XCTUnwrap(reopened.data?.history.first)
        try await reopened.startWorkout(routineID: importedRoutine.id)
        let next = try XCTUnwrap(reopened.data?.inProgress)
        let bench = next.exercises[0]
        XCTAssertEqual(bench.sets[0].inputWeight, 100)
        XCTAssertEqual(bench.sets[0].unit, .lb)
        XCTAssertEqual(next.exercises[1].sets[0].durationSeconds, 45)
        XCTAssertEqual(next.exercises[2].sets[0].inputWeight, 35)
        XCTAssertTrue(next.exercises.allSatisfy { !$0.sets[0].isCompleted })
        XCTAssertNotEqual(bench.sets[0].id, imported.exercises[0].sets[0].id)
        try await reopened.saveSet(LoggedSet(id: bench.sets[0].id, unit: .lb, inputWeight: 110,
            weightKg: 49.8951607, reps: 8, rir: 1, completed: true), workoutID: next.id, exerciseID: bench.id)
        try await reopened.finishWorkout(id: next.id)
        let after = try await WorkoutFileRepository(url: directory.appendingPathComponent("workouts.json")).load()
        XCTAssertEqual(after.history.count, 2)
        XCTAssertEqual(after.history.first { $0.id == imported.id }?.exercises[0].sets[0].inputWeight, 100)
        XCTAssertEqual(after.history.first { $0.id == next.id }?.exercises[0].sets[0].inputWeight, 110)
    }

    func testStoredActiveWorkoutPreventsImportOverwrite() throws {
        let old = LoggedWorkout(id: UUID(), routineID: nil, title: "운동 중", startedAt: Date(), exercises: [])
        var local = WorkoutData()
        local.inProgress = old
        var root = try XCTUnwrap(JSONSerialization.jsonObject(with: fixture("android-workout-transfer-v2")) as? AndroidRow)
        var row = try root.objects("workouts")[0]
        row["status"] = "in_progress"
        row.removeValue(forKey: "endedAt")
        root["workouts"] = [row]
        let pending = try AndroidWorkoutImport.read(JSONSerialization.data(withJSONObject: root))
        XCTAssertThrowsError(try pending.merge(into: &local, cardioCanStart: true))
        XCTAssertEqual(local.inProgress?.id, old.id)
        XCTAssertTrue(local.history.isEmpty)
    }

    func testTransferFollowedByFullBackupAddsRoutineAndSetMetadataWithoutDuplicatingHistory() throws {
        let transfer = try AndroidWorkoutImport.read(fixture("android-workout-transfer-v2"))
        let backup = try AndroidWorkoutImport.read(fixture("android-workout-backup"))
        var data = WorkoutData()
        _ = try transfer.merge(into: &data, cardioCanStart: true)
        let occurrenceIDs = data.history[0].exercises.map(\.id)
        let detailed = try backup.merge(into: &data, cardioCanStart: true)
        XCTAssertEqual(detailed.enrichedStrength, 1)
        XCTAssertEqual(detailed.routines, 1)
        XCTAssertEqual(data.history.count, 1)
        XCTAssertEqual(data.history[0].exercises.map(\.id), occurrenceIDs)
        XCTAssertEqual(data.history[0].routineID, data.routines[0].id)
        XCTAssertTrue(data.history[0].exercises.allSatisfy { $0.sourceOccurrenceID != nil })
        XCTAssertFalse(try transfer.merge(into: &data, cardioCanStart: true).changed)
        XCTAssertFalse(try backup.merge(into: &data, cardioCanStart: true).changed)
        XCTAssertEqual(try AndroidWorkoutImport.instant("2026-06-02T18:00+09:00"),
                       try AndroidWorkoutImport.instant("2026-06-02T09:00:00Z"))
    }

    func testBackupEnrichmentKeepsLegacyNonUUIDSetIdentity() throws {
        var transfer = try XCTUnwrap(JSONSerialization.jsonObject(with: fixture("android-workout-transfer-v2")) as? AndroidRow)
        var sessions = try transfer.objects("workouts")
        var exercises = try sessions[0].objects("exercises")
        var sets = try exercises[0].objects("sets")
        let androidID = try sets[0].required("sourceSetId")
        sets[0]["sourceSetId"] = "legacy-set-7"
        exercises[0]["sets"] = sets
        sessions[0]["exercises"] = exercises
        transfer["workouts"] = sessions
        var backup = try XCTUnwrap(JSONSerialization.jsonObject(with: fixture("android-workout-backup")) as? AndroidRow)
        var tables = try XCTUnwrap(backup["tables"] as? AndroidRow)
        var backupSets = try tables.objects("workout_sets")
        let index = try XCTUnwrap(backupSets.firstIndex { $0["id"] as? String == androidID })
        backupSets[index]["id"] = "legacy-set-7"
        tables["workout_sets"] = backupSets
        backup["tables"] = tables
        var local = WorkoutData()
        func read(_ object: AndroidRow) throws -> WorkoutImportBatch {
            try AndroidWorkoutImport.read(JSONSerialization.data(withJSONObject: object))
        }
        _ = try read(transfer).merge(into: &local, cardioCanStart: true)
        let original = local.history[0].exercises[0].sets[0].id
        XCTAssertEqual(try read(backup).merge(into: &local, cardioCanStart: true).enrichedStrength, 1)
        XCTAssertEqual(local.history[0].exercises[0].sets[0].id, original)
        XCTAssertEqual(local.history[0].exercises[0].sets[0].sourceSetID, "legacy-set-7")
    }

    func testBackupKeepsEquipmentNotesWhenThePreviousWorkoutWasDeleted() throws {
        var backup = try XCTUnwrap(JSONSerialization.jsonObject(with: fixture("android-workout-backup")) as? AndroidRow)
        var tables = try XCTUnwrap(backup["tables"] as? AndroidRow)
        let rows = try tables.objects("workout_exercises")
        let bench = try XCTUnwrap(rows.first { $0["exercise_id"] as? String == "chest_barbell_flat_bench_press" })
        let parts = try ["variant", bench.required("family_id"), bench.required("canonical_variant_key"), bench.required("record_type")]
        let key = String(decoding: try JSONEncoder().encode(parts), as: UTF8.self)
        for table in ["workout_records", "workout_exercises", "workout_sets", "routines", "routine_exercises"] {
            tables[table] = [AndroidRow]()
        }
        tables["workout_setup_notes"] = [["exercise_key": key, "note": "Seat 5"]]
        backup["tables"] = tables
        let batch = try AndroidWorkoutImport.read(JSONSerialization.data(withJSONObject: backup))
        var data = WorkoutData()
        XCTAssertEqual(try batch.merge(into: &data, cardioCanStart: true).notes, 1)
        XCTAssertEqual(data.savedSetupNotes?["chest_barbell_flat_bench_press:weight_reps"], "Seat 5")
    }
}

extension AndroidWorkoutMigrationTests {
    @MainActor
    func testRealRoomOutdoorCardioExportsReopenInSQLite() async throws {
        let backupBytes = try fixture("android-cardio-backup")
        let document = try XCTUnwrap(JSONSerialization.jsonObject(with: backupBytes) as? AndroidRow)
        let tables = try XCTUnwrap(document["tables"] as? AndroidRow)
        let rawRecord = try XCTUnwrap(try tables.objects("workout_records").first)
        let gps = try XCTUnwrap(try tables.objects("cardio_sessions").first)
        let id = try XCTUnwrap(UUID(uuidString: try rawRecord.required("id")))
        let sourceDay = try rawRecord.required("date")
        let startMillis = try XCTUnwrap(gps["started_at_epoch_ms"] as? NSNumber).int64Value
        let elapsed = try XCTUnwrap(gps["active_duration_ms"] as? NSNumber).int64Value
        XCTAssertGreaterThanOrEqual(elapsed, 3000)

        let backup = try AndroidWorkoutImport.read(backupBytes)
        let transfer = try AndroidWorkoutImport.read(fixture("android-cardio-transfer-v2"))
        for backupFirst in [false, true] {
            let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
            defer { try? FileManager.default.removeItem(at: directory) }
            let repository = WorkoutFileRepository(url: directory.appendingPathComponent("workouts.json"))
            let store = WorkoutStore(repository: repository, cardio: CardioTracker(databaseDirectory: directory))
            await store.load()
            let first = try await store.importWorkouts(backupFirst ? backup : transfer)
            XCTAssertEqual(first.cardio, 1)
            XCTAssertEqual(first.workouts, 0)
            let firstDB = CardioDatabase(directory: directory)
            let firstRead = try await firstDB.load(imported: [])
            let saved = try XCTUnwrap(firstRead.history.first)
            XCTAssertEqual(saved.id, id)
            XCTAssertEqual(saved.title, "실외 달리기")
            XCTAssertEqual(saved.activityID, "running")
            XCTAssertEqual(saved.durationMillis, elapsed)
            if !backupFirst {
                XCTAssertNil(saved.recordedMeters)
                XCTAssertNil(saved.averageBpm)
                XCTAssertEqual(saved.pointCount, 0)
            }

            let second = try await store.importWorkouts(backupFirst ? transfer : backup)
            XCTAssertEqual(second.enrichedCardio, backupFirst ? 0 : 1)
            let duplicate = try await store.importWorkouts(backup)
            XCTAssertFalse(duplicate.changed)
            let reopened = CardioDatabase(directory: directory)
            let records = try await reopened.load(imported: [])
            XCTAssertNil(records.active)
            XCTAssertEqual(records.history.map(\.id), [id])
            let record = try XCTUnwrap(records.history.first)
            XCTAssertEqual(record.environmentID, "outdoor")
            XCTAssertEqual(record.sourceDate, sourceDay)
            XCTAssertEqual(record.durationMillis, elapsed)
            XCTAssertEqual(record.averageBpm, 148)
            XCTAssertEqual(try XCTUnwrap(record.recordedMeters), 17.76, accuracy: 0.1)
            XCTAssertEqual(record.pointCount, 3)
            let segments = try await reopened.route(id, count: record.pointCount)
            XCTAssertEqual(segments.map(\.count), [3])
            let points = segments.flatMap { $0 }
            XCTAssertEqual(points.map(\.millis), [startMillis, startMillis + 1500, startMillis + 3000])
            for (index, point) in points.enumerated() {
                XCTAssertEqual(point.position.latitude, 37, accuracy: 1e-8)
                XCTAssertEqual(point.position.longitude, 127 + Double(index) * 0.0001, accuracy: 1e-8)
            }
            let journal = try await repository.load()
            XCTAssertEqual(journal.importedCardio?.map(\.id), [id])
        }
    }

    func testGpsFixesAndPausePersistInSeparateRouteSegments() async throws {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: directory) }
        let db = CardioDatabase(directory: directory)
        _ = try await db.load(imported: [])
        let start = Date(timeIntervalSince1970: 1700000000)
        let row = CardioLog(activityID: "walking", environmentID: "outdoor", title: "실외 걷기",
            startedAt: start, status: "tracking", resumedAt: start, durationMillis: 0, gpsMeters: 0)
        try await db.insert(row)

        func fix(_ offset: Int64, _ lon: Double, _ accuracy: Double = 4) -> CardioFix {
            CardioFix(millis: start.cardioMillis + offset, latitude: 37.0, longitude: lon,
                accuracy: accuracy, speed: nil)
        }
        let firstBatch = try await db.accept(row.id, fixes: [fix(-1000, 127.0), fix(0, 127.0),
            fix(1000, 127.0000001), fix(2000, 127.001, 200), fix(4000, 127.0001)])
        let first = try XCTUnwrap(firstBatch)
        XCTAssertEqual(first.pointCount, 2)
        XCTAssertEqual(try XCTUnwrap(first.gpsMeters), 8.88, accuracy: 0.1)
        try await db.edit(row.id, action: .pause, now: start.addingTimeInterval(7))
        let ignored = try await db.accept(row.id, fixes: [fix(7500, 128.0)])
        XCTAssertNil(ignored)
        try await db.edit(row.id, action: .resume, now: start.addingTimeInterval(8))
        _ = try await db.accept(row.id, fixes: [fix(8000, 128.0), fix(12000, 128.0001)])
        try await db.edit(row.id, action: .finish(148, nil), now: start.addingTimeInterval(14))

        let reopened = CardioDatabase(directory: directory)
        let state = try await reopened.load(imported: [])
        XCTAssertNil(state.active)
        let result = try XCTUnwrap(state.history.first)
        XCTAssertEqual(result.durationMillis, 13000)
        XCTAssertEqual(result.averageBpm, 148)
        XCTAssertEqual(result.pointCount, 4)
        XCTAssertEqual(try XCTUnwrap(result.gpsMeters), 17.76, accuracy: 0.2)
        let segments = try await reopened.route(result.id, count: result.pointCount)
        XCTAssertEqual(segments.map(\.count), [2, 2])
        try await reopened.deleteCompleted(result.id)
        let deleted = try await reopened.load(imported: [])
        let purged = try await reopened.route(result.id, count: result.pointCount)
        XCTAssertTrue(deleted.history.isEmpty)
        XCTAssertTrue(purged.isEmpty)
    }

    @MainActor
    func testDailyWorkoutUsesRecordedDayDurationAndUnknownClockTimes() throws {
        let recordedDay = "2026-06-01"
        let lateUTC = try AndroidWorkoutImport.workout(["sourceRecordId": "past-active", "status": "in_progress",
            "startedAt": "2026-06-01T22:00Z", "endedAt": "2026-06-01T23:00Z",
            "exercises": [AndroidRow]()], sourceApp: "fitness", version: 2)
        XCTAssertEqual(lateUTC.importSource?.day, "2026-06-02")
        XCTAssertEqual(lateUTC.plannedEnd, try AndroidWorkoutImport.instant("2026-06-01T23:00:00Z"))
        let dateOnly = try AndroidWorkoutImport.workout(["sourceRecordId": "date-only", "date": recordedDay,
            "durationSeconds": 300, "exercises": [AndroidRow]()], sourceApp: "fitness", version: 2)
        let timed = try AndroidWorkoutImport.workout(["sourceRecordId": "timed", "date": recordedDay,
            "startedAt": "2026-06-02T01:00:00Z", "endedAt": "2026-06-02T02:00:00Z", "durationSeconds": 1800,
            "exercises": [AndroidRow]()],
            sourceApp: "fitness", version: 2)
        let cardio = CardioLog(title: "걷기", startedAt: timed.startedAt, status: "completed",
            durationMillis: 90_000, sourceDate: recordedDay, knownStartTime: false)
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone(secondsFromGMT: 0)
        formatter.dateFormat = "yyyy-MM-dd"
        let days = DailyWorkoutView.sourcesByDay(history: [dateOnly, timed], cardio: [cardio], formatter: formatter)
        XCTAssertEqual(Set(days.keys), [recordedDay])
        let rows = try XCTUnwrap(days[recordedDay])
        XCTAssertEqual(rows.count, 3)
        XCTAssertNil(rows[0].startMillis)
        XCTAssertNil(rows[0].endMillis)
        XCTAssertEqual(rows[0].durationSeconds?.int32Value, 300)
        XCTAssertNotNil(rows[1].startMillis)
        XCTAssertNotNil(rows[1].endMillis)
        XCTAssertEqual(rows[1].durationSeconds?.int32Value, 1800)
        XCTAssertNil(rows[2].startMillis)
        XCTAssertEqual(rows[2].durationSeconds?.int32Value, 90)
    }

    func testRecordsCalendarUsesMondayWeeksAndClampsMonthEndAcrossLeapFebruary() throws {
        let format = WorkoutHistoryRecord.dayFormatter()
        let january = RecordMonth(selected: try XCTUnwrap(format.date(from: "2024-01-31")), formatter: format)
        let february = RecordMonth(selected: january.shifted(1), formatter: format)
        XCTAssertEqual(february.selectedKey, "2024-02-29")
        XCTAssertEqual(february.startKey, "2024-01-29")
        XCTAssertEqual(february.endKey, "2024-03-03")
        XCTAssertEqual(february.days.filter(\.inMonth).count, 29)
        XCTAssertEqual(Set(february.days.map(\.id)).count, 35)
        XCTAssertEqual(format.string(from: january.shifted(-1)), "2023-12-31")
    }

    func testMixedTimelineOrdersActivitiesAndUsesAndroidRecordDayForFiltering() throws {
        let calendar = Calendar(identifier: .gregorian)
        let noon = try XCTUnwrap(calendar.date(from: DateComponents(year: 2026, month: 6, day: 1, hour: 12)))
        let strength = LoggedWorkout(id: UUID(), routineID: nil, title: "근력", startedAt: noon, exercises: [])
        let newer = CardioLog(title: "오후", startedAt: noon.addingTimeInterval(3600), status: "completed")
        let imported = CardioLog(title: "전날 기록", startedAt: noon.addingTimeInterval(7200), status: "completed", sourceDate: "2026-05-31")
        let all = WorkoutHistoryRecord.ordered(strength: [strength], cardio: [imported, newer], on: nil)
        XCTAssertEqual(all.map(\.title), ["오후", "근력", "전날 기록"])
        let day = WorkoutHistoryRecord.ordered(strength: [strength], cardio: [imported, newer], on: noon)
        XCTAssertEqual(day.map(\.title), ["오후", "근력"])
    }

    @MainActor
    func testCardioTransferThenBackupRestoresRouteOnceAndPausesImportedTracking() async throws {
        let completedID = UUID().uuidString
        let activeID = UUID().uuidString
        let removedID = UUID().uuidString
        let start = try XCTUnwrap(ISO8601DateFormatter().date(from: "2026-06-01T09:00:00Z"))
        let ms = start.cardioMillis
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: directory) }
        let repository = WorkoutFileRepository(url: directory.appendingPathComponent("workouts.json"))
        let sqlite = directory.appendingPathComponent("Cardio")
        let limited: AndroidRow = [
            "format": "yeonsik.workout-transfer", "formatVersion": 2, "sourceApp": "yeonsik.fitnessapp",
            "workouts": [["sourceRecordId": completedID, "title": "실외 달리기", "endedAt": "2026-06-01T09:20:00Z",
                "status": "completed", "exercises": [["storageExerciseId": "cardio_running", "recordType": "time",
                    "sets": [["setIndex": 1, "durationSeconds": 1000, "completed": true]]]]]]
        ]
        func read(_ object: AndroidRow) throws -> WorkoutImportBatch {
            try AndroidWorkoutImport.read(JSONSerialization.data(withJSONObject: object))
        }
        func record(_ id: String, deleted: Bool = false) -> AndroidRow {
            var result: AndroidRow = ["id": id, "date": "2026-06-01", "exercise_name": "실외 달리기",
                "workout_type": "cardio", "source_app": "fitness", "scope": "fitness",
                "created_at": "2026-06-01T09:00:00Z", "metadata": "{}"]
            if id == completedID {
                result["date"] = "2026-05-31"
                result["duration_seconds"] = 1000
                result["average_heart_rate"] = 147
                result["metadata"] = #"{"status":"completed","ended_at":"2026-06-01T09:20:00Z"}"#
            }
            if deleted { result["deleted_at"] = "2026-06-01T09:30:00Z" }
            return result
        }
        func session(_ id: String, active: Bool = false) -> AndroidRow {
            var result: AndroidRow = ["record_id": id, "activity_type": "running", "environment": "outdoor",
                "status": active ? "tracking" : "completed", "started_at_epoch_ms": ms,
                "active_duration_ms": active ? 300000 : 1000000, "distance_meters": active ? 0 : 16,
                "accepted_point_count": active ? 0 : 2, "gps_status": "ready", "updated_at_epoch_ms": ms + 15000]
            if active { result["last_resumed_at_epoch_ms"] = ms }
            return result
        }
        func point(_ id: String, _ offset: Int64) -> AndroidRow {
            ["record_id": id, "captured_at_epoch_ms": ms + offset, "latitude": 37.0,
             "longitude": offset == 0 ? 127.0 : 127.00018, "accuracy_meters": 4,
             "segment_distance_meters": offset == 0 ? 0 : 16]
        }
        let full: AndroidRow = ["format": "fitness-os.local-backup", "formatVersion": 1, "databaseVersion": 62,
            "exportedAt": "2026-06-01T09:30:00Z", "tables": [
                "workout_records": [record(completedID), record(activeID), record(removedID, deleted: true)],
                "workout_exercises": [], "workout_sets": [], "routines": [], "routine_exercises": [],
                "cardio_sessions": [session(completedID), session(activeID, active: true), session(removedID)],
                "cardio_route_points": [point(completedID, 0), point(completedID, 5000), point(removedID, 0)]
            ] as AndroidRow]
        let transfer = try read(limited)
        let backup = try read(full)
        XCTAssertEqual(transfer.workouts.count, 0)
        XCTAssertEqual(backup.cardio.count, 2)
        var invalid = limited
        var markedStrength = try XCTUnwrap(try limited.objects("workouts").first)
        markedStrength["workoutType"] = "strength"
        invalid["workouts"] = [markedStrength]
        XCTAssertThrowsError(try read(invalid))
        var brokenBackup = full
        var brokenTables = try XCTUnwrap(full["tables"] as? AndroidRow)
        var wrongParent = record(completedID)
        wrongParent["workout_type"] = "strength"
        brokenTables["workout_records"] = [wrongParent, record(activeID), record(removedID, deleted: true)]
        brokenBackup["tables"] = brokenTables
        XCTAssertThrowsError(try read(brokenBackup))
        var local = WorkoutData()
        let tracker = CardioTracker(databaseDirectory: sqlite)
        await tracker.load()
        let early = try transfer.merge(into: &local, cardioCanStart: tracker.canStartStrength)
        XCTAssertEqual(early.cardio, 1)
        await tracker.load(imported: local.importedCardio ?? [])
        let thin = try XCTUnwrap(tracker.records.history.first)
        XCTAssertEqual(thin.id.uuidString, completedID)
        XCTAssertNil(thin.averageBpm)
        XCTAssertNil(thin.recordedMeters)
        XCTAssertEqual(thin.knownStartTime, false)
        XCTAssertEqual(thin.sourceDate, "2026-06-01")

        var blocked = local
        blocked.inProgress = LoggedWorkout(id: UUID(), routineID: nil, title: "기존 근력", startedAt: start, exercises: [])
        XCTAssertThrowsError(try backup.merge(into: &blocked, cardioCanStart: true))
        let improved = try backup.merge(into: &local, cardioCanStart: tracker.canStartStrength)
        XCTAssertEqual(improved.cardio, 1)
        XCTAssertEqual(improved.enrichedCardio, 1)
        try await repository.save(local)
        var reopened = try await WorkoutFileRepository(url: directory.appendingPathComponent("workouts.json")).load()
        let relaunched = CardioTracker(databaseDirectory: sqlite)
        await relaunched.load(imported: reopened.importedCardio ?? [])
        XCTAssertTrue(relaunched.ready, relaunched.error ?? "")
        let detailed = try XCTUnwrap(relaunched.records.history.first)
        XCTAssertEqual(detailed.id, thin.id)
        XCTAssertEqual(detailed.startedAt, start)
        XCTAssertEqual(detailed.sourceDate, "2026-05-31")
        XCTAssertEqual(detailed.durationMillis, 1000000)
        XCTAssertEqual(detailed.averageBpm, 147)
        XCTAssertEqual(detailed.recordedMeters, 16)
        let route = try await relaunched.route(detailed)
        XCTAssertEqual(route.flatMap { $0 }.map(\.millis), [ms, ms + 5000])
        let second = try XCTUnwrap(route.first?.last)
        XCTAssertEqual(second.position.longitude, 127.00018, accuracy: 0.0000001)
        XCTAssertEqual(relaunched.records.active?.durationMillis, 315000)
        XCTAssertEqual(relaunched.records.active?.status, "paused")
        XCTAssertNil(relaunched.records.active?.resumedAt)
        XCTAssertFalse(relaunched.canStartStrength)

        let duplicate = try backup.merge(into: &reopened, cardioCanStart: relaunched.canStartStrength)
        XCTAssertEqual(duplicate.duplicates, 2)
        XCTAssertFalse(duplicate.changed)
        let discarded = await relaunched.edit(try XCTUnwrap(relaunched.records.active?.id), .discard)
        XCTAssertTrue(discarded)
        await relaunched.load(imported: reopened.importedCardio ?? [])
        XCTAssertNil(relaunched.records.active)
        XCTAssertEqual(relaunched.records.history.map(\.id), [detailed.id])
        let repeatedRoute = try await relaunched.route(detailed)
        XCTAssertEqual(repeatedRoute.flatMap { $0 }.count, 2)

        var strength = try XCTUnwrap(JSONSerialization.jsonObject(with: fixture("android-workout-transfer-v2")) as? AndroidRow)
        var sameID = try XCTUnwrap(try strength.objects("workouts").first)
        sameID["sourceRecordId"] = completedID
        strength["workouts"] = [sameID]
        XCTAssertThrowsError(try read(strength).merge(into: &reopened, cardioCanStart: true))
        XCTAssertTrue(reopened.history.isEmpty)
        reopened.importedCardio?.removeAll { $0.id == detailed.id }
        reopened.removedImportedWorkouts = [detailed.id]
        try await repository.save(reopened)
        await relaunched.load(imported: reopened.importedCardio ?? [], removed: reopened.removedImportedWorkouts ?? [])
        XCTAssertTrue(relaunched.records.history.isEmpty)
        let deletedRoute = try await relaunched.route(detailed)
        XCTAssertTrue(deletedRoute.isEmpty)
        let reimport = try backup.merge(into: &reopened, cardioCanStart: true)
        XCTAssertFalse(reimport.changed)
        XCTAssertEqual(reimport.duplicates, 2)
    }
}
