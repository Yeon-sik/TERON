import CryptoKit
import Foundation
import SwiftUI
import YeonsikShared

struct RoutineExercise: Codable, Identifiable, Sendable {
    var id = UUID()
    var name: String
    var catalog: OrdinaryExerciseMetadata?
    var manualRecordType: String?
    var sourceExerciseID: String?
    var manualBodyPartID: String?
    var manualEquipmentID: String?

    var displayName: String { catalog?.canonicalName ?? name }
    var recordTypeID: String { manualRecordType ?? catalog?.recordType ?? "weight_reps" }
}

struct OrdinaryExerciseMetadata: Codable, Sendable {
    let id: String
    let canonicalName: String?
    let bodyPart: String
    let primaryPart: String
    let equipment: String
    var recordType: String?
    var defaultLoadState: String?
    var allowedLoadStates: [String]?
    var laterality: String?
    var implementMultiplier: Int?
}

enum OrdinaryExerciseCatalog {
    struct Entry: Decodable {
        let name: String
        let displayName: String
        let englishName: String
        let familyID: String
        let familyName: String
        let familyEnglishName: String
        let isFamilyPreview: Bool?
        let frameDurationsMs: [Int32]?
        let metadata: OrdinaryExerciseMetadata
        let primaryPartID: String
        let equipmentVariant: String
        let aliases: [String]
        let exactAliases: [String]
        let legacyIDs: [String]
        let setupVariants: [[String]]
    }

    static let frameDurations: [String: [Int32]] = entries.reduce(into: [:]) { result, entry in
        result[entry.metadata.id] = entry.frameDurationsMs
    }

    static let familyImageIDs: [String: String] = entries.reduce(into: [:]) { images, entry in
        if entry.isFamilyPreview == true { images[entry.familyID] = entry.metadata.id }
    }

    // Published IDs and legacy aliases resolve to one canonical exercise.
    static let entries: [Entry] = {
        guard let url = Bundle.main.url(forResource: "catalog", withExtension: "json",
                                        subdirectory: "WorkoutSummary"),
              let data = try? Data(contentsOf: url),
              let entries = try? JSONDecoder().decode([Entry].self, from: data) else { return [] }
        return entries
    }()

    static let byID: [String: OrdinaryExerciseMetadata] = {
        var result: [String: OrdinaryExerciseMetadata] = [:]
        for entry in entries {
            result[entry.metadata.id] = entry.metadata
            for id in entry.legacyIDs { result[id] = entry.metadata }
        }
        return result
    }()

    static let byName: [String: OrdinaryExerciseMetadata] = {
        let names = entries.flatMap { entry in
            Set([entry.name, entry.englishName]).filter { !$0.isEmpty }.map { ($0, entry.metadata) }
        }
        return Dictionary(grouping: names, by: { $0.0 }).compactMapValues { matches in
            matches.count == 1 ? matches[0].1 : nil
        }
    }()

    private static let bySetupVariant: [[String]: String] = {
        let pairs = entries.flatMap { entry in entry.setupVariants.map { ($0, entry.metadata.id) } }
        return Dictionary(grouping: pairs, by: { $0.0 }).compactMapValues { matches in
            let candidates = Set(matches.map { $0.1 })
            return candidates.count == 1 ? candidates.first : nil
        }
    }()

    static func setupNoteKey(_ parts: [String]) -> String? {
        if parts.count == 3, parts[0] == "legacy" {
            return (byID[parts[1]]?.id ?? parts[1]) + ":" + parts[2]
        }
        guard parts.count == 4, parts[0] == "variant",
              let id = bySetupVariant[[parts[1], parts[2]]] else { return nil }
        return id + ":" + parts[3]
    }
}

struct WorkoutRoutine: Codable, Identifiable, Sendable {
    var id = UUID()
    var name: String
    var exercises: [RoutineExercise]
    var importedID: String?
}

enum WorkoutWeightUnit: String, CaseIterable, Codable, Sendable {
    case kg, lb

    var sharedUnit: MassUnit { self == .kg ? .kg : .lb }
}

struct LoggedSet: Codable, Identifiable, Sendable {
    private(set) var id: UUID
    let inputWeight: Double?
    let unit: WorkoutWeightUnit
    let weightKg: Double?
    let reps: Int32?
    let rir: Int?
    private(set) var isCompleted: Bool
    var setTypeID: String?
    var dropParentSetID: UUID?
    let durationSeconds: Int32?
    let assistedWeightKg: Double?
    let addedWeightKg: Double?
    let loadStateID: String?
    let distanceMeters: Double?
    let restSeconds: Int32?
    let inputUnitMissing: Bool?
    let storedVolumeKg: Double?
    var sourceSetID: String?
    var sourceIndex: Int?
    var targetReps: Int?
    var rpe: Int?
    var memo: String?

    init(id: UUID = UUID(), unit: WorkoutWeightUnit, inputWeight: Double? = nil, weightKg: Double? = nil,
         reps: Int32? = nil, rir: Int? = nil, completed: Bool = false, durationSeconds: Int32? = nil,
         assistedWeightKg: Double? = nil, addedWeightKg: Double? = nil, loadStateID: String? = nil,
         distanceMeters: Double? = nil, restSeconds: Int32? = nil, inputUnitMissing: Bool? = nil,
         storedVolumeKg: Double? = nil) {
        self.id = id
        self.unit = unit
        self.inputWeight = inputWeight
        self.weightKg = weightKg
        self.reps = reps
        self.rir = rir
        self.isCompleted = completed
        self.durationSeconds = durationSeconds
        self.assistedWeightKg = assistedWeightKg
        self.addedWeightKg = addedWeightKg
        self.loadStateID = loadStateID
        self.distanceMeters = distanceMeters
        self.restSeconds = restSeconds
        self.inputUnitMissing = inputUnitMissing
        self.storedVolumeKg = storedVolumeKg
    }

    init(from decoder: Decoder) throws {
        let fields = try decoder.container(keyedBy: CodingKeys.self)
        id = try fields.decode(UUID.self, forKey: .id)
        unit = try fields.decode(WorkoutWeightUnit.self, forKey: .unit)
        rir = try fields.decodeIfPresent(Int.self, forKey: .rir)
        setTypeID = try fields.decodeIfPresent(String.self, forKey: .setTypeID)
        dropParentSetID = try fields.decodeIfPresent(UUID.self, forKey: .dropParentSetID)
        durationSeconds = try fields.decodeIfPresent(Int32.self, forKey: .durationSeconds)
        assistedWeightKg = try fields.decodeIfPresent(Double.self, forKey: .assistedWeightKg)
        addedWeightKg = try fields.decodeIfPresent(Double.self, forKey: .addedWeightKg)
        loadStateID = try fields.decodeIfPresent(String.self, forKey: .loadStateID)
        distanceMeters = try fields.decodeIfPresent(Double.self, forKey: .distanceMeters)
        restSeconds = try fields.decodeIfPresent(Int32.self, forKey: .restSeconds)
        inputUnitMissing = try fields.decodeIfPresent(Bool.self, forKey: .inputUnitMissing)
        storedVolumeKg = try fields.decodeIfPresent(Double.self, forKey: .storedVolumeKg)
        sourceSetID = try fields.decodeIfPresent(String.self, forKey: .sourceSetID)
        sourceIndex = try fields.decodeIfPresent(Int.self, forKey: .sourceIndex)
        targetReps = try fields.decodeIfPresent(Int.self, forKey: .targetReps)
        rpe = try fields.decodeIfPresent(Int.self, forKey: .rpe)
        memo = try fields.decodeIfPresent(String.self, forKey: .memo)
        if (decoder.userInfo[WorkoutData.versionKey] as? Int ?? WorkoutData.currentVersion) < 3 {
            // Both previous formats only stored saved, completed sets with numeric weight and reps.
            inputWeight = try fields.decode(Double.self, forKey: .inputWeight)
            weightKg = try fields.decode(Double.self, forKey: .weightKg)
            reps = try fields.decode(Int32.self, forKey: .reps)
            isCompleted = true
        } else {
            inputWeight = try fields.decodeIfPresent(Double.self, forKey: .inputWeight)
            weightKg = try fields.decodeIfPresent(Double.self, forKey: .weightKg)
            reps = try fields.decodeIfPresent(Int32.self, forKey: .reps)
            isCompleted = try fields.decode(Bool.self, forKey: .isCompleted)
        }
    }

    // Shared WorkoutSet uses zero for absent quantities. Preserve explicit zero inputs
    // at the Swift boundary so an automatic suggestion never overwrites a saved value.
    var hasSetInput: Bool {
        isCompleted || inputWeight != nil || weightKg != nil || reps != nil || rir != nil ||
            durationSeconds != nil || assistedWeightKg != nil || addedWeightKg != nil ||
            distanceMeters != nil || loadStateID != nil || sourceSetID != nil
    }

    func pendingCopy(id: UUID, parentID: UUID?) -> LoggedSet {
        var copy = self
        copy.id = id
        copy.isCompleted = false
        copy.dropParentSetID = parentID
        copy.sourceSetID = nil
        copy.sourceIndex = nil
        return copy
    }

    func preservingIdentity(_ oldID: UUID, mapping: [UUID: UUID]) -> LoggedSet {
        var copy = self
        copy.id = oldID
        copy.dropParentSetID = dropParentSetID.flatMap { mapping[$0] }
        return copy
    }

    func canonicalLoadKg(state: String?, recordType: String) -> Double? {
        switch state {
        case "assisted", "band_assisted": return assistedWeightKg
        case "added_weight": return addedWeightKg
        case "external_load", "band_resisted": return weightKg
        case "bodyweight": return nil
        default:
            if recordType == "assisted_weight_reps" { return assistedWeightKg }
            if recordType == "bodyweight_added_weight_reps" { return addedWeightKg }
            return weightKg
        }
    }

    func estimatedOneRepMaxKg(recordType: String, state: String?) -> Double? {
        guard recordType == "weight_reps", state == nil || state == "external_load", let weightKg, let reps else { return nil }
        let estimate = WorkoutPerformanceCalculator.shared.epleyE1rm(loadKg: weightKg, reps: reps)
        return estimate.isFinite && estimate > 0 ? estimate : nil
    }
}

struct LoggedExercise: Codable, Identifiable, Sendable {
    var id: UUID
    let routineExerciseID: UUID?
    var name: String
    var catalog: OrdinaryExerciseMetadata?
    var sets: [LoggedSet] = []
    var linkedCatalogID: String?
    var sourceOccurrenceID: String?
    var sourceExerciseID: String?
    var sourceRecordType: String?
    var manualRecordType: String?
    var manualBodyPartID: String?
    var manualEquipmentID: String?
    var groupID: UUID?
    var groupTypeID: String?
    var setupNote: String?
    var restSeconds: Int?

    var recordTypeID: String { manualRecordType ?? catalog?.recordType ?? "weight_reps" }

    func loadState(for set: LoggedSet) -> String? {
        if let state = set.loadStateID ?? catalog?.defaultLoadState { return state }
        if recordTypeID == "weight_reps" { return "external_load" }
        if recordTypeID == "bodyweight_added_weight_reps" { return (set.addedWeightKg ?? 0) > 0 ? "added_weight" : "bodyweight" }
        return nil
    }

    // Version 1 reused the routine exercise UUID every time its routine was performed.
    // UUIDv5 gives copies of the same historical session the same occurrence ID.
    func migratingRoutineID(in sessionID: UUID) -> LoggedExercise {
        var namespace = sessionID.uuid
        var bytes = withUnsafeBytes(of: &namespace) { Data($0) }
        bytes.append(contentsOf: id.uuidString.lowercased().utf8)
        var digest = Array(Insecure.SHA1.hash(data: bytes).prefix(16))
        digest[6] = (digest[6] & 0x0f) | 0x50
        digest[8] = (digest[8] & 0x3f) | 0x80
        let occurrenceID = NSUUID(uuidBytes: digest) as UUID
        return LoggedExercise(id: occurrenceID, routineExerciseID: id, name: name, sets: sets)
    }
}

struct LoggedWorkout: Codable, Identifiable, Sendable {
    let id: UUID
    var routineID: UUID?
    let title: String
    let startedAt: Date
    var completedAt: Date?
    var exercises: [LoggedExercise]
    var plannedEnd: Date?
    var manualDay: String?
    var importSource: WorkoutImportSource?
    var sessionNote: String?
    var restEndsAt: Date?

    var setCount: Int { exercises.reduce(0) { $0 + $1.sets.filter(\.isCompleted).count } }
    var volumeKg: Double {
        summaryExercises.reduce(0) { $0 + $1.totalVolumeKg }
    }
}

struct WorkoutData: Codable, Sendable {
    static let currentVersion = 4
    static let versionKey = CodingUserInfoKey(rawValue: "fitness.workout.schemaVersion")!
    var schemaVersion = currentVersion
    var routines: [WorkoutRoutine] = []
    var inProgress: LoggedWorkout?
    var history: [LoggedWorkout] = []
    var importedCardio: [ImportedCardioWorkout]?
    var removedImportedWorkouts: Set<UUID>?
    var savedSetupNotes: [String: String]?

    func lastPerformedAtByCanonicalPreset() -> [String: String] {
        let formatter = WorkoutHistoryRecord.dayFormatter()
        var latest: [String: String] = [:]
        for workout in history where workout.completedAt != nil {
            let day = workout.formattedRecordDay(formatter)
            for exercise in workout.exercises {
                guard let id = exercise.catalog?.id ?? exercise.linkedCatalogID ?? exercise.sourceExerciseID,
                      let canonical = OrdinaryExerciseCatalog.byID[id]?.id else { continue }
                latest[canonical] = max(latest[canonical] ?? "", day)
            }
        }
        return latest
    }

    mutating func migrateVersionOne() {
        func migrated(_ original: LoggedWorkout) -> LoggedWorkout {
            var workout = original
            workout.exercises = original.exercises.map { $0.migratingRoutineID(in: original.id) }
            return workout
        }
        inProgress = inProgress.map(migrated)
        history = history.map(migrated)
        schemaVersion = Self.currentVersion
    }
}

enum WorkoutError: LocalizedError {
    case incompatibleData, unreadableData, invalidRoutine, invalidRemoval
    case dataUnavailable, routineUnavailable, workoutUnavailable, workoutInProgress, missingSets
    case duplicateExercise, incompatibleLink, invalidPeriod

    var errorDescription: String? {
        switch self {
        case .incompatibleData: return "이 버전에서 열 수 없는 운동 기록입니다."
        case .unreadableData: return "저장된 운동 기록을 읽을 수 없습니다."
        case .invalidRoutine: return "이름을 입력하고 종목을 확인해 주세요."
        case .duplicateExercise: return "이미 이 운동에 포함된 종목입니다."
        case .incompatibleLink: return "같은 기록 방식을 사용하는 종목만 연결할 수 있습니다."
        case .invalidPeriod: return "운동 시간은 1~1440분이며 종료 시각은 현재보다 늦을 수 없습니다."
        case .invalidRemoval: return "첫 세트는 삭제할 수 없습니다."
        case .dataUnavailable: return "운동 데이터를 불러오거나 저장하는 중입니다."
        case .routineUnavailable: return "루틴을 찾을 수 없습니다."
        case .workoutUnavailable: return "진행 중인 운동을 찾을 수 없습니다."
        case .workoutInProgress: return "이미 진행 중인 운동이 있습니다."
        case .missingSets: return "운동을 완료하려면 세트를 한 개 이상 저장하세요."
        }
    }
}

actor WorkoutFileRepository {
    private let destination: URL?
    init(url: URL? = nil) { destination = url }
    private struct Header: Decodable {
        let schemaVersion: Int
    }

    func load() throws -> WorkoutData {
        let url = try fileURL()
        let raw: Data
        do {
            raw = try Data(contentsOf: url)
        } catch let error as CocoaError where error.code == .fileReadNoSuchFile {
            return WorkoutData()
        }

        let decoder = JSONDecoder()
        guard let header = try? decoder.decode(Header.self, from: raw) else { throw WorkoutError.unreadableData }
        guard (1...WorkoutData.currentVersion).contains(header.schemaVersion) else { throw WorkoutError.incompatibleData }
        decoder.userInfo[WorkoutData.versionKey] = header.schemaVersion
        guard var data = try? decoder.decode(WorkoutData.self, from: raw) else { throw WorkoutError.unreadableData }
        if header.schemaVersion == 1 { data.migrateVersionOne() }
        func unique(_ ids: [UUID]) -> Bool { Set(ids).count == ids.count }
        let sessions = data.history + [data.inProgress].compactMap { $0 }
        guard unique(sessions.map(\.id)), unique(data.routines.map(\.id)),
              data.routines.allSatisfy({ unique($0.exercises.map(\.id)) }),
              sessions.allSatisfy({ session in
                  unique(session.exercises.map(\.id)) && session.exercises.allSatisfy { unique($0.sets.map(\.id)) }
              }) else { throw WorkoutError.unreadableData }
        if header.schemaVersion < WorkoutData.currentVersion {
            data.schemaVersion = WorkoutData.currentVersion
            try save(data)
        }
        return data
    }

    func save(_ data: WorkoutData) throws {
        let url = try fileURL()
        let raw = try JSONEncoder().encode(data)
        try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try raw.write(to: url, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }

    private func fileURL() throws -> URL {
        if let destination { return destination }
        let support = try FileManager.default.url(
            for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: false
        )
        return support.appendingPathComponent("FitnessWorkout", isDirectory: true)
            .appendingPathComponent("workouts.json")
    }
}

@MainActor
final class WorkoutStore: ObservableObject {
    @Published private(set) var latestSetAdvance: WorkoutAdvanceEvent?
    @Published private(set) var data: WorkoutData?
    @Published private(set) var loadError: String?
    @Published private(set) var isWorking = false
    private let repository: WorkoutFileRepository
    let cardio: CardioTracker

    init(repository: WorkoutFileRepository = WorkoutFileRepository(), cardio: CardioTracker? = nil) {
        self.repository = repository
        self.cardio = cardio ?? CardioTracker()
    }

    func load() async {
        guard data == nil, !isWorking else { return }
        isWorking = true
        loadError = nil
        defer { isWorking = false }
        do {
            let loaded = try await repository.load()
            await cardio.load(imported: loaded.importedCardio ?? [], removed: loaded.removedImportedWorkouts ?? [])
            data = loaded
        } catch {
            loadError = error.localizedDescription
        }
    }

    func saveRoutine(_ routine: WorkoutRoutine) async throws {
        var cleaned = routine
        cleaned.name = routine.name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleaned.name.isEmpty else { throw WorkoutError.invalidRoutine }
        try await change { data in
            let index = data.routines.firstIndex(where: { $0.id == cleaned.id })
            cleaned.exercises = try Self.cleanedExercises(routine.exercises, existing: index.map { data.routines[$0].exercises } ?? [])
            if let index {
                data.routines[index] = cleaned
            } else {
                data.routines.append(cleaned)
            }
        }
    }

    func renameRoutine(id: UUID, name: String) async throws {
        guard let name = RoutineModelsKt.normalizedRoutineName(name: name) else { throw WorkoutError.invalidRoutine }
        try await change { data in
            guard let index = data.routines.firstIndex(where: { $0.id == id }) else { throw WorkoutError.routineUnavailable }
            data.routines[index].name = name
        }
    }

    func appendCatalogExercises(to routineID: UUID, ids: [String]) async throws {
        let additions = try RoutineExercise.selected(ids)
        try await change { data in
            guard let index = data.routines.firstIndex(where: { $0.id == routineID }) else {
                throw WorkoutError.routineUnavailable
            }
            data.routines[index].exercises.append(contentsOf: additions)
        }
    }

    func updateRoutineExercises(id: UUID, exercises: [RoutineExercise]) async throws {
        try await change { data in
            guard let index = data.routines.firstIndex(where: { $0.id == id }) else { throw WorkoutError.routineUnavailable }
            let updated = try Self.cleanedExercises(exercises, existing: data.routines[index].exercises)
            data.routines[index].exercises = updated
        }
    }

    private static func cleanedExercises(_ exercises: [RoutineExercise], existing: [RoutineExercise]) throws -> [RoutineExercise] {
        return try exercises.map { row in
            let name = row.name.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !name.isEmpty else { throw WorkoutError.invalidRoutine }
            if let unchanged = existing.first(where: { $0.id == row.id && $0.name == name }) { return unchanged }
            var result = row
            result.name = name
            if let existingCatalog = row.catalog, existingCatalog.canonicalName == name {
                result.catalog = existingCatalog
            } else {
                result.catalog = row.manualRecordType == nil ? OrdinaryExerciseCatalog.byName[name] : nil
            }
            return result
        }
    }

    func startWorkout(routineID: UUID?, startedAt: Date = Date(), plannedEnd: Date? = nil, recordedDay: String? = nil,
                      proposal: WorkoutSetCountProposal? = nil) async throws {
        let readiness: DevelopmentCheckInSummary?
        if let proposal {
            let formatter = WorkoutHistoryRecord.dayFormatter()
            guard plannedEnd == nil, recordedDay == nil, routineID?.uuidString == proposal.routineId,
                  formatter.string(from: startedAt) == proposal.referenceDate,
                  formatter.string(from: Date()) == proposal.referenceDate else { throw DevelopmentStartError() }
            readiness = try await IosDevelopmentKt.loadTrainingReadiness(day: proposal.referenceDate)
        } else {
            readiness = nil
        }
        guard cardio.canStartStrength else { throw WorkoutError.workoutInProgress }
        if let plannedEnd {
            let minutes = plannedEnd.timeIntervalSince(startedAt) / 60
            guard (1...1440).contains(minutes), plannedEnd <= Date() else { throw WorkoutError.invalidPeriod }
        }
        try await change { data in
            guard data.inProgress == nil else { throw WorkoutError.workoutInProgress }
            let routine = data.routines.first { $0.id == routineID }
            if routineID != nil && routine == nil { throw WorkoutError.routineUnavailable }
            if let routine, !RoutinePreview.shared.canStart(exerciseCount: Int32(clamping: routine.exercises.count)) {
                throw WorkoutError.invalidRoutine
            }
            var workout = LoggedWorkout(
                id: UUID(), routineID: routineID, title: routine?.name ?? "루틴 없이 운동", startedAt: startedAt,
                completedAt: nil, exercises: (routine?.exercises ?? []).map {
                    data.newOccurrence($0, routineExerciseID: $0.id, useHistory: plannedEnd == nil)
                }
            )
            if let proposal {
                guard let routine, let readiness else { throw DevelopmentStartError() }
                let day = WorkoutHistoryRecord.dayFormatter().string(from: Date())
                let plan = try ProgressReportSource.pendingSets(proposal, for: routine, history: data.history,
                                                                day: day, readiness: readiness)
                workout.exercises[plan.target].sets = plan.sets
            }
            workout.plannedEnd = plannedEnd
            workout.manualDay = recordedDay
            data.applySetupNotes(&workout)
            data.inProgress = workout
        }
    }

    func saveSet(_ set: LoggedSet, workoutID: UUID, exerciseID: UUID) async throws {
        var nextExercise: UUID?
        try await change { data in
            guard var workout = data.inProgress, workout.id == workoutID,
                  let index = workout.exercises.firstIndex(where: { $0.id == exerciseID }),
                  let row = workout.exercises[index].sets.firstIndex(where: { $0.id == set.id })
            else { throw WorkoutError.workoutUnavailable }
            let previous = workout.exercises[index].sets[row]
            var update = set
            update.setTypeID = previous.setTypeID
            update.dropParentSetID = previous.dropParentSetID
            update.sourceSetID = previous.sourceSetID
            update.sourceIndex = previous.sourceIndex
            update.targetReps = previous.targetReps
            update.rpe = previous.rpe
            update.memo = previous.memo
            workout.exercises[index].sets[row] = update
            if set.isCompleted && !previous.isCompleted && workout.plannedEnd == nil {
                let advance = WorkoutStructureEdits.shared.advance(members: workout.structureMembers,
                    activeId: exerciseID.uuidString, completedId: set.id.uuidString)
                let duration = WorkoutStructureEdits.shared.restDuration(seconds: workout.exercises[index].restSeconds.map {
                    KotlinInt(value: Int32(clamping: $0))
                })
                workout.restEndsAt = advance.startRest && duration > 0 ? Date().addingTimeInterval(Double(duration)) : nil
                nextExercise = advance.exerciseId.flatMap(UUID.init(uuidString:))
            }
            data.inProgress = workout
        }
        if let nextExercise, nextExercise != exerciseID {
            latestSetAdvance = WorkoutAdvanceEvent(workoutID: workoutID, fromExerciseID: exerciseID, toExerciseID: nextExercise)
        }
    }

    func addSet(workoutID: UUID, exerciseID: UUID, onlyIfEmpty: Bool = false) async throws {
        try await changeSets(workoutID: workoutID, exerciseID: exerciseID) { sets in
            if !onlyIfEmpty || sets.isEmpty {
                sets.append(LoggedSet(unit: IosDisplaySettings.shared.unit == .lb ? .lb : .kg))
            }
        }
    }

    func removeSet(id: UUID, workoutID: UUID, exerciseID: UUID) async throws {
        try await changeSets(workoutID: workoutID, exerciseID: exerciseID) { sets in
            guard let plan = WorkoutStructureEdits.shared.remove(rows: sets.map(\.structureRow), id: id.uuidString)
            else { throw WorkoutError.invalidRemoval }
            sets = try applyingStructure(plan, to: sets)
        }
    }

    func finishWorkout(id: UUID) async throws {
        try await change { data in
            guard var workout = data.inProgress, workout.id == id else { throw WorkoutError.workoutUnavailable }
            guard workout.setCount > 0 else { throw WorkoutError.missingSets }
            workout.completedAt = workout.plannedEnd ?? Date()
            workout.restEndsAt = nil
            data.applySetupNotes(&workout)
            data.history.append(workout)
            data.sortWorkoutHistory()
            data.inProgress = nil
        }
    }

    func discardWorkout(id: UUID) async throws {
        try await change { data in
            guard data.inProgress?.id == id else { throw WorkoutError.workoutUnavailable }
            if data.inProgress?.importSource != nil {
                data.removedImportedWorkouts = (data.removedImportedWorkouts ?? []).union([id])
            }
            data.inProgress = nil
        }
    }

    func deleteCompletedWorkout(_ id: UUID) async throws {
        try await change { data in
            guard let index = data.history.firstIndex(where: { $0.id == id }) else { throw WorkoutError.workoutUnavailable }
            if data.history.remove(at: index).importSource != nil {
                data.removedImportedWorkouts = (data.removedImportedWorkouts ?? []).union([id])
            }
        }
    }

    func changeSets(
        workoutID: UUID, exerciseID: UUID, _ edit: (inout [LoggedSet]) throws -> Void
    ) async throws {
        try await change { data in
            guard var workout = data.inProgress, workout.id == workoutID,
                  let index = workout.exercises.firstIndex(where: { $0.id == exerciseID }) else {
                throw WorkoutError.workoutUnavailable
            }
            try edit(&workout.exercises[index].sets)
            data.inProgress = workout
        }
    }

    func change(afterSave: ((WorkoutData) async -> Void)? = nil, _ edit: (inout WorkoutData) throws -> Void) async throws {
        guard var candidate = data, !isWorking else { throw WorkoutError.dataUnavailable }
        isWorking = true
        defer { isWorking = false }
        try edit(&candidate)
        try await repository.save(candidate)
        data = candidate
        if let afterSave { await afterSave(candidate) }
    }
}
