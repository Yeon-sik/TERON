import Foundation
import YeonsikShared

extension LoggedWorkout {
    func containsExercise(_ choice: RoutineExercise, replacing target: UUID? = nil) -> Bool {
        exercises.contains { $0.id != target && $0.matches(choice) }
    }

    var recordDayLabel: String {
        importSource?.day ?? manualDay ?? startedAt.formatted(date: .abbreviated, time: .shortened)
    }

}

extension RoutineExercise {
    static func selected(_ ids: [String]) throws -> [RoutineExercise] {
        guard !ids.isEmpty, Set(ids).count == ids.count else { throw WorkoutError.invalidRoutine }
        return try ids.map { id in
            guard let choice = OrdinaryExerciseCatalog.entries.first(where: { $0.metadata.id == id }) else {
                throw WorkoutError.invalidRoutine
            }
            return RoutineExercise(name: choice.name, catalog: choice.metadata)
        }
    }
}

extension LoggedExercise {
    func matches(_ choice: RoutineExercise) -> Bool {
        guard recordTypeID == choice.recordTypeID else { return false }
        let selectedID = choice.catalog?.id ?? choice.sourceExerciseID
        let recordedID = catalog?.id ?? linkedCatalogID ?? sourceExerciseID
        func canonical(_ id: String?) -> String? {
            guard let id, !id.isEmpty, id != "manual" else { return nil }
            return OrdinaryExerciseCatalog.byID[id]?.id ?? id
        }
        if let selected = canonical(selectedID) { return canonical(recordedID) == selected }
        return canonical(recordedID) == nil && name == choice.name.trimmingCharacters(in: .whitespacesAndNewlines)
    }
}

extension WorkoutData {
    // The history file is newest first. Keep one occurrence per workout, retaining
    // the exact tapped occurrence when older routines contain duplicate exercises.
    func exerciseHistory(_ choice: RoutineExercise, selectedWorkoutID: UUID? = nil) -> [WorkoutExerciseHistory] {
        let day = WorkoutHistoryRecord.dayFormatter()
        return history.compactMap { session in
            guard session.completedAt != nil,
                  let index = session.exercises.firstIndex(where: { row in
                      let selected = selectedWorkoutID == session.id ? row.id == choice.id : row.matches(choice)
                      return selected && row.sets.contains(where: \.isCompleted)
                  }) else { return nil }
            return WorkoutExerciseHistoryRules.shared.entry(recordId: session.id.uuidString,
                date: session.formattedRecordDay(day), exercise: session.exercises[index].summaryExercise(order: index))
        }
    }

    func activeHistory(for exercise: LoggedExercise, in workout: LoggedWorkout)
        -> (activity: ActiveExerciseHistory, previous: WorkoutExerciseHistory?) {
        let titles = Dictionary(uniqueKeysWithValues: history.map { ($0.id.uuidString, $0.title) })
        let entries = exerciseHistory(exercise.presentation)
        let day = workout.formattedRecordDay(WorkoutHistoryRecord.dayFormatter())
        let activity = WorkoutExerciseHistoryRules.shared.active(entries: entries, titles: titles, throughDay: day)
        // iOS stores the start instant, not Room's created_at. Exclude later same-day sessions
        // when entering a past workout without narrowing the all-time bests above.
        let later = Set(history.lazy.filter { $0.startedAt >= workout.startedAt }.map { $0.id.uuidString })
        let previous = entries.filter {
            $0.recordId != workout.id.uuidString && ($0.date < day || ($0.date == day && !later.contains($0.recordId)))
        }.max { $0.date < $1.date }
        return (activity, previous)
    }

    mutating func sortWorkoutHistory() {
        history.sort {
            if $0.startedAt != $1.startedAt { return $0.startedAt > $1.startedAt }
            return $0.id.uuidString < $1.id.uuidString
        }
    }

    @MainActor func newOccurrence(_ row: RoutineExercise, routineExerciseID: UUID?, useHistory: Bool) -> LoggedExercise {
        let previous = useHistory ? history.lazy.flatMap(\.exercises).first {
            $0.matches(row) && $0.sets.contains(where: \.isCompleted)
        }?.sets.filter(\.isCompleted) ?? [] : []
        let freshIDs = Dictionary(uniqueKeysWithValues: previous.map { ($0.id, UUID()) })
        // A partially completed drop chain may have no completed root.
        var roots: [UUID: UUID] = [:]
        let sets = previous.map { set -> LoggedSet in
            let id = freshIDs[set.id]!
            var parent: UUID?
            if let oldParent = set.dropParentSetID {
                let root = freshIDs[oldParent] ?? roots[oldParent] ?? id
                roots[oldParent] = root
                if root != id { parent = root }
            }
            return set.pendingCopy(id: id, parentID: parent)
        }
        var result = LoggedExercise(id: UUID(), routineExerciseID: routineExerciseID, name: row.displayName,
                                    catalog: row.catalog, sets: sets.isEmpty
                                        ? [LoggedSet(unit: IosDisplaySettings.shared.unit == .lb ? .lb : .kg)] : sets)
        result.manualRecordType = row.manualRecordType
        result.sourceExerciseID = row.sourceExerciseID
        result.manualBodyPartID = row.manualBodyPartID
        result.manualEquipmentID = row.manualEquipmentID
        return result
    }
}

extension WorkoutStore {
    func copyRoutine(_ id: UUID) async throws {
        try await change { data in
            guard let source = data.routines.first(where: { $0.id == id }) else { throw WorkoutError.routineUnavailable }
            let rows = source.exercises.map { original in
                var copy = original
                copy.id = UUID()
                return copy
            }
            data.routines.append(WorkoutRoutine(name: source.name + " 복사", exercises: rows))
        }
    }

    func deleteRoutine(_ id: UUID) async throws {
        try await change { data in
            guard let index = data.routines.firstIndex(where: { $0.id == id }) else { throw WorkoutError.routineUnavailable }
            data.routines.remove(at: index)
        }
    }

    func addExercises(_ rows: [RoutineExercise], to workoutID: UUID) async throws {
        try await change { data in
            guard var session = data.inProgress, session.id == workoutID else { throw WorkoutError.workoutUnavailable }
            for row in rows {
                guard !session.containsExercise(row) else { throw WorkoutError.duplicateExercise }
                session.exercises.append(data.newOccurrence(row, routineExerciseID: nil, useHistory: session.plannedEnd == nil))
            }
            data.applySetupNotes(&session)
            data.inProgress = session
        }
    }

    func replaceExercise(_ id: UUID, in workoutID: UUID, with row: RoutineExercise) async throws {
        try await change { data in
            guard var session = data.inProgress, session.id == workoutID,
                  let index = session.exercises.firstIndex(where: { $0.id == id }) else { throw WorkoutError.workoutUnavailable }
            guard !session.containsExercise(row, replacing: id) else { throw WorkoutError.duplicateExercise }
            session.exercises[index].name = row.displayName
            session.exercises[index].catalog = row.catalog
            session.exercises[index].manualRecordType = row.manualRecordType
            session.exercises[index].sourceExerciseID = row.sourceExerciseID ?? row.catalog?.id
            session.exercises[index].sourceRecordType = nil
            session.exercises[index].manualBodyPartID = row.manualBodyPartID
            session.exercises[index].manualEquipmentID = row.manualEquipmentID
            session.exercises[index].linkedCatalogID = nil
            session.exercises[index].setupNote = nil
            data.applySetupNotes(&session)
            data.inProgress = session
        }
    }

    func removeExercise(_ id: UUID, from workoutID: UUID) async throws {
        try await change { data in
            guard var session = data.inProgress, session.id == workoutID,
                  let index = session.exercises.firstIndex(where: { $0.id == id }) else { throw WorkoutError.workoutUnavailable }
            let group = session.exercises.remove(at: index).groupID
            if let group, session.exercises.filter({ $0.groupID == group }).count == 1,
               let remaining = session.exercises.firstIndex(where: { $0.groupID == group }) {
                session.exercises[remaining].groupID = nil
                session.exercises[remaining].groupTypeID = nil
            }
            data.inProgress = session
        }
    }

    func linkCompletedExercise(_ id: UUID, in workoutID: UUID, to row: RoutineExercise) async throws {
        try await change { data in
            guard let session = data.history.firstIndex(where: { $0.id == workoutID }),
                  let index = data.history[session].exercises.firstIndex(where: { $0.id == id }) else {
                throw WorkoutError.workoutUnavailable
            }
            let original = data.history[session].exercises[index]
            guard let catalog = row.catalog, original.catalog == nil, original.recordTypeID == row.recordTypeID else {
                throw WorkoutError.incompatibleLink
            }
            data.history[session].exercises[index].linkedCatalogID = catalog.id
        }
    }
}
