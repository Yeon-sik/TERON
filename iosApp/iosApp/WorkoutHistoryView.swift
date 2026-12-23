import SwiftUI
import YeonsikShared

struct RecordMonth {
    struct Day: Identifiable {
        let id: String
        let date: Date
        let number: Int
        let inMonth: Bool
    }

    let selected: Date
    let selectedKey: String
    let title: String
    let dayTitle: String
    let days: [Day]
    var startKey: String { days[0].id }
    var endKey: String { days[days.count - 1].id }
    private let calendar: Calendar

    init(selected: Date, formatter: DateFormatter) {
        var gregorian = Calendar(identifier: .gregorian)
        gregorian.timeZone = formatter.timeZone
        calendar = gregorian
        self.selected = selected
        selectedKey = formatter.string(from: selected)
        let first = gregorian.dateInterval(of: .month, for: selected)!.start
        let keys = RecordPresentation.shared.calendarDays(firstOfMonth: formatter.string(from: first))
        days = keys.map { key in
            let date = formatter.date(from: key)!
            return Day(id: key, date: date, number: gregorian.component(.day, from: date),
                       inMonth: gregorian.isDate(date, equalTo: first, toGranularity: .month))
        }
        let month = gregorian.component(.month, from: selected)
        let weekday = ["일", "월", "화", "수", "목", "금", "토"][gregorian.component(.weekday, from: selected) - 1]
        title = "\(gregorian.component(.year, from: selected))년 \(month)월"
        dayTitle = "\(month)월 \(gregorian.component(.day, from: selected))일 \(weekday)요일"
    }

    func shifted(_ months: Int) -> Date {
        calendar.date(byAdding: .month, value: months, to: selected) ?? selected
    }
}

private struct RecordCalendar: View {
    let month: RecordMonth
    let workoutDays: Set<String>
    let muscleLabels: [String: [String]]
    let mealDays: Set<String>
    let mealCount: Int
    let weightDays: Set<String>?
    let selectedCount: Int
    let select: (Date) -> Void
    let openDay: () -> Void
    let openDaily: () -> Void

    private let workoutColor = Color(red: 239/255, green: 68/255, blue: 68/255)
    private let mealColor = Color(red: 245/255, green: 158/255, blue: 11/255)
    private let weightColor = Color(red: 16/255, green: 185/255, blue: 129/255)

    private var summary: String {
        let hasWeight = weightDays?.contains(month.selectedKey) == true
        if selectedCount == 0 && mealCount == 0 && !hasWeight && weightDays != nil { return "저장된 기록이 없습니다" }
        return "운동 \(selectedCount)건 · 식단 \(mealCount)건 · 체중 " + (hasWeight ? "기록" : weightDays == nil ? "확인 중" : "없음")
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                monthButton("이전 달", icon: "chevron.left", offset: -1)
                Text(month.title).font(.headline).frame(maxWidth: .infinity).accessibilityAddTraits(.isHeader)
                monthButton("다음 달", icon: "chevron.right", offset: 1)
            }
            HStack {
                Spacer()
                Button("오늘로 이동") { select(Date()) }
                    .disabled(Calendar.current.isDateInToday(month.selected))
                    .frame(minHeight: 44)
                    .accessibilityIdentifier("records-today")
            }
            HStack(spacing: 8) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(month.dayTitle).font(.headline)
                    Text(summary).font(.subheadline).foregroundStyle(Color.fitnessMuted)
                        .accessibilityIdentifier("records-day-counts")
                }
                Spacer()
                Button("기록 보기", action: openDay)
                    .font(.subheadline.bold())
                    .padding(.horizontal, 14).frame(minHeight: 44)
                    .background(Color.primary.opacity(0.06), in: RoundedRectangle(cornerRadius: 12))
                    .accessibilityIdentifier("records-open-day")
            }
            .padding(.horizontal, 16).padding(.vertical, 10)
            .background(Color.fitnessSurface, in: RoundedRectangle(cornerRadius: 18))
            Button(action: openDaily) {
                Text("하루 운동 기록").font(.subheadline.bold())
                    .frame(maxWidth: .infinity, minHeight: 48)
                    .background(Color.fitnessSurface, in: RoundedRectangle(cornerRadius: 12))
                    .contentShape(Rectangle())
            }
            HStack(spacing: 6) {
                marker(workoutColor)
                Text("운동")
                marker(mealColor)
                Text("식단")
                marker(weightColor)
                Text("체중")
            }
            .font(.subheadline)
            // Measure every week together. A lazy grid inside the self-sizing List row
            // repeatedly invalidates UICollectionView's visible-cell layout on iOS 26.
            VStack(spacing: 4) {
                HStack(spacing: 2) {
                    ForEach(["월", "화", "수", "목", "금", "토", "일"], id: \.self) { label in
                        Text(label).foregroundStyle(Color.fitnessMuted).font(.footnote.weight(.medium))
                            .frame(maxWidth: .infinity, minHeight: 32)
                    }
                }
                ForEach(0..<(month.days.count / 7), id: \.self) { week in
                    HStack(spacing: 2) {
                        ForEach(month.days[(week * 7)..<(week * 7 + 7)]) { day in
                            dayButton(day)
                        }
                    }
                }
            }
        }
        .buttonStyle(.plain)
        .padding(.bottom, 12)
        .accessibilityElement(children: .contain)
    }

    private func marker(_ color: Color) -> some View {
        Circle().fill(color).frame(width: 6, height: 6).accessibilityHidden(true)
    }

    private func monthButton(_ title: String, icon: String, offset: Int) -> some View {
        Button { select(month.shifted(offset)) } label: {
            Image(systemName: icon).foregroundStyle(Color.fitnessAction)
                .frame(width: 44, height: 44).contentShape(Rectangle())
        }
        .accessibilityLabel(title)
    }

    private func dayButton(_ day: RecordMonth.Day) -> some View {
        let selected = day.id == month.selectedKey
        let today = Calendar.current.isDateInToday(day.date)
        let workout = workoutDays.contains(day.id)
        let meal = mealDays.contains(day.id)
        let weight = weightDays?.contains(day.id) == true
        let muscles = muscleLabels[day.id]?.joined(separator: "·") ?? ""
        let detail = [today ? "오늘" : nil, workout ? "운동" : nil, meal ? "식단" : nil, weight ? "체중" : nil,
                      muscles.isEmpty ? nil : muscles]
            .compactMap { $0 }.joined(separator: ", ")
        return Button { select(day.date) } label: {
            VStack(spacing: 3) {
                Text(String(day.number))
                    .font(.subheadline)
                    .foregroundStyle(selected ? Color.fitnessOnAction : day.inMonth ? Color.primary : Color.fitnessMuted)
                    .frame(minWidth: 32, minHeight: 32)
                    .background(selected ? Color.fitnessAction : Color.clear, in: Circle())
                    .overlay(Circle().stroke(today ? Color.fitnessAction : Color.clear))
                HStack(spacing: 3) {
                    if workout { marker(workoutColor) }
                    if meal { marker(mealColor) }
                    if weight { marker(weightColor) }
                }.frame(height: 6)
                if !muscleLabels.isEmpty {
                    Text(muscles).font(.caption2).foregroundStyle(Color.fitnessMuted)
                        .lineLimit(1).minimumScaleFactor(0.8).frame(minHeight: 14)
                }
            }
            .frame(maxWidth: .infinity, minHeight: 44).contentShape(Rectangle())
        }
        .accessibilityIdentifier("records-day-" + day.id)
        .accessibilityLabel(day.id)
        .accessibilityValue(detail)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}

private struct WeightRows: View {
    let rows: [BodyWeightRow]
    let edit: (BodyWeightRow) -> Void

    var body: some View {
        ForEach(rows, id: \.id) { row in
            Button { edit(row) } label: {
                HStack {
                    Text(row.weightLabel).font(.headline).monospacedDigit().foregroundStyle(.primary)
                    Spacer()
                    Text(row.editLabel).font(.subheadline).foregroundStyle(Color.accentColor)
                }
                .frame(minHeight: 44)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("records-weight-entry-" + row.id)
            .accessibilityLabel("체중 기록 수정")
            .accessibilityValue(row.weightLabel)
        }
    }
}

struct WorkoutHistoryView: View {
    @EnvironmentObject private var memo: MemoStore
    @State private var section = RecordSection.history
    @State private var weightSnapshot: LocalWeightSnapshot?
    @ObservedObject var cardio: CardioTracker
    let openCardio: () -> Void
    let openActive: () -> Void
    private enum BodyEntry: Identifiable {
        case history, selected(String), edit(BodyWeightRow)

        var id: String {
            switch self {
            case .history: return "history"
            case .selected(let day): return "day-" + day
            case .edit(let row): return "weight-" + row.id
            }
        }
    }
    @EnvironmentObject private var store: WorkoutStore
    @State private var showDailyWorkout = false
    @State private var showSyncAccount = false
    @State private var choosingRecordKind = false
    @State private var pastStrength = false
    @State private var filterDate = false
    @State private var date: Date

    init(initialDate: Date, cardio: CardioTracker, openCardio: @escaping () -> Void, openActive: @escaping () -> Void) {
        _date = State(initialValue: initialDate)
        self.cardio = cardio
        self.openCardio = openCardio
        self.openActive = openActive
    }

    @State private var showDay = false
    @State private var pendingDayWeight: BodyEntry?
    @State private var pendingWorkout: WorkoutHistoryRecord?
    @State private var openedWorkout: WorkoutHistoryRecord?
    @State private var weightReadFailed = false
    @State private var weightRevision = 0
    @State private var deleting: WorkoutHistoryRecord?
    @State private var pendingDayDeletion: WorkoutHistoryRecord?
    @State private var error: String?
    @State private var bodyEntry: BodyEntry?

    var body: some View {
        let formatter = WorkoutHistoryRecord.dayFormatter()
        let month = RecordMonth(selected: date, formatter: formatter)
        let grouped = WorkoutHistoryRecord.grouped(strength: store.data?.history ?? [],
            cardio: cardio.records.history, formatter: formatter)
        let selected = grouped[month.selectedKey] ?? []
        let otherDays = filterDate ? [] : grouped.keys.filter { $0 != month.selectedKey }.sorted(by: >)
        let muscleLabels = grouped.filter { $0.key >= month.startKey && $0.key <= month.endKey }
            .mapValues { rows in rows.flatMap(\.muscleNames).reduce(into: [String]()) { result, value in
                if !result.contains(value) { result.append(value) }
            } }.filter { !$0.value.isEmpty }
        let localWeights = weightSnapshot?.records ?? []
        let weightDays = weightSnapshot.map { Set($0.records.map(\.day)) }
        let weightRows = weightSnapshot?.rows(date: month.selectedKey, unit: IosDisplaySettings.shared.unit) ?? []
        let local = (store.data.map { MemoRecord.workouts($0, cardio: cardio.records.history, includeImports: true) } ?? []) + localWeights
        let remote = MemoProtocol.shared.additionalRecords(local: local, remote: memo.records)
        let remoteDay = remote.filter { $0.day == month.selectedKey }
        let allWeights = (weightDays ?? []).union(remote.filter { $0.kind == "weight" }.map(\.day))
        // Keep the section selector outside the scrolling viewport. A translucent
        // safe-area inset allowed a scrolled calendar button to sit under Statistics.
        VStack(spacing: 0) {
            RecordSectionBar(selection: $section)
            if choosingRecordKind && section == .history { addActions(day: month.selectedKey) }
            if section != .history {
                RecordInsightsView(section: section, records: local + remote, date: $date,
                                   workouts: store.data?.history ?? []) { weightRevision += 1 }
                    .clipped()
            } else {
                List {
                    RecordCalendar(month: month, workoutDays: Set(grouped.keys).union(remote.filter(\.isWorkout).map(\.day)),
                        muscleLabels: muscleLabels,
                        mealDays: Set(remote.filter { $0.kind == "meal" }.map(\.day)),
                        mealCount: remoteDay.filter { $0.kind == "meal" }.count,
                        weightDays: weightDays == nil && allWeights.isEmpty ? nil : allWeights,
                        selectedCount: selected.count + remoteDay.filter(\.isWorkout).count, select: { date = $0 }, openDay: { showDay = true },
                        openDaily: { showDailyWorkout = true })
                        .fixedSize(horizontal: false, vertical: true)
                        .listRowInsets(EdgeInsets())
                        .listRowBackground(Color.clear)
                        .listRowSeparator(.hidden)
                    if weightReadFailed {
                        Button("체중 기록을 읽지 못했습니다. 다시 불러오기") { weightRevision += 1 }
                    }
                    if !selected.isEmpty {
                        Section(month.selectedKey + " 상세") { workoutRows(selected) }
                    } else if weightSnapshot != nil && weightRows.isEmpty && remoteDay.isEmpty {
                        Section(month.selectedKey + " 상세") { noRecords }
                    }
                    if !weightRows.isEmpty {
                        Section("체중 기록") {
                            WeightRows(rows: weightRows) { bodyEntry = .edit($0) }
                        }
                    }
                    if !remoteDay.isEmpty {
                        Section("선택일 · Memo") { MemoDayRows(records: remoteDay) }
                    }
                    Toggle("날짜로 찾기", isOn: $filterDate)
                    if filterDate {
                        DatePicker("운동 날짜", selection: $date, displayedComponents: .date)
                    }
                    if !otherDays.isEmpty {
                        Section("다른 날짜의 운동 기록") {
                            workoutRows(otherDays.flatMap { grouped[$0] ?? [] })
                        }
                    }
                }
                .scrollContentBackground(.hidden)
                .clipped()
            }
        }
        .background(Color.fitnessBackground)
        .navigationTitle(section.rawValue)
        .navigationBarTitleDisplayMode(.inline)
        .task(id: weightRevision) {
            weightReadFailed = false
            do {
                let snapshot = try await BodyMetricsHostKt.localWeightSnapshot()
                if !Task.isCancelled { weightSnapshot = snapshot }
            } catch {
                if !Task.isCancelled {
                    weightSnapshot = nil
                    weightReadFailed = true
                }
            }
        }
        .toolbar {
            ToolbarItem(placement: .navigationBarLeading) {
                Button("동기화 계정") { showSyncAccount = true }
            }
            ToolbarItemGroup(placement: .navigationBarTrailing) {
                Button("체중 기록") { bodyEntry = .history }
                Button { choosingRecordKind.toggle() } label: {
                    Label("기록 추가", systemImage: choosingRecordKind ? "xmark" : "plus")
                }
                .accessibilityIdentifier("records-add")
                .accessibilityValue(choosingRecordKind ? "펼쳐짐" : "접힘")
            }
        }
        .sheet(isPresented: $showDailyWorkout) {
            DailyWorkoutView(history: store.data?.history ?? [], cardio: cardio.records.history,
                initialDate: month.selectedKey)
        }
        .sheet(isPresented: $showDay, onDismiss: {
            deleting = pendingDayDeletion
            pendingDayDeletion = nil
            if let pendingWorkout {
                openedWorkout = pendingWorkout
                self.pendingWorkout = nil
            }
            if let pendingDayWeight {
                bodyEntry = pendingDayWeight
                self.pendingDayWeight = nil
            }
        }) {
            dayDetails(month.selectedKey, records: selected, remote: remoteDay, weights: weightRows)
        }
        .navigationDestination(isPresented: Binding(
            get: { openedWorkout != nil }, set: { if !$0 { openedWorkout = nil } }
        )) {
            if let openedWorkout {
                switch openedWorkout {
                case .strength(let workout): WorkoutHistoryDetail(workout: workout)
                case .cardio(let record): CardioSummaryView(record: record, tracker: cardio)
                }
            }
        }
        .sheet(isPresented: $showSyncAccount) { WorkoutCloudAccountView() }
        .sheet(isPresented: $pastStrength) {
            PastStrengthEntry { pastStrength = false; openActive() }
        }
        .alert("운동 기록 삭제", isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }),
               presenting: deleting) { workout in
            Button("취소", role: .cancel) {}
            Button("삭제", role: .destructive) {
                Task {
                    do {
                        switch workout {
                        case .strength(let row): try await store.deleteCompletedWorkout(row.id)
                        case .cardio(let row): try await store.removeCardio(id: row.id, active: false)
                        }
                    } catch { self.error = error.localizedDescription }
                }
            }
        } message: { entry in
            switch entry {
            case .strength: Text("\(entry.title) 운동과 세트 기록을 삭제할까요?")
            case .cardio: Text("\(entry.title) 운동과 저장된 GPS 경로를 삭제할까요?")
            }
        }
        .workoutError($error)
        .sheet(item: $bodyEntry, onDismiss: { weightRevision += 1 }) { entry in
            switch entry {
            case .history:
                BodyView { bodyEntry = nil }
            case .selected(let day):
                BodyView(initialDate: day) { bodyEntry = nil }
            case .edit(let row):
                BodyView(initialDate: row.date, recordID: row.id) { bodyEntry = nil }
            }
        }
    }

    private func addActions(day: String) -> some View {
        VStack(spacing: 0) {
            Button("지난 근력 운동 등록") {
                choosingRecordKind = false
                if cardio.records.active != nil { openCardio() }
                else if store.data?.inProgress != nil { openActive() }
                else { pastStrength = true }
            }.frame(minHeight: 44)
            NavigationLink("지난 유산소 등록") {
                CardioWorkoutView(tracker: cardio, past: true)
            }
            .frame(minHeight: 44)
            .accessibilityIdentifier("records-add-cardio")
            Button("체중") {
                choosingRecordKind = false
                bodyEntry = .selected(day)
            }
            .frame(minHeight: 44)
            .accessibilityIdentifier("records-add-weight")
            Button("식단") {}.frame(minHeight: 44).disabled(true)
                .accessibilityHint("기록에서 불러온 식단을 확인할 수 있습니다.")
        }
        .frame(maxWidth: .infinity)
        .background(Color.fitnessSurface, in: RoundedRectangle(cornerRadius: 16))
        .padding(.horizontal, 20)
        .background(Color.fitnessBackground)
    }

    private var noRecords: some View {
        Text("선택한 날짜에 저장된 기록이 없습니다.").foregroundStyle(Color.fitnessMuted)
            .accessibilityIdentifier("records-empty-day")
    }

    private func dayDetails(_ key: String, records: [WorkoutHistoryRecord], remote: [MemoRecord],
                            weights: [BodyWeightRow]) -> some View {
        NavigationStack {
            List {
                if !records.isEmpty {
                    Section(key) { workoutRows(records, inSheet: true) }
                } else if weightSnapshot != nil && weights.isEmpty && remote.isEmpty {
                    Section(key) { noRecords }
                }
                Section("체중 기록") {
                    if weightReadFailed {
                        Button("체중 기록을 읽지 못했습니다. 다시 불러오기") { weightRevision += 1 }
                    } else if weightSnapshot == nil {
                        ProgressView("체중 기록 불러오는 중")
                    } else if weights.isEmpty {
                        Button("체중 기록 입력") {
                            pendingDayWeight = .selected(key)
                            showDay = false
                        }
                    } else {
                        WeightRows(rows: weights) { row in
                            pendingDayWeight = .edit(row)
                            showDay = false
                        }
                    }
                }
                if !remote.isEmpty {
                    Section("Memo") { MemoDayRows(records: remote) }
                }
            }
            .scrollContentBackground(.hidden)
            .background(Color.fitnessBackground)
            .navigationTitle("선택일 기록")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("닫기") { showDay = false }
                }
            }
        }
        .presentationDetents([.medium, .large])
    }

    @ViewBuilder private func workoutRows(_ entries: [WorkoutHistoryRecord], inSheet: Bool = false) -> some View {
        ForEach(entries) { entry in
            Button {
                if inSheet {
                    pendingWorkout = entry
                    showDay = false
                } else {
                    openedWorkout = entry
                }
            } label: {
                HStack {
                    rowLabel(entry.title, entry.detail(unit: IosDisplaySettings.shared.unit))
                    Spacer()
                    Image(systemName: "chevron.right").font(.caption.bold()).foregroundStyle(.tertiary)
                }.contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier(entry.historyIdentifier)
            .swipeActions {
                Button("운동 기록 삭제", role: .destructive) {
                    if inSheet {
                        pendingDayDeletion = entry
                        showDay = false
                    } else {
                        deleting = entry
                    }
                }
            }
        }
    }

    private func rowLabel(_ title: String, _ detail: String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title)
            Text(detail).font(.subheadline).foregroundStyle(Color.fitnessMuted)
        }
    }

}

private extension WorkoutHistoryRecord {
    var historyIdentifier: String {
        switch self {
        case .strength(let workout): return "history-" + workout.title
        case .cardio(let record): return "cardio-history-" + record.id.uuidString
        }
    }

    var muscleNames: [String] {
        guard case .strength(let workout) = self else { return [] }
        let completed = workout.exercises.compactMap { exercise -> SummaryMuscle? in
            guard exercise.sets.contains(where: \.isCompleted) else { return nil }
            let linked = exercise.linkedCatalogID.flatMap { OrdinaryExerciseCatalog.byID[$0] }
            let metadata = exercise.catalog ?? linked
            return SummaryMuscle(uiPart: exercise.manualBodyPartID ?? metadata?.bodyPart,
                                 primarySubPart: metadata?.primaryPart)
        }
        return SummaryMusclesKt.summaryMuscleLabels(completed: completed)
    }

    func detail(unit: MassUnit) -> String {
        let summary: String
        switch self {
        case .strength(let workout):
            summary = RecordPresentation.shared.workoutLine(type: "strength",
                seconds: workout.recordedDurationSeconds ?? 0, sets: Int32(clamping: workout.setCount),
                volumeKg: workout.volumeKg, unit: unit)
        case .cardio(let record):
            summary = RecordPresentation.shared.workoutLine(type: "cardio",
                seconds: Int32(clamping: (record.durationMillis ?? 0) / 1000), sets: 0, volumeKg: 0, unit: unit)
        }
        let parts = muscleNames
        return [recordDay(Self.dayFormatter()), summary, parts.isEmpty ? nil : "부위: " + parts.joined(separator: ", ")]
            .compactMap { $0 }.joined(separator: "\n")
    }
}
