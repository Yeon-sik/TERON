import MapKit
import SwiftUI
import YeonsikShared

struct CardioWorkoutView: View {
    @EnvironmentObject private var strength: WorkoutStore
    @ObservedObject var tracker: CardioTracker
    var past = false
    @State private var selectedID: UUID?
    @State private var pastChoice: CardioChoice?

    var body: some View {
        Group {
            if !tracker.ready {
                VStack {
                    if let error = tracker.error {
                        Text(error)
                        Button("다시 불러오기") {
                            Task { await tracker.load(imported: strength.data?.importedCardio ?? [],
                                removed: strength.data?.removedImportedWorkouts ?? []) }
                        }
                    } else { ProgressView("유산소 기록 불러오는 중") }
                }
            } else if let id = selectedID, let record = tracker.records.history.first(where: { $0.id == id }) {
                CardioSummaryView(record: record, tracker: tracker)
            } else if !past, let active = tracker.records.active, let snapshot = active.snapshot {
                CardioLiveController(store: strength, id: active.id, snapshot: snapshot)
                    .id(active.id)
                    .onAppear { selectedID = active.id }
            } else {
                CardioSelectionController(recent: tracker.records.history.compactMap(\.activityID)) { type, environment in
                    if past {
                        pastChoice = CardioChoice(activity: type, environment: environment)
                    } else {
                        Task {
                            if await tracker.start(activity: type, environment: environment, strength: strength) {
                                selectedID = tracker.records.active?.id
                            }
                        }
                    }
                }
                .disabled(tracker.working)
            }
        }
        .navigationTitle(selectedID.flatMap { id in tracker.records.history.first { $0.id == id } } != nil
                         ? "유산소 요약" : (past ? "지난 유산소 등록" : tracker.records.active?.title ?? "유산소"))
        .navigationBarTitleDisplayMode(.inline)
        .sheet(item: $pastChoice) { choice in
            PastCardioForm(choice: choice, tracker: tracker) { id in selectedID = id; pastChoice = nil }
        }
        .alert("유산소 기록", isPresented: Binding(get: { tracker.ready && tracker.error != nil },
            set: { if !$0 { tracker.error = nil } })) {
                Button("확인") { tracker.error = nil }
            } message: { Text(tracker.error ?? "") }
    }
}

private struct CardioChoice: Identifiable {
    let id = UUID()
    let activity: CardioActivityType
    let environment: CardioEnvironment
}

private struct CardioSelectionController: UIViewControllerRepresentable {
    let recent: [String]
    let select: (CardioActivityType, CardioEnvironment) -> Void

    func makeUIViewController(context: Context) -> UIViewController {
        IosCardioHostKt.makeCardioStartViewController(recent: recent, icon: { id in
            let symbol: String
            switch id {
            case "walking": symbol = "figure.walk"
            case "cycling": symbol = "figure.outdoor.cycle"
            case "stair_stepper": symbol = "figure.stair.stepper"
            case "rowing": symbol = "figure.rower"
            case "elliptical": symbol = "figure.elliptical"
            default: symbol = "figure.run"
            }
            let image = UIImageView(image: UIImage(systemName: symbol) ?? UIImage(systemName: "figure.walk"))
            image.contentMode = .scaleAspectFit
            image.tintColor = UIColor(Color.fitnessAction)
            image.isAccessibilityElement = false
            return image
        }, onStart: select)
    }
    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

private struct CardioLiveController: UIViewControllerRepresentable {
    let store: WorkoutStore
    let id: UUID
    let snapshot: CardioSessionSnapshot

    func makeCoordinator() -> Coordinator { Coordinator(store: store, id: id, snapshot: snapshot) }
    func makeUIViewController(context: Context) -> UIViewController {
        context.coordinator.host.controller(actions: context.coordinator)
    }
    func updateUIViewController(_ controller: UIViewController, context: Context) {
        context.coordinator.host.update(next: snapshot)
    }

    @MainActor final class Coordinator: NSObject, IosCardioActions {
        let host: IosCardioSessionHost
        let store: WorkoutStore
        let id: UUID
        init(store: WorkoutStore, id: UUID, snapshot: CardioSessionSnapshot) {
            self.store = store; self.id = id; host = IosCardioSessionHost(initial: snapshot)
        }
        nonisolated func change(action: String, bpm: Int32, meters: Double, reply: IosCardioReply) {
            Task { @MainActor in
                let value = bpm > 0 ? Double(bpm) : nil
                let edit: CardioEdit
                switch action {
                case "pause": edit = .pause
                case "resume": edit = .resume
                case "finish": edit = .finish(value, meters.isFinite ? meters : nil)
                case "bpm": edit = .bpm(value)
                case "discard":
                    do { try await store.removeCardio(id: id, active: true); reply.finish(success: true) }
                    catch { store.cardio.error = error.localizedDescription; reply.finish(success: false) }
                    return
                default: reply.finish(success: false); return
                }
                let saved = await store.cardio.edit(id, edit)
                reply.finish(success: saved)
            }
        }
    }
}

private struct PastCardioForm: View {
    let choice: CardioChoice
    @ObservedObject var tracker: CardioTracker
    let onSave: (UUID) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var start = Date().addingTimeInterval(-3600)
    @State private var minutes = ""
    @State private var distance = ""
    @State private var bpm = ""
    @State private var error: String?

    private var acceptsDistance: Bool { choice.activity.supportsManualDistance }

    var body: some View {
        NavigationStack {
            Form {
                Section(choice.activity.sessionLabel(environment: choice.environment)) {
                    DatePicker("시작 시각", selection: $start, in: ...Date())
                    TextField("운동 시간 (분)", text: $minutes).keyboardType(.numberPad)
                        .accessibilityIdentifier("past-cardio-minutes")
                    if acceptsDistance {
                        TextField("거리 km (선택)", text: $distance).keyboardType(.decimalPad)
                            .accessibilityIdentifier("past-cardio-distance")
                    }
                    TextField("평균 심박수 bpm (선택)", text: $bpm).keyboardType(.numberPad)
                        .accessibilityIdentifier("past-cardio-bpm")
                }
                if let error { Text(error).foregroundStyle(.red) }
            }
            .scrollDismissesKeyboard(.interactively)
            .navigationTitle("지난 유산소 등록")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("취소") { dismiss() }.disabled(tracker.working) }
                ToolbarItem(placement: .confirmationAction) {
                    Button("저장") { Task { await save() } }.disabled(tracker.working || minutes.isEmpty)
                        .accessibilityIdentifier("save-past-cardio")
                }
            }
        }
        .interactiveDismissDisabled(tracker.working)
    }

    private func save() async {
        do {
            let input = try IosCardioHostKt.validateCardioPast(durationMinutes: minutes,
                distanceKm: acceptsDistance ? distance : "", heartRate: bpm)
            let end = start.addingTimeInterval(Double(input.minutes) * 60)
            guard end <= Date() else { throw CardioError("종료 시각이 현재보다 늦을 수 없습니다.") }
            let log = CardioLog(id: choice.id, activityID: choice.activity.id, environmentID: choice.environment.id,
                title: choice.activity.sessionLabel(environment: choice.environment), startedAt: start, finishedAt: end,
                status: "completed", durationMillis: Int64(input.minutes) * 60000,
                manualMeters: input.meters?.doubleValue, averageBpm: input.bpm?.doubleValue,
                reportedMeters: input.meters?.doubleValue)
            if await tracker.savePast(log) { onSave(log.id) } else { error = tracker.error }
        } catch { self.error = error.localizedDescription }
    }
}

enum WorkoutHistoryRecord: Identifiable {
    case strength(LoggedWorkout)
    case cardio(CardioLog)

    var id: String {
        switch self {
        case .strength(let row): return "strength-" + row.id.uuidString
        case .cardio(let row): return "cardio-" + row.id.uuidString
        }
    }
    var title: String {
        switch self {
        case .strength(let row): return row.title
        case .cardio(let row): return row.title
        }
    }
    func recordDay(_ formatter: DateFormatter) -> String {
        switch self {
        case .strength(let row): return row.formattedRecordDay(formatter)
        case .cardio(let row): return row.sourceDate ?? formatter.string(from: row.startedAt)
        }
    }
    private var started: Date {
        switch self {
        case .strength(let row): return row.startedAt
        case .cardio(let row): return row.startedAt
        }
    }

    static func dayFormatter() -> DateFormatter {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.timeZone = .current
        formatter.dateFormat = "yyyy-MM-dd"
        return formatter
    }

    static func grouped(strength: [LoggedWorkout], cardio: [CardioLog], formatter: DateFormatter) -> [String: [Self]] {
        let records = strength.map(Self.strength) + cardio.map(Self.cardio)
        return Dictionary(grouping: records, by: { $0.recordDay(formatter) }).mapValues { entries in
            entries.sorted { first, second in
                if first.started != second.started { return first.started > second.started }
                return first.id < second.id
            }
        }
    }

    static func ordered(strength: [LoggedWorkout], cardio: [CardioLog], on date: Date?) -> [Self] {
        let formatter = dayFormatter()
        let selected = date.map { formatter.string(from: $0) }
        let groups = grouped(strength: strength, cardio: cardio, formatter: formatter)
        if let selected { return groups[selected] ?? [] }
        return groups.keys.sorted(by: >).flatMap { groups[$0] ?? [] }
    }
}

struct CardioSummaryView: View {
    let record: CardioLog
    let tracker: CardioTracker
    @State private var segments: [[CardioMapPoint]]?
    @State private var routeError: String?

    var body: some View {
        CardioSummaryController(record: record, segments: segments, routeError: routeError)
            .id(record.id)
            .navigationTitle("유산소 요약")
            .navigationBarTitleDisplayMode(.inline)
            .task(id: record.id) {
                segments = nil
                routeError = nil
                guard record.pointCount > 0 else { return }
                do {
                    let route = try await tracker.route(record)
                    if !Task.isCancelled { segments = route }
                } catch {
                    if !Task.isCancelled { routeError = error.localizedDescription }
                }
            }
    }
}

private struct CardioSummaryController: UIViewControllerRepresentable {
    let record: CardioLog
    let segments: [[CardioMapPoint]]?
    let routeError: String?

    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIViewController(context: Context) -> UIViewController {
        var dates: [String] = []
        if let day = record.sourceDate { dates.append("운동 날짜  \(day)") }
        if record.knownStartTime != false { dates.append("시작 시각  \(record.startedAt.formatted())") }
        if let finished = record.finishedAt { dates.append("완료 시각  \(finished.formatted())") }
        return context.coordinator.host.controller(
            title: record.title, snapshot: record.snapshot,
            seconds: record.durationMillis.map { KotlinInt(value: Int32(clamping: $0 / 1000)) },
            bpm: record.averageBpm.map { KotlinDouble(value: $0) },
            meters: record.recordedMeters.map { KotlinDouble(value: $0) },
            transferred: record.sourceDate != nil, reportedDistance: record.reportedMeters != nil,
            dates: dates
        )
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {
        guard record.usesGPS || record.pointCount > 0 else { return }
        let coordinator = context.coordinator
        if let routeError {
            coordinator.host.updateRoute(view: nil, loading: false, displayPointCount: 0, error: routeError)
        } else if let segments, segments.contains(where: { $0.count >= 2 }) {
            coordinator.showRoute(segments)
        } else {
            let loading = record.pointCount > 0 && segments == nil
            coordinator.host.updateRoute(view: nil, loading: loading, displayPointCount: 0, error: nil)
        }
    }

    @MainActor final class Coordinator: NSObject, MKMapViewDelegate {
        let host = IosCardioSummaryHost()
        private var map: MKMapView?

        func showRoute(_ segments: [[CardioMapPoint]]) {
            guard map == nil else { return }
            let view = MKMapView()
            view.delegate = self
            let lines = segments.filter { $0.count >= 2 }.map { segment -> MKPolyline in
                let points = segment.map(\.position)
                return MKPolyline(coordinates: points, count: points.count)
            }
            view.addOverlays(lines)
            let bounds = lines.reduce(MKMapRect.null) { $0.union($1.boundingMapRect) }
            if !bounds.isNull {
                view.setVisibleMapRect(bounds, edgePadding: UIEdgeInsets(top: 22, left: 22, bottom: 22, right: 22), animated: false)
            }
            map = view
            let count = segments.reduce(0) { $0 + $1.count }
            host.updateRoute(view: view, loading: false, displayPointCount: Int32(clamping: count), error: nil)
        }

        func mapView(_ mapView: MKMapView, rendererFor overlay: MKOverlay) -> MKOverlayRenderer {
            let renderer = MKPolylineRenderer(overlay: overlay)
            renderer.strokeColor = .systemBlue
            renderer.lineWidth = 4
            return renderer
        }
    }
}
