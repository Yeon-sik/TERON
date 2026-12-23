import SwiftUI
import Charts
import YeonsikShared

enum RecordSection: String, CaseIterable {
    case history = "기록", progress = "발전", statistics = "통계"
}

struct RecordSectionBar: View {
    @Binding var selection: RecordSection
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Namespace private var indicator

    private var segments: some View {
        HStack(spacing: 0) {
            ForEach(RecordSection.allCases, id: \.self) { item in
                Button {
                    withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.2)) { selection = item }
                } label: {
                    Text(item.rawValue).font(.subheadline.weight(.semibold))
                        .foregroundStyle(item == selection ? Color.primary : Color.secondary)
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .background {
                            if item == selection {
                                Capsule().fill(Color.fitnessAction.opacity(0.22))
                                    .matchedGeometryEffect(id: "selection", in: indicator)
                            }
                        }
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("record-section-" + item.rawValue)
                .accessibilityAddTraits(item == selection ? .isSelected : [])
            }
        }.padding(4)
    }

    var body: some View {
        Group {
            if #available(iOS 26.0, *) {
                segments.glassEffect(.regular.interactive(), in: Capsule())
            } else {
                segments.background(.regularMaterial, in: Capsule())
            }
        }
        .padding(.horizontal, 20).padding(.vertical, 6)
    }
}

private func mass(_ kg: Double) -> String {
    WorkoutDisplayNumbers.shared.withUnit(kilograms: kg, unit: IosDisplaySettings.shared.unit)
}

private func number(_ value: Double) -> String {
    value.formatted(.number.precision(.fractionLength(0...1)))
}

private struct MealInformation: View {
    let row: MemoRecord
    @State private var showing = false

    var body: some View {
        Button { showing = true } label: {
            VStack(alignment: .leading, spacing: 5) {
                Text(row.meal?.label ?? "식단").font(.headline)
                Text(row.title).foregroundStyle(Color.fitnessMuted)
                Text("정보 보기").font(.subheadline).foregroundStyle(Color.fitnessAction)
            }.frame(maxWidth: .infinity, alignment: .leading).contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("memo-meal-" + row.id)
        .sheet(isPresented: $showing) {
            NavigationStack {
                Form {
                    Section {
                        Text(row.title).font(.headline)
                        LabeledContent("먹은 시각", value: row.meal?.time ?? "시간 미기록")
                    }
                    Section {
                        if row.meal?.estimated == true { Text("추정 영양 정보").foregroundStyle(Color.fitnessMuted) }
                        nutrient("칼로리", row.calories, "kcal")
                        nutrient("탄수화물", row.carbs, "g")
                        nutrient("단백질", row.protein, "g")
                        nutrient("지방", row.fat, "g")
                    } footer: { Text("Memo · 조회 전용") }
                }
                .navigationTitle((row.meal?.label ?? "식단") + " 정보")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { Button("닫기") { showing = false }.accessibilityIdentifier("memo-meal-close") }
            }.presentationDetents([.fraction(0.72), .large])
        }
    }

    private func nutrient(_ label: String, _ value: KotlinDouble?, _ unit: String) -> some View {
        LabeledContent(label, value: value.map { number($0.doubleValue) + " " + unit } ?? "미기록")
    }
}

struct MemoDayRows: View {
    let records: [MemoRecord]

    var body: some View {
        ForEach(records, id: \.identity) { row in
            if row.kind == "meal" {
                MealInformation(row: row)
            } else {
                summary(row)
            }
        }
    }

    private func summary(_ row: MemoRecord) -> some View {
            VStack(alignment: .leading, spacing: 6) {
                Text(row.title).font(.headline)
                if row.kind == "weight" {
                    Text(mass(row.kg))
                } else {
                    Text("\(row.seconds / 60)분 \(row.seconds % 60)초")
                    if row.sets > 0 { Text("\(row.sets)세트") }
                    if row.volumeKg > 0 { Text("총 볼륨 " + mass(row.volumeKg)) }
                    if let bpm = row.bpm { Text("평균 심박수 " + number(bpm.doubleValue) + " bpm") }
                }
                Text("Memo · 조회 전용").font(.subheadline).foregroundStyle(Color.fitnessMuted)
            }
    }
}

struct RecordInsightsView: View {
    let section: RecordSection
    let records: [MemoRecord]
    @Binding var date: Date
    let workouts: [LoggedWorkout]
    let refreshRecords: () -> Void
    private var unit: MassUnit { IosDisplaySettings.shared.unit }
    @State private var length = 30

    var body: some View {
        let day = WorkoutHistoryRecord.dayFormatter().string(from: date)
        let current = RecordInsights.shared.period(records: records, through: day, length: Int32(length), previous: false)
        let prior = RecordInsights.shared.period(records: records, through: day, length: Int32(length), previous: true)
        let now = current.totals
        let before = prior.totals
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Text(section.rawValue).font(.largeTitle.bold())
                DatePicker("기준일", selection: $date, displayedComponents: .date)
                VStack(alignment: .leading, spacing: 6) {
                    Picker("기간", selection: $length) {
                        ForEach([7, 30, 90], id: \.self) { Text("\($0)일").tag($0) }
                    }.pickerStyle(.segmented)
                    Text(current.start + " – " + current.end).font(.subheadline).foregroundStyle(Color.fitnessMuted)
                }
                if section == .progress {
                    DevelopmentSettings(refreshRecords: refreshRecords)
                    ProgressReportView(workouts: workouts, day: day, unit: unit)
                    card("이전 \(length)일과 비교") {
                        Text("이전 기간  →  선택 기간").font(.subheadline).foregroundStyle(Color.fitnessMuted)
                        LabeledContent("운동한 날", value: "\(before.activeDays)일  →  \(now.activeDays)일")
                        LabeledContent("운동 횟수", value: "\(before.sessions)회  →  \(now.sessions)회")
                        LabeledContent("운동 시간", value: "\(before.seconds / 60)분  →  \(now.seconds / 60)분")
                        LabeledContent("완료 세트", value: "\(before.sets)  →  \(now.sets)")
                        LabeledContent("총 볼륨", value: mass(before.volumeKg) + "  →  " + mass(now.volumeKg))
                    }
                    card("체중 변화") {
                        LabeledContent("평균 체중", value: now.averageKg.map { mass($0.doubleValue) } ?? "기록 없음")
                        if let change = now.weightChangeKg?.doubleValue {
                            LabeledContent("첫 기록 대비", value: (change > 0 ? "+" : "") + mass(change))
                        } else { Text("서로 다른 두 날짜에 체중을 기록하면 변화량이 표시됩니다.") }
                    }
                } else {
                    card("기간 요약") {
                        LabeledContent("운동", value: "\(now.sessions)회 · \(now.activeDays)일")
                        LabeledContent("전체 운동 시간", value: "\(now.seconds / 60)분")
                        LabeledContent("유산소 시간", value: "\(now.cardioSeconds / 60)분")
                        LabeledContent("완료 세트", value: "\(now.sets)세트")
                        LabeledContent("총 볼륨", value: mass(now.volumeKg))
                    }
                    card("식단 기록") {
                        if now.meals == 0 { Text("불러온 식단 기록이 없습니다.") }
                        else {
                            LabeledContent("식사", value: "\(now.meals)건")
                            LabeledContent("열량 · \(now.calorieCount)건", value: now.calorieCount > 0 ? number(now.calories) + " kcal" : "미기록")
                            LabeledContent("단백질 · \(now.proteinCount)건", value: now.proteinCount > 0 ? number(now.protein) + " g" : "미기록")
                        }
                    }
                    card("이전 기간과 비교") {
                        Text(prior.start + " – " + prior.end).foregroundStyle(Color.fitnessMuted)
                        LabeledContent("운동 횟수", value: "\(before.sessions)회 → \(now.sessions)회")
                        LabeledContent("운동 기록 일수", value: "\(before.activeDays)일 → \(now.activeDays)일")
                        LabeledContent("운동 볼륨", value: volume(before) + " → " + volume(now))
                        LabeledContent("평균 체중", value: average(before) + " → " + average(now))
                    }
                    weeklyCharts(current)
                    ExerciseStatistics(workouts: workouts, period: current, unit: unit)
                }
                card("일별 운동 시간 · 분") {
                    RecordChart(values: StatisticsChartProjection.shared.daily(period: current, weight: false, unit: unit),
                                symbol: "분", bars: true)
                    endpoints(current)
                }
                if now.averageKg != nil {
                    card("체중 추이 · " + unit.symbol()) {
                        RecordChart(values: StatisticsChartProjection.shared.daily(period: current, weight: true, unit: unit),
                                    symbol: unit.symbol())
                        endpoints(current)
                    }
                }
                Text("기기 기록과 불러온 Memo 기록을 합산합니다. 서버 요약에 없는 세트 수와 볼륨은 합계에 포함되지 않습니다.")
                    .font(.subheadline).foregroundStyle(Color.fitnessMuted)
            }.padding(20)
        }.background(Color.fitnessBackground)
    }

    private func volume(_ totals: RecordTotals) -> String {
        totals.sessions == 0 ? "미기록" : mass(totals.volumeKg)
    }

    private func average(_ totals: RecordTotals) -> String {
        totals.averageKg.map { mass($0.doubleValue) } ?? "미기록"
    }

    @ViewBuilder private func weeklyCharts(_ period: RecordPeriod) -> some View {
        card("주별 운동 볼륨 · " + unit.symbol()) {
            RecordChart(values: StatisticsChartProjection.shared.weekly(period: period, volume: true, unit: unit),
                        symbol: unit.symbol(), bars: true)
        }
        card("주별 운동 횟수") {
            RecordChart(values: StatisticsChartProjection.shared.weekly(period: period, volume: false, unit: unit),
                        symbol: "회", bars: true)
            Text("월요일부터 일요일까지 집계하며 선택 기간에 포함된 날짜만 표시합니다.")
                .font(.subheadline).foregroundStyle(Color.fitnessMuted)
        }
    }

    private func endpoints(_ period: RecordPeriod) -> some View {
        HStack { Text(period.start); Spacer(); Text(period.end) }.font(.footnote.monospacedDigit()).foregroundStyle(Color.fitnessMuted)
    }

    private func card<Content: View>(_ title: String, @ViewBuilder content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(title).font(.headline)
            content()
        }
        .frame(maxWidth: .infinity, alignment: .leading).padding(18)
        .background(Color.fitnessSurface, in: RoundedRectangle(cornerRadius: 20))
    }
}

private struct ExerciseStatistics: View {
    let workouts: [LoggedWorkout]
    let period: RecordPeriod
    let unit: MassUnit

    private var trends: [StatisticsPerformanceTrend] {
        let formatter = WorkoutHistoryRecord.dayFormatter()
        let points = workouts.flatMap { workout -> [WorkoutExercisePerformancePoint] in
            let day = workout.formattedRecordDay(formatter)
            guard day >= period.start && day <= period.end else { return [] }
            return StatisticsTrends.shared.session(day: day, exercises: workout.summaryExercises)
        }
        return StatisticsTrends.shared.performanceTrends(points: points)
    }

    var body: some View {
        let data = trends
        VStack(alignment: .leading, spacing: 12) {
            Text("종목별 변화").font(.headline)
            if data.isEmpty {
                Text("이 기간에 표시할 종목 기록이 없습니다.").foregroundStyle(Color.fitnessMuted)
            }
            ForEach(data, id: \.performanceKey) { trend in
                VStack(alignment: .leading, spacing: 6) {
                    LabeledContent(trend.exerciseName, value: trend.metricLabel + " · " + unit.symbol())
                    RecordChart(values: StatisticsChartProjection.shared.entries(points: trend.points,
                        startDate: period.start, endDate: period.end, weekly: false, massUnit: unit), symbol: unit.symbol())
                    if let first = trend.points.first, let last = trend.points.last {
                        HStack {
                            Text(first.label)
                            Spacer()
                            if let kg = last.value?.doubleValue { Text(mass(kg)) }
                            Text(last.label)
                        }.font(.footnote.monospacedDigit()).foregroundStyle(Color.fitnessMuted)
                    }
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(16)
        .background(Color.fitnessSurface, in: RoundedRectangle(cornerRadius: 16))
    }
}

/// Numeric x positions keep real time gaps, even for sparse exercise samples.
private struct RecordChart: View {
    private struct Row: Identifiable {
        let id: String
        let x: Double
        let value: Double?
        let segment: Int
    }

    private let rows: [Row]
    let symbol: String
    let bars: Bool
    @State private var selection: String?
    @State private var expanded = false

    init(values: [StatisticsChartEntry], symbol: String, bars: Bool = false) {
        var segment = 0
        rows = values.compactMap { entry in
            guard let x = entry.fraction?.doubleValue else { return nil }
            if !entry.connectsToPrevious { segment += 1 }
            return Row(id: entry.label, x: x, value: entry.value?.doubleValue, segment: segment)
        }
        self.symbol = symbol
        self.bars = bars
    }

    private func value(_ row: Row) -> String {
        row.value.map { number($0) + " " + symbol } ?? "미기록"
    }

    private func toggle(_ row: Row) {
        selection = row.id == selection ? nil : row.id
    }

    private var plot: some View {
        Chart(rows) { row in
            if let y = row.value {
                if bars {
                    BarMark(x: .value("날짜", row.x), y: .value(symbol, y))
                        .foregroundStyle(Color.fitnessAction)
                } else {
                    LineMark(x: .value("날짜", row.x), y: .value(symbol, y),
                             series: .value("연속 측정", row.segment)).foregroundStyle(Color.fitnessAction)
                    PointMark(x: .value("날짜", row.x), y: .value(symbol, y)).foregroundStyle(Color.fitnessAction)
                }
            }
            if selection == row.id {
                RuleMark(x: .value("선택", row.x)).foregroundStyle(Color.secondary)
            }
        }
        .chartXScale(domain: 0.0...1.0)
        .chartXAxis(.hidden)
        .chartOverlay { proxy in
            GeometryReader { geometry in
                Rectangle().fill(.clear).contentShape(Rectangle())
                    .gesture(SpatialTapGesture().onEnded { tap in
                        let plotArea = geometry[proxy.plotAreaFrame]
                        guard plotArea.contains(tap.location),
                              let x: Double = proxy.value(atX: tap.location.x - plotArea.minX),
                              let nearest = rows.min(by: { abs($0.x - x) < abs($1.x - x) }) else { return }
                        toggle(nearest)
                    })
                    .accessibilityHidden(true)
            }
        }
        .frame(height: 145)
    }

    var body: some View {
        if rows.contains(where: { $0.value != nil }) {
            plot
            if let row = rows.first(where: { $0.id == selection }) {
                Button { selection = nil } label: {
                    LabeledContent(row.id, value: value(row))
                }.accessibilityHint("선택 해제")
            }
            DisclosureGroup("날짜별 수치", isExpanded: $expanded) {
                ForEach(rows) { row in
                    Button { toggle(row) } label: {
                        LabeledContent(row.id, value: value(row))
                            .frame(minHeight: 44).contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(selection == row.id ? .isSelected : [])
                }
            }
        } else {
            Text("이 기간에 기록이 없습니다.").foregroundStyle(Color.fitnessMuted)
        }
    }
}
