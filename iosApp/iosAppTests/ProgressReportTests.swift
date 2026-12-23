import Foundation
import XCTest
import YeonsikShared
@testable import YeonsikIosProof

final class ProgressReportTests: XCTestCase {
    @MainActor
    func testCanonicalAndLinkedExerciseCompareWithoutMatchingByName() throws {
        let catalog = try XCTUnwrap(OrdinaryExerciseCatalog.byID["chest_barbell_flat_bench_press"])
        let start = Date(timeIntervalSince1970: 1_800_000_000)
        func workout(_ day: String, _ reps: Int32, preset: Bool, link: Bool = false) -> LoggedWorkout {
            var exercise = LoggedExercise(id: UUID(), routineExerciseID: nil, name: "Bench",
                catalog: preset ? catalog : nil,
                sets: [LoggedSet(unit: .kg, weightKg: 20, reps: reps, completed: true),
                       LoggedSet(unit: .kg, weightKg: 999, reps: 100, completed: false)])
            if link { exercise.linkedCatalogID = catalog.id }
            return LoggedWorkout(id: UUID(), routineID: nil, title: "Upper", startedAt: start,
                completedAt: start, exercises: [exercise], manualDay: day)
        }
        let original = workout("2026-12-14", 8, preset: true)
        let linked = workout("2026-12-15", 10, preset: false, link: true)
        let manual = workout("2026-12-15", 50, preset: false)
        var incomplete = workout("2026-12-15", 30, preset: true)
        incomplete.completedAt = nil
        let report = ProgressReportSource.report(workouts: [manual, linked, incomplete, original], day: "2026-12-15")
        XCTAssertEqual(report.unlinkedExerciseCount, 1)
        XCTAssertEqual(report.unlinkedEvidence?.recordId, manual.id.uuidString)
        XCTAssertEqual(report.exercises.count, 1)
        let item = try XCTUnwrap(report.exercises.first)
        XCTAssertEqual(item.history.count, 2)
        XCTAssertEqual(item.comparison.current.session.recordId, linked.id.uuidString)
        XCTAssertEqual(ProgressPresentationKt.developmentComparisonValues(comparison: item.comparison, unit: .kg),
                       "이전 8회 → 최근 10회")
        let chest = try XCTUnwrap(report.bodyParts.first(where: { $0.bodyPart == "chest" }))
        XCTAssertEqual(chest.currentSets, 2)
    }

    @MainActor
    func testAcceptedProposalPreparesOnlyNormalSetsAndPreservesHistoryAndRoutine() async throws {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: directory) }
        let file = WorkoutFileRepository(url: directory.appendingPathComponent("workouts.json"))
        let day = WorkoutHistoryRecord.dayFormatter().string(from: Date())
        let choices = try RoutineExercise.selected(["abs_bodyweight_plank", "chest_barbell_flat_bench_press"])
        let routine = WorkoutRoutine(name: "Renamed", exercises: choices)
        var warmup = LoggedSet(unit: .kg, weightKg: 20, reps: 12, completed: true)
        warmup.setTypeID = "warmup"
        let normal = LoggedSet(unit: .lb, inputWeight: 100, weightKg: 45.359237, reps: 10,
                               rir: 2, completed: true, restSeconds: 90)
        let bench = LoggedExercise(id: UUID(), routineExerciseID: choices[1].id, name: choices[1].name,
            catalog: choices[1].catalog, sets: [warmup, normal, LoggedSet(unit: .kg)])
        let plank = LoggedExercise(id: UUID(), routineExerciseID: choices[0].id, name: choices[0].name,
            catalog: choices[0].catalog, sets: [LoggedSet(unit: .kg, completed: true, durationSeconds: 45)])
        let workout = LoggedWorkout(id: UUID(), routineID: routine.id, title: "Original", startedAt: Date(),
                                    completedAt: Date(), exercises: [bench, plank], manualDay: day)
        var original = WorkoutData()
        original.routines = [routine]
        original.history = [workout]
        try await file.save(original)
        let store = WorkoutStore(repository: file, cardio: CardioTracker(databaseDirectory: directory))
        await store.load()
        let report = ProgressReportSource.report(workouts: original.history, day: day)
        let proposals = TrainingSetAdvisor.shared.suggestions(exercises: report.exercises, day: day, checkIn: nil)
            .compactMap(\.proposal)
        XCTAssertEqual(proposals.count, 1)
        let proposal = try XCTUnwrap(proposals.first)
        try await store.startWorkout(routineID: routine.id, proposal: proposal)
        let saved = try await file.load()
        let active = try XCTUnwrap(saved.inProgress)
        XCTAssertEqual(active.title, "Renamed")
        XCTAssertEqual(active.exercises.map(\.routineExerciseID), choices.map { Optional($0.id) })
        XCTAssertEqual(active.exercises[0].sets.first?.durationSeconds, 45)
        XCTAssertEqual(active.exercises[1].sets.count, 1)
        let prepared = try XCTUnwrap(active.exercises[1].sets.first)
        XCTAssertNotEqual(prepared.id, normal.id)
        XCTAssertFalse(prepared.isCompleted)
        XCTAssertEqual(prepared.unit, .lb)
        XCTAssertEqual(prepared.inputWeight, 100)
        XCTAssertEqual(prepared.weightKg, normal.weightKg)
        XCTAssertEqual(prepared.reps, 10)
        XCTAssertNil(prepared.rir)
        XCTAssertNil(prepared.restSeconds)
        XCTAssertNil(prepared.sourceSetID)
        let encoder = JSONEncoder()
        encoder.outputFormatting = .sortedKeys
        XCTAssertEqual(try encoder.encode(saved.history), try encoder.encode(original.history))
        XCTAssertEqual(try encoder.encode(saved.routines), try encoder.encode(original.routines))
        do {
            try await store.startWorkout(routineID: routine.id, proposal: proposal)
            XCTFail("An existing session must not be overwritten")
        } catch WorkoutError.workoutInProgress {}
        XCTAssertEqual(store.data?.inProgress?.id, active.id)
        try await store.discardWorkout(id: active.id)
        try await store.deleteCompletedWorkout(workout.id)
        do {
            try await store.startWorkout(routineID: routine.id, proposal: proposal)
            XCTFail("A deleted source must invalidate its proposal")
        } catch is DevelopmentStartError {}
        let persisted = try await file.load()
        XCTAssertNil(persisted.inProgress)
        XCTAssertTrue(persisted.history.isEmpty)
    }

    @MainActor
    func testPreparedSetIncreaseUsesNewIDsAndRequiresOneCanonicalTarget() throws {
        let row = try XCTUnwrap(RoutineExercise.selected(["chest_barbell_flat_bench_press"]).first)
        let routine = WorkoutRoutine(name: "Bench", exercises: [row])
        let day = "2026-12-15"
        let workouts = ["2026-12-13", "2026-12-14", day].map { date in
            LoggedWorkout(id: UUID(), routineID: routine.id, title: routine.name, startedAt: Date(), completedAt: Date(),
                exercises: [LoggedExercise(id: UUID(), routineExerciseID: row.id, name: row.name, catalog: row.catalog,
                    sets: [LoggedSet(unit: .lb, weightKg: 42, reps: 10, rir: 2, completed: true, inputUnitMissing: true)])],
                manualDay: date)
        }
        let ready = DevelopmentCheckInSummary(averageSleepHours: nil, sleepRecordedDays: 0,
            lowEnergyOrReadinessDays: 0, latestEnergyScore: nil, latestReadinessScore: KotlinInt(value: 4))
        let report = ProgressReportSource.report(workouts: workouts, day: day)
        let proposal = try XCTUnwrap(TrainingSetAdvisor.shared.suggestions(exercises: report.exercises,
            day: day, checkIn: ready).first?.proposal)
        func prepare(_ target: WorkoutRoutine, rows: [LoggedWorkout]) throws -> [LoggedSet] {
            try ProgressReportSource.pendingSets(proposal, for: target, history: rows, day: day, readiness: ready).sets
        }
        let pending = try prepare(routine, rows: workouts)
        XCTAssertEqual(pending.count, 2)
        XCTAssertEqual(Set(pending.map(\.id)).count, 2)
        XCTAssertTrue(pending.allSatisfy { $0.unit == .kg && $0.inputWeight == 42 && $0.rir == nil && !$0.isCompleted })
        var changed = routine
        changed.exercises = [RoutineExercise(name: row.name)]
        XCTAssertThrowsError(try prepare(changed, rows: workouts))
        changed.exercises = [row, RoutineExercise(name: row.name, catalog: row.catalog)]
        XCTAssertThrowsError(try prepare(changed, rows: workouts))
        var mixed = workouts
        mixed[2].exercises[0].sets.append(LoggedSet(unit: .kg, reps: 5, completed: true, loadStateID: "bodyweight"))
        XCTAssertThrowsError(try prepare(routine, rows: mixed))
    }
}
