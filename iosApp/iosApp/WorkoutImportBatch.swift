import Foundation

struct WorkoutImportCount {
    var workouts = 0
    var routines = 0
    var cardio = 0
    var duplicates = 0
    var notes = 0
    var enrichedStrength = 0
    var enrichedCardio = 0
    var tombstones = 0
    var cardioChanged: Bool { cardio + enrichedCardio > 0 }
    var changed: Bool { workouts + routines + notes + enrichedStrength + tombstones > 0 || cardioChanged }
    var description: String {
        "근력 \(workouts)건 · 근력 보완 \(enrichedStrength)건 · 유산소 \(cardio)건 · 유산소 보완 \(enrichedCardio)건 · 루틴 \(routines)개 · 설정 메모 \(notes)개 · 중복 \(duplicates)건"
            + (tombstones == 0 ? "" : " · 재가져오기 방지 \(tombstones)건")
    }
}

struct WorkoutImportBatch: Sendable {
    var routines: [WorkoutRoutine] = []
    var workouts: [LoggedWorkout] = []
    var cardio: [ImportedCardioWorkout] = []
    var setupNotes: [String: String] = [:]
    var bodyPayload: String?
    var developmentPayload: String?
    var isLocalBackup = false
    var removedIDs = Set<UUID>()
    var information: InformationLedger?

    func validated() throws -> Self {
        func unique(_ ids: [UUID]) throws {
            guard Set(ids).count == ids.count else { throw WorkoutImportError("파일에 중복된 운동 식별자가 있습니다.") }
        }
        try unique(workouts.map(\.id) + cardio.map(\.id))
        try unique(routines.map(\.id))
        try unique(routines.flatMap { $0.exercises.map(\.id) })
        try unique(workouts.flatMap { $0.exercises.map(\.id) })
        try unique(workouts.flatMap { $0.exercises.flatMap { $0.sets.map(\.id) } })
        guard !workouts.isEmpty || !routines.isEmpty || !cardio.isEmpty || !setupNotes.isEmpty ||
              bodyPayload != nil || developmentPayload != nil else {
            throw WorkoutImportError("파일에 가져올 운동 기록이나 루틴이 없습니다.")
        }
        return self
    }

    func merge(into data: inout WorkoutData, cardioCanStart: Bool) throws -> WorkoutImportCount {
        var candidate = data
        let result = try apply(to: &candidate, cardioCanStart: cardioCanStart)
        data = candidate
        return result
    }

    private func apply(to data: inout WorkoutData, cardioCanStart: Bool) throws -> WorkoutImportCount {
        var result = WorkoutImportCount()
        let localCardio = data.importedCardio ?? []
        let strength = data.history + [data.inProgress].compactMap { $0 }
        let protectedIDs = Set(strength.map(\.id) + localCardio.map(\.id))
        let tombstones = removedIDs.subtracting(protectedIDs).subtracting(data.removedImportedWorkouts ?? [])
        if !tombstones.isEmpty {
            data.removedImportedWorkouts = (data.removedImportedWorkouts ?? []).union(tombstones)
            result.tombstones = tombstones.count
        }
        guard Set(workouts.map(\.id)).isDisjoint(with: localCardio.map(\.id)),
              Set(cardio.map(\.id)).isDisjoint(with: strength.map(\.id)) else {
            throw WorkoutImportError("같은 운동 ID가 근력과 유산소 두 유형으로 들어왔습니다.")
        }
        let localRoutines = Dictionary(grouping: data.routines, by: \.id)
        for routine in routines {
            if let existing = localRoutines[routine.id]?.first {
                if isLocalBackup { result.duplicates += 1; continue }
                guard existing.importedID == routine.importedID else { throw WorkoutImportError("기존 루틴과 가져올 루틴의 ID가 충돌합니다.") }
                result.duplicates += 1
            } else { data.routines.append(routine); result.routines += 1 }
        }
        let local = Dictionary(grouping: strength, by: \.id)
        let imported = Dictionary(grouping: localCardio.indices) { localCardio[$0].id }
        var hasActive = data.inProgress != nil || !cardioCanStart
        for workout in workouts {
            if data.removedImportedWorkouts?.contains(workout.id) == true { result.duplicates += 1; continue }
            if let record = local[workout.id]?.first {
                if isLocalBackup || (record.importSource == nil && workout.importSource?.app == "teron.ios") {
                    result.duplicates += 1
                    continue
                }
                guard let previous = record.importSource, let source = workout.importSource,
                      previous.owner == source.owner, previous.recordID == source.recordID,
                      previous.app == source.app ||
                      (previous.app == "fitness" && (previous.detailLevel ?? 0) < 3 && source.detailLevel == 3) ||
                      (source.app == "fitness" && (source.detailLevel ?? 0) < 3 && previous.detailLevel == 3) else {
                    throw WorkoutImportError("기존 운동과 가져올 운동의 ID가 충돌합니다.")
                }
                if let updated = record.enriched(by: workout),
                   let index = data.history.firstIndex(where: { $0.id == record.id }) {
                    data.history[index] = updated
                    result.enrichedStrength += 1
                } else { result.duplicates += 1 }
            } else {
                if workout.completedAt == nil {
                    guard !hasActive else { throw WorkoutError.workoutInProgress }
                    data.inProgress = workout
                    hasActive = true
                } else { data.history.append(workout) }
                result.workouts += 1
            }
        }
        for entry in cardio {
            if data.removedImportedWorkouts?.contains(entry.id) == true { result.duplicates += 1; continue }
            if let index = imported[entry.id]?.first, let original = data.importedCardio?[index] {
                if isLocalBackup { result.duplicates += 1; continue }
                if let updated = try original.enrich(with: entry) {
                    data.importedCardio?[index] = updated
                    result.enrichedCardio += 1
                } else {
                    result.duplicates += 1
                }
                continue
            }
            if entry.isActive {
                guard !hasActive else { throw WorkoutError.workoutInProgress }
                hasActive = true
            }
            if data.importedCardio == nil { data.importedCardio = [] }
            data.importedCardio?.append(entry)
            result.cardio += 1
        }
        for (key, note) in setupNotes where data.savedSetupNotes?[key] == nil {
            if data.savedSetupNotes == nil { data.savedSetupNotes = [:] }
            data.savedSetupNotes?[key] = note
            result.notes += 1
        }
        if result.workouts + result.enrichedStrength > 0 { data.sortWorkoutHistory() }
        return result
    }
}

private extension LoggedWorkout {
    // Completed imported rows are immutable apart from the user's manual-to-catalog link.
    // An import that was resumed on this phone must keep its locally recorded sets.
    func enriched(by incoming: LoggedWorkout) -> LoggedWorkout? {
        guard completedAt != nil, incoming.completedAt != nil, importSource?.importedAsActive != true,
              (incoming.importSource?.detailLevel ?? 0) > (importSource?.detailLevel ?? 0),
              exercises.count == incoming.exercises.count else { return nil }
        var result = incoming
        for index in exercises.indices {
            let old = exercises[index], new = incoming.exercises[index]
            guard old.sourceExerciseID == new.sourceExerciseID, old.name == new.name,
                  old.sets.map(\.sourceSetID) == new.sets.map(\.sourceSetID),
                  zip(old.sets, new.sets).allSatisfy({ oldSet, newSet in
                      oldSet.reps == newSet.reps && oldSet.weightKg == newSet.weightKg &&
                      oldSet.durationSeconds == newSet.durationSeconds && oldSet.isCompleted == newSet.isCompleted
                  }) else { return nil }
            result.exercises[index].id = old.id
            result.exercises[index].linkedCatalogID = old.linkedCatalogID ?? new.linkedCatalogID
            let identities = Dictionary(uniqueKeysWithValues: zip(new.sets, old.sets).map { ($0.0.id, $0.1.id) })
            result.exercises[index].sets = zip(new.sets, old.sets).map {
                $0.0.preservingIdentity($0.1.id, mapping: identities)
            }
        }
        return result
    }
}

extension WorkoutStore {
    // A local backup keeps the iPhone's UUIDs. Never replace existing native cardio with an import receipt.
    func preparedForImport(_ batch: WorkoutImportBatch) throws -> WorkoutImportBatch {
        guard cardio.ready, !cardio.working else { throw WorkoutError.dataUnavailable }
        var result = batch
        let local = Set((cardio.records.history + [cardio.records.active].compactMap { $0 }).map(\.id))
        result.cardio.removeAll { local.contains($0.id) && (batch.isLocalBackup || $0.sourceApp == "teron.ios") }
        result.removedIDs.subtract(local)
        return result
    }

    func preview(_ batch: WorkoutImportBatch) throws -> WorkoutImportCount {
        let prepared = try preparedForImport(batch)
        guard var candidate = data, !isWorking else { throw WorkoutError.dataUnavailable }
        let imported = Set((candidate.importedCardio ?? []).map(\.id))
        let nativeCardio = Set((cardio.records.history + [cardio.records.active].compactMap { $0 }).map(\.id)).subtracting(imported)
        guard nativeCardio.isDisjoint(with: prepared.cardio.map(\.id) + prepared.workouts.map(\.id)) else {
            throw WorkoutImportError("가져올 운동 ID가 iPhone에서 기록한 유산소 운동과 겹칩니다.")
        }
        var preview = try prepared.merge(into: &candidate, cardioCanStart: cardio.canStartStrength)
        preview.duplicates += batch.cardio.count - prepared.cardio.count
        return preview
    }

    func importWorkouts(_ batch: WorkoutImportBatch) async throws -> WorkoutImportCount {
        let preview = try preview(batch)
        guard preview.changed else { return preview }
        let prepared = try preparedForImport(batch)
        var imported = WorkoutImportCount()
        try await change(afterSave: { candidate in
            if imported.cardioChanged {
                await self.cardio.load(imported: candidate.importedCardio ?? [], removed: candidate.removedImportedWorkouts ?? [])
            }
        }) { candidate in
            imported = try prepared.merge(into: &candidate, cardioCanStart: cardio.canStartStrength)
            imported.duplicates += batch.cardio.count - prepared.cardio.count
        }
        return imported
    }
}
