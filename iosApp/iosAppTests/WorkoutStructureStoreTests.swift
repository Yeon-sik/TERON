import Foundation
import UIKit
import XCTest
import YeonsikShared
@testable import YeonsikIosProof

final class WorkoutStructureStoreTests: XCTestCase {
    @MainActor
    func testCatalogPreviewsArePackagedMembersAndHonorFamilyDefaults() async throws {
        let groups = Dictionary(grouping: OrdinaryExerciseCatalog.entries, by: \.familyID)
        let previews = OrdinaryExerciseCatalog.familyImageIDs
        XCTAssertEqual(previews["bench_press"], "chest_barbell_flat_bench_press")
        XCTAssertEqual(previews["pull_up"], "back_bodyweight_pull_up")
        for (family, entries) in groups {
            let available = entries.filter {
                Bundle.main.url(forResource: $0.metadata.id, withExtension: "png", subdirectory: "WorkoutSummary") != nil
            }
            let marked = entries.filter { $0.isFamilyPreview == true }
            if available.isEmpty {
                XCTAssertTrue(marked.isEmpty, family)
                XCTAssertNil(previews[family])
            } else {
                XCTAssertEqual(marked.count, 1, family)
                let id = try XCTUnwrap(previews[family], family)
                XCTAssertTrue(available.contains { $0.metadata.id == id }, family)
            }
        }
        for id in ["chest_barbell_flat_bench_press", "chest_machine_decline_chest_press", "abs_bodyweight_plank"] {
            let path = try XCTUnwrap(Bundle.main.path(forResource: id, ofType: "png", inDirectory: "WorkoutSummary"))
            XCTAssertNotNil(UIImage(contentsOfFile: path), id)
            let frames = try XCTUnwrap(OrdinaryExerciseCatalog.frameDurations[id])
            XCTAssertEqual(frames, [1000, 1000])
            let next = try XCTUnwrap(Bundle.main.path(forResource: id, ofType: "png", inDirectory: "WorkoutSummary/Motion/1"))
            XCTAssertNotNil(UIImage(contentsOfFile: next), id)
        }
    }

    @MainActor
    func testCatalogRecencyUsesCompletedRecordDaysAndCanonicalIDs() async throws {
        let bench = try XCTUnwrap(OrdinaryExerciseCatalog.byID["chest_barbell_flat_bench_press"])
        let exercise = LoggedExercise(id: UUID(), routineExerciseID: nil, name: "Bench", catalog: bench)
        let manual = LoggedExercise(id: UUID(), routineExerciseID: nil, name: "Barbell Flat Bench Press")
        var linked = manual
        linked.linkedCatalogID = "chest_machine_pec_deck_fly"
        var imported = manual
        imported.sourceExerciseID = "chest_machine_chest_fly"
        let start = Date(timeIntervalSince1970: 1_700_000_000)
        func session(_ day: String, _ exercises: [LoggedExercise]) -> LoggedWorkout {
            LoggedWorkout(id: UUID(), routineID: nil, title: "History", startedAt: start,
                          completedAt: start, exercises: exercises, manualDay: day)
        }
        var transfer = session("2026-01-01", [imported])
        transfer.importSource = WorkoutImportSource(owner: "test", app: "android", recordID: "1", day: "2026-03-02")
        var unfinished = session("2026-04-01", [exercise])
        unfinished.completedAt = nil
        var data = WorkoutData()
        data.inProgress = unfinished
        data.history = [session("2026-03-01", [exercise]), transfer, session("2026-02-01", [exercise, linked]),
                        session("2026-03-31", [manual]), unfinished]
        XCTAssertEqual(data.lastPerformedAtByCanonicalPreset(), [bench.id: "2026-03-01", "machine_chest_fly": "2026-03-02"])
        data.history.remove(at: 1)
        XCTAssertEqual(data.lastPerformedAtByCanonicalPreset()["machine_chest_fly"], "2026-02-01")
    }

    @MainActor
    func testExerciseHistoryUsesLinkedIdentityAndKeepsStoredVolumeOnReopen() async throws {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: directory) }
        let store = try await openStore(in: directory)
        let bench = try XCTUnwrap(OrdinaryExerciseCatalog.byID["chest_barbell_flat_bench_press"])
        let choice = RoutineExercise(name: "Bench", catalog: bench)
        let manual = RoutineExercise(name: "Same name", manualRecordType: "weight_reps")
        try await store.startWorkout(routineID: nil)
        let session = try XCTUnwrap(store.data?.inProgress?.id)
        try await store.addExercises([manual], to: session)
        let occurrence = try XCTUnwrap(store.data?.inProgress?.exercises.first)
        let setID = try XCTUnwrap(occurrence.sets.first?.id)
        try await store.saveSet(LoggedSet(id: setID, unit: .lb, inputWeight: 100.0, weightKg: 45.359237,
            reps: 10, rir: 2, completed: true, loadStateID: "external_load"), workoutID: session, exerciseID: occurrence.id)
        try await store.addSet(workoutID: session, exerciseID: occurrence.id)
        try await store.finishWorkout(id: session)
        let before = try XCTUnwrap(store.data?.exerciseHistory(manual).first)
        XCTAssertTrue(try XCTUnwrap(store.data).exerciseHistory(choice).isEmpty)
        try await store.linkCompletedExercise(occurrence.id, in: session, to: choice)
        let reopened = try await openStore(in: directory)
        let data = try XCTUnwrap(reopened.data)
        let row = try XCTUnwrap(data.exerciseHistory(choice).first)
        XCTAssertEqual(row.recordId, session.uuidString)
        XCTAssertEqual(row.totalVolumeKg, before.totalVolumeKg, accuracy: 0.000001)
        XCTAssertEqual(row.sets.count, 1)
        XCTAssertEqual(row.sets.first?.id, setID.uuidString)
        XCTAssertEqual(row.sets.first?.inputLoadValue?.doubleValue, 100.0)
        XCTAssertEqual(row.sets.first?.inputLoadUnit, .lb)
        XCTAssertTrue(data.exerciseHistory(manual).isEmpty)
        let view = WorkoutExerciseHistoryRules.shared.overview(exerciseId: choice.id.uuidString, name: "Bench",
            recordType: choice.recordTypeID, newestFirst: data.exerciseHistory(choice), selectedRecordId: session.uuidString)
        XCTAssertEqual(view.recentHistories.count, 1)
        XCTAssertEqual(try XCTUnwrap(view.personalBests?.estimatedOneRepMaxKg?.doubleValue), 60.4789827, accuracy: 0.0001)
    }

    @MainActor
    func testSetReferenceUsesEarlierMatchingSessionAndPreservesSparseSetIdentity() throws {
        let start = Date(timeIntervalSince1970: 1_700_000_000)
        var completed = LoggedSet(unit: .lb, inputWeight: 100, weightKg: 45.359237,
            reps: 10, rir: 2, completed: true, loadStateID: "external_load")
        completed.sourceIndex = 3
        completed.setTypeID = "warmup"
        let saved = LoggedExercise(id: UUID(), routineExerciseID: nil, name: "Bench", sets: [completed])
        let current = LoggedExercise(id: UUID(), routineExerciseID: nil, name: "Bench", sets: [LoggedSet(unit: .kg)])
        func session(_ day: String, seconds: TimeInterval, exercise: LoggedExercise) -> LoggedWorkout {
            let instant = start.addingTimeInterval(seconds)
            return LoggedWorkout(id: UUID(), routineID: nil, title: "Session", startedAt: instant, completedAt: instant,
                                 exercises: [exercise], manualDay: day)
        }
        let prior = session("2026-03-02", seconds: -20, exercise: saved)
        var active = session("2026-03-02", seconds: 0, exercise: current)
        active.completedAt = nil
        var unrelated = saved
        unrelated.manualRecordType = "time"
        var data = WorkoutData()
        data.history = [session("2026-03-03", seconds: 100, exercise: saved),
                        session("2026-03-02", seconds: 1, exercise: saved),
                        session("2026-03-02", seconds: -1, exercise: unrelated),
                        session("2026-03-02", seconds: -10, exercise: current), prior]
        let reference = try XCTUnwrap(data.activeHistory(for: current, in: active).previous)
        XCTAssertEqual(reference.recordId, prior.id.uuidString)
        let source = try XCTUnwrap(reference.sets.first)
        XCTAssertEqual(source.setIndex, 3)
        XCTAssertEqual(source.setType.id, "warmup")
        XCTAssertEqual(source.inputLoadUnit, .lb)
        XCTAssertEqual(source.inputLoadValue?.doubleValue, 100)
        XCTAssertFalse(try XCTUnwrap(current.sets.first).hasSetInput)
        XCTAssertTrue(LoggedSet(unit: .kg, inputWeight: 0).hasSetInput)
        XCTAssertTrue(LoggedSet(unit: .kg, reps: 0).hasSetInput)
        XCTAssertTrue(LoggedSet(unit: .kg, durationSeconds: 0).hasSetInput)
        XCTAssertTrue(LoggedSet(unit: .kg, loadStateID: "bodyweight").hasSetInput)
    }

    @MainActor
    func testSessionComparisonUsesOnlyEarlierWorkoutsAndRespectsManualRecordDay() throws {
        let routineID = UUID()
        func session(_ day: String, _ seconds: TimeInterval, routine: UUID? = nil) -> LoggedWorkout {
            let start = Date(timeIntervalSince1970: seconds)
            let row = LoggedExercise(id: UUID(), routineExerciseID: nil, name: "Bench",
                sets: [LoggedSet(unit: .kg, inputWeight: 20, weightKg: 20, reps: 8, completed: true)])
            return LoggedWorkout(id: UUID(), routineID: routine, title: day, startedAt: start,
                                 completedAt: start.addingTimeInterval(1), exercises: [row], manualDay: day)
        }
        let previous = session("2026-03-01", 1, routine: routineID)
        let sameDay = session("2026-03-02", 2)
        var selected = session("2026-03-02", 3, routine: routineID)
        let later = session("2026-03-02", 4, routine: routineID)
        let laterDay = session("2026-04-01", 5, routine: routineID)
        let history = [laterDay, later, selected, sameDay, previous]
        let completed = selected.sessionSnapshot(in: history)
        XCTAssertEqual(completed.status, "completed")
        XCTAssertEqual(completed.recentVolumes.map(\.date), ["2026-03-01", "2026-03-02"])
        XCTAssertEqual(completed.previousRoutine?.recordId, previous.id.uuidString)
        selected.completedAt = nil
        let active = selected.sessionSnapshot(in: history)
        XCTAssertEqual(active.status, "in_progress")
        XCTAssertNil(active.completedAt)
        XCTAssertEqual(active.previousRoutine?.recordId, previous.id.uuidString)
        XCTAssertEqual(active.totalVolumeKg, 160.0)
    }

    @MainActor
    private func openStore(in directory: URL) async throws -> WorkoutStore {
        let repository = WorkoutFileRepository(url: directory.appendingPathComponent("workouts.json"))
        let store = WorkoutStore(repository: repository, cardio: CardioTracker(databaseDirectory: directory))
        await store.load()
        _ = try XCTUnwrap(store.data, store.loadError ?? "Could not reopen the workout file")
        return store
    }

    @MainActor
    func testWorkoutCatalogRejectsDuplicatesButAllowsOtherVariantsAndSelfReplacement() async throws {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: directory) }
        let store = try await openStore(in: directory)
        let rows = try RoutineExercise.selected(["abs_bodyweight_plank", "abs_bodyweight_side_plank"])
        try await store.startWorkout(routineID: nil)
        let id = try XCTUnwrap(store.data?.inProgress?.id)
        try await store.addExercises([rows[0]], to: id)
        let initial = try XCTUnwrap(store.data?.inProgress)
        let target = try XCTUnwrap(initial.exercises.first?.id)
        XCTAssertTrue(initial.containsExercise(rows[0]))
        XCTAssertFalse(initial.containsExercise(rows[0], replacing: target))
        XCTAssertFalse(initial.containsExercise(rows[1]))
        do {
            try await store.addExercises([rows[1], rows[0]], to: id)
            XCTFail("A stale selection must not partially append")
        } catch WorkoutError.duplicateExercise {}
        XCTAssertEqual(store.data?.inProgress?.exercises.count, 1)
        try await store.addExercises([rows[1]], to: id)
        try await store.replaceExercise(target, in: id, with: rows[0])
        do {
            try await store.replaceExercise(target, in: id, with: rows[1])
            XCTFail("Cannot replace with a variant used by another row")
        } catch WorkoutError.duplicateExercise {}
        let reopened = try await openStore(in: directory)
        let saved = try XCTUnwrap(reopened.data?.inProgress)
        XCTAssertEqual(saved.exercises.first?.id, target)
        XCTAssertEqual(saved.exercises.map { $0.catalog?.id }, rows.map { $0.catalog?.id })
    }

    @MainActor
    func testEmptyRoutineCannotStartButFreeWorkoutCan() async throws {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: directory) }
        let store = try await openStore(in: directory)
        let routine = WorkoutRoutine(name: "Empty", exercises: [])
        try await store.saveRoutine(routine)
        do {
            try await store.startWorkout(routineID: routine.id)
            XCTFail("An empty saved routine must be populated first")
        } catch WorkoutError.invalidRoutine {}
        XCTAssertNil(store.data?.inProgress)
        try await store.startWorkout(routineID: nil)
        XCTAssertNotNil(store.data?.inProgress)
    }

    @MainActor
    func testDropRoundAdvancesAfterChildAndRestoresTimerNotesAndHistory() async throws {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: directory) }
        let store = try await openStore(in: directory)
        let routine = WorkoutRoutine(name: "Compound", exercises: [RoutineExercise(name: "Machine Decline Chest Press"),
                                                                   RoutineExercise(name: "Partner")])
        try await store.saveRoutine(routine)
        try await store.startWorkout(routineID: routine.id)
        let workout = try XCTUnwrap(store.data?.inProgress)
        let first = try XCTUnwrap(workout.exercises.first)
        let partner = try XCTUnwrap(workout.exercises.dropFirst().first)
        let root = try XCTUnwrap(first.sets.first)
        let partnerSet = try XCTUnwrap(partner.sets.first)
        XCTAssertNotNil(first.catalog)
        try await store.addSet(workoutID: workout.id, exerciseID: first.id)
        try await store.updateSetType(.warmup, id: root.id, workoutID: workout.id, exerciseID: first.id)
        XCTAssertEqual(store.data?.inProgress?.exercises.first?.sets.first?.setTypeID, "warmup")
        try await store.updateSetType(.drop, id: root.id, workoutID: workout.id, exerciseID: first.id)
        try await store.addDropSet(root.id, workoutID: workout.id, exerciseID: first.id)
        try await store.linkGroup(workout.id, exerciseID: first.id, partnerID: partner.id, type: .compound)
        try await store.saveNote("Seat 4", workoutID: workout.id, exerciseID: first.id)
        try await store.saveNote("Training day", workoutID: workout.id, exerciseID: nil)
        let child = try XCTUnwrap(store.data?.inProgress?.exercises.first?.sets.first { $0.dropParentSetID == root.id })

        func complete(_ set: LoggedSet, in exercise: LoggedExercise) async throws {
            try await store.saveSet(LoggedSet(id: set.id, unit: .kg, reps: 8, completed: true),
                                    workoutID: workout.id, exerciseID: exercise.id)
        }
        try await complete(root, in: first)
        XCTAssertNil(store.latestSetAdvance)
        XCTAssertNil(store.data?.inProgress?.restEndsAt)
        try await complete(child, in: first)
        XCTAssertEqual(store.latestSetAdvance?.fromExerciseID, first.id)
        XCTAssertEqual(store.latestSetAdvance?.toExerciseID, partner.id)
        XCTAssertNil(store.data?.inProgress?.restEndsAt)
        try await store.setRestSeconds(600, workoutID: workout.id, exerciseID: partner.id)
        let before = Date()
        try await complete(partnerSet, in: partner)
        XCTAssertEqual(store.latestSetAdvance?.fromExerciseID, partner.id)
        XCTAssertEqual(store.latestSetAdvance?.toExerciseID, first.id)
        let deadline = try XCTUnwrap(store.data?.inProgress?.restEndsAt)
        XCTAssertGreaterThanOrEqual(deadline, before.addingTimeInterval(600))
        XCTAssertLessThanOrEqual(deadline, Date().addingTimeInterval(600))

        let reopened = try await openStore(in: directory)
        let active = try XCTUnwrap(reopened.data?.inProgress)
        XCTAssertEqual(active.id, workout.id)
        XCTAssertNil(reopened.latestSetAdvance)
        XCTAssertEqual(active.restEndsAt, deadline)
        XCTAssertEqual(active.exercises.map(\.groupTypeID), ["compound", "compound"])
        let group = try XCTUnwrap(active.exercises.first?.groupID)
        XCTAssertTrue(active.exercises.allSatisfy { $0.groupID == group })
        XCTAssertEqual(active.exercises.last?.restSeconds, 600)
        XCTAssertEqual(active.exercises.first?.sets.filter(\.isCompleted).map(\.id), [root.id, child.id])
        XCTAssertEqual(active.exercises.last?.sets.filter(\.isCompleted).map(\.id), [partnerSet.id])
        try await reopened.stopRest(workoutID: active.id, deadline: deadline)
        try await reopened.finishWorkout(id: active.id)
        try await reopened.startWorkout(routineID: routine.id)
        let next = try XCTUnwrap(reopened.data?.inProgress)
        let nextFirst = try XCTUnwrap(next.exercises.first)
        let nextRoot = try XCTUnwrap(nextFirst.sets.first)
        XCTAssertEqual(nextFirst.setupNote, "Seat 4")
        XCTAssertNil(next.sessionNote)
        XCTAssertNil(next.restEndsAt)
        XCTAssertNotEqual(nextRoot.id, root.id)
        XCTAssertEqual(nextFirst.sets.dropFirst().first?.dropParentSetID, nextRoot.id)
        XCTAssertTrue(nextFirst.sets.allSatisfy { !$0.isCompleted })
        try await reopened.saveNote("Seat 7", workoutID: next.id, exerciseID: nextFirst.id)
        let history = try XCTUnwrap(reopened.data?.history.first { $0.id == workout.id })
        XCTAssertEqual(history.sessionNote, "Training day")
        XCTAssertEqual(history.exercises.first?.setupNote, "Seat 4")
        XCTAssertNil(history.restEndsAt)
    }

    @MainActor
    func testPastManualStrengthReopensWithChosenPeriodAndExerciseMetadata() async throws {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: directory) }
        let store = try await openStore(in: directory)
        let day = "2024-10-03"
        let start = try XCTUnwrap(ISO8601DateFormatter().date(from: day + "T18:00:00+09:00"))
        let end = start.addingTimeInterval(3600)
        try await store.startWorkout(routineID: nil, startedAt: start, plannedEnd: end, recordedDay: day)
        let id = try XCTUnwrap(store.data?.inProgress?.id)
        let manual = RoutineExercise(name: "Manual legs", manualRecordType: "reps_only",
                                     manualBodyPartID: "legs", manualEquipmentID: "kettlebell")
        try await store.addExercises([manual], to: id)
        let exercise = try XCTUnwrap(store.data?.inProgress?.exercises.first)
        let set = try XCTUnwrap(exercise.sets.first)
        try await store.saveSet(LoggedSet(id: set.id, unit: .kg, reps: 12, completed: true), workoutID: id, exerciseID: exercise.id)
        XCTAssertNil(store.latestSetAdvance)
        XCTAssertNil(store.data?.inProgress?.restEndsAt)

        let reopened = try await openStore(in: directory)
        XCTAssertEqual(reopened.data?.inProgress?.exercises.first?.sets.first?.id, set.id)
        try await reopened.finishWorkout(id: id)
        let finished = try await openStore(in: directory)
        let workout = try XCTUnwrap(finished.data?.history.first { $0.id == id })
        XCTAssertEqual(workout.manualDay, day)
        XCTAssertEqual(workout.startedAt, start)
        XCTAssertEqual(workout.completedAt, end)
        let recorded = try XCTUnwrap(workout.exercises.first)
        XCTAssertEqual(recorded.name, manual.name)
        XCTAssertEqual(recorded.manualBodyPartID, "legs")
        XCTAssertEqual(recorded.manualEquipmentID, "kettlebell")
        XCTAssertEqual(recorded.recordTypeID, "reps_only")
        XCTAssertEqual(recorded.sets.first?.reps, 12)
        XCTAssertEqual(recorded.sets.first?.isCompleted, true)
    }
}
