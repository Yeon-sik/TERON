import SwiftUI
import YeonsikShared

struct WorkoutCompletionSummaryView: View {
    @EnvironmentObject private var store: WorkoutStore
    @State private var message: String?
    let workout: LoggedWorkout
    let onExercise: (UUID) -> Void
    let onRecords: () -> Void

    var body: some View {
        if workout.completedAt != nil {
            SummaryController(workout: workout, history: store.data?.history ?? [],
                              onExercise: onExercise, onRecords: onRecords, onSaveRoutine: saveRoutine)
                .id(workout.id)
                .safeAreaInset(edge: .bottom) {
                    WorkoutRecordWatchButton(workout: workout)
                        .frame(minHeight: 44)
                        .padding(.horizontal, 20)
                        .background(Color.fitnessBackground)
                }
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
    let history: [LoggedWorkout]
    let onExercise: (UUID) -> Void
    let onRecords: () -> Void
    let onSaveRoutine: (String) -> Void

    func makeUIViewController(context: Context) -> UIViewController {
        let snapshot = workout.sessionSnapshot(in: history)
        return IosWorkoutSummaryKt.makeWorkoutSummaryViewController(session: snapshot,
            onExercise: { if let id = UUID(uuidString: $0) { onExercise(id) } },
            onRecords: onRecords, onSaveRoutine: onSaveRoutine)
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

extension LoggedWorkout {
    func sessionSnapshot(in history: [LoggedWorkout]) -> WorkoutSessionSnapshot {
        let iso = ISO8601DateFormatter()
        let day = WorkoutHistoryRecord.dayFormatter()
        let current = formattedRecordDay(day)
        // Past manual entries retain their own date. Storage has no separate Android
        // created_at so the stored start time orders workouts on the same day.
        let earlier = history.lazy.filter { item in
            guard item.completedAt != nil, item.id != self.id else { return false }
            let date = item.formattedRecordDay(day)
            return date < current || (date == current && item.startedAt < self.startedAt)
        }
        let recent = earlier.prefix(5).reversed().map { item in
            WorkoutVolumePoint(date: item.formattedRecordDay(day), label: item.title, volumeKg: item.volumeKg)
        }
        let previous = routineID.flatMap { routine in
            earlier.first(where: { $0.routineID == routine }).map {
                IosWorkoutSummaryKt.iosPreviousRoutine(date: $0.formattedRecordDay(day), recordId: $0.id.uuidString,
                                                       exercises: $0.summaryExercises)
            }
        }
        return IosWorkoutSummaryKt.iosWorkoutSnapshot(
            id: id.uuidString, routineId: routineID?.uuidString, title: title,
            startedAt: iso.string(from: startedAt), completedAt: completedAt.map { iso.string(from: $0) },
            durationSeconds: recordedDurationSeconds ?? 0,
            exercises: summaryExercises, recent: Array(recent), previous: previous, conditionNote: sessionNote ?? "")
    }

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
        exercises.enumerated().map { $0.element.summaryExercise(order: $0.offset) }
    }
}

extension LoggedExercise {
    func summarySet(_ set: LoggedSet, number: Int) -> WorkoutSet {
        IosWorkoutSummaryKt.iosSummarySet(id: set.id.uuidString, index: Int32(clamping: number),
            weightKg: set.weightKg.map { KotlinDouble(value: $0) },
            inputWeight: set.inputWeight.map { KotlinDouble(value: $0) },
            unit: set.inputUnitMissing == true || set.inputWeight == nil ? nil : set.unit.sharedUnit,
            reps: set.reps.map { KotlinInt(value: $0) }, rir: set.rir.map { KotlinInt(value: Int32(clamping: $0)) },
            completed: set.isCompleted, duration: set.durationSeconds.map { KotlinInt(value: $0) },
            distance: set.distanceMeters.map { KotlinDouble(value: $0) }, rest: set.restSeconds.map { KotlinInt(value: $0) },
            assistedKg: set.assistedWeightKg.map { KotlinDouble(value: $0) },
            addedKg: set.addedWeightKg.map { KotlinDouble(value: $0) },
            loadState: self.loadState(for: set), setType: set.setTypeID, dropParent: set.dropParentSetID?.uuidString,
            storedVolumeKg: set.storedVolumeKg.map { KotlinDouble(value: $0) })
    }

    func summaryExercise(order: Int) -> WorkoutSessionExercise {
        let linked = self.linkedCatalogID.flatMap { OrdinaryExerciseCatalog.byID[$0] }
        let displayMetadata = self.catalog ?? linked
        let rows = self.sets.enumerated().map { index, set in
            summarySet(set, number: set.sourceIndex ?? (index + 1))
        }
        return IosWorkoutSummaryKt.iosSummaryExercise(id: self.id.uuidString,
            exerciseId: displayMetadata?.id ?? self.sourceExerciseID ?? "manual",
            order: Int32(order + 1), name: self.name,
            bodyPart: self.manualBodyPartID ?? displayMetadata?.bodyPart, primaryPart: displayMetadata?.primaryPart,
            equipment: self.manualEquipmentID ?? displayMetadata?.equipment, recordType: self.recordTypeID, laterality: self.catalog?.laterality,
            implementMultiplier: Int32(clamping: self.catalog?.implementMultiplier ?? 1),
            groupId: self.groupID?.uuidString, groupType: self.groupTypeID, sets: rows)
    }
}

struct WorkoutSessionSectionView: View {
    let snapshot: WorkoutSessionSnapshot
    let section: IosSessionSection
    @State private var height: CGFloat = 1

    var body: some View {
        SessionSectionController(snapshot: snapshot, section: section, height: $height)
            .frame(maxWidth: .infinity)
            .frame(height: height)
    }
}

private struct SessionSectionController: UIViewControllerRepresentable {
    let snapshot: WorkoutSessionSnapshot
    let section: IosSessionSection
    @Binding var height: CGFloat

    func makeCoordinator() -> IosSessionSectionHost {
        IosSessionSectionHost(section: section, initial: snapshot)
    }

    func makeUIViewController(context: Context) -> UIViewController {
        context.coordinator.controller { measured in
            let size = CGFloat((measured as NSNumber).doubleValue.rounded(.up))
            DispatchQueue.main.async {
                if size > 0 && height != size { height = size }
            }
        }
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {
        context.coordinator.update(snapshot: snapshot)
    }
}
