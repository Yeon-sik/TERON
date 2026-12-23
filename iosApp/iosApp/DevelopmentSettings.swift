import SwiftUI
import YeonsikShared

private enum ProgressEditor: String, Identifiable {
    case profile = "체중·신체 정보"
    case condition = "오늘 컨디션"
    case goal = "기존 운동 목표"
    var id: String { rawValue }
}

struct DevelopmentSettings: View {
    let refreshRecords: () -> Void
    @State private var settings: TrainingSettings?
    @State private var error: String?
    @State private var revision = 0
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if let settings {
                Text(settings.target?.summary ?? "운동 기록만 있어도 발전 탭을 사용할 수 있어요.")
                    .font(.subheadline).foregroundStyle(Color.fitnessMuted)
                if let condition = settings.checkIn {
                    let readiness = condition.readinessText.isEmpty ? "미기록" : condition.readinessText + "/5"
                    Text("오늘 수분 \(condition.waterMl)ml · 준비도 \(readiness)").font(.subheadline)
                }
                Button {
                    showSettings = true
                } label: {
                    Label("발전 설정", systemImage: "slider.horizontal.3").frame(minHeight: 44)
                }
                .accessibilityIdentifier("progress-settings")
                .sheet(isPresented: $showSettings, onDismiss: { revision += 1 }) {
                    ProgressSettingsSheet(settings: settings) {
                        refreshRecords()
                        showSettings = false
                    }
                }
            } else if let error {
                Text(error).font(.subheadline).foregroundStyle(.red)
                Button("다시 불러오기") { revision += 1 }
            } else {
                ProgressView("발전 설정 불러오는 중")
            }
        }
        .task(id: revision) {
            let day = WorkoutHistoryRecord.dayFormatter().string(from: Date())
            do {
                let loaded = try await IosDevelopmentKt.loadTrainingSettings(day: day, unit: IosDisplaySettings.shared.unit)
                if !Task.isCancelled { settings = loaded; error = nil }
            } catch {
                if !Task.isCancelled { settings = nil; self.error = "발전 설정을 읽지 못했습니다." }
            }
        }
        .onChange(of: scenePhase) { phase in
            if phase == .active && !showSettings { revision += 1 }
        }
        .onReceive(NotificationCenter.default.publisher(for: .NSCalendarDayChanged)) { _ in
            if !showSettings { revision += 1 }
        }
    }

    @State private var showSettings = false
}

private struct ProgressSettingsSheet: View {
    let settings: TrainingSettings
    let refresh: () -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var writing = false

    var body: some View {
        NavigationStack {
            List {
                Section(settings.day) {
                    NavigationLink(value: ProgressEditor.profile) {
                        LabeledContent(ProgressEditor.profile.rawValue,
                            value: settings.height.isEmpty ? "키 미설정" : settings.height + "cm")
                    }.accessibilityIdentifier("progress-profile")
                    NavigationLink(value: ProgressEditor.condition) {
                        Text(ProgressEditor.condition.rawValue)
                    }.accessibilityIdentifier("progress-condition")
                    NavigationLink(value: ProgressEditor.goal) {
                        Text(ProgressEditor.goal.rawValue)
                    }.accessibilityIdentifier("progress-goal")
                }
                if let target = settings.target {
                    Section("현재 목표") {
                        Text(target.summary)
                        LabeledContent("시작일", value: target.effectiveFrom)
                    }
                }
                Button("기록 다시 불러오기", action: refresh)
            }
            .navigationTitle("발전 설정")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("닫기") { dismiss() } }
            }
            .navigationDestination(for: ProgressEditor.self) { kind in
                ProgressEditorForm(kind: kind, settings: settings, writing: $writing, saved: refresh)
            }
        }
        .interactiveDismissDisabled(writing)
    }
}

private struct ProgressEditorForm: View {
    let kind: ProgressEditor
    let settings: TrainingSettings
    @Binding var writing: Bool
    let saved: () -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var height: String
    @State private var weight: String
    @State private var water: String
    @State private var readiness: String
    @State private var objective: String
    @State private var focus: String
    @State private var weekly: String
    @State private var failure: String?

    init(kind: ProgressEditor, settings: TrainingSettings, writing: Binding<Bool>, saved: @escaping () -> Void) {
        self.kind = kind
        self.settings = settings
        self._writing = writing
        self.saved = saved
        _height = State(initialValue: settings.height)
        _weight = State(initialValue: settings.weight)
        _water = State(initialValue: String(settings.checkIn?.waterMl ?? 0))
        _readiness = State(initialValue: settings.checkIn?.readinessText ?? "")
        _objective = State(initialValue: settings.target?.objective ?? DevelopmentEdits.shared.objectives[0].code)
        _focus = State(initialValue: settings.target?.focus ?? DevelopmentEdits.shared.parts[0].code)
        _weekly = State(initialValue: String(settings.target?.sessions ?? 3))
    }

    var body: some View {
        Form {
            Section(settings.day) {
                switch kind {
                case .profile:
                    number("키 cm", $height)
                    number("오늘 체중 " + settings.symbol, $weight, decimal: true)
                case .condition:
                    number("수분 섭취 ml", $water)
                    number("운동 준비도 1~5(선택)", $readiness)
                    Text("준비도는 1에 가까울수록 준비가 덜 된 상태, 5에 가까울수록 충분히 준비된 상태예요. 비워 두면 기록하지 않아요.")
                        .font(.footnote).foregroundStyle(.secondary)
                case .goal:
                    Picker("목표", selection: $objective) {
                        ForEach(DevelopmentEdits.shared.objectives, id: \.code) { Text($0.label).tag($0.code) }
                    }
                    number("주간 운동 목표 1~7회", $weekly)
                    Picker("집중 부위", selection: $focus) {
                        ForEach(DevelopmentEdits.shared.parts, id: \.code) { Text($0.label).tag($0.code) }
                    }
                }
            }
            if let failure { Text(failure).foregroundStyle(.red) }
        }
        .disabled(writing)
        .navigationTitle(kind.rawValue)
        .navigationBarTitleDisplayMode(.inline)
        .navigationBarBackButtonHidden()
        .toolbar {
            ToolbarItem(placement: .cancellationAction) {
                Button("취소") { dismiss() }.disabled(writing)
            }
            ToolbarItem(placement: .confirmationAction) {
                Button("저장") { save() }.disabled(writing).accessibilityIdentifier("progress-save")
            }
        }
    }

    private func number(_ title: String, _ text: Binding<String>, decimal: Bool = false) -> some View {
        LabeledContent(title) {
            TextField("미기록", text: text).multilineTextAlignment(.trailing)
                .keyboardType(decimal ? .decimalPad : .numberPad).accessibilityLabel(title)
        }
    }

    private func save() {
        guard !writing else { return }
        writing = true
        Task { @MainActor in
            defer { writing = false }
            do {
                switch kind {
                case .profile: try await settings.saveProfile(height: height, weight: weight)
                case .goal: try await settings.saveTarget(objective: objective, weekly: weekly, focus: focus)
                case .condition:
                    try await settings.saveCheckIn(water: water, readiness: readiness)
                    NotificationCenter.default.post(name: .trainingReadinessChanged, object: nil)
                }
                saved()
            } catch { failure = error.localizedDescription }
        }
    }
}
