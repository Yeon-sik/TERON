import SwiftUI
import UIKit
import YeonsikShared

extension Color {
    private static func fitness(_ key: KeyPath<NativeFitnessPalette, Int32>) -> Color {
        let light = NativeFitnessPalette(dark: false)[keyPath: key]
        let dark = NativeFitnessPalette(dark: true)[keyPath: key]
        return Color(uiColor: UIColor { traits in
            let rgb = traits.userInterfaceStyle == .dark ? dark : light
            return UIColor(red: CGFloat((rgb >> 16) & 255) / 255,
                           green: CGFloat((rgb >> 8) & 255) / 255,
                           blue: CGFloat(rgb & 255) / 255, alpha: 1)
        })
    }

    static var fitnessBackground: Color { fitness(\.background) }
    static var fitnessSurface: Color { fitness(\.surface) }
    static var fitnessAction: Color { fitness(\.action) }
    static var fitnessOnAction: Color { fitness(\.onAction) }
    static var fitnessMuted: Color { fitness(\.muted) }
}

private struct DashboardController: UIViewControllerRepresentable {
    let home: Bool
    let snapshot: DashboardSnapshot
    let openRecords: (String) -> Void
    let navigate: (String) -> Void

    final class Coordinator {
        let host: IosDashboard
        var openRecords: (String) -> Void
        var navigate: (String) -> Void

        init(_ page: DashboardController) {
            host = IosDashboard(initial: page.snapshot)
            openRecords = page.openRecords
            navigate = page.navigate
        }
    }

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    func makeUIViewController(context: Context) -> UIViewController {
        let coordinator = context.coordinator
        return coordinator.host.controller(home: home, openRecords: { [weak coordinator] day in
            coordinator?.openRecords(day)
        }) { [weak coordinator] action in
            coordinator?.navigate(action)
        }
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {
        context.coordinator.openRecords = openRecords
        context.coordinator.navigate = navigate
        context.coordinator.host.update(snapshot: snapshot)
    }
}

struct ContentView: View {
    @EnvironmentObject private var store: WorkoutStore
    @AppStorage(IosDisplaySettings.shared.themeKey) private var themeID = DisplayTheme.dark.id

    var body: some View {
        Group {
            if store.data != nil {
                WorkoutTabs().environmentObject(store.cardio)
            } else if let error = store.loadError {
                VStack(spacing: 16) {
                    Text(error)
                    Button("다시 불러오기") { Task { await store.load() } }
                }
                .padding()
            } else {
                ProgressView("운동 기록 불러오는 중")
            }
        }
        .task { await store.load() }
        .preferredColorScheme(colorScheme)
    }

    private var colorScheme: ColorScheme? {
        let theme = DisplayPreferences.shared.theme(stored: themeID)
        if theme == .system { return nil }
        return theme == .dark ? .dark : .light
    }
}

private struct WorkoutTabs: View {
    private enum Route: Hashable {
        case strength, routine(UUID), active, summary(UUID), completedExercise(UUID, UUID)
        case cardio
    }

    @EnvironmentObject private var store: WorkoutStore
    @EnvironmentObject private var cardio: CardioTracker
    @State private var tab = ProductTab.home
    @State private var path: [Route] = []
    @State private var recordsStart = Date()
    @State private var recordsPath: [UUID] = []
    @StateObject private var memo = MemoStore()
    @State private var rootVisits: [String: Int] = [:]
    @State private var creatingRoutine = false
    @State private var expandingRoutine = false
    @State private var newRoutineName = ""
    @State private var enteringPastWorkout = false
    @State private var strengthError: String?
    @State private var homeWeight = false
    @State private var homeWeightRevision: Int32 = 0
    @State private var fitnessWeight = false
    @State private var showingDaily = false
    @State private var showingAccount = false
    @State private var importing = false
    @State private var today = Date()

    var body: some View {
        let hideTabs = tab == .fitness && path.last.map { $0 != .strength } == true
        NativeProductTabs(selected: tab, barHidden: hideTabs, icon: icon, select: select) { destination in
            root(destination)
                .id(rootVisits[destination.id, default: 0])
                .environmentObject(store)
                .environmentObject(cardio)
                .environmentObject(memo)
        }
        .ignoresSafeArea()
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.significantTimeChangeNotification)) { _ in
            today = Date()
        }
        .onReceive(NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)) { _ in
            today = Date()
        }
    }

    private func select(_ destination: ProductTab) {
        select(destination, recordDate: Date())
    }

    private func select(_ destination: ProductTab, recordDate: Date) {
        if destination == .records { recordsStart = recordDate }
        let inChild = (tab == .fitness && !path.isEmpty) || (tab == .records && !recordsPath.isEmpty)
        if destination.needsRootChange(currentRoot: inChild ? nil : tab) {
            if destination == .fitness { path = [] }
            if destination == .records { recordsPath = [] }
        }
        rootVisits[destination.id, default: 0] += 1
        tab = destination
    }

    private func icon(_ destination: ProductTab) -> String {
        if destination == .home { return "house" }
        if destination == .fitness { return "dumbbell" }
        if destination == .records { return "calendar" }
        return "gearshape"
    }

    private var snapshot: DashboardSnapshot {
        let formatter = WorkoutHistoryRecord.dayFormatter()
        let day = formatter.string(from: today)
        let local = store.data.map { MemoRecord.workouts($0, cardio: cardio.records.history, includeImports: true) } ?? []
        let remote = MemoProtocol.shared.additionalRecords(local: local, remote: memo.records.filter { $0.day == day })
        let workouts = (local.filter { $0.day == day } + remote).filter(\.isWorkout)
        var muscles: [String: [SummaryMuscle]] = [:]
        for row in store.data?.history ?? [] {
            let key = (row.importSource?.recordID ?? row.id.uuidString).lowercased()
            muscles[key] = row.exercises.compactMap { exercise -> SummaryMuscle? in
                guard exercise.sets.contains(where: \.isCompleted) else { return nil }
                let linked = exercise.linkedCatalogID.flatMap { OrdinaryExerciseCatalog.byID[$0] }
                let metadata = exercise.catalog ?? linked
                return SummaryMuscle(uiPart: exercise.manualBodyPartID ?? metadata?.bodyPart,
                                     primarySubPart: metadata?.primaryPart)
            }
        }
        return DashboardSnapshot(day: day, strengthTitle: store.data?.inProgress?.title,
            activeCardio: cardio.records.active != nil, completed: Int32(clamping: workouts.count),
            sets: Int32(clamping: workouts.reduce(0) { $0 + Int($1.sets) }),
            volumeKg: workouts.reduce(0) { $0 + $1.volumeKg },
            local: local, remote: memo.records, muscles: muscles, weightRevision: homeWeightRevision)
    }

    private func openRecords(_ day: String) {
        guard let date = WorkoutHistoryRecord.dayFormatter().date(from: day) else { return }
        select(.records, recordDate: date)
    }

    private func dashboardAction(_ action: String) {
        switch action {
        case "weight":
            if tab == .home { homeWeight = true } else { fitnessWeight = true }
        case "daily": showingDaily = true
        case "records": select(.records)
        case "strength", "resume", "cardio":
            if tab != .fitness { select(.fitness) }
            switch action {
            case "strength": path = [.strength]
            case "resume": path = [.active]
            default: path = [.cardio]
            }
        default: break
        }
    }

    @ViewBuilder private func root(_ destination: ProductTab) -> some View {
        if destination == .home {
            NavigationStack {
                DashboardController(home: true, snapshot: snapshot, openRecords: openRecords, navigate: dashboardAction)
                .navigationTitle(destination.label)
                .toolbar(.hidden, for: .navigationBar)
                // Returning to this tab already recreates its controller via rootVisits.
                // Refresh direct entries after dismissal, without redrawing an offscreen
                // Compose dashboard while the weight dialog is disposing its layers.
                .sheet(isPresented: $homeWeight, onDismiss: { homeWeightRevision += 1 }) {
                    BodyView(openToday: true) { homeWeight = false }
                }
            }
        } else if destination == .fitness {
            NavigationStack(path: $path) {
                DashboardController(home: false, snapshot: snapshot, openRecords: openRecords, navigate: dashboardAction)
                .navigationTitle(destination.label)
                .toolbar(.hidden, for: .navigationBar)
                .sheet(isPresented: $showingDaily) {
                    DailyWorkoutView(history: store.data?.history ?? [], cardio: cardio.records.history)
                }
                .sheet(isPresented: $fitnessWeight) { BodyView(openToday: true) { fitnessWeight = false } }
                .navigationDestination(for: Route.self) { route in
                    switch route {
                    case .strength:
                        strengthRoutines
                    case .cardio:
                        CardioWorkoutView(tracker: cardio)
                    case .routine(let id):
                        RoutineView(routineID: id) { path = [.strength, .active] }
                    case .active:
                        ActiveWorkoutView { completedID in
                            if let id = completedID {
                                path = Array(path.dropLast()) + [.summary(id)]
                            } else {
                                path = []
                            }
                        }
                    case .summary(let id):
                        if let workout = store.data?.history.first(where: { $0.id == id }) {
                            WorkoutCompletionSummaryView(workout: workout,
                                onExercise: { path.append(.completedExercise(id, $0)) },
                                onRecords: { select(.records) })
                        }
                    case .completedExercise(let workoutID, let exerciseID):
                        if let workout = store.data?.history.first(where: { $0.id == workoutID }) {
                            WorkoutHistoryDetail(workout: workout, exerciseID: exerciseID)
                        }
                    }
                }
            }
        } else if destination == .records {
            NavigationStack(path: $recordsPath) {
                WorkoutHistoryView(initialDate: recordsStart, cardio: cardio, openCardio: {
                    select(.fitness)
                    path = [.cardio]
                }) {
                    select(.fitness)
                    path = [.strength, .active]
                }
                    .navigationDestination(for: UUID.self) { id in
                        if let workout = store.data?.history.first(where: { $0.id == id }) {
                            WorkoutHistoryDetail(workout: workout)
                        }
                    }
            }
        } else {
            NavigationStack {
                DisplaySettingsView(account: { showingAccount = true }, openImport: { importing = true })
                    .navigationTitle(destination.label)
                    .sheet(isPresented: $showingAccount) { WorkoutCloudAccountView() }
                    .navigationDestination(isPresented: $importing) { WorkoutImportView() }
                    .toolbar {
                        ToolbarItem(placement: .primaryAction) {
                            NavigationLink("운동 가져오기") { WorkoutImportView() }
                        }
                    }
            }
        }
    }

    private var strengthRoutines: some View {
        let routines = store.data?.routines ?? []
        let formatter = WorkoutHistoryRecord.dayFormatter()
        let lastDays = Dictionary(grouping: store.data?.history ?? [], by: \.routineID)
            .mapValues { $0.map { $0.formattedRecordDay(formatter) }.max() ?? "" }
        return ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Text("무산소").font(.largeTitle.bold())
                Text("루틴을 선택해 운동을 시작하세요.").foregroundStyle(Color.fitnessMuted)
                Text("내 루틴 · \(routines.count)개").font(.headline).padding(.top, 10)
                if routines.isEmpty {
                    Text(RoutinePreview.shared.emptyMessage).foregroundStyle(Color.fitnessMuted)
                }
                ForEach(routines) { routine in
                    let muscle = RoutinePreview.shared.dominantMuscle(exercises: routine.exercises.map(\.routineMuscle))
                    NavigationLink(value: Route.routine(routine.id)) {
                        HStack {
                            VStack(alignment: .leading, spacing: 5) {
                                Text(routine.name).font(.headline)
                                Text(muscle)
                                    .foregroundStyle(Color.orange)
                                Text("\(routine.exercises.count)개 종목")
                                Text(RoutinePreview.shared.lastPerformed(date: lastDays[routine.id], today: formatter.string(from: Date())))
                                    .foregroundStyle(Color.fitnessMuted)
                            }
                            .font(.subheadline)
                            Spacer()
                            Image(systemName: "chevron.right").foregroundStyle(Color.fitnessMuted)
                        }
                        .padding(18)
                        .background(Color.fitnessSurface, in: RoundedRectangle(cornerRadius: 20))
                    }
                    .accessibilityIdentifier("routine-\(routine.name)")
                }
                Button {
                    if cardio.records.active != nil { path.append(.cardio); return }
                    if store.data?.inProgress != nil { path.append(.active); return }
                    Task {
                        do { try await store.startWorkout(routineID: nil); path.append(.active) }
                        catch { strengthError = error.localizedDescription }
                    }
                } label: {
                    Text("루틴 없이 운동 시작").frame(maxWidth: .infinity, minHeight: 48)
                        .background(Color.fitnessAction, in: RoundedRectangle(cornerRadius: 14))
                        .foregroundStyle(Color.fitnessOnAction)
                }
                .accessibilityIdentifier("start-free-workout")
                .disabled(store.isWorking)
                Divider()
                Button { expandingRoutine.toggle() } label: {
                    Text(expandingRoutine ? "새 루틴 만들기 닫기" : "새 루틴 만들기")
                        .frame(maxWidth: .infinity, minHeight: 44)
                        .contentShape(Rectangle())
                        .foregroundStyle(Color.accentColor)
                }
                .disabled(store.isWorking)
                if expandingRoutine {
                    TextField("새 루틴 이름", text: $newRoutineName)
                        .padding(16)
                        .background(Color.fitnessSurface, in: RoundedRectangle(cornerRadius: 14))
                        .accessibilityIdentifier("quick-routine-name")
                        .disabled(store.isWorking)
                    Button {
                        Task {
                            do {
                                try await store.saveRoutine(WorkoutRoutine(name: newRoutineName, exercises: []))
                                newRoutineName = ""
                                expandingRoutine = false
                            } catch { strengthError = error.localizedDescription }
                        }
                    } label: {
                        Text("루틴 만들기").frame(maxWidth: .infinity, minHeight: 48)
                            .background(Color.fitnessAction, in: RoundedRectangle(cornerRadius: 14))
                            .foregroundStyle(Color.fitnessOnAction)
                    }
                    .disabled(store.isWorking || newRoutineName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    .accessibilityIdentifier("quick-routine-save")
                }
                Button {
                    if cardio.records.active != nil { path.append(.cardio) }
                    else if store.data?.inProgress != nil { path.append(.active) }
                    else { enteringPastWorkout = true }
                } label: {
                    Text("지난 운동 수동 등록").frame(maxWidth: .infinity, minHeight: 48)
                        .background(Color.fitnessSurface, in: RoundedRectangle(cornerRadius: 14))
                }
            }
            .buttonStyle(.plain)
            .padding(20)
        }
        .background(Color.fitnessBackground)
        .navigationTitle("")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Button { creatingRoutine = true } label: { Label("루틴 만들기", systemImage: "plus") }
                    .accessibilityIdentifier("create-routine")
            }
        }
        .sheet(isPresented: $creatingRoutine) { RoutineEditor(routine: nil) }
        .sheet(isPresented: $enteringPastWorkout) {
            PastStrengthEntry {
                enteringPastWorkout = false
                path.append(.active)
            }
        }
        .workoutError($strengthError)
    }
}

/// The tab controller owns the bar even when a nested workout screen hosts UIKit or Compose.
private struct NativeProductTabs<Page: View>: UIViewControllerRepresentable {
    let selected: ProductTab
    let barHidden: Bool
    let icon: (ProductTab) -> String
    let select: (ProductTab) -> Void
    let page: (ProductTab) -> Page

    func makeCoordinator() -> Coordinator { Coordinator(select: select) }

    func makeUIViewController(context: Context) -> UITabBarController {
        let controller = UITabBarController()
        // The linked iOS 26+ SDK supplies the floating Liquid Glass tab bar.
        // Keep all four destinations visible when the user scrolls.
        if #available(iOS 26.0, *) { controller.tabBarMinimizeBehavior = .never }
        controller.tabBar.tintColor = UIColor(Color.fitnessAction)
        controller.viewControllers = ProductTab.companion.ordered.enumerated().map { index, tab in
            let host = UIHostingController(rootView: page(tab))
            host.tabBarItem = UITabBarItem(title: tab.label, image: UIImage(systemName: icon(tab)), tag: index)
            return host
        }
        controller.delegate = context.coordinator
        return controller
    }

    func updateUIViewController(_ controller: UITabBarController, context: Context) {
        context.coordinator.select = select
        let tabs = ProductTab.companion.ordered
        for (tab, child) in zip(tabs, controller.viewControllers ?? []) {
            (child as? UIHostingController<Page>)?.rootView = page(tab)
        }
        if let index = tabs.firstIndex(of: selected), controller.selectedIndex != index {
            controller.selectedIndex = index
        }
        if #available(iOS 18, *) {
            if controller.isTabBarHidden != barHidden { controller.setTabBarHidden(barHidden, animated: false) }
        } else if controller.tabBar.isHidden != barHidden {
            controller.tabBar.isHidden = barHidden
            controller.view.setNeedsLayout()
        }
    }

    final class Coordinator: NSObject, UITabBarControllerDelegate {
        var select: (ProductTab) -> Void
        init(select: @escaping (ProductTab) -> Void) { self.select = select }

        func tabBarController(_ tabBarController: UITabBarController, didSelect viewController: UIViewController) {
            guard let index = tabBarController.viewControllers?.firstIndex(of: viewController) else { return }
            select(ProductTab.companion.ordered[index])
        }
    }
}

private struct RoutineView: View {
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var store: WorkoutStore
    @State private var addingExercises = false
    @State private var showingActions = false
    @State private var editing = false
    @State private var renaming = false
    @State private var deleting = false
    @State private var error: String?
    let routineID: UUID
    let openWorkout: () -> Void

    var body: some View {
        if let routine = store.data?.routines.first(where: { $0.id == routineID }) {
            routineList(routine)
        }
    }

    private func routineList(_ routine: WorkoutRoutine) -> some View {
        List {
            Text("\(routine.exercises.count)개 종목")
                .font(.subheadline).foregroundStyle(Color.fitnessMuted)
                .listRowBackground(Color.clear)
                .listRowInsets(EdgeInsets())
            Section {
                if routine.exercises.isEmpty {
                    Text(RoutinePreview.shared.needsExerciseMessage).foregroundStyle(Color.fitnessMuted)
                }
                ForEach(Array(routine.exercises.enumerated()), id: \.element.id) { index, row in
                    NavigationLink {
                        RoutineExerciseRecords(exercise: row)
                    } label: {
                        HStack(spacing: 10) {
                            FitnessExerciseThumbnail(id: row.fitnessImageID)
                                .frame(width: 70, height: 64)
                            VStack(alignment: .leading, spacing: 5) {
                                Text(row.displayName).font(.headline)
                                Text(row.fitnessMetadata).font(.subheadline).foregroundStyle(Color.fitnessMuted)
                                Text("\(index + 1)번째 종목 · 기록 보기").font(.subheadline).foregroundStyle(Color.fitnessMuted)
                            }
                        }
                        .padding(.vertical, 6)
                    }
                    .accessibilityLabel(row.displayName)
                    .accessibilityValue(row.fitnessMetadata)
                    .listRowBackground(Color.fitnessSurface)
                }
            } header: {
                Text("운동 종목").font(.title3.bold()).foregroundStyle(.primary)
                    .listRowInsets(EdgeInsets())
            }
            Button { addingExercises = true } label: {
                Text("종목 추가").font(.headline).frame(maxWidth: .infinity, minHeight: 44)
            }
            .foregroundStyle(.primary)
            .listRowBackground(Color.fitnessSurface)
            .accessibilityIdentifier("add-catalog-exercise")
        }
        .strengthPage()
        .safeAreaInset(edge: .bottom) {
            Group {
                if store.data?.inProgress != nil {
                    Button("진행 중 운동 계속", action: openWorkout)
                } else {
                    Button("이 루틴으로 시작", action: start)
                        .disabled(!RoutinePreview.shared.canStart(exerciseCount: Int32(clamping: routine.exercises.count)))
                        .accessibilityIdentifier("start-workout")
                }
            }
            .disabled(store.isWorking)
            .buttonStyle(StrengthStartButton())
            .padding(.horizontal, 20).padding(.vertical, 12)
            .background(Color.fitnessBackground)
        }
        .navigationTitle(routine.name)
        .navigationBarTitleDisplayMode(.large)
        .toolbar(.visible, for: .navigationBar)
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Button("더보기") { showingActions = true }
                    .accessibilityIdentifier("routine-management")
                    .disabled(store.isWorking || renaming)
                    .confirmationDialog("루틴 관리", isPresented: $showingActions) {
                        Button("이름 변경") { renaming = true }
                        Button("종목 편집") { editing = true }
                        Button("복사") {
                            Task {
                                do { try await store.copyRoutine(routine.id); dismiss() }
                                catch { self.error = error.localizedDescription }
                            }
                        }
                        Button("삭제", role: .destructive) { deleting = true }
                        Button("취소", role: .cancel) {}
                    }
            }
        }
        .sheet(isPresented: $addingExercises) {
            NavigationStack {
                RoutineCatalogController(onSaved: { addingExercises = false }) { ids in
                    try await store.appendCatalogExercises(to: routine.id, ids: ids)
                }
                    .navigationTitle("종목 추가")
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button("닫기") { addingExercises = false }.disabled(store.isWorking)
                        }
                    }
                    .interactiveDismissDisabled(store.isWorking)
            }
        }
        .sheet(isPresented: $editing) { RoutineEditor(routine: routine) }
        .alert("루틴을 삭제할까요?", isPresented: $deleting) {
            Button("취소", role: .cancel) {}
            Button("루틴 삭제", role: .destructive) {
                Task {
                    do { try await store.deleteRoutine(routine.id); dismiss() }
                    catch { self.error = error.localizedDescription }
                }
            }
        } message: { Text("이미 저장된 운동 기록은 유지됩니다.") }
        .overlay {
            if renaming {
                RoutineRenameController(routine: routine, store: store, onDismiss: { renaming = false })
            }
        }
        .workoutError($error)
    }

    private func start() {
        Task {
            do {
                try await store.startWorkout(routineID: routineID)
                openWorkout()
            } catch { self.error = error.localizedDescription }
        }
    }
}

struct RoutineCatalogController: UIViewControllerRepresentable {
    @EnvironmentObject private var store: WorkoutStore
    var singleSelection = false
    var allowed: (OrdinaryExerciseCatalog.Entry) -> Bool = { _ in true }
    var alreadyAdded: (OrdinaryExerciseCatalog.Entry) -> Bool = { _ in false }
    let onSaved: () -> Void
    let save: ([String]) async throws -> Void

    func makeUIViewController(context: Context) -> UIViewController {
        let entries = OrdinaryExerciseCatalog.entries.filter(allowed)
        let addedIDs = Set(entries.filter(alreadyAdded).map { $0.metadata.id })
        let choices = entries.map {
            CatalogChoice(id: $0.metadata.id, name: $0.name, displayName: $0.displayName, englishName: $0.englishName,
                          bodyPartId: $0.metadata.bodyPart, primaryPartId: $0.primaryPartID,
                          primaryPartLabel: $0.metadata.primaryPart, equipmentVariant: $0.equipmentVariant,
                          familyId: $0.familyID, familyName: $0.familyName, familyEnglishName: $0.familyEnglishName,
                          aliases: $0.aliases, exactAliases: $0.exactAliases)
        }
        let recent = store.data?.lastPerformedAtByCanonicalPreset() ?? [:]
        return IosCatalogPickerKt.makeCatalogPickerViewController(
            catalog: choices, recent: recent, alreadyAddedIds: addedIDs,
            familyImageIds: OrdinaryExerciseCatalog.familyImageIDs, singleSelection: singleSelection, onSaved: onSaved
        ) { ids, reply in
            Task { @MainActor in
                do {
                    try await save(ids)
                    reply.finish(error: nil)
                } catch { reply.finish(error: error.localizedDescription) }
            }
        }
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

private struct RoutineRenameController: UIViewControllerRepresentable {
    let routine: WorkoutRoutine
    let store: WorkoutStore
    let onDismiss: () -> Void

    func makeUIViewController(context: Context) -> UIViewController {
        IosRoutineRenameKt.makeRoutineRenameViewController(routineId: routine.id.uuidString, name: routine.name,
            onDismiss: onDismiss, onSave: { name, reply in
                Task { @MainActor in
                    do {
                        try await store.renameRoutine(id: routine.id, name: name)
                        reply.finish(error: nil)
                    } catch { reply.finish(error: error.localizedDescription) }
                }
            })
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

private struct RoutineEditor: View {
    @EnvironmentObject private var store: WorkoutStore
    @Environment(\.dismiss) private var dismiss
    @State private var draft: WorkoutRoutine
    @State private var catalogOpen = false
    @State private var manualOpen = false
    @State private var error: String?
    let routine: WorkoutRoutine?

    init(routine: WorkoutRoutine?) {
        self.routine = routine
        _draft = State(initialValue: routine ?? WorkoutRoutine(name: "", exercises: [RoutineExercise(name: "")]))
    }

    var body: some View {
        NavigationStack {
            Form {
                if let error { Text(error).foregroundStyle(.red) }
                if routine == nil {
                    Section("루틴") {
                        TextField("루틴 이름", text: $draft.name)
                            .accessibilityIdentifier("routine-name")
                    }
                }
                Section("종목") {
                    ForEach(draft.exercises.map(\.id), id: \.self) { id in
                        TextField("종목 이름", text: Binding(
                            get: { draft.exercises.first { $0.id == id }?.name ?? "" },
                            set: { value in
                                if let index = draft.exercises.firstIndex(where: { $0.id == id }) {
                                    draft.exercises[index].name = value
                                }
                            }
                        ))
                            .autocorrectionDisabled()
                            .accessibilityIdentifier("exercise-name")
                    }
                    .onDelete { draft.exercises.remove(atOffsets: $0) }
                    .onMove { draft.exercises.move(fromOffsets: $0, toOffset: $1) }
                    Button("카탈로그에서 선택") { catalogOpen = true }
                    Button("부위·장비를 지정해 직접 추가") { manualOpen = true }
                    Button {
                        draft.exercises.append(RoutineExercise(name: ""))
                    } label: {
                        Label("종목 추가", systemImage: "plus")
                    }
                }
            }
            .scrollDismissesKeyboard(.interactively)
            .strengthPage()
            .navigationTitle(routine == nil ? "루틴 만들기" : "종목 편집")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .bottomBar) {
                    if draft.exercises.count > 1 { EditButton() }
                }
                ToolbarItem(placement: .cancellationAction) {
                    Button("취소") { dismiss() }.disabled(store.isWorking)
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button("저장", action: save)
                        .disabled(store.isWorking)
                        .accessibilityIdentifier("save-routine")
                }
            }
        }
        .interactiveDismissDisabled(store.isWorking)
        .sheet(isPresented: $catalogOpen) {
            CatalogSheet(onClose: { catalogOpen = false }) {
                RoutineCatalogController(onSaved: { catalogOpen = false }) { ids in
                    let rows = try RoutineExercise.selected(ids)
                    draft.exercises.removeAll { $0.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
                    draft.exercises.append(contentsOf: rows)
                }
            }
        }
        .sheet(isPresented: $manualOpen) {
            ManualStrengthEntry { row in
                draft.exercises.removeAll { $0.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
                draft.exercises.append(row)
            }
        }
    }

    private func save() {
        Task {
            do {
                if let routine {
                    try await store.updateRoutineExercises(id: routine.id, exercises: draft.exercises)
                } else {
                    var newRoutine = draft
                    newRoutine.exercises.removeAll { $0.name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
                    try await store.saveRoutine(newRoutine)
                }
                dismiss()
            } catch { self.error = error.localizedDescription }
        }
    }
}

private struct ActiveWorkoutView: View {
    @EnvironmentObject private var store: WorkoutStore
    @StateObject private var editors = ExerciseEditorSessions()
    @State private var confirmingDiscard = false
    @State private var catalogTask: SessionCatalogTask?
    @State private var manualEntry = false
    @State private var openedExerciseID: UUID?
    @State private var removing: LoggedExercise?
    @State private var error: String?
    let leaveWorkout: (UUID?) -> Void

    var body: some View {
        if let workout = store.data?.inProgress {
            exerciseList(workout)
        }
    }

    private func exerciseList(_ workout: LoggedWorkout) -> some View {
        let snapshot = workout.sessionSnapshot(in: store.data?.history ?? [])
        let groups = WorkoutSummaryPresentationKt.workoutSessionGroupLabels(exercises: snapshot.exercises)
        return List {
            SessionProgress(workout: workout)
                .listRowBackground(Color.clear)
                .listRowInsets(EdgeInsets())
            Section {
                if workout.exercises.isEmpty {
                    Text("종목을 추가해 운동을 기록하세요.").foregroundStyle(Color.fitnessMuted)
                        .listRowBackground(Color.fitnessSurface)
                }
                ForEach(workout.exercises) { exercise in
                    Button { openedExerciseID = exercise.id } label: {
                        SessionExerciseRow(exercise: exercise, group: groups[exercise.id.uuidString])
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("\(exercise.name), \(exercise.sets.filter(\.isCompleted).count)/\(exercise.sets.count)세트")
                    .accessibilityIdentifier("exercise-\(exercise.name)")
                    .listRowBackground(Color.fitnessSurface)
                    .swipeActions {
                        Button("삭제", role: .destructive) { removing = exercise }
                        Button("교체") { catalogTask = .replace(exercise.id) }
                    }
                }
            } header: {
                Text("운동 종목").font(.title3.bold()).foregroundStyle(.primary)
                    .listRowInsets(EdgeInsets())
            }
            SessionFacts(workout: workout)
                .listRowBackground(Color.clear)
                .listRowInsets(EdgeInsets())
            if workout.routineID != nil {
                WorkoutSessionSectionView(snapshot: snapshot, section: .routine)
                    .listRowBackground(Color.clear)
                    .listRowInsets(EdgeInsets())
            }
            Section {
                WorkoutRecordWatchButton(workout: workout)
                Button("운동 직접 입력") { manualEntry = true }
                WorkoutSessionNote(workoutID: workout.id)
            }
            .listRowBackground(Color.fitnessSurface)
            WorkoutSessionSectionView(snapshot: snapshot, section: .volume)
                .listRowBackground(Color.clear)
                .listRowInsets(EdgeInsets())
        }
        .strengthPage()
        .safeAreaInset(edge: .bottom) { WorkoutRestBanner(workoutID: workout.id) }
        .navigationTitle(workout.title)
        .navigationBarTitleDisplayMode(.large)
        .toolbar(.visible, for: .navigationBar)
        .navigationDestination(isPresented: Binding(get: { openedExerciseID != nil }, set: { if !$0 { openedExerciseID = nil } })) {
            if let openedExerciseID {
                ActiveExerciseDestination(workoutID: workout.id, exerciseID: openedExerciseID, editors: editors)
            }
        }
        .sheet(item: $catalogTask) { task in
            CatalogSheet(onClose: { catalogTask = nil }) {
                RoutineCatalogController(singleSelection: task.target != nil, alreadyAdded: { entry in
                    let choice = RoutineExercise(name: entry.name, catalog: entry.metadata)
                    return workout.containsExercise(choice, replacing: task.target)
                }, onSaved: { catalogTask = nil }) { ids in
                    let rows = try RoutineExercise.selected(ids)
                    if let id = task.target, let row = rows.first {
                        try await store.replaceExercise(id, in: workout.id, with: row)
                    } else { try await store.addExercises(rows, to: workout.id) }
                }
            }
        }
        .sheet(isPresented: $manualEntry) {
            ManualStrengthEntry { row in try await store.addExercises([row], to: workout.id) }
        }
        .alert("이 종목을 삭제할까요?", isPresented: Binding(get: { removing != nil }, set: { if !$0 { removing = nil } }),
               presenting: removing) { row in
            Button("취소", role: .cancel) {}
            Button("삭제", role: .destructive) {
                Task {
                    do { try await store.removeExercise(row.id, from: workout.id) }
                    catch { self.error = error.localizedDescription }
                }
            }
        } message: { _ in Text("이 종목의 세트 기록도 현재 세션에서 함께 삭제됩니다.") }
        .toolbar {
            ToolbarItem(placement: .navigationBarTrailing) {
                HStack(spacing: 8) {
                    Button(role: .destructive) { confirmingDiscard = true } label: {
                        Image(systemName: "xmark.circle").frame(minWidth: 44, minHeight: 44)
                    }
                    .foregroundStyle(.red)
                    .accessibilityLabel("진행 중 운동 삭제")
                    .disabled(store.isWorking)
                    Button { catalogTask = .add } label: {
                        Text("종목 추가")
                            .frame(minWidth: 44, minHeight: 44)
                            .contentShape(Rectangle())
                    }
                    .accessibilityIdentifier("workout-add-exercise")
                    .disabled(store.isWorking)
                    Button { endWorkout(id: workout.id, completed: true) } label: {
                        Text("완료").bold().frame(minWidth: 44, minHeight: 44)
                    }
                    .disabled(store.isWorking || workout.setCount == 0)
                    .accessibilityLabel("운동 완료")
                    .accessibilityIdentifier("finish-workout")
                }
                .font(.subheadline)
                .fixedSize(horizontal: true, vertical: false)
            }
        }
        .confirmationDialog("진행 중 운동을 삭제할까요?", isPresented: $confirmingDiscard, titleVisibility: .visible) {
            Button("운동 삭제", role: .destructive) { endWorkout(id: workout.id, completed: false) }
        } message: {
            Text("이 운동에서 저장한 세트가 삭제됩니다.")
        }
        .workoutError($error)
    }

    private func endWorkout(id: UUID, completed: Bool) {
        Task {
            do {
                if completed {
                    try await store.finishWorkout(id: id)
                } else {
                    try await store.discardWorkout(id: id)
                }
                leaveWorkout(completed ? id : nil)
            } catch { self.error = error.localizedDescription }
        }
    }
}

private final class ExerciseEditorSessions: ObservableObject {
    private var editors: [UUID: IosSetEditorHost] = [:]

    func host(for id: UUID) -> IosSetEditorHost {
        if let existing = editors[id] { return existing }
        let editor = IosSetEditorHost(decimalSeparator: Locale.current.decimalSeparator ?? ".")
        editors[id] = editor
        return editor
    }
}

/// A group advances inside the visible editor; Back always returns to the session's exercise list.
private struct ActiveExerciseDestination: View {
    @EnvironmentObject private var store: WorkoutStore
    @State private var exerciseID: UUID
    @State private var showingOptions = false
    let workoutID: UUID
    let editors: ExerciseEditorSessions

    init(workoutID: UUID, exerciseID: UUID, editors: ExerciseEditorSessions) {
        self.workoutID = workoutID
        self.editors = editors
        _exerciseID = State(initialValue: exerciseID)
    }

    var body: some View {
        Group {
            if let workout = store.data?.inProgress, workout.id == workoutID,
               let exercise = workout.exercises.first(where: { $0.id == exerciseID }) {
                ExerciseSetEditor(workoutID: workoutID, exerciseID: exerciseID, host: editors.host(for: exerciseID),
                                  showingOptions: showingOptions, selectExercise: { id in
                                      guard !store.isWorking, workout.exercises.contains(where: { $0.id == id }) else { return }
                                      exerciseID = id
                                  })
                    .id(exerciseID)
                    .navigationTitle(showingOptions ? "세트·운동 설정" : exercise.name)
                    .navigationBarTitleDisplayMode(.inline)
                    .navigationBarBackButtonHidden(showingOptions)
                    .safeAreaInset(edge: .bottom) {
                        if !showingOptions { WorkoutRestBanner(workoutID: workoutID) }
                    }
                    .toolbar {
                        ToolbarItem(placement: .primaryAction) {
                            Button(showingOptions ? "닫기" : "운동 설정") { showingOptions.toggle() }
                                .disabled(store.isWorking)
                        }
                    }
            }
        }
        .onChange(of: store.latestSetAdvance) { event in
            if let event, event.workoutID == workoutID, event.fromExerciseID == exerciseID {
                exerciseID = event.toExerciseID
            }
        }
    }
}

private struct ExerciseSetEditor: View {
    @EnvironmentObject private var store: WorkoutStore
    @State private var error: String?
    let workoutID: UUID
    let exerciseID: UUID
    let host: IosSetEditorHost
    let showingOptions: Bool
    let selectExercise: (UUID) -> Void

    var body: some View {
        if let workout = store.data?.inProgress, workout.id == workoutID,
           let exercise = workout.exercises.first(where: { $0.id == exerciseID }) {
            SetTableController(store: store, workout: workout, exercise: exercise, host: host,
                               showingOptions: showingOptions, selectExercise: selectExercise)
                .task {
                    // A session saved by an earlier build may have no first row yet.
                    if exercise.sets.isEmpty {
                        do { try await store.addSet(workoutID: workoutID, exerciseID: exerciseID, onlyIfEmpty: true) }
                        catch { self.error = error.localizedDescription }
                    }
                }
                .workoutError($error)
        }
    }
}

private struct SetTableController: UIViewControllerRepresentable {
    let store: WorkoutStore
    // Session notes and linked partners can change without changing this exercise.
    // Pass the value so SwiftUI updates the embedded editor for those writes too.
    let workout: LoggedWorkout
    let exercise: LoggedExercise
    let host: IosSetEditorHost
    let showingOptions: Bool
    let selectExercise: (UUID) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(store: store, workoutID: workout.id, exerciseID: exercise.id)
    }

    func makeUIViewController(context: Context) -> UIViewController {
        let structure = context.coordinator.structure
        let history = (store.data ?? WorkoutData()).activeHistory(for: exercise, in: workout)
        return host.controller(storage: context.coordinator, options: structure.host, structure: structure,
                               history: history) { value in
            if let id = UUID(uuidString: value) { selectExercise(id) }
        }
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {
        if host.showingOptions != showingOptions {
            controller.view.endEditing(true)
            host.showingOptions = showingOptions
        }
        let rows = exercise.sets.map { set in
            let state = exercise.loadState(for: set)
            let kg = set.canonicalLoadKg(state: state, recordType: exercise.recordTypeID)
            let load = (set.inputUnitMissing == true ? nil : set.inputWeight) ?? kg.map { set.unit.sharedUnit.fromKg(kilograms: $0) }
            let weight = load.map {
                $0.formatted(.number.grouping(.never).precision(.fractionLength(0...1)))
            } ?? ""
            return IosSetRow(id: set.id.uuidString, unit: set.unit.sharedUnit, weight: weight,
                reps: set.reps.map { String($0) } ?? "", rir: set.rir.map { String($0) } ?? "",
                completed: set.isCompleted, storedLoad: set.inputWeight.map { KotlinDouble(value: $0) },
                storedKg: kg.map { KotlinDouble(value: $0) },
                duration: set.durationSeconds.map { String($0) } ?? "", loadStateId: state, setTypeId: set.setTypeID)
        }
        host.update(rows: rows, recordType: exercise.recordTypeID, allowedLoadStates: exercise.catalog?.allowedLoadStates ?? [])
        host.updatePresentation(name: exercise.name, imageId: exercise.presentation.fitnessImageID ?? "",
                                metadata: exercise.presentation.fitnessMetadata)
        context.coordinator.structure.host.update(
            members: workout.structureMembers, setup: exercise.setupNote ?? "",
            condition: workout.sessionNote ?? "",
            restSeconds: exercise.restSeconds.map { KotlinInt(value: Int32(clamping: $0)) })
    }

    @MainActor final class Coordinator: NSObject, IosSetEditorStorage {
        let structure: StructureController.Coordinator
        let store: WorkoutStore
        let workoutID: UUID
        let exerciseID: UUID

        init(store: WorkoutStore, workoutID: UUID, exerciseID: UUID) {
            structure = StructureController.Coordinator(store: store, workoutID: workoutID, exerciseID: exerciseID)
            self.store = store
            self.workoutID = workoutID
            self.exerciseID = exerciseID
        }

        nonisolated func add(reply: IosSetWriteReply) {
            Task { @MainActor in
                do {
                    try await store.addSet(workoutID: workoutID, exerciseID: exerciseID)
                    reply.finish(error: nil)
                } catch { reply.finish(error: error.localizedDescription) }
            }
        }

        nonisolated func remove(id: String, reply: IosSetWriteReply) {
            Task { @MainActor in
                do {
                    guard let uuid = UUID(uuidString: id) else { throw WorkoutError.workoutUnavailable }
                    try await store.removeSet(id: uuid, workoutID: workoutID, exerciseID: exerciseID)
                    reply.finish(error: nil)
                } catch { reply.finish(error: error.localizedDescription) }
            }
        }

        nonisolated func save(id: String, entry: WorkoutSetInput, unit: MassUnit, reply: IosSetWriteReply) {
            Task { @MainActor in
                do {
                    guard let uuid = UUID(uuidString: id), let workout = store.data?.inProgress, workout.id == workoutID,
                          let exercise = workout.exercises.first(where: { $0.id == exerciseID }),
                          let original = exercise.sets.first(where: { $0.id == uuid }) else { throw WorkoutError.workoutUnavailable }
                    let timed = exercise.recordTypeID == "time" || exercise.recordTypeID == "weight_time"
                    let set = LoggedSet(id: uuid, unit: unit == .lb ? .lb : .kg,
                        inputWeight: entry.inputLoadValue?.doubleValue, weightKg: entry.weightKg?.doubleValue,
                        reps: timed ? original.reps : entry.reps?.int32Value, rir: timed ? original.rir : entry.rir?.intValue,
                        completed: entry.completed, durationSeconds: timed ? entry.durationSeconds?.int32Value : original.durationSeconds,
                        assistedWeightKg: entry.assistedWeightKg?.doubleValue, addedWeightKg: entry.addedWeightKg?.doubleValue,
                        loadStateID: entry.loadState?.id, distanceMeters: original.distanceMeters, restSeconds: original.restSeconds,
                        inputUnitMissing: entry.inputLoadUnit == nil ? original.inputUnitMissing : nil)
                    try await store.saveSet(set, workoutID: workoutID, exerciseID: exerciseID)
                    reply.finish(error: nil)
                } catch { reply.finish(error: error.localizedDescription) }
            }
        }
    }
}

// Match the Android Monday-first grid. Use local Gregorian days so imported day strings
// stay on their original dates even when the source workout had no time of day.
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
        let leading = (gregorian.component(.weekday, from: first) + 5) % 7
        let count = gregorian.range(of: .day, in: .month, for: first)!.count
        let cells = ((leading + count + 6) / 7) * 7
        days = (0..<cells).map { index in
            let date = gregorian.date(byAdding: .day, value: index - leading, to: first)!
            return Day(id: formatter.string(from: date), date: date,
                number: gregorian.component(.day, from: date),
                inMonth: (leading..<(leading + count)).contains(index))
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
        let detail = [today ? "오늘" : nil, workout ? "운동" : nil, meal ? "식단" : nil, weight ? "체중" : nil]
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

private struct WorkoutHistoryView: View {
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
        let records = filterDate ? selected : grouped.keys.sorted(by: >).flatMap { grouped[$0] ?? [] }
        let localWeights = weightSnapshot?.records ?? []
        let weightDays = weightSnapshot.map { Set($0.records.map(\.day)) }
        let weightRows = weightSnapshot?.rows(date: month.selectedKey, unit: IosDisplaySettings.shared.unit) ?? []
        let local = (store.data.map { MemoRecord.workouts($0, cardio: cardio.records.history, includeImports: true) } ?? []) + localWeights
        let remote = MemoProtocol.shared.additionalRecords(local: local, remote: memo.records)
        let remoteDay = remote.filter { $0.day == month.selectedKey }
        let allWeights = (weightDays ?? []).union(remote.filter { $0.kind == "weight" }.map(\.day))
        Group {
          if section != .history {
            RecordInsightsView(section: section, records: local + remote, date: $date,
                               workouts: store.data?.history ?? []) { weightRevision += 1 }
          } else {
           List {
            RecordCalendar(month: month, workoutDays: Set(grouped.keys).union(remote.filter(\.isWorkout).map(\.day)),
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
            if records.isEmpty && !remoteDay.contains(where: \.isWorkout) {
                Text(filterDate ? "선택한 날의 운동 기록이 없습니다." : "완료한 운동이 여기에 표시됩니다.")
                    .foregroundStyle(Color.fitnessMuted)
            }
            ForEach(records) { entry in
                historyLink(entry)
                    .swipeActions {
                        Button("운동 기록 삭제", role: .destructive) { deleting = entry }
                    }
            }
        }
        .scrollContentBackground(.hidden)
        .background(Color.fitnessBackground)
          }
        }
        .safeAreaInset(edge: .top) {
            VStack(spacing: 0) {
                RecordSectionBar(selection: $section)
                if choosingRecordKind && section == .history { addActions(day: month.selectedKey) }
            }
        }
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
            if let pendingDayWeight {
                bodyEntry = pendingDayWeight
                self.pendingDayWeight = nil
            }
        }) {
            dayDetails(month.selectedKey, records: selected, remote: remoteDay, weights: weightRows)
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

    private func dayDetails(_ key: String, records: [WorkoutHistoryRecord], remote: [MemoRecord],
                            weights: [BodyWeightRow]) -> some View {
        NavigationStack {
            List {
                Section(key) {
                    if records.isEmpty && !remote.contains(where: \.isWorkout) { Text("운동 기록이 없습니다.").foregroundStyle(Color.fitnessMuted) }
                    ForEach(records) { entry in
                        historyLink(entry)
                            .swipeActions {
                                Button("운동 기록 삭제", role: .destructive) {
                                    pendingDayDeletion = entry
                                    showDay = false
                                }
                            }
                    }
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
            .navigationDestination(for: UUID.self) { id in
                if let workout = store.data?.history.first(where: { $0.id == id }) {
                    WorkoutHistoryDetail(workout: workout)
                }
            }
        }
        .presentationDetents([.medium, .large])
    }

    @ViewBuilder private func historyLink(_ entry: WorkoutHistoryRecord) -> some View {
        switch entry {
        case .strength(let workout):
            NavigationLink(value: workout.id) {
                rowLabel(workout.title, "\(workout.recordDayLabel) · \(workout.setCount)세트")
            }
            .accessibilityIdentifier("history-\(workout.title)")
        case .cardio(let record):
            NavigationLink {
                CardioSummaryView(record: record, tracker: cardio)
            } label: {
                rowLabel(record.title, record.sourceDate ?? record.startedAt.formatted(date: .abbreviated, time: .shortened))
            }
            .accessibilityIdentifier("cardio-history-" + record.id.uuidString)
        }
    }

    private func rowLabel(_ title: String, _ detail: String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title)
            Text(detail).font(.subheadline).foregroundStyle(Color.fitnessMuted)
        }
    }

}

struct WorkoutHistoryDetail: View {
    @EnvironmentObject private var store: WorkoutStore
    @State private var linking: LoggedExercise?
    private let initialWorkout: LoggedWorkout
    @State private var exerciseID: UUID?

    init(workout: LoggedWorkout, exerciseID: UUID? = nil) {
        self.initialWorkout = workout
        _exerciseID = State(initialValue: exerciseID)
    }

    private var workout: LoggedWorkout {
        store.data?.history.first(where: { $0.id == initialWorkout.id }) ?? initialWorkout
    }

    var body: some View {
        let snapshot = workout.sessionSnapshot(in: store.data?.history ?? [])
        let groups = WorkoutSummaryPresentationKt.workoutSessionGroupLabels(exercises: snapshot.exercises)
        return ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                SessionFacts(workout: workout)
                if exerciseID == nil {
                    WorkoutRecordWatchButton(workout: workout).frame(minHeight: 44)
                    if !snapshot.recentVolumes.isEmpty {
                        WorkoutSessionSectionView(snapshot: snapshot, section: .volume)
                    }
                }
                if let end = workout.recordedEnd {
                    LabeledContent("완료 시간", value: end.formatted()).font(.subheadline)
                }
                if let memo = workout.importSource?.memo {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("운동 메모").font(.subheadline).foregroundStyle(Color.fitnessMuted)
                        Text(memo)
                    }
                    .accessibilityElement(children: .combine)
                }
                if let condition = workout.sessionNote, !condition.isEmpty {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("당일 컨디션").font(.subheadline).foregroundStyle(Color.fitnessMuted)
                        Text(condition)
                    }
                    .accessibilityElement(children: .combine)
                }
                Text("운동 종목").font(.title3.bold()).padding(.top, 14)
                ForEach(workout.exercises.filter {
                    (exerciseID == nil || $0.id == exerciseID) && $0.sets.contains(where: \.isCompleted)
                }) { exercise in
                    exerciseCard(exercise, group: groups[exercise.id.uuidString])
                }
                if let exerciseID {
                    exerciseNavigation(exerciseID)
                } else if workout.routineID != nil {
                    WorkoutSessionSectionView(snapshot: snapshot, section: .routine)
                }
            }
            .padding(20)
        }
        .background(Color.fitnessBackground)
        .navigationTitle(workout.exercises.first(where: { $0.id == exerciseID })?.name ?? workout.title)
        .navigationBarTitleDisplayMode(.large)
        .toolbar(.visible, for: .navigationBar)
        .sheet(item: $linking) { exercise in
            CatalogSheet(onClose: { linking = nil }) {
                RoutineCatalogController(singleSelection: true, allowed: {
                    ($0.metadata.recordType ?? "weight_reps") == exercise.recordTypeID
                }, onSaved: { linking = nil }) { ids in
                    let rows = try RoutineExercise.selected(ids)
                    try await store.linkCompletedExercise(exercise.id, in: workout.id, to: rows[0])
                }
            }
        }
    }

    @ViewBuilder private func exerciseNavigation(_ id: UUID) -> some View {
        let ids = workout.exercises.filter { $0.sets.contains(where: \.isCompleted) }.map { $0.id.uuidString }
        let nearby = WorkoutExerciseHistoryRules.shared.neighbors(exerciseIds: ids, activeId: id.uuidString)
        if ids.count > 1 {
            HStack {
                Button("이전 종목") { exerciseID = nearby.previous.flatMap(UUID.init(uuidString:)) }
                    .disabled(nearby.previous == nil)
                Button("다음 종목") { exerciseID = nearby.next.flatMap(UUID.init(uuidString:)) }
                    .disabled(nearby.next == nil)
            }
            .buttonStyle(.bordered)
            .frame(minHeight: 44)
        }
    }

    private func exerciseCard(_ exercise: LoggedExercise, group: String?) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            SessionExerciseHeading(exercise: exercise, group: group)
            if let setup = exercise.setupNote, !setup.isEmpty {
                LabeledContent("당시 기구 설정", value: setup)
            }
            ForEach(Array(exercise.sets.enumerated()).filter { $0.element.isCompleted }, id: \.element.id) { index, set in
                Divider()
                SetRow(number: set.sourceIndex ?? (index + 1), set: set, exercise: exercise)
            }
            NavigationLink {
                RoutineExerciseRecords(exercise: exercise.presentation, through: workout.id)
            } label: {
                Label("종목 기록 및 변화", systemImage: "chart.xyaxis.line")
                    .frame(minHeight: 44)
            }
            .accessibilityIdentifier("exercise-history-" + exercise.id.uuidString)
            if exercise.catalog == nil {
                if let id = exercise.linkedCatalogID, let catalog = OrdinaryExerciseCatalog.byID[id] {
                    Text("연결된 정식 운동 · " + (catalog.canonicalName ?? id))
                }
                Button("정식 운동에 연결") { linking = exercise }
            }
        }
        .padding(14)
        .background(Color.fitnessSurface, in: RoundedRectangle(cornerRadius: 18))
    }
}

extension RoutineExercise {
    private var presentationCatalog: OrdinaryExerciseMetadata? {
        catalog ?? sourceExerciseID.flatMap { OrdinaryExerciseCatalog.byID[$0] }
    }
    var routineMuscle: RoutineMuscle {
        RoutineMuscle(uiPart: manualBodyPartID ?? presentationCatalog?.bodyPart ?? "",
                      primarySubPart: presentationCatalog?.primaryPart ?? "", defaultPart: presentationCatalog?.bodyPart)
    }
    var fitnessImageID: String? { presentationCatalog?.id }
    var fitnessBodyPart: String {
        IosWorkoutSummaryKt.iosExercisePart(bodyPart: manualBodyPartID ?? presentationCatalog?.bodyPart)
    }
    var fitnessMetadata: String {
        IosWorkoutSummaryKt.iosExerciseMetadata(bodyPart: manualBodyPartID ?? presentationCatalog?.bodyPart,
            primaryPart: presentationCatalog?.primaryPart, equipment: manualEquipmentID ?? presentationCatalog?.equipment,
            recordType: recordTypeID)
    }
}

extension LoggedExercise {
    var presentation: RoutineExercise {
        RoutineExercise(id: id, name: name, catalog: catalog ?? linkedCatalogID.flatMap { OrdinaryExerciseCatalog.byID[$0] },
            manualRecordType: recordTypeID, sourceExerciseID: sourceExerciseID,
            manualBodyPartID: manualBodyPartID, manualEquipmentID: manualEquipmentID)
    }
}

struct FitnessExerciseThumbnail: View {
    let id: String?

    var body: some View {
        if let id, !id.contains("/"), let image = UIImage(named: "WorkoutSummary/\(id).png") {
            Image(uiImage: image).resizable().scaledToFit().accessibilityHidden(true)
        } else {
            Image(systemName: "dumbbell").font(.title2).foregroundStyle(Color.fitnessMuted)
                .accessibilityHidden(true)
        }
    }
}

private extension View {
    func strengthPage() -> some View {
        scrollContentBackground(.hidden)
            .background(Color.fitnessBackground)
            .tint(Color.fitnessAction)
    }
}

private struct StrengthStartButton: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.font(.headline)
            .frame(maxWidth: .infinity, minHeight: 48)
            .foregroundStyle(Color.fitnessOnAction)
            .background(Color.fitnessAction, in: RoundedRectangle(cornerRadius: 14))
            .opacity(configuration.isPressed ? 0.7 : 1)
    }
}

private struct SessionProgress: View {
    let workout: LoggedWorkout

    var body: some View {
        let total = workout.exercises.reduce(0) { $0 + $1.sets.count }
        VStack(alignment: .leading, spacing: 12) {
            Text("\(workout.exercises.count)개 종목").font(.subheadline).foregroundStyle(Color.fitnessMuted)
            Label(workout.plannedEnd == nil ? "진행 중" : "지난 운동 수동 등록", systemImage: "info.circle")
                .font(.subheadline.bold()).foregroundStyle(Color.fitnessAction)
                .padding(14).frame(maxWidth: .infinity, alignment: .leading)
                .background(Color.fitnessAction.opacity(0.16), in: RoundedRectangle(cornerRadius: 15))
            VStack(alignment: .leading, spacing: 6) {
                HStack {
                    Text("세션 세트 진행").font(.subheadline.bold())
                    Spacer()
                    Text(total == 0 ? "세트 없음" : "\(workout.setCount)/\(total)").font(.subheadline)
                }
                ProgressView(value: Double(workout.setCount), total: Double(max(total, 1)))
                    .tint(Color.fitnessAction)
            }
        }
    }
}

private struct SessionExerciseHeading: View {
    let exercise: LoggedExercise
    let group: String?

    var body: some View {
        let done = exercise.sets.filter(\.isCompleted).count
        HStack(spacing: 10) {
            FitnessExerciseThumbnail(id: exercise.presentation.fitnessImageID)
                .frame(width: 70, height: 64)
            VStack(alignment: .leading, spacing: 5) {
                Text([group, exercise.name].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · ")).font(.headline)
                Text(exercise.presentation.fitnessMetadata).font(.subheadline).foregroundStyle(Color.fitnessMuted)
                Text(exercise.sets.isEmpty ? "세트 없음" : "세트 \(done)/\(exercise.sets.count)")
                    .font(.subheadline).foregroundStyle(Color.fitnessMuted)
                ProgressView(value: Double(done), total: Double(max(exercise.sets.count, 1)))
                    .tint(done > 0 && done == exercise.sets.count ? Color.green : Color.fitnessAction)
            }
        }
    }
}

private struct SessionExerciseRow: View {
    let exercise: LoggedExercise
    let group: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            SessionExerciseHeading(exercise: exercise, group: group)
            if exercise.sets.contains(where: \.isCompleted) {
                ForEach(Array(exercise.sets.enumerated()).filter { $0.element.isCompleted }, id: \.element.id) { index, set in
                    LabeledContent("\(index + 1)세트",
                        value: exercise.measurement(for: set))
                        .font(.subheadline.monospacedDigit())
                }
            } else {
                Text("완료 세트 없음").font(.subheadline).foregroundStyle(Color.fitnessMuted)
            }
        }
        .padding(.vertical, 8)
    }
}

private struct SessionFacts: View {
    let workout: LoggedWorkout

    var body: some View {
        VStack(spacing: 10) {
            if workout.completedAt != nil {
                HStack(alignment: .top, spacing: 10) {
                    fact("운동 시각", workout.recordedStart?.formatted(date: .numeric, time: .shortened) ?? workout.recordDayLabel)
                    fact("운동 종목", "\(workout.exercises.count)개")
                }
            }
            HStack(alignment: .top, spacing: 10) {
                fact("완료 세트", "\(workout.setCount)세트")
                if workout.completedAt != nil {
                    fact("총 볼륨", WorkoutDisplayNumbers.shared.withUnit(kilograms: workout.volumeKg, unit: IosDisplaySettings.shared.unit))
                } else {
                    TimelineView(.periodic(from: .now, by: 1)) { tick in
                        let elapsed = max(0, Int((workout.plannedEnd ?? tick.date).timeIntervalSince(workout.startedAt)))
                        fact(workout.plannedEnd == nil ? "경과 시간" : "운동 시간",
                             IosWorkoutSummaryKt.iosElapsedLabel(seconds: Int32(clamping: elapsed)))
                    }
                }
            }
            if let duration = workout.recordedDurationSeconds {
                LabeledContent("운동 시간", value: IosWorkoutSummaryKt.iosElapsedLabel(seconds: duration))
                    .font(.subheadline)
            }
        }
    }

    private func fact(_ title: String, _ value: String) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title).font(.subheadline).foregroundStyle(Color.fitnessMuted)
            Text(value).font(.headline.monospacedDigit())
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(Color.fitnessSurface, in: RoundedRectangle(cornerRadius: 18))
    }
}

private extension LoggedExercise {
    func measurement(for set: LoggedSet) -> String {
        let state = loadState(for: set)
        let kg = set.canonicalLoadKg(state: state, recordType: recordTypeID)
        let mass: String? = {
            if let input = set.inputWeight, set.inputUnitMissing != true { return "\(input.formatted()) \(set.unit.rawValue)" }
            return kg.map { "\($0.formatted()) kg" }
        }()
        var result = [String]()
        switch state {
        case "bodyweight": result.append("체중")
        case "added_weight": result.append(mass.map { "추가 \($0)" } ?? "추가 중량")
        case "assisted": result.append(mass.map { "보조 \($0)" } ?? "보조")
        case "band_assisted": result.append(mass.map { "밴드 보조 \($0)" } ?? "밴드 보조")
        case "band_resisted": result.append(mass.map { "밴드 저항 \($0)" } ?? "밴드 저항")
        default: if let mass { result.append(mass) }
        }
        if let reps = set.reps { result.append("\(reps)회") }
        if let seconds = set.durationSeconds { result.append("\(seconds)초") }
        if let meters = set.distanceMeters { result.append("\(meters.formatted()) m") }
        return result.joined(separator: " · ")
    }
}

private struct SetRow: View {
    let number: Int
    let set: LoggedSet
    let exercise: LoggedExercise

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            let marker = set.setTypeID == "warmup" ? " · 워밍업" : set.setTypeID == "drop" ? " · 드롭세트" : ""
            Text("세트 \(number)\(marker)").font(.subheadline).foregroundStyle(Color.fitnessMuted)
            Text(exercise.measurement(for: set)).monospacedDigit()
            if let target = set.targetReps, target != set.reps.map(Int.init) {
                Text("목표 \(target)회").font(.subheadline)
            }
            if let rir = set.rir { Text("RIR \(rir)").font(.subheadline) }
            if let rpe = set.rpe { Text("RPE \(rpe)").font(.subheadline) }
            if let seconds = set.restSeconds { Text("휴식 \(seconds)초").font(.subheadline) }
            if let memo = set.memo, !memo.isEmpty { Text(memo).font(.subheadline) }
            if let estimate = set.estimatedOneRepMaxKg(recordType: exercise.recordTypeID, state: exercise.loadState(for: set)) {
                Text("추정 1RM \(estimate.formatted(.number.precision(.fractionLength(1)))) kg")
                    .font(.subheadline)
                    .foregroundStyle(Color.fitnessMuted)
            }
        }
    }
}

extension View {
    func workoutError(_ error: Binding<String?>) -> some View {
        alert("운동 기록", isPresented: Binding(
            get: { error.wrappedValue != nil },
            set: { if !$0 { error.wrappedValue = nil } }
        )) {
            Button("확인", role: .cancel) {}
        } message: {
            Text(error.wrappedValue ?? "")
        }
    }
}
