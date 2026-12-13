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
    let exercise: RoutineExercise

    var body: some View {
        let rows = (store.data?.history ?? []).flatMap { session in
            session.exercises.filter { $0.matches(exercise) && $0.sets.contains(where: \.isCompleted) }.map { (session, $0) }
        }
        List {
            if rows.isEmpty { Text("이 종목의 완료된 운동 기록이 없습니다.") }
            ForEach(rows, id: \.1.id) { workout, occurrence in
                NavigationLink {
                    WorkoutHistoryDetail(workout: workout, exerciseID: occurrence.id)
                } label: {
                    LabeledContent(workout.title, value: workout.startedAt.formatted(date: .abbreviated, time: .omitted))
                }
            }
        }
        .navigationTitle(exercise.displayName)
    }
}
