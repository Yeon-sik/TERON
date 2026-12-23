import CryptoKit
import Foundation
import SwiftUI
import UniformTypeIdentifiers
import YeonsikShared

struct InformationError: LocalizedError {
    let errorDescription: String?
    init(_ message: String) { errorDescription = message }
}

enum InformationStatus: String, Codable, CaseIterable, Sendable {
    case pending = "검토 대기"
    case reviewed = "검토함"
    case archived = "보관함"
}

struct InformationItem: Codable, Identifiable, Sendable {
    let id: String
    let title: String
    let parent: String?
    let source: String
    let fingerprint: String
    let receivedAt: Date
    var status: InformationStatus = .pending
    var receipt: InformationReceipt?

    init(_ text: String) throws {
        let record = try ActivityInformation.shared.read(text: text)
        id = record.recordId
        title = record.title
        parent = record.parentId
        source = record.canonical
        fingerprint = SHA256.hash(data: Data(source.utf8)).map { String(format: "%02x", $0) }.joined()
        receivedAt = Date()
    }

    func verified() throws -> String {
        let decoded = try InformationItem(source)
        guard decoded.id == id, decoded.parent == parent, decoded.fingerprint == fingerprint,
              decoded.title == title else { throw InformationError("저장된 원문이 변경되었습니다.") }
        return decoded.source
    }
}

struct InformationMapping: Codable, Equatable, Sendable {
    let kind: String
    let values: [String: String]
    let canonical: String
    let summary: String
    let start: Int64
    let end: Int64

    init(kind: String, values: [String: String]) throws {
        let checked = try ActivityInformation.shared.preview(kind: kind, values: values)
        self.kind = checked.kind
        self.values = checked.values
        canonical = checked.mappingJson
        summary = checked.summary
        start = checked.startMillis
        end = checked.endMillis
    }
}

struct InformationReceipt: Codable, Equatable, Sendable {
    let sourceID: String
    let fingerprint: String
    let root: String
    let nativeID: UUID
    let mapping: InformationMapping
    var appliedAt: Date?

    init(item: InformationItem, root: String, mapping: InformationMapping) {
        self.sourceID = item.id
        self.fingerprint = item.fingerprint
        self.root = root
        self.mapping = mapping
        var bytes = Array(SHA256.hash(data: Data("teron.ios-local.information.v1|\(root)".utf8)).prefix(16))
        bytes[6] = (bytes[6] & 0x0f) | 0x80
        bytes[8] = (bytes[8] & 0x3f) | 0x80
        nativeID = NSUUID(uuidBytes: bytes) as UUID
    }
}

/// Only domain-separated lineage tokens leave the inbox. The checksum detects damage,
/// not authorship. Restoration still requires the user's confirmation of file ownership.
struct InformationLedger: Codable, Equatable, Sendable {
    let owner: String
    let tokens: [String]
    private let checksum: String

    private static func digest(_ text: String) -> String {
        SHA256.hash(data: Data(text.utf8)).map { String(format: "%02x", $0) }.joined()
    }

    static func token(root: String) -> String {
        digest("teron.ios-local.reviewed-lineage.v1|\(root)")
    }

    init(_ entries: Set<String>) {
        owner = "ios-local"
        tokens = entries.sorted()
        checksum = Self.digest("teron.ios-local.reviewed-ledger.v1|" + tokens.joined(separator: "|"))
    }

    func validate() throws {
        guard owner == "ios-local", tokens.allSatisfy({ token in
            token.utf8.count == 64 && token.utf8.allSatisfy { (48...57).contains($0) || (97...102).contains($0) }
        }), self == InformationLedger(Set(tokens)) else {
            throw InformationError("활동 검토함 중복 방지 정보의 소유자나 내용이 올바르지 않습니다.")
        }
    }
}

struct InformationFile: Codable, Sendable {
    var version: Int
    let owner: String
    var records: [InformationItem]
    var draft: String?
    var draftParent: String?
    var restored: InformationLedger?
    static var empty: Self { Self(version: 1, owner: "ios-local", records: []) }

    func restoredApproval(for item: InformationItem) -> Bool {
        guard let restored else { return false }
        var cursor = item
        for _ in 0..<64 {
            guard let parent = cursor.parent else { return restored.tokens.contains(InformationLedger.token(root: cursor.id)) }
            guard let next = records.first(where: { $0.id == parent }) else { return false }
            cursor = next
        }
        return false
    }
}

// Local receipt journal. A crash between owner-file and inbox writes leaves a visible,
// explicitly retryable reservation for exactly one immutable source and mapping.
actor InformationInbox {
    static let local = InformationInbox()
    private let file: URL?
    init(file: URL? = nil) { self.file = file }

    private func url() throws -> URL {
        if let file { return file }
        let base = try FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask,
                                               appropriateFor: nil, create: false)
        return base.appendingPathComponent("FitnessInformation", isDirectory: true)
            .appendingPathComponent("ios-local-v1.json")
    }

    func load() throws -> InformationFile {
        let path = try url()
        let raw: Data
        do { raw = try Data(contentsOf: path) }
        catch let error as CocoaError where error.code == .fileReadNoSuchFile { return .empty }
        let content = try JSONDecoder().decode(InformationFile.self, from: raw)
        guard (content.version == 1 && content.restored == nil) || (content.version == 2 && content.restored != nil),
              content.owner == "ios-local",
              Set(content.records.map(\.id)).count == content.records.count else {
            throw InformationError("이 기기의 검토함 형식과 소유자를 확인해 주세요.")
        }
        try content.restored?.validate()
        return content
    }

    private func save(_ data: InformationFile) throws {
        let path = try url()
        var directory = path.deletingLastPathComponent()
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        var attributes = URLResourceValues()
        attributes.isExcludedFromBackup = true
        try directory.setResourceValues(attributes)
        try JSONEncoder().encode(data).write(to: path, options: [.atomic, .completeFileProtection])
    }

    func saveDraft(_ text: String, parent: String?) throws {
        guard text.utf8.count <= 1_048_576 else { throw InformationError("초안은 1 MiB 이하여야 합니다.") }
        var data = try load()
        data.draft = text
        data.draftParent = parent
        try save(data)
    }

    func insert(_ text: String, ownerReviewed: Bool, parent: String? = nil) throws -> Bool {
        guard ownerReviewed else { throw InformationError("내 활동·운동·체중 정보인지 먼저 확인하세요.") }
        let item = try InformationItem(text)
        var data = try load()
        if let parent {
            guard item.parent == parent, data.records.contains(where: { $0.id == parent }) else {
                throw InformationError("정정 대상 ID가 변경되었습니다. 원문에서 다시 시작하세요.")
            }
        }
        let existing = data.records.first(where: { $0.id == item.id })
        if let existing {
            guard existing.source.utf8.elementsEqual(item.source.utf8) else {
                throw InformationError("같은 ID의 다른 내용이 있습니다. 기존 기록에서 정정 초안을 만드세요.")
            }
        } else {
            data.records.insert(item, at: 0)
        }
        if data.draft == text { data.draft = nil; data.draftParent = nil }
        try save(data)
        return existing == nil
    }

    func status(id: String, next: InformationStatus) throws {
        var data = try load()
        guard let index = data.records.firstIndex(where: { $0.id == id }) else { throw InformationError("기록이 없습니다.") }
        data.records[index].status = next
        try save(data)
    }

    private func verifiedRoot(_ item: InformationItem, in items: [String: InformationItem]) throws -> String {
        var cursor = item
        var visited = Set<String>()
        while true {
            guard visited.insert(cursor.id).inserted, visited.count <= 64 else {
                throw InformationError("정정 관계가 순환하거나 너무 깁니다.")
            }
            _ = try cursor.verified()
            guard let parent = cursor.parent else { break }
            guard let next = items[parent] else { throw InformationError("정정 대상 원문을 먼저 가져오세요.") }
            cursor = next
        }
        return cursor.id
    }

    private func approvedTokens(in data: InformationFile) throws -> Set<String> {
        var tokens = Set(data.restored?.tokens ?? [])
        let items = Dictionary(uniqueKeysWithValues: data.records.map { ($0.id, $0) })
        for item in data.records {
            guard let receipt = item.receipt else { continue }
            guard receipt.appliedAt != nil else {
                throw InformationError("활동 검토함에서 중단된 반영을 먼저 확인한 후 다시 시도하세요.")
            }
            let root = try verifiedRoot(item, in: items)
            var expected = InformationReceipt(item: item, root: root, mapping: receipt.mapping)
            expected.appliedAt = receipt.appliedAt
            guard expected == receipt, tokens.insert(InformationLedger.token(root: root)).inserted else {
                throw InformationError("활동 검토함의 원문과 반영 내역을 확인해 주세요.")
            }
        }
        return tokens
    }

    func backup() throws -> InformationLedger {
        try InformationLedger(approvedTokens(in: load()))
    }

    func additions(_ incoming: InformationLedger) throws -> Set<String> {
        try incoming.validate()
        return try Set(incoming.tokens).subtracting(approvedTokens(in: load()))
    }

    func restore(_ incoming: InformationLedger, expected: Set<String>, ownerConfirmed: Bool) throws {
        guard ownerConfirmed else { throw InformationError("본인의 iPhone 백업인지 확인해 주세요.") }
        try incoming.validate()
        var data = try load()
        let additions = try Set(incoming.tokens).subtracting(approvedTokens(in: data))
        guard additions == expected else { throw InformationError("검토함이 바뀌었습니다. 백업을 다시 선택하세요.") }
        guard !additions.isEmpty else { return }
        data.version = 2
        data.restored = InformationLedger(additions.union(data.restored?.tokens ?? []))
        try save(data)
    }

    func prepare(selected: InformationItem, mapping: InformationMapping, confirmed: Bool) throws -> (InformationReceipt, Bool) {
        guard confirmed else { throw InformationError("실제 기록과 통계에 반영할 내용을 확인하세요.") }
        let checked = try InformationMapping(kind: mapping.kind, values: mapping.values)
        guard checked == mapping else { throw InformationError("시간대 또는 입력이 바뀌었습니다. 다시 확인하세요.") }
        var data = try load()
        guard let index = data.records.firstIndex(where: { $0.id == selected.id }),
              data.records[index].fingerprint == selected.fingerprint else {
            throw InformationError("확인한 원문이 변경되었습니다. 검토함에서 다시 확인하세요.")
        }
        guard data.records[index].status != .archived else {
            throw InformationError("보관한 자료는 검토 대기로 돌린 뒤 반영하세요.")
        }
        let item = data.records[index]
        let root = try verifiedRoot(item, in: Dictionary(uniqueKeysWithValues: data.records.map { ($0.id, $0) }))
        guard data.restored?.tokens.contains(InformationLedger.token(root: root)) != true else {
            throw InformationError("백업에 이미 반영된 원문 또는 정정 계열입니다. 실제 기록을 확인하세요.")
        }
        let receipt = InformationReceipt(item: item, root: root, mapping: checked)
        if let existing = data.records.compactMap(\.receipt).first(where: { $0.root == root }) {
            guard receipt == existing else {
                throw InformationError("같은 원문 또는 정정 계열이 이미 반영되었거나 처리 중입니다. 실제 기록을 확인하세요.")
            }
            return (existing, true)
        }
        data.records[index].receipt = receipt
        try save(data)
        return (receipt, false)
    }

    func finish(_ receipt: InformationReceipt, saved: Bool) throws {
        var data = try load()
        guard let index = data.records.firstIndex(where: { $0.id == receipt.sourceID }),
              data.records[index].receipt == receipt else { throw InformationError("검토함을 다시 열어 반영 상태를 확인하세요.") }
        if saved {
            data.records[index].receipt?.appliedAt = Date()
            data.records[index].status = .reviewed
        } else {
            data.records[index].receipt = nil
        }
        try save(data)
    }

    func readFile(_ url: URL) throws -> String {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        let handle = try FileHandle(forReadingFrom: url)
        defer { try? handle.close() }
        var raw = Data()
        while let chunk = try handle.read(upToCount: 64 * 1024), !chunk.isEmpty {
            raw.append(chunk)
            guard raw.count <= 1_048_576 else { throw InformationError("한 기록은 1 MiB 이하여야 합니다.") }
        }
        guard let text = String(data: raw, encoding: .utf8) else { throw InformationError("UTF-8 JSON 파일이 필요합니다.") }
        _ = try ActivityInformation.shared.read(text: text)
        return text
    }

    func export(item: InformationItem) throws -> String { try item.verified() }

    func writeWeight(_ receipt: InformationReceipt, retry: Bool) throws {
        try InformationWeightWriter.shared.insert(nativeId: receipt.nativeID.uuidString,
                                                   values: receipt.mapping.values, retry: retry)
    }
}

@MainActor
enum InformationWriter {
    private static var writing = false

    static func apply(inbox: InformationInbox, store: WorkoutStore, item: InformationItem,
                      mapping: InformationMapping, approved: Bool) async throws {
        guard !writing else { throw InformationError("다른 자료를 반영하고 있습니다.") }
        writing = true
        defer { writing = false }
        let (receipt, retry) = try await inbox.prepare(selected: item, mapping: mapping, confirmed: approved)
        do {
            if mapping.kind == "weight" {
                try await inbox.writeWeight(receipt, retry: retry)
            } else {
                try await writeWorkout(receipt, retry: retry, store: store)
            }
        } catch {
            // Release only a brand-new reservation whose owner write failed. Older
            // reservations might represent a completed write followed by interruption.
            if !retry { try await inbox.finish(receipt, saved: false) }
            throw error
        }
        try await inbox.finish(receipt, saved: true)
    }

    static func writeWorkout(_ receipt: InformationReceipt, retry: Bool, store: WorkoutStore) async throws {
        let mapping = receipt.mapping
        let values = mapping.values
        guard mapping.kind == "workout", let name = values["activity_name"], let day = values["date"],
              let seconds = Int32(values["duration_seconds"] ?? "") else { throw InformationError("운동 입력을 확인하세요.") }
        let isTimed = values["mode"] == "timed"
        let sets: [LoggedSet]
        if isTimed {
            sets = [LoggedSet(unit: .kg, completed: true, durationSeconds: seconds)]
        } else {
            guard let count = Int(values["sets"] ?? ""), (1...100).contains(count),
                  let reps = Int32(values["reps"] ?? ""), let load = Double(values["load_kg"] ?? "") else {
                throw InformationError("완료 세트 값을 확인하세요.")
            }
            sets = (0..<count).map { _ in
                LoggedSet(unit: .kg, inputWeight: load, weightKg: load, reps: reps,
                          completed: true, loadStateID: "external_load")
            }
        }
        let exercise = LoggedExercise(id: UUID(), routineExerciseID: nil, name: name, sets: sets,
                                      manualRecordType: isTimed ? "time" : "weight_reps")
        let row = LoggedWorkout(id: receipt.nativeID, routineID: nil, title: name,
                                startedAt: Date(timeIntervalSince1970: Double(mapping.start) / 1000),
                                completedAt: Date(timeIntervalSince1970: Double(mapping.end) / 1000),
                                exercises: [exercise], manualDay: day, sessionNote: values["memo"])
        try await store.change { data in
            if let old = data.history.first(where: { $0.id == row.id }) {
                guard retry, old.title == name, old.manualDay == day, old.startedAt == row.startedAt,
                      old.completedAt == row.completedAt, old.sessionNote == row.sessionNote,
                      old.exercises.count == 1, let saved = old.exercises.first,
                      saved.name == name, saved.recordTypeID == exercise.recordTypeID, saved.sets.count == sets.count,
                      zip(saved.sets, sets).allSatisfy({ a, b in
                          a.isCompleted && a.reps == b.reps && a.weightKg == b.weightKg && a.durationSeconds == b.durationSeconds
                              && a.inputWeight == b.inputWeight && a.unit == b.unit && a.loadStateID == b.loadStateID
                      }) else { throw InformationError("이미 반영했거나 수정한 운동입니다. 운동 기록에서 확인하세요.") }
                return
            }
            guard data.inProgress?.id != row.id, data.removedImportedWorkouts?.contains(row.id) != true,
                  data.importedCardio?.contains(where: { $0.id == row.id }) != true else {
                throw InformationError("같은 ID의 기록이 있습니다.")
            }
            data.history.append(row)
            data.sortWorkoutHistory()
        }
    }
}

private struct InformationDocument: FileDocument {
    static var readableContentTypes: [UTType] { [.json] }
    let data: Data
    init(_ text: String) { data = Data(text.utf8) }
    init(configuration: ReadConfiguration) throws {
        guard let raw = configuration.file.regularFileContents else { throw CocoaError(.fileReadCorruptFile) }
        data = raw
    }
    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper { FileWrapper(regularFileWithContents: data) }
}

struct InformationInboxView: View {
    @EnvironmentObject private var store: WorkoutStore
    @Environment(\.dismiss) private var dismiss
    @State private var snapshot = InformationFile.empty
    @State private var selectedID: String?
    @State private var editing = false
    @State private var draft = ""
    @State private var draftParent: String?
    @State private var ownerReviewed = false
    @State private var kind: String?
    @State private var values: [String: String] = [:]
    @State private var preview: InformationMapping?
    @State private var document: InformationDocument?
    @State private var importing = false
    @State private var exporting = false
    @State private var busy = false
    @State private var loaded = false
    @State private var message = ""
    @State private var problem = ""
    @State private var confirmLeave = false
    @State private var confirmApply = false

    private let inbox = InformationInbox.local
    private var selected: InformationItem? { snapshot.records.first { $0.id == selectedID } }

    var body: some View {
        Form {
            if busy { ProgressView("기록을 처리하고 있습니다.") }
            if !message.isEmpty { Text(message).foregroundStyle(.secondary) }
            if !loaded {
                Button("검토함 다시 읽기") { run {} }
            } else if editing {
                editor
            } else if let item = selected {
                if let kind { mappingForm(item, kind) } else { detail(item) }
            } else {
                list
            }
        }
        .scrollDismissesKeyboard(.interactively)
        .navigationTitle("활동 정보 검토함")
        .navigationBarTitleDisplayMode(.inline)
        .navigationBarBackButtonHidden(editing || selectedID != nil || busy)
        .toolbar {
            if editing || selectedID != nil {
                ToolbarItem(placement: .navigationBarLeading) {
                    Button("돌아가기") { back() }.disabled(busy)
                }
            }
        }
        .disabled(busy)
        .onAppear { if !loaded { run {} } }
        .fileImporter(isPresented: $importing, allowedContentTypes: [.json, .plainText]) { result in
            run {
                let text = try await inbox.readFile(result.get())
                edit(text, parent: nil)
            }
        }
        .fileExporter(isPresented: $exporting, document: document, contentType: .json,
                      defaultFilename: "fitness-information-" + (selectedID ?? "record")) { result in
            if case .failure(let error) = result { problem = error.localizedDescription }
        }
        .alert("활동 정보 검토함", isPresented: Binding(get: { !problem.isEmpty }, set: { if !$0 { problem = "" } })) {
            Button("확인") { problem = "" }
        } message: { Text(problem) }
        .confirmationDialog("저장하지 않은 변경을 닫을까요?", isPresented: $confirmLeave, titleVisibility: .visible) {
            Button("변경 닫기", role: .destructive) { editing = false; kind = nil; preview = nil }
            Button("계속 편집", role: .cancel) {}
        }
        .confirmationDialog("실제 기록과 통계에 반영할까요?", isPresented: $confirmApply, titleVisibility: .visible) {
            Button("실제 기록에 반영") {
                guard let item = selected, let mapping = preview else { return }
                run {
                    try await InformationWriter.apply(inbox: inbox, store: store, item: item, mapping: mapping, approved: true)
                    kind = nil
                    preview = nil
                    message = "실제 기록에 반영했습니다."
                }
            }
            Button("취소", role: .cancel) {}
        } message: { Text(preview?.summary ?? "") }
    }

    @ViewBuilder private var list: some View {
        Section {
            Text("이 iPhone의 활동·운동·체중 자료를 보관합니다. 검토 상태를 바꿔도 실제 기록과 통계에는 반영되지 않습니다.")
            Text("결제·상품·수면·복용은 각 소유 앱에서 관리하세요. iPhone 백업에는 검토함에서 반영을 마친 자료의 중복 방지 식별자만 포함됩니다. 원문·초안·반영 양식은 이 기기에만 남습니다.")
                .font(.footnote).foregroundStyle(.secondary)
            Button("새 활동 기록") {
                run {
                    let text = try ActivityInformation.shared.draft(newId: UUID().uuidString.lowercased(), original: nil)
                    edit(text, parent: nil)
                }
            }
            Button("JSON 파일 가져오기") { importing = true }
            if let saved = snapshot.draft {
                Button("초안 이어서 작성") { edit(saved, parent: snapshot.draftParent) }
            }
        }
        Section("받은 자료 \(snapshot.records.count)건") {
            if snapshot.records.isEmpty { Text("아직 저장한 자료가 없습니다.").foregroundStyle(.secondary) }
            ForEach(snapshot.records) { item in
                Button {
                    selectedID = item.id
                    message = ""
                } label: {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(item.title)
                        Text("\(item.status.rawValue) · \(item.receivedAt.formatted())")
                            .font(.footnote).foregroundStyle(.secondary)
                    }
                }
            }
        }
    }

    private var editor: some View {
        Section("기록 초안") {
            Text("title은 제목, fields는 항목입니다. 소수는 단위와 함께 문자열로 입력하세요. 파일 출처의 해시는 별도 검증하지 않습니다.")
                .font(.footnote)
            TextEditor(text: Binding(get: { draft }, set: { draft = $0; ownerReviewed = false }))
                .autocorrectionDisabled().textInputAutocapitalization(.never)
                .font(.system(.footnote, design: .monospaced)).frame(minHeight: 260)
                .accessibilityLabel("구조화된 기록 JSON")
            Toggle("이 자료가 나의 활동·운동·체중 정보임을 확인했습니다.", isOn: $ownerReviewed)
            Button("검토 대기에 저장") {
                run {
                    let added = try await inbox.insert(draft, ownerReviewed: ownerReviewed, parent: draftParent)
                    editing = false
                    selectedID = nil
                    message = added ? "검토 대기에 저장했습니다." : "동일한 기록이 이미 있습니다."
                }
            }.disabled(!ownerReviewed)
            Button("초안 보관") {
                run {
                    try await inbox.saveDraft(draft, parent: draftParent)
                    message = "초안을 보관했습니다."
                }
            }
        }
    }

    @ViewBuilder private func detail(_ item: InformationItem) -> some View {
        Section(item.title) {
            Text(item.status.rawValue)
            ScrollView {
                Text(item.source).textSelection(.enabled).font(.system(.footnote, design: .monospaced))
            }.frame(maxHeight: 270)
            ForEach(InformationStatus.allCases, id: \.rawValue) { next in
                if next != item.status {
                    Button("\(next.rawValue)로 이동") { run { try await inbox.status(id: item.id, next: next) } }
                }
            }
            Button("정정 초안 만들기") {
                run {
                    let source = try await inbox.export(item: item)
                    let text = try ActivityInformation.shared.draft(newId: UUID().uuidString.lowercased(), original: source)
                    edit(text, parent: item.id)
                }
            }
            Button("원문 JSON 내보내기") {
                run {
                    document = InformationDocument(try await inbox.export(item: item))
                    exporting = true
                }
            }
        }
        Section("실제 기록 반영") {
            if let receipt = item.receipt {
                Text(receipt.mapping.summary)
                if let date = receipt.appliedAt {
                    Text("반영 완료 · \(date.formatted())")
                } else {
                    Text("이전 반영이 중단됐습니다. 승인한 내용을 다시 확인하면 같은 기록의 저장 여부를 확인하고 이어서 처리합니다.")
                    Button("반영 확인 후 이어서 처리") {
                        preview = receipt.mapping
                        confirmApply = true
                    }.disabled(item.status == .archived)
                }
            } else if snapshot.restoredApproval(for: item) {
                Text("iPhone 백업에서 반영 이력을 복원했습니다. 이 원문과 정정 자료는 다시 반영할 수 없습니다.")
            } else if item.status == .archived {
                Text("보관한 자료는 검토 대기로 돌린 뒤 반영하세요.")
            } else {
                Button("체중") { begin(item, kind: "weight") }
                Button("완료 운동") { begin(item, kind: "workout") }
            }
        }
    }

    @ViewBuilder private func mappingForm(_ item: InformationItem, _ kind: String) -> some View {
        Section(item.title) {
            if kind == "workout" {
                Picker("운동 기록 방식", selection: binding("mode")) {
                    Text("시간").tag("timed")
                    Text("동일 구성 세트").tag("resistance")
                }
            }
            ForEach(ActivityInformation.shared.fields(kind: kind, mode: values["mode"] ?? ""), id: \.key) { field in
                VStack(alignment: .leading) {
                    Text(field.label).font(.caption)
                    TextField(field.label, text: binding(field.key)).autocorrectionDisabled()
                }
            }
            Button("반영 내용 미리보기") {
                run { preview = try InformationMapping(kind: kind, values: values) }
            }
            if let preview {
                Text(preview.summary)
                if let memo = preview.values["memo"], !memo.isEmpty { Text(memo) }
                Button("반영 승인") { confirmApply = true }
            }
        }
    }

    private func binding(_ key: String) -> Binding<String> {
        Binding(get: { values[key] ?? "" }, set: { values[key] = $0; preview = nil })
    }

    private func begin(_ item: InformationItem, kind: String) {
        run {
            let verified = try await inbox.export(item: item)
            values = try ActivityInformation.shared.suggest(text: verified, kind: kind)
            self.kind = kind
            preview = nil
        }
    }

    private func edit(_ text: String, parent: String?) {
        draft = text
        draftParent = parent
        ownerReviewed = false
        editing = true
    }

    private func back() {
        message = ""
        if editing || kind != nil { confirmLeave = true }
        else if selectedID != nil { selectedID = nil; preview = nil }
        else { dismiss() }
    }

    private func run(_ operation: @escaping @MainActor () async throws -> Void) {
        guard !busy else { return }
        busy = true
        message = ""
        Task { @MainActor in
            defer { busy = false }
            do {
                try await operation()
                snapshot = try await inbox.load()
                loaded = true
            } catch {
                problem = error.localizedDescription
                if let latest = try? await inbox.load() { snapshot = latest }
            }
        }
    }
}
