import SwiftUI
import YeonsikShared

enum SessionCatalogTask: Identifiable {
    case add, replace(UUID)
    var target: UUID? {
        if case let .replace(id) = self { return id }
        return nil
    }
    var id: String { target?.uuidString ?? "add" }
}

struct CatalogSheet<Content: View>: View {
    @EnvironmentObject private var store: WorkoutStore
    let onClose: () -> Void
    @ViewBuilder var content: () -> Content

    var body: some View {
        NavigationStack {
            content()
                .navigationTitle("종목 선택")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("닫기", action: onClose).disabled(store.isWorking)
                    }
                }
        }
        .interactiveDismissDisabled(store.isWorking)
    }
}

struct ManualStrengthEntry: View {
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var store: WorkoutStore
    let save: (RoutineExercise) async throws -> Void

    var body: some View {
        ManualStrengthController(onClose: { dismiss() }, save: save)
            .interactiveDismissDisabled(store.isWorking)
    }
}

private struct ManualStrengthController: UIViewControllerRepresentable {
    let onClose: () -> Void
    let save: (RoutineExercise) async throws -> Void

    func makeUIViewController(context: Context) -> UIViewController {
        IosManualEntriesKt.makeManualExerciseEntryViewController(onDismiss: onClose) { name, bodyPartID, equipmentID, recordType, reply in
            Task { @MainActor in
                do {
                    try await save(RoutineExercise(name: name, manualRecordType: recordType,
                                                   manualBodyPartID: bodyPartID, manualEquipmentID: equipmentID))
                    reply.finish(error: nil)
                } catch { reply.finish(error: error.localizedDescription) }
            }
        }
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

struct PastStrengthEntry: View {
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var store: WorkoutStore
    let onStarted: () -> Void

    var body: some View {
        PastStrengthController(store: store, onClose: { dismiss() }, onStarted: onStarted)
            .interactiveDismissDisabled(store.isWorking)
    }
}

private struct PastStrengthController: UIViewControllerRepresentable {
    let store: WorkoutStore
    let onClose: () -> Void
    let onStarted: () -> Void

    func makeUIViewController(context: Context) -> UIViewController {
        let choices = (store.data?.routines ?? []).map {
            RoutineSummary(id: $0.id.uuidString, name: $0.name, exerciseCount: Int32(clamping: $0.exercises.count))
        }
        return IosManualEntriesKt.makePastWorkoutEntryViewController(routines: choices, onDismiss: onClose, onStarted: onStarted) { period, routineID, reply in
            Task { @MainActor in
                do {
                    let selected = routineID.flatMap(UUID.init(uuidString:))
                    guard routineID == nil || selected != nil else { throw WorkoutError.routineUnavailable }
                    try await store.startWorkout(routineID: selected,
                        startedAt: Date(timeIntervalSince1970: Double(period.startMillis) / 1000),
                        plannedEnd: Date(timeIntervalSince1970: Double(period.endMillis) / 1000), recordedDay: period.day)
                    reply.finish(error: nil)
                } catch { reply.finish(error: error.localizedDescription) }
            }
        }
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

struct RoutineExerciseRecords: View {
    @EnvironmentObject private var store: WorkoutStore
    @State private var selectedRecordID: UUID?
    let exercise: RoutineExercise
    var through: UUID? = nil

    var body: some View {
        if let data = store.data {
            ExerciseHistoryController(data: data, exercise: exercise, through: through) { recordID in
                selectedRecordID = UUID(uuidString: recordID)
            }
            .navigationTitle(exercise.displayName)
            .navigationBarTitleDisplayMode(.inline)
            .navigationDestination(isPresented: Binding(get: { selectedRecordID != nil }, set: {
                if !$0 { selectedRecordID = nil }
            })) {
                if let workout = data.history.first(where: { $0.id == selectedRecordID }),
                   let occurrence = workout.exercises.first(where: { $0.matches(exercise) && $0.sets.contains(where: \.isCompleted) }) {
                    WorkoutHistoryDetail(workout: workout, exerciseID: occurrence.id)
                }
            }
        }
    }
}

private struct ExerciseHistoryController: UIViewControllerRepresentable {
    let data: WorkoutData
    let exercise: RoutineExercise
    let through: UUID?
    let openRecord: (String) -> Void

    func makeUIViewController(context: Context) -> UIViewController {
        let history = WorkoutExerciseHistoryRules.shared.overview(exerciseId: exercise.id.uuidString,
            name: exercise.displayName, recordType: exercise.recordTypeID,
            newestFirst: data.exerciseHistory(exercise, selectedWorkoutID: through), selectedRecordId: through?.uuidString)
        return IosExerciseHistoryKt.makeExerciseHistoryViewController(history: history, onRecord: through == nil ? openRecord : nil)
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
