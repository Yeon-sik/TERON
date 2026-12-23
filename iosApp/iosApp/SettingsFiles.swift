import SwiftUI
import UniformTypeIdentifiers
import YeonsikShared

private struct SettingsDocument: FileDocument {
    static var readableContentTypes: [UTType] { [.json, .commaSeparatedText] }
    let bytes: Data

    init(_ bytes: Data) { self.bytes = bytes }

    init(configuration: ReadConfiguration) throws {
        guard let bytes = configuration.file.regularFileContents else { throw CocoaError(.fileReadUnknown) }
        self.bytes = bytes
    }

    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
        FileWrapper(regularFileWithContents: bytes)
    }
}

struct SettingsFiles: View {
    let account: () -> Void
    let openImport: () -> Void
    @EnvironmentObject private var store: WorkoutStore
    @State private var restore = false
    @State private var information = false
    @State private var soma = false
    @State private var fleek = false
    @State private var preparing = false
    @State private var confirming = false
    @State private var exporting = false
    @State private var document: SettingsDocument?
    @State private var name = ""
    @State private var summary = ""
    @State private var message: String?
    @State private var csv = false

    var body: some View {
        SettingsController(account: account, onFileAction: select, openInformation: { information = true },
            openSoma: SomaDevelopment.enabled ? { soma = true } : nil)
            .disabled(preparing || confirming || exporting)
            .overlay {
                if preparing { ProgressView("파일 준비 중").padding().background(.regularMaterial, in: RoundedRectangle(cornerRadius: 16)) }
            }
            .navigationDestination(isPresented: $restore) { WorkoutImportView(mode: .restore) }
            .navigationDestination(isPresented: $information) { InformationInboxView() }
            .navigationDestination(isPresented: $soma) { SomaDevelopmentView() }
            .navigationDestination(isPresented: $fleek) { WorkoutImportView(mode: .fleek) }
            .alert("파일 내보내기", isPresented: $confirming) {
                Button("취소", role: .cancel) { document = nil }
                Button("저장 위치 선택") { exporting = true }
            } message: { Text(summary + "\n내보낸 파일은 암호화되지 않습니다. 안전한 위치에 저장하세요.") }
            .fileExporter(isPresented: $exporting, document: document,
                contentType: csv ? .commaSeparatedText : .json, defaultFilename: name) { result in
                document = nil
                switch result {
                case .success(let url): message = url.lastPathComponent + " 파일을 저장했습니다."
                case .failure(let error):
                    if (error as? CocoaError)?.code != .userCancelled { message = error.localizedDescription }
                }
            }
            .alert("데이터 관리", isPresented: Binding(get: { message != nil }, set: { if !$0 { message = nil } })) {
                Button("확인", role: .cancel) {}
            } message: { Text(message ?? "") }
    }

    private func select(_ action: SettingsFileAction) {
        guard !preparing, !confirming, !exporting else { return }
        if action == .restore { restore = true; return }
        if action == .fleek { fleek = true; return }
        if action != .backup && action != .transfer && action != .csv { openImport(); return }
        guard var data = store.data, !store.isWorking, store.cardio.ready, !store.cardio.working else {
            message = "기록을 불러온 후 다시 시도하세요."
            return
        }
        let cardio = store.cardio.records.history
        let day = WorkoutHistoryRecord.dayFormatter().string(from: Date())
        csv = action == .csv
        preparing = true
        Task {
            defer { preparing = false }
            do {
                let output: SettingsTransfer.Export
                if action == .backup {
                    name = "teron-ios-backup-" + day
                    let approved = try await InformationInbox.local.backup()
                    guard let current = store.data, !store.isWorking else { throw WorkoutError.dataUnavailable }
                    data = current
                    data.importedCardio = try await store.cardio.backup(imported: data.importedCardio ?? [])
                    let snapshot = data
                    let bytes = try await Task.detached(priority: .userInitiated) {
                        try SettingsBackup(workouts: snapshot, body: SettingsBodyFiles.shared.snapshot(),
                            development: SettingsBodyFiles.shared.development(), information: approved).encoded()
                    }.value
                    guard try await InformationInbox.local.backup() == approved else {
                        throw InformationError("백업 중 활동 검토함이 바뀌었습니다. 다시 시도하세요.")
                    }
                    output = SettingsTransfer.Export(bytes: bytes, summary:
                        "TERON iPhone 전용 백업\n근력·루틴·세트·메모, 유산소와 GPS 경로, 체중·키, 목표·수분·준비도를 보관합니다. 진행 중 유산소는 일시 정지 상태로 복원됩니다. 활동 검토함은 중복 방지 식별자 \(approved.tokens.count)건만 포함합니다. 검토함 원문·초안·반영 양식, 계정, 동기화 설정, 건강 앱 원본과 하루 운동 검토 내역은 제외합니다.")
                } else if action == .transfer {
                    name = "yeonsik-workout-transfer-" + day
                    let history = data.history
                    let importedCardio = data.importedCardio ?? []
                    output = try await Task.detached(priority: .userInitiated) {
                        try SettingsTransfer.encode(history: history, cardio: cardio, importedCardio: importedCardio)
                    }.value
                } else {
                    name = "fitness-os-records-" + day
                    let history = data.history
                    let bytes = try await Task.detached(priority: .userInitiated) {
                        SettingsTransfer.csv(history: history, cardio: cardio, weights: try SettingsBodyFiles.shared.csvRows())
                    }.value
                    output = SettingsTransfer.Export(bytes: bytes, summary:
                        "완료한 근력 \(history.count)건, 유산소 \(cardio.count)건과 체중 기록을 CSV로 저장합니다. 이 요약 파일로는 복원할 수 없습니다.")
                }
                document = SettingsDocument(output.bytes)
                summary = output.summary
                confirming = true
            } catch { message = error.localizedDescription }
        }
    }
}
