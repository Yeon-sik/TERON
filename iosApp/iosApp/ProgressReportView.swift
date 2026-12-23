import Charts
import SwiftUI
import YeonsikShared

enum DevelopmentWorkoutRoute {
    case active
    case prepare(UUID?)
}

private enum DevelopmentRouteKey: EnvironmentKey {
    static let defaultValue: @MainActor (DevelopmentWorkoutRoute) -> Void = { _ in }
}

extension EnvironmentValues {
    var openDevelopmentWorkout: @MainActor (DevelopmentWorkoutRoute) -> Void {
        get { self[DevelopmentRouteKey.self] }
        set { self[DevelopmentRouteKey.self] = newValue }
    }
}

extension Notification.Name {
    static let trainingReadinessChanged = Notification.Name("trainingReadinessChanged")
}

struct DevelopmentStartError: LocalizedError {
    var errorDescription: String? {
        "기록이나 루틴이 바뀌었습니다. 오늘의 운동 제안을 다시 확인해 주세요."
    }
}

enum ProgressReportSource {
    // Canonical catalog variants use the same (family, variant) pair as Android.
    // Ambiguous aliases and manually named exercises stay available as evidence only.
    private static let variants: [String: [String]] = {
        var result: [String: [String]] = [:]
        for row in OrdinaryExerciseCatalog.entries {
            let pairs = Set(row.setupVariants.filter { $0.count == 2 })
            if pairs.count == 1, let pair = pairs.first, pair[0] == row.familyID {
                result[row.metadata.id] = pair
            }
        }
        return result
    }()

    static func report(workouts: [LoggedWorkout], day: String) -> TrainingProgress {
        let analyzer = TrainingProgressAnalyzer.shared
        let start = analyzer.windowStart(day: day)
        let formatter = WorkoutHistoryRecord.dayFormatter()
        let iso = ISO8601DateFormatter()
        var dates = [String]()
        var sessions = [WorkoutProgressSession]()
        for workout in workouts where workout.completedAt != nil {
            let date = workout.formattedRecordDay(formatter)
            guard date >= start && date <= day else { continue }
            dates.append(date)
            let time = workout.recordedStart.map { iso.string(from: $0) } ?? date
            for (index, exercise) in workout.exercises.enumerated() {
                let variant = exercise.presentation.fitnessImageID.flatMap { variants[$0] }
                let missing = Set(exercise.sets.compactMap { set -> String? in
                    let state = exercise.loadState(for: set)
                    let kg = set.canonicalLoadKg(state: state, recordType: exercise.recordTypeID)
                    return kg == nil ? set.id.uuidString : nil
                })
                sessions += TrainingProgressSource.shared.project(
                    recordId: workout.id.uuidString, date: date, performedAt: time, routineId: workout.routineID?.uuidString,
                    exercise: exercise.summaryExercise(order: index), family: variant?.first, variant: variant?.last,
                    missingLoadIds: missing)
            }
        }
        return analyzer.build(day: day, sessions: sessions, completedDates: dates)
    }

    // A routine can be renamed or reordered after a report is displayed. Resolve by
    // canonical family, variant, load and record type, without guessing from a name.
    static func targetIndex(in routine: WorkoutRoutine, sample: DevelopmentPerformanceSample) -> Int? {
        let session = sample.session
        guard let key = session.performanceKey, session.routineId == routine.id.uuidString else { return nil }
        let matching = routine.exercises.indices.filter { index in
            let row = routine.exercises[index]
            guard let variant = row.fitnessImageID.flatMap({ variants[$0] }) else { return false }
            return TrainingProgressSource.shared.key(family: variant.first, variant: variant.last,
                load: session.loadState, type: row.recordTypeID, group: nil) == key
        }
        return matching.count == 1 ? matching.first : nil
    }

    static func pendingSets(_ proposal: WorkoutSetCountProposal, for routine: WorkoutRoutine,
                            history: [LoggedWorkout], day: String, readiness: DevelopmentCheckInSummary) throws
        -> (target: Int, sets: [LoggedSet]) {
        let current = report(workouts: history, day: day)
        guard let sample = TrainingSetAdvisor.shared.confirmedSample(report: current, checkIn: readiness, proposal: proposal),
              let target = targetIndex(in: routine, sample: sample),
              let workout = history.first(where: { $0.id.uuidString == proposal.sourceRecordId }),
              let exercise = workout.exercises.first(where: { $0.id.uuidString == proposal.sourceExerciseId })
        else { throw DevelopmentStartError() }

        // The progress projection partitions by load state. The whole source
        // occurrence must belong to that partition, including completed warmups.
        let completed = exercise.sets.filter(\.isCompleted)
        guard completed.count == sample.session.sets.count else { throw DevelopmentStartError() }
        let normal = try sample.normalSets.map { row -> LoggedSet in
            guard let set = completed.first(where: { $0.id.uuidString == row.id }),
                  let kg = row.loadKg?.doubleValue, kg.isFinite else { throw DevelopmentStartError() }
            let hasInput = set.inputWeight != nil && set.inputUnitMissing != true
            return LoggedSet(unit: hasInput ? set.unit : .kg, inputWeight: hasInput ? set.inputWeight : kg,
                weightKg: set.weightKg, reps: set.reps, assistedWeightKg: set.assistedWeightKg,
                addedWeightKg: set.addedWeightKg, loadStateID: exercise.loadState(for: set))
        }
        guard let last = normal.last else { throw DevelopmentStartError() }
        let count = Int(proposal.normalSetCount)
        var result = Array(normal.prefix(count))
        if count > result.count { result.append(last.pendingCopy(id: UUID(), parentID: nil)) }
        guard result.count == count else { throw DevelopmentStartError() }
        return (target, result)
    }
}

struct ProgressReportView: View {
    let workouts: [LoggedWorkout]
    let day: String
    let unit: MassUnit

    var body: some View {
        ProgressReportContents(report: ProgressReportSource.report(workouts: workouts, day: day),
                               workouts: workouts, unit: unit)
            .id(day)
    }
}

private struct ProgressReportContents: View {
    let report: TrainingProgress
    let workouts: [LoggedWorkout]
    let unit: MassUnit
    private let analyzer = TrainingProgressAnalyzer.shared
    // Same ios-local owner as development settings. Never use a remote account as the owner of this file.
    private static let preference = "development.followed.ios-local"
    @State private var followed = UserDefaults.standard.stringArray(forKey: ProgressReportContents.preference)
    @State private var choosing = false
    @State private var showingDistribution = false
    @State private var readiness: DevelopmentCheckInSummary?
    @State private var loadFailed = false
    @State private var revision = 0
    @Environment(\.openDevelopmentWorkout) private var openWorkout

    var body: some View {
        let keys = analyzer.followed(exercises: report.exercises, stored: followed)
        let suggestions = TrainingSetAdvisor.shared.suggestions(exercises: report.exercises,
                                                               day: report.windowEnd, checkIn: readiness)
        VStack(alignment: .leading, spacing: 14) {
            if report.exercises.isEmpty {
                Text("운동을 완료하면 세트 구성을 제안해요.").font(.headline)
                Button("루틴에서 준비") { openWorkout(.prepare(nil)) }
                    .frame(minHeight: 44)
            } else if loadFailed {
                Text("준비도 기록을 읽지 못해 운동 제안을 불러오지 못했습니다.")
                Button("다시 불러오기") { revision += 1 }
            } else if readiness == nil {
                ProgressView("운동 제안 확인 중")
            } else if let next = TrainingSetAdvisor.shared.next(suggestions: suggestions, followed: keys),
                      let item = report.exercises.first(where: { $0.key == next.exerciseKey }) {
                WorkoutSuggestionView(suggestion: next, progress: item, detailed: false)
                NavigationLink {
                    ExerciseProgressView(progress: item, workouts: workouts, unit: unit, suggestion: next)
                } label: {
                    Label("제안 이유와 기록 보기", systemImage: "chevron.right").frame(minHeight: 44)
                }
                .accessibilityIdentifier("development-suggestion-detail")
            }
            Divider()
            HStack {
                Text("운동 변화").font(.headline)
                Spacer()
                if !report.exercises.isEmpty {
                    Button { choosing = true } label: {
                        Text("운동 선택").frame(minHeight: 44).contentShape(Rectangle())
                    }
                    .accessibilityIdentifier("development-picker")
                }
            }
            Text(analyzer.weeklySummary(report: report)).font(.subheadline)
            if report.exercises.isEmpty {
                Text("최근 8주에 비교할 수 있는 근력 운동 기록이 없습니다.").foregroundStyle(Color.fitnessMuted)
            } else if keys.isEmpty {
                Button { choosing = true } label: {
                    Text("비교할 운동 고르기").frame(minHeight: 44).contentShape(Rectangle())
                }
            } else {
                Text("최근 기록을 같은 조건끼리 비교해요").font(.subheadline).foregroundStyle(Color.fitnessMuted)
                ForEach(keys, id: \.self) { key in
                    if let progress = report.exercises.first(where: { $0.key == key }) {
                        NavigationLink {
                            ExerciseProgressView(progress: progress, workouts: workouts, unit: unit,
                                suggestion: readiness == nil ? nil : suggestions.first { $0.exerciseKey == key })
                        } label: {
                            HStack {
                                VStack(alignment: .leading, spacing: 6) {
                                    Text(progress.name).font(.headline)
                                    Text(ProgressPresentationKt.progressSubtitle(progress: progress, unit: unit))
                                        .font(.subheadline).foregroundStyle(Color.fitnessMuted)
                                        .fixedSize(horizontal: false, vertical: true)
                                }
                                Spacer()
                                Image(systemName: "chevron.right").foregroundStyle(Color.fitnessMuted)
                            }.contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("development-progress-" + progress.key)
                    }
                }
            }
            Divider()
            DisclosureGroup(isExpanded: $showingDistribution) {
                MuscleDistributionView(report: report, workouts: workouts, unit: unit)
            } label: {
                Text("훈련 분포·기록 참고").frame(minHeight: 44)
            }
            .accessibilityIdentifier("development-context")
        }
        .padding(16)
        .background(Color.fitnessSurface, in: RoundedRectangle(cornerRadius: 18))
        .onReceive(NotificationCenter.default.publisher(for: .trainingReadinessChanged)) { _ in revision += 1 }
        .onReceive(NotificationCenter.default.publisher(for: .NSCalendarDayChanged)) { _ in revision += 1 }
        .task(id: revision) {
            readiness = nil
            loadFailed = false
            do {
                let value = try await IosDevelopmentKt.loadTrainingReadiness(day: report.windowEnd)
                if !Task.isCancelled { readiness = value }
            } catch {
                if !Task.isCancelled { loadFailed = true }
            }
        }
        .sheet(isPresented: $choosing) {
            ProgressExercisePicker(exercises: report.exercises, initial: keys) { pending in
                guard analyzer.canSave(exercises: report.exercises, keys: pending) else { return }
                UserDefaults.standard.set(pending, forKey: Self.preference)
                followed = pending
                choosing = false
            }
        }
    }
}

private struct WorkoutSuggestionView: View {
    let suggestion: DevelopmentSetSuggestion
    let progress: DevelopmentExerciseProgress
    let detailed: Bool
    @EnvironmentObject private var store: WorkoutStore
    @Environment(\.openDevelopmentWorkout) private var openWorkout
    @State private var starting = false
    @State private var failure: String?

    private var routine: WorkoutRoutine? {
        let id = progress.comparison.current.session.routineId
        return store.data?.routines.first { $0.id.uuidString == id }
    }

    var body: some View {
        let sample = progress.comparison.current
        VStack(alignment: .leading, spacing: 10) {
            if !detailed {
                Text("다음 운동").font(.headline)
                Text(suggestion.exerciseName)
            }
            Text(ProgressPresentationKt.developmentSetSummary(suggestion: suggestion))
                .font(.title3.bold())
            Text(suggestion.reason)
            if detailed {
                Text("제안 이유").font(.headline)
                ForEach(suggestion.evidence, id: \.self) { Text($0).font(.subheadline) }
                Text("최근 기록을 바탕으로 한 앱의 조정 제안이에요. 몸 상태에 맞게 바꿔도 괜찮아요.")
                    .font(.subheadline).foregroundStyle(Color.fitnessMuted)
            }
            if store.data?.inProgress != nil {
                Button("진행 중인 운동 이어하기") { openWorkout(.active) }
                    .frame(minHeight: 44)
            } else if let proposal = suggestion.proposal, let routine,
                      proposal.referenceDate == WorkoutHistoryRecord.dayFormatter().string(from: Date()),
                      ProgressReportSource.targetIndex(in: routine, sample: sample) != nil {
                Text("\(routine.name) · 이 종목의 일반 본세트만 이번 운동에 준비해요. 이전 중량과 반복수는 운동 중 바꿀 수 있어요.")
                    .font(.subheadline).foregroundStyle(Color.fitnessMuted)
                Button {
                    start(proposal, routine: routine)
                } label: {
                    Text(starting ? "운동 준비 중…" : "이 구성으로 루틴 시작")
                        .frame(maxWidth: .infinity, minHeight: 44)
                }
                .buttonStyle(.borderedProminent)
                .disabled(starting || store.isWorking)
                .accessibilityIdentifier("development-start")
            } else {
                Text("세트 자동 적용 없이 루틴에서 준비해 주세요.")
                    .font(.subheadline).foregroundStyle(Color.fitnessMuted)
                Button("루틴에서 준비") { openWorkout(.prepare(routine?.id)) }
                    .frame(minHeight: 44)
                    .accessibilityIdentifier("development-prepare")
            }
            if let failure { Text(failure).foregroundStyle(.red).font(.subheadline) }
        }
    }

    private func start(_ proposal: WorkoutSetCountProposal, routine: WorkoutRoutine) {
        guard !starting else { return }
        starting = true
        failure = nil
        Task { @MainActor in
            defer { starting = false }
            do {
                try await store.startWorkout(routineID: routine.id, proposal: proposal)
                openWorkout(.active)
            } catch {
                failure = error.localizedDescription
            }
        }
    }
}

private struct ProgressExercisePicker: View {
    @Environment(\.dismiss) private var dismiss
    let exercises: [DevelopmentExerciseProgress]
    @State private var pending: [String]
    let save: ([String]) -> Void

    init(exercises: [DevelopmentExerciseProgress], initial: [String], save: @escaping ([String]) -> Void) {
        self.exercises = exercises
        self.save = save
        _pending = State(initialValue: initial)
    }

    var body: some View {
        let analyzer = TrainingProgressAnalyzer.shared
        NavigationStack {
            List {
                Section {
                    Text(ProgressPresentationKt.progressSelectionLabel(count: Int32(pending.count)))
                    Text("선택한 운동의 중량과 반복수 변화를 발전 탭에 모아 보여줘요.")
                        .font(.subheadline).foregroundStyle(Color.fitnessMuted)
                }
                ForEach(exercises, id: \.key) { item in
                    let checked = pending.contains(item.key)
                    Button {
                        pending = analyzer.toggle(pending: pending, key: item.key)
                    } label: {
                        HStack {
                            Image(systemName: checked ? "checkmark.circle.fill" : "circle")
                            VStack(alignment: .leading) {
                                Text(item.name)
                                Text(ProgressPresentationKt.sessionContext(session: item.comparison.current.session))
                                    .font(.subheadline).foregroundStyle(Color.fitnessMuted)
                            }
                        }
                    }
                    .accessibilityIdentifier("development-choice-" + item.key)
                    .accessibilityValue(checked ? "선택됨" : "선택 안 됨")
                    .disabled(!analyzer.selectable(pending: pending, key: item.key))
                }
            }
            .navigationTitle("변화를 볼 운동 선택")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("취소") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("선택 저장") { save(pending) } }
            }
        }
    }
}

private struct ProgressEvidenceLink: View {
    let label: String
    let session: WorkoutProgressSession
    let workouts: [LoggedWorkout]

    var body: some View {
        if let id = UUID(uuidString: session.recordId),
           let workout = workouts.first(where: { $0.id == id }),
           let occurrenceID = UUID(uuidString: session.exerciseOccurrenceId),
           workout.exercises.contains(where: { $0.id == occurrenceID }) {
            NavigationLink {
                WorkoutHistoryDetail(workout: workout, exerciseID: occurrenceID)
            } label: {
                Text(label).frame(minHeight: 44)
            }
            .accessibilityIdentifier("development-record-" + session.exerciseOccurrenceId)
        }
    }
}

private struct ExerciseProgressView: View {
    let progress: DevelopmentExerciseProgress
    let workouts: [LoggedWorkout]
    let unit: MassUnit
    let suggestion: DevelopmentSetSuggestion?
    @State private var historyOpen = false

    var body: some View {
        let comparison = progress.comparison
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text(ProgressPresentationKt.sessionContext(session: comparison.current.session))
                if let suggestion {
                    WorkoutSuggestionView(suggestion: suggestion, progress: progress, detailed: true)
                    Divider()
                }
                Text(ProgressPresentationKt.comparisonHeadline(comparison: comparison, unit: unit)).font(.headline)
                if comparison.state == .comparable {
                    Text(ProgressPresentationKt.comparisonBasis(comparison: comparison, unit: unit))
                }
                if let reason = comparison.reason { Text(reason) }
                if let previous = comparison.previous { evidence("이전", previous) }
                evidence("최근", comparison.current)
                Text(ProgressPresentationKt.progressCoverage(current: comparison.current)).font(.subheadline)
                Text("여유 반복수는 세트를 마쳤을 때 더 할 수 있었다고 느낀 횟수예요.").font(.subheadline)
                if let trend = ProgressPresentationKt.progressTrend(progress: progress, unit: unit) {
                    Text("같은 조건의 기록 · \(trend.unit)").font(.headline)
                    Chart(Array(trend.points.enumerated()), id: \.offset) { index, point in
                        LineMark(x: .value("순서", index), y: .value(trend.unit, point.value))
                        PointMark(x: .value("순서", index), y: .value(trend.unit, point.value))
                            .accessibilityLabel(point.date)
                    }
                    .chartXAxis(.hidden).frame(height: 160)
                    if let first = trend.points.first, let last = trend.points.last {
                        HStack { Text(first.date); Spacer(); Text(last.date) }.font(.caption)
                    }
                    Text("조건이 같은 기록만 모아 표시해요. 기록 사이의 날짜 간격은 다를 수 있습니다.").font(.subheadline)
                }
                Text("같은 운동 변형·부하 방식·그룹끼리 비교해요. 수치 변화는 근육 성장이나 회복 정도를 뜻하지 않습니다.")
                    .font(.subheadline).foregroundStyle(Color.fitnessMuted)
                DisclosureGroup("최근 기록 \(progress.history.count)회 보기", isExpanded: $historyOpen) {
                    VStack(alignment: .leading, spacing: 12) {
                        Text("최근 8주 중 최대 8회 · 일반 본세트 기준").font(.subheadline)
                        ForEach(progress.history.reversed(), id: \.session.recordId) { sample in
                            evidence("기록", sample)
                        }
                    }.frame(maxWidth: .infinity, alignment: .leading)
                }
            }
            .padding(18)
        }
        .background(Color.fitnessBackground)
        .navigationTitle(progress.name)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
    }

    private func evidence(_ label: String, _ sample: DevelopmentPerformanceSample) -> some View {
        let date = ProgressPresentationKt.shortDateLabel(date: sample.session.date)
        return VStack(alignment: .leading, spacing: 4) {
            ProgressEvidenceLink(label: "\(label) · \(date) · 기록 열기", session: sample.session, workouts: workouts)
            Text(ProgressPresentationKt.sampleSummary(sample: sample, unit: unit))
        }
    }
}

private struct MuscleDistributionView: View {
    let report: TrainingProgress
    let workouts: [LoggedWorkout]
    let unit: MassUnit

    var body: some View {
        let maximum = report.bodyParts.reduce(Int32(1)) { max($0, max($1.currentSets, $1.previousSets)) }
        VStack(alignment: .leading, spacing: 14) {
            Text("부위별 세트").font(.headline)
            Text("이번 주와 지난주 같은 요일까지").font(.subheadline)
            if report.bodyParts.allSatisfy({ $0.currentSets == 0 && $0.previousSets == 0 }) {
                Text("비교할 본세트 기록이 아직 없어요.")
            } else {
                ForEach(report.bodyParts, id: \.bodyPart) { part in
                    VStack(alignment: .leading, spacing: 5) {
                        LabeledContent(TrainingProgressAnalyzer.shared.partName(part: part.bodyPart),
                            value: "이번 \(part.currentSets) · 지난 \(part.previousSets)세트")
                        ProgressView(value: Double(part.currentSets), total: Double(maximum)) { Text("이번 주") }
                        ProgressView(value: Double(part.previousSets), total: Double(maximum)) { Text("지난주") }
                            .tint(Color.fitnessMuted)
                        Text("이번 주 \(part.currentDays)일 수행").foregroundStyle(Color.fitnessMuted)
                    }.font(.subheadline)
                }
            }
            Text("운동의 대표 부위로 분류해요. 워밍업은 빼고, 드롭 묶음은 1세트로 세어요. 세트 수는 근육 자극량이나 회복률을 뜻하지 않아요.")
                .font(.subheadline).foregroundStyle(Color.fitnessMuted)
            if let evidence = report.unlinkedEvidence {
                Text("종목 식별이 불명확한 운동 \(report.unlinkedExerciseCount)건은 비교에서 제외했어요.")
                ProgressEvidenceLink(label: "비교에 연결할 기록 확인 · \(evidence.exerciseName)",
                                     session: evidence, workouts: workouts)
            }
            Divider()
            TrainingEvidenceButton(day: report.windowEnd, workouts: workouts, unit: unit)
        }
        .padding(.top, 12)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

// The statistics screen also contains remote summary rows. Use only the local
// workout stores that belong to the same owner as body and development settings.
private struct TrainingEvidenceButton: View {
    @EnvironmentObject private var cardio: CardioTracker
    let day: String
    let workouts: [LoggedWorkout]
    let unit: MassUnit
    @State private var reviewing = false

    private var completedDates: [String] {
        let formatter = WorkoutHistoryRecord.dayFormatter()
        let strength = workouts.filter { $0.completedAt != nil }.map { $0.formattedRecordDay(formatter) }
        let cardioDates = cardio.records.history.filter { !$0.isActive }.map {
            $0.sourceDate ?? formatter.string(from: $0.startedAt)
        }
        return strength + cardioDates
    }

    var body: some View {
        Button {
            reviewing = true
        } label: {
            Label("연구 근거로 추가 점검", systemImage: "doc.text.magnifyingglass")
                .frame(minHeight: 44)
        }
        .accessibilityIdentifier("development-evidence")
        .sheet(isPresented: $reviewing) {
            TrainingEvidenceSheet(day: day, workoutDates: completedDates, unit: unit)
        }
    }
}

private struct TrainingEvidenceSheet: View {
    @Environment(\.dismiss) private var dismiss
    let day: String
    let workoutDates: [String]
    let unit: MassUnit
    @State private var result: TrainingEvidenceReport?
    @State private var failed = false
    @State private var revision = 0

    var body: some View {
        NavigationStack {
            Group {
                if let result {
                    evidenceReport(result)
                } else if failed {
                    VStack(spacing: 12) {
                        Text("기록을 읽지 못해 점검을 완료하지 못했습니다.")
                        Button("다시 불러오기") { revision += 1 }
                    }
                } else {
                    ProgressView("기록을 확인하고 있어요")
                }
            }
            .navigationTitle("연구 근거로 추가 점검")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    if result != nil {
                        Button("다시 불러오기") {
                            result = nil
                            revision += 1
                        }.accessibilityIdentifier("development-refresh-evidence")
                    }
                }
                ToolbarItem(placement: .confirmationAction) { Button("닫기") { dismiss() } }
            }
            .task(id: revision) {
                failed = false
                do {
                    let response = try await IosDevelopmentKt.loadTrainingEvidence(
                        day: day, workoutDates: workoutDates, unit: unit)
                    if !Task.isCancelled { result = response }
                } catch {
                    if !Task.isCancelled { failed = true }
                }
            }
        }
    }

    private func evidenceReport(_ report: TrainingEvidenceReport) -> some View {
        List {
            Section("기록 현황") {
                Text("\(report.recentStart) – \(report.day) · 최근 관찰 \(report.recentDataDays)일")
                LabeledContent("운동 기록", value: "\(report.workoutDays)일")
                LabeledContent("최근 체중", value: report.latestWeight ?? "미기록")
                LabeledContent("체중 기록", value: "\(report.weightDays)일")
                LabeledContent("컨디션 기록", value: "\(report.conditionDays)일")
                Text("이 기기의 운동·체중·컨디션 기록을 사용합니다. 수면과 에너지 점수는 미기록으로 둡니다.")
                    .font(.subheadline).foregroundStyle(Color.fitnessMuted)
                    .accessibilityIdentifier("development-evidence-loaded-\(revision)")
            }
            Section("판단에 사용한 기록") {
                LabeledContent("최근 7일 준비도 2 이하", value: "\(report.lowReadinessDays)일")
                weightWindow("최근 7일", report.currentWindow)
                weightWindow("이전 7일", report.previousWindow)
                Text("체중 변화율은 두 기간 모두 4일 이상 체중을 기록했을 때만 비교합니다.")
                    .font(.subheadline).foregroundStyle(Color.fitnessMuted)
            }
            if report.cards.isEmpty {
                Text("현재 입력에서 표시할 검토 후보가 없습니다.")
            }
            ForEach(report.cards, id: \.adviceId) { card in
                Section {
                    Text(card.titleKo).font(.headline)
                    Text(card.statusLine).font(.subheadline).foregroundStyle(Color.fitnessMuted)
                    evidenceText("관찰된 기록", card.observationKo)
                    evidenceText("근거 참조", card.evidenceRefs.isEmpty
                        ? "연결된 source ref가 없습니다." : card.evidenceRefs.joined(separator: ", "))
                    evidenceText("제한사항", card.limitationKo)
                    LabeledContent("질적 신뢰도", value: card.confidenceLabel)
                    evidenceText("검토 후보 · 다음 행동", card.recommendationKo)
                }
            }
        }
        .textSelection(.enabled)
    }

    private func evidenceText(_ label: String, _ text: String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(label).font(.subheadline.bold())
            Text(text)
        }
    }

    private func weightWindow(_ title: String, _ window: BodyWeightWindow) -> some View {
        let value = window.averageKg.map {
            WorkoutDisplayNumbers.shared.withUnit(kilograms: $0.doubleValue, unit: unit)
        } ?? "미기록"
        return LabeledContent(title, value: "\(value) · \(window.recordedDays)일")
    }
}
