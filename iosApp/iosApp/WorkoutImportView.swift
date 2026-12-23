import SwiftUI
import UniformTypeIdentifiers

struct WorkoutImportView: View {
    enum Mode: Sendable {
        case android, restore, fleek

        var title: String {
            switch self {
            case .android: return "Android 운동 가져오기"
            case .restore: return "백업 복원"
            case .fleek: return "FLEEK 가져오기"
            }
        }

        func read(_ url: URL) throws -> WorkoutImportBatch {
            let data = try AndroidWorkoutImport.fileContents(url)
            switch self {
            case .android: return try AndroidWorkoutImport.read(data)
            case .fleek: return try SettingsTransfer.fleek(data)
            case .restore: return try JSONDecoder().decode(SettingsBackup.self, from: data).batch()
            }
        }
    }

    var mode: Mode = .android
    @EnvironmentObject private var store: WorkoutStore
    @State private var choosing = false
    @State private var localFiles: [URL]?
    @Environment(\.scenePhase) private var scenePhase
    @State private var reading = false
    @State private var batch: WorkoutImportBatch?
    @State private var preview: WorkoutImportCount?
    @State private var extra = ""
    @State private var approvals = Set<String>()
    @State private var ownerConfirmed = false
    @State private var committing = false
    @State private var result: String?
    @State private var error: String?

    var body: some View {
        if #available(iOS 17.0, *) {
            importForm.fileDialogDefaultDirectory(FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first)
        } else {
            importForm
        }
    }

    private var importForm: some View {
        List {
            Section {
                switch mode {
                case .android:
                    Text("Android 설정에서 내보낸 로컬 백업 또는 운동 전송 JSON을 선택하세요. 로컬 백업에는 루틴, 유산소 경로, 체중·키도 포함됩니다. 식단과 계정 정보는 가져오지 않습니다.")
                    Text("Android 활동 검토함과 반영 영수증은 가져오지 않습니다. 이미 반영한 원문을 다시 승인하면 중복될 수 있습니다.")
                case .restore:
                    Text("TERON iPhone 백업을 선택하세요. 기존 운동·루틴·체중·목표와 체크인을 유지하며 비어 있는 기록만 추가합니다. 진행 중 유산소는 일시 정지 상태로 복원됩니다.")
                    Text("검토함 원문·초안·반영 양식은 복원되지 않습니다. 본인이 만든 신뢰할 수 있는 파일만 선택하세요.")
                case .fleek:
                    Text("FLEEK에서 내보낸 UTF-8 CSV 파일을 선택하세요. 같은 시각의 세트를 한 운동으로 묶고, 이미 가져온 시각의 운동은 추가하지 않습니다. 이름이 일치하지 않는 종목은 수기 종목으로 보관합니다.")
                }
            }
            .listRowBackground(Color.fitnessSurface)
            Button(mode == .fleek ? "CSV 파일 선택" : "JSON 파일 선택") { choosing = true }
                .frame(maxWidth: .infinity, minHeight: 44)
                .foregroundStyle(Color.fitnessOnAction)
                .listRowBackground(Color.fitnessAction)
                .disabled(reading || committing || store.isWorking)
                .accessibilityIdentifier("pick-workout-file")
            Section {
                Button(mode == .fleek ? "이 iPhone에 복사한 CSV 보기" : "이 iPhone에 복사한 JSON 보기") { refreshLocalFiles() }
                    .accessibilityIdentifier("list-local-backups")
                if let localFiles {
                    if localFiles.isEmpty { Text("이 폴더에 해당 파일이 없습니다.").foregroundStyle(Color.fitnessMuted) }
                    ForEach(localFiles, id: \.self) { url in
                        Button(url.lastPathComponent) { read(url) }
                            .accessibilityIdentifier("local-backup-" + url.lastPathComponent)
                    }
                }
            } footer: {
                Text("파일 앱의 ‘나의 iPhone → TERON’ 폴더에 파일을 복사해도 됩니다. 최대 32 MiB까지 지원합니다.")
            }
            .disabled(reading || committing || store.isWorking)
            .listRowBackground(Color.fitnessSurface)
            if reading { ProgressView("운동 기록을 읽는 중") }
            if let batch, let preview {
                Section("가져올 기록") {
                    Text(preview.description + extra)
                    Text("이 iPhone의 로컬 기록에 추가합니다. 계정이나 다른 기기의 기록은 바뀌지 않습니다.")
                    if mode == .restore {
                        if batch.information == nil {
                            Text("이전 버전의 백업에는 검토함 중복 방지 정보가 없습니다. 이미 반영한 원문을 다시 승인하면 중복될 수 있습니다.")
                        } else {
                            Text("활동 검토함 중복 방지 식별자 \(approvals.count)건을 먼저 추가합니다. 해당 원문과 정정 자료는 실제 기록을 삭제한 뒤에도 다시 승인할 수 없습니다.")
                        }
                        Toggle("본인의 iPhone 백업임을 확인했습니다.", isOn: $ownerConfirmed)
                            .disabled(committing)
                    }
                    Button(mode == .restore ? "복원" : "가져오기") {
                        guard !committing, mode != .restore || ownerConfirmed else { return }
                        committing = true
                        Task {
                            defer { committing = false }
                            var added = 0
                            do {
                                let checked = try await Task.detached { try batch.extraRecords(commit: false) }.value
                                guard checked == extra, try store.preview(batch).description == preview.description else {
                                    throw WorkoutImportError("기록이 바뀌었습니다. 파일을 다시 선택해 주세요.")
                                }
                                // Fail closed. A partial restore may be retried without ever opening a replay window.
                                if let ledger = batch.information {
                                    try await InformationInbox.local.restore(ledger, expected: approvals,
                                        ownerConfirmed: mode == .restore && ownerConfirmed)
                                    added = approvals.count
                                }
                                let imported = try await store.importWorkouts(batch)
                                let protection = added > 0 ? "\n검토함 중복 방지 식별자 \(added)건 저장" : ""
                                result = imported.description + protection + (imported.cardioChanged && !store.cardio.ready
                                    ? "\n파일에 저장했습니다. 유산소 화면에서 다시 불러오기를 눌러 기록을 표시하세요." : "")
                                self.batch = nil
                                self.preview = nil
                                do {
                                    let saved = try await Task.detached { try batch.extraRecords(commit: true) }.value
                                    result = (result ?? "") + saved
                                } catch {
                                    self.error = "운동 부분은 처리했습니다. 나머지 기록은 같은 파일로 다시 시도하세요.\n" + error.localizedDescription
                                }
                            } catch {
                                if added > 0 {
                                    self.batch = nil
                                    self.preview = nil
                                    self.error = "검토함 중복 방지 식별자 \(added)건을 저장했습니다. 같은 백업을 다시 선택해 나머지 복원을 시도하세요.\n" + error.localizedDescription
                                } else { self.error = error.localizedDescription }
                            }
                        }
                    }
                    .disabled(committing || store.isWorking || (mode == .restore && !ownerConfirmed))
                    .accessibilityIdentifier("confirm-workout-import")
                }
            }
            if let result {
                Section("가져오기 결과") { Text(result).accessibilityIdentifier("import-result") }
            }
        }
        .scrollContentBackground(.hidden)
        .background(Color.fitnessBackground)
        .navigationTitle(mode.title)
        .navigationBarTitleDisplayMode(.inline)
        .onChange(of: scenePhase) { phase in
            if phase == .active && localFiles != nil { refreshLocalFiles() }
        }
        .fileImporter(isPresented: $choosing, allowedContentTypes: mode == .fleek
            ? [.commaSeparatedText, .plainText] : [.json, .plainText]) { picked in
            do { read(try picked.get()) }
            catch let failure as CocoaError where failure.code == .userCancelled { }
            catch { self.error = error.localizedDescription }
        }
        .workoutError($error)
    }

    private func refreshLocalFiles() {
        do {
            let files = try FileManager.default.contentsOfDirectory(
                at: .documentsDirectory, includingPropertiesForKeys: [.isRegularFileKey, .isSymbolicLinkKey],
                options: [.skipsHiddenFiles]
            )
            localFiles = files.filter { url in
                guard url.pathExtension.lowercased() == (mode == .fleek ? "csv" : "json"),
                      let values = try? url.resourceValues(forKeys: [.isRegularFileKey, .isSymbolicLinkKey])
                else { return false }
                return values.isRegularFile == true && values.isSymbolicLink != true
            }.sorted { $0.lastPathComponent.localizedStandardCompare($1.lastPathComponent) == .orderedAscending }
        } catch {
            localFiles = nil
            self.error = "이 iPhone의 Fitness 폴더를 열지 못했습니다. 파일 앱에서 다시 선택해 주세요."
        }
    }

    private func read(_ url: URL) {
        localFiles = nil
        batch = nil
        preview = nil
        extra = ""
        approvals = []
        ownerConfirmed = false
        result = nil
        reading = true
        Task {
            defer { reading = false }
            do {
                let selected = mode
                let (candidate, details) = try await Task.detached(priority: .userInitiated) {
                    let parsed = try selected.read(url)
                    return (parsed, try parsed.extraRecords(commit: false))
                }.value
                if let ledger = candidate.information {
                    approvals = try await InformationInbox.local.additions(ledger)
                }
                preview = try store.preview(candidate)
                extra = details
                batch = candidate
            } catch { self.error = error.localizedDescription }
        }
    }
}
