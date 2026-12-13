import Foundation
import SwiftUI
import UIKit
import YeonsikShared

struct WorkoutAdvanceEvent: Equatable {
    let id = UUID()
    let workoutID: UUID
    let fromExerciseID: UUID
    let toExerciseID: UUID
}

extension LoggedSet {
    var structureRow: WorkoutStructureRow {
        WorkoutStructureRow(id: id.uuidString, typeId: setTypeID, parentId: dropParentSetID?.uuidString, completed: isCompleted)
    }
}

extension LoggedWorkout {
    var structureMembers: [WorkoutStructureMember] {
        exercises.map { exercise in
            WorkoutStructureMember(id: exercise.id.uuidString, name: exercise.name, groupId: exercise.groupID?.uuidString,
                                   groupTypeId: exercise.groupTypeID, rows: exercise.sets.map(\.structureRow))
        }
    }
}

extension LoggedExercise {
    // Each canonical preset identifies one variant in the bundled Android catalog.
    var setupKey: String? { catalog.map { "\($0.id):\(recordTypeID)" } }
}

extension WorkoutData {
    func applySetupNotes(_ workout: inout LoggedWorkout) {
        for index in workout.exercises.indices {
            if let key = workout.exercises[index].setupKey, let current = savedSetupNotes?[key] {
                workout.exercises[index].setupNote = current.isEmpty ? nil : current
            }
        }
    }
}

enum WorkoutStructureError: LocalizedError {
    case invalidRelation, invalidNote
    var errorDescription: String? {
        switch self {
        case .invalidRelation: return "운동의 세트나 연결 상태가 변경되었습니다. 다시 확인해 주세요."
        case .invalidNote: return "메모는 1000자까지 저장할 수 있습니다."
        }
    }
}

/// Reorder the existing snapshots while applying only the relationship fields owned by the shared plan.
func applyingStructure(_ plan: [WorkoutStructureRow], to sets: [LoggedSet]) throws -> [LoggedSet] {
    var originals: [String: LoggedSet] = [:]
    for set in sets {
        guard originals.updateValue(set, forKey: set.id.uuidString) == nil else { throw WorkoutStructureError.invalidRelation }
    }
    return try plan.map { row in
        guard var set = originals.removeValue(forKey: row.id) else { throw WorkoutStructureError.invalidRelation }
        set.setTypeID = row.typeId == WorkoutSetType.normal.id ? nil : row.typeId
        set.dropParentSetID = row.parentId.flatMap(UUID.init(uuidString:))
        return set
    }
}

extension WorkoutStore {
    func updateSetType(_ type: WorkoutSetType, id: UUID, workoutID: UUID, exerciseID: UUID) async throws {
        try await changeSets(workoutID: workoutID, exerciseID: exerciseID) { sets in
            guard let plan = WorkoutStructureEdits.shared.changeType(rows: sets.map(\.structureRow), id: id.uuidString, type: type)
            else { throw WorkoutStructureError.invalidRelation }
            sets = try applyingStructure(plan, to: sets)
        }
    }

    func addDropSet(_ parentID: UUID, workoutID: UUID, exerciseID: UUID) async throws {
        try await changeSets(workoutID: workoutID, exerciseID: exerciseID) { sets in
            let newID = UUID()
            guard let source = sets.first(where: { $0.id == parentID }), let plan = WorkoutStructureEdits.shared.addDrop(
                rows: sets.map(\.structureRow), sourceId: parentID.uuidString, newId: newID.uuidString
            ) else { throw WorkoutStructureError.invalidRelation }
            let child = source.pendingCopy(id: newID, parentID: source.dropParentSetID ?? source.id)
            sets = try applyingStructure(plan, to: sets + [child])
        }
    }

    func linkGroup(_ workoutID: UUID, exerciseID: UUID, partnerID: UUID?, type: WorkoutExerciseGroupType) async throws {
        try await change { data in
            guard var workout = data.inProgress, workout.id == workoutID else { throw WorkoutError.workoutUnavailable }
            guard let plan = WorkoutStructureEdits.shared.link(members: workout.structureMembers, id: exerciseID.uuidString,
                partnerId: partnerID?.uuidString, type: type, newGroupId: UUID().uuidString)
            else { throw WorkoutStructureError.invalidRelation }
            for (index, member) in plan.enumerated() {
                workout.exercises[index].groupID = member.groupId.flatMap(UUID.init(uuidString:))
                workout.exercises[index].groupTypeID = member.groupTypeId
                let exercise = workout.exercises[index]
                if partnerID != nil, exercise.id == exerciseID || exercise.id == partnerID, exercise.sets.isEmpty {
                    workout.exercises[index].sets = [LoggedSet(unit: IosDisplaySettings.shared.unit == .lb ? .lb : .kg)]
                }
            }
            data.inProgress = workout
        }
    }

    func setRestSeconds(_ seconds: Int32, workoutID: UUID, exerciseID: UUID) async throws {
        guard seconds >= 0 else { throw WorkoutStructureError.invalidRelation }
        try await change { data in
            guard data.inProgress?.id == workoutID,
                  let index = data.inProgress?.exercises.firstIndex(where: { $0.id == exerciseID })
            else { throw WorkoutError.workoutUnavailable }
            data.inProgress?.exercises[index].restSeconds = Int(seconds)
        }
    }

    func stopRest(workoutID: UUID, deadline: Date) async throws {
        try await change { data in
            guard data.inProgress?.id == workoutID, data.inProgress?.restEndsAt == deadline
            else { throw WorkoutError.workoutUnavailable }
            data.inProgress?.restEndsAt = nil
        }
    }

    func saveNote(_ text: String, workoutID: UUID, exerciseID: UUID?) async throws {
        guard let value = WorkoutStructureEdits.shared.validNote(text: text) else { throw WorkoutStructureError.invalidNote }
        try await change { data in
            guard var workout = data.inProgress, workout.id == workoutID else { throw WorkoutError.workoutUnavailable }
            if let exerciseID {
                guard let index = workout.exercises.firstIndex(where: { $0.id == exerciseID }) else { throw WorkoutError.workoutUnavailable }
                workout.exercises[index].setupNote = value.isEmpty ? nil : value
                if let key = workout.exercises[index].setupKey {
                    var notes = data.savedSetupNotes ?? [:]
                    notes[key] = value
                    data.savedSetupNotes = notes
                    data.applySetupNotes(&workout)
                }
            } else {
                workout.sessionNote = value.isEmpty ? nil : value
            }
            data.inProgress = workout
        }
    }
}

private struct WorkoutSessionNoteSheet: View {
    @EnvironmentObject private var store: WorkoutStore
    @Environment(\.dismiss) private var dismiss
    let workoutID: UUID

    var body: some View {
        NavigationStack {
            Group {
                if let workout = store.data?.inProgress, workout.id == workoutID {
                    StructureController(workout: workout, store: store)
                }
            }
            .navigationTitle("운동 메모")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("닫기") { dismiss() }.disabled(store.isWorking)
                }
            }
        }
        .interactiveDismissDisabled(store.isWorking)
    }
}

struct WorkoutSessionNote: View {
    let workoutID: UUID
    @State private var editing = false
    var body: some View {
        Button("오늘 컨디션") { editing = true }
            .sheet(isPresented: $editing) { WorkoutSessionNoteSheet(workoutID: workoutID) }
    }
}

struct StructureController: UIViewControllerRepresentable {
    let workout: LoggedWorkout
    let store: WorkoutStore

    func makeCoordinator() -> Coordinator { Coordinator(store: store, workoutID: workout.id, exerciseID: nil) }
    func makeUIViewController(context: Context) -> UIViewController {
        context.coordinator.host.controller(storage: context.coordinator)
    }
    func updateUIViewController(_ controller: UIViewController, context: Context) {
        context.coordinator.host.update(members: workout.structureMembers, setup: "",
            condition: workout.sessionNote ?? "", restSeconds: nil)
    }

    @MainActor final class Coordinator: NSObject, IosWorkoutStructureStorage {
        let store: WorkoutStore
        let workoutID: UUID
        let exerciseID: UUID?
        let host: IosWorkoutStructureHost

        init(store: WorkoutStore, workoutID: UUID, exerciseID: UUID?) {
            self.store = store
            self.workoutID = workoutID
            self.exerciseID = exerciseID
            self.host = IosWorkoutStructureHost(workoutId: workoutID.uuidString, exerciseId: exerciseID?.uuidString)
        }

        nonisolated private func write(_ reply: IosSetWriteReply, _ operation: @escaping @MainActor () async throws -> Void) {
            Task { @MainActor in
                do { try await operation(); reply.finish(error: nil) }
                catch { reply.finish(error: error.localizedDescription) }
            }
        }

        nonisolated func setType(id: String, type: WorkoutSetType, reply: IosSetWriteReply) {
            write(reply) {
                guard let exercise = self.exerciseID, let set = UUID(uuidString: id) else { throw WorkoutStructureError.invalidRelation }
                try await self.store.updateSetType(type, id: set, workoutID: self.workoutID, exerciseID: exercise)
            }
        }

        nonisolated func addDrop(id: String, reply: IosSetWriteReply) {
            write(reply) {
                guard let exercise = self.exerciseID, let set = UUID(uuidString: id) else { throw WorkoutStructureError.invalidRelation }
                try await self.store.addDropSet(set, workoutID: self.workoutID, exerciseID: exercise)
            }
        }

        nonisolated func link(partnerId: String?, type: WorkoutExerciseGroupType, reply: IosSetWriteReply) {
            write(reply) {
                let partner = partnerId.flatMap(UUID.init(uuidString:))
                guard let exercise = self.exerciseID, partnerId == nil || partner != nil else { throw WorkoutStructureError.invalidRelation }
                try await self.store.linkGroup(self.workoutID, exerciseID: exercise, partnerID: partner, type: type)
            }
        }

        nonisolated func configureRest(seconds: Int32, reply: IosSetWriteReply) {
            write(reply) {
                guard let exercise = self.exerciseID else { throw WorkoutStructureError.invalidRelation }
                try await self.store.setRestSeconds(seconds, workoutID: self.workoutID, exerciseID: exercise)
            }
        }

        nonisolated func saveNote(setup: Bool, text: String, reply: IosSetWriteReply) {
            write(reply) {
                guard !setup || self.exerciseID != nil else { throw WorkoutStructureError.invalidRelation }
                try await self.store.saveNote(text, workoutID: self.workoutID, exerciseID: setup ? self.exerciseID : nil)
            }
        }
    }
}

struct WorkoutRestBanner: View {
    @EnvironmentObject private var store: WorkoutStore
    let workoutID: UUID
    @State private var expanded = false
    @State private var error: String?

    var body: some View {
        if let workout = store.data?.inProgress, workout.id == workoutID, let deadline = workout.restEndsAt {
            TimelineView(.periodic(from: .now, by: 1)) { context in
                let remaining = max(0, Int(ceil(deadline.timeIntervalSince(context.date))))
                VStack(alignment: .leading) {
                    HStack {
                        Button(expanded ? "휴식 · 접기" : "휴식 · 펼치기") { expanded.toggle() }
                        Spacer()
                        if !expanded { Text(String(format: "%d:%02d", remaining / 60, remaining % 60)).monospacedDigit() }
                        Button("건너뛰기") { Task { await stop(deadline) } }.disabled(store.isWorking)
                    }
                    if expanded { Text(String(format: "%d:%02d", remaining / 60, remaining % 60)).font(.title).monospacedDigit() }
                    if let error { Text(error).foregroundStyle(.red) }
                }
                .padding(.horizontal)
                .frame(minHeight: 56)
                .background(Color.fitnessSurface)
                .tint(Color.fitnessAction)
            }
            .buttonStyle(.borderless)
            .accessibilityIdentifier("workout-rest-timer")
            .task(id: deadline) {
                let delay = max(0, deadline.timeIntervalSinceNow)
                do {
                    if delay > 0 { try await Task.sleep(for: .seconds(delay)) }
                    while store.isWorking { try await Task.sleep(for: .milliseconds(150)) }
                    try Task.checkCancellation()
                    if store.data?.inProgress?.restEndsAt == deadline {
                        await stop(deadline)
                        UIAccessibility.post(notification: .announcement, argument: "휴식 종료. 다음 세트를 시작하세요.")
                    }
                } catch { /* navigation or another completed set replaced this deadline */ }
            }
        }
    }

    @MainActor private func stop(_ deadline: Date) async {
        guard store.data?.inProgress?.id == workoutID, store.data?.inProgress?.restEndsAt == deadline else { return }
        do { try await store.stopRest(workoutID: workoutID, deadline: deadline); error = nil; expanded = false }
        catch { self.error = error.localizedDescription }
    }
}
