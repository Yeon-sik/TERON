import Charts
import SwiftUI
import YeonsikShared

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

    var body: some View {
        let keys = analyzer.followed(exercises: report.exercises, stored: followed)
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                Text("운동 변화").font(.headline)
                Spacer()
                if !report.exercises.isEmpty {
                    Button("운동 선택") { choosing = true }
                        .accessibilityIdentifier("development-picker")
                }
            }
            Text(analyzer.weeklySummary(report: report)).font(.subheadline)
            if report.exercises.isEmpty {
                Text("최근 8주에 비교할 수 있는 근력 운동 기록이 없습니다.").foregroundStyle(Color.fitnessMuted)
            } else if keys.isEmpty {
                Button("비교할 운동 고르기") { choosing = true }
            } else {
                Text("최근 기록을 같은 조건끼리 비교해요").font(.subheadline).foregroundStyle(Color.fitnessMuted)
                ForEach(keys, id: \.self) { key in
                    if let progress = report.exercises.first(where: { $0.key == key }) {
                        NavigationLink {
                            ExerciseProgressView(progress: progress, workouts: workouts, unit: unit)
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
                    }
                }
            }
            Divider()
            DisclosureGroup("훈련 분포·기록 참고", isExpanded: $showingDistribution) {
                MuscleDistributionView(report: report, workouts: workouts)
            }
            .accessibilityIdentifier("development-context")
        }
        .padding(16)
        .background(Color.fitnessSurface, in: RoundedRectangle(cornerRadius: 18))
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
        }
    }
}

private struct ExerciseProgressView: View {
    let progress: DevelopmentExerciseProgress
    let workouts: [LoggedWorkout]
    let unit: MassUnit
    @State private var historyOpen = false

    var body: some View {
        let comparison = progress.comparison
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                Text(ProgressPresentationKt.sessionContext(session: comparison.current.session))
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
        }
        .padding(.top, 12)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}
