import SwiftUI
import YeonsikShared

struct WorkoutCompletionSummaryView: View {
    @EnvironmentObject private var store: WorkoutStore
    @State private var message: String?
    let workout: LoggedWorkout
    let onExercise: (UUID) -> Void
    let onRecords: () -> Void

    var body: some View {
        if let finished = workout.completedAt {
            SummaryController(workout: workout, finished: finished, history: store.data?.history ?? [],
                              onExercise: onExercise, onRecords: onRecords, onSaveRoutine: saveRoutine)
                .id(workout.id)
                .navigationTitle("운동 요약")
                .navigationBarTitleDisplayMode(.inline)
                .alert("루틴으로 저장", isPresented: Binding(
                    get: { message != nil }, set: { if !$0 { message = nil } }
                )) { Button("확인") {} } message: { Text(message ?? "") }
        }
    }

    private func saveRoutine(_ name: String) {
        guard !store.isWorking else { return }
        Task {
            do {
                try await store.saveRoutine(WorkoutRoutine(name: name, exercises: workout.exercises.map {
                    let catalog = $0.catalog ?? $0.linkedCatalogID.flatMap { OrdinaryExerciseCatalog.byID[$0] }
                    return RoutineExercise(name: catalog?.canonicalName ?? $0.name, catalog: catalog, manualRecordType: $0.manualRecordType,
                                           sourceExerciseID: $0.sourceExerciseID, manualBodyPartID: $0.manualBodyPartID,
                                           manualEquipmentID: $0.manualEquipmentID)
                }))
                message = "루틴을 저장했습니다."
            } catch { message = error.localizedDescription }
        }
    }
}

private struct SummaryController: UIViewControllerRepresentable {
    let workout: LoggedWorkout
    let finished: Date
    let history: [LoggedWorkout]
    let onExercise: (UUID) -> Void
    let onRecords: () -> Void
    let onSaveRoutine: (String) -> Void

    func makeUIViewController(context: Context) -> UIViewController {
        let iso = ISO8601DateFormatter()
        let day = DateFormatter()
        day.locale = Locale(identifier: "en_US_POSIX")
        day.calendar = Calendar(identifier: .gregorian)
        day.dateFormat = "yyyy-MM-dd"
        let earlier = history.drop(while: { $0.id != workout.id }).dropFirst()
        let recent = earlier.prefix(5).reversed().map { item in
            WorkoutVolumePoint(date: item.formattedRecordDay(day), label: item.title, volumeKg: item.volumeKg)
        }
        let previous = earlier.first(where: { workout.routineID != nil && $0.routineID == workout.routineID }).map { item in
            IosWorkoutSummaryKt.iosPreviousRoutine(date: item.formattedRecordDay(day), recordId: item.id.uuidString,
                                                  exercises: item.summaryExercises)
        }
        let snapshot = IosWorkoutSummaryKt.iosCompletedSnapshot(
            id: workout.id.uuidString, routineId: workout.routineID?.uuidString, title: workout.title,
            startedAt: iso.string(from: workout.startedAt), completedAt: iso.string(from: finished),
            durationSeconds: workout.recordedDurationSeconds ?? 0,
            exercises: workout.summaryExercises, recent: recent, previous: previous, conditionNote: workout.sessionNote ?? "")
        return IosWorkoutSummaryKt.makeWorkoutSummaryViewController(session: snapshot,
            onExercise: { if let id = UUID(uuidString: $0) { onExercise(id) } },
            onRecords: onRecords, onSaveRoutine: onSaveRoutine)
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

extension LoggedWorkout {
    func formattedRecordDay(_ formatter: DateFormatter) -> String {
        importSource?.day ?? manualDay ?? formatter.string(from: startedAt)
    }

    var recordedStart: Date? {
        importSource == nil || importSource?.startText != nil ? startedAt : nil
    }

    var recordedEnd: Date? {
        importSource == nil || importSource?.importedAsActive == true || importSource?.endText != nil ? completedAt : nil
    }

    var recordedDurationSeconds: Int32? {
        if let source = importSource, source.importedAsActive != true, let seconds = source.durationSeconds {
            return Int32(clamping: seconds)
        }
        guard let start = recordedStart, let end = recordedEnd else { return nil }
        return Int32(clamping: max(0, Int(end.timeIntervalSince(start))))
    }

    var summaryExercises: [WorkoutSessionExercise] {
        exercises.enumerated().map { order, exercise in
            let linked = exercise.linkedCatalogID.flatMap { OrdinaryExerciseCatalog.byID[$0] }
            let displayMetadata = exercise.catalog ?? linked
            let rows = exercise.sets.enumerated().map { index, set in
                IosWorkoutSummaryKt.iosSummarySet(id: set.id.uuidString, index: Int32(clamping: set.sourceIndex ?? (index + 1)),
                    weightKg: set.weightKg.map { KotlinDouble(value: $0) },
                    inputWeight: set.inputWeight.map { KotlinDouble(value: $0) },
                    unit: set.inputUnitMissing == true || set.inputWeight == nil ? nil : set.unit.sharedUnit,
                    reps: set.reps.map { KotlinInt(value: $0) }, rir: set.rir.map { KotlinInt(value: Int32(clamping: $0)) },
                    completed: set.isCompleted, duration: set.durationSeconds.map { KotlinInt(value: $0) },
                    distance: set.distanceMeters.map { KotlinDouble(value: $0) }, rest: set.restSeconds.map { KotlinInt(value: $0) },
                    assistedKg: set.assistedWeightKg.map { KotlinDouble(value: $0) },
                    addedKg: set.addedWeightKg.map { KotlinDouble(value: $0) },
                    loadState: exercise.loadState(for: set), setType: set.setTypeID, dropParent: set.dropParentSetID?.uuidString,
                    storedVolumeKg: set.storedVolumeKg.map { KotlinDouble(value: $0) })
            }
            return IosWorkoutSummaryKt.iosSummaryExercise(id: exercise.id.uuidString,
                exerciseId: displayMetadata?.id ?? exercise.sourceExerciseID ?? "manual",
                order: Int32(order + 1), name: exercise.name,
                bodyPart: exercise.manualBodyPartID ?? displayMetadata?.bodyPart, primaryPart: displayMetadata?.primaryPart,
                equipment: exercise.manualEquipmentID ?? displayMetadata?.equipment, recordType: exercise.recordTypeID, laterality: exercise.catalog?.laterality,
                implementMultiplier: Int32(clamping: exercise.catalog?.implementMultiplier ?? 1),
                groupId: exercise.groupID?.uuidString, groupType: exercise.groupTypeID, sets: rows)
        }
    }
}
