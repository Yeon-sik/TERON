import Foundation
import SwiftUI
import YeonsikShared

extension MemoRecord {
    var identity: String { kind + "/" + id }
    var isWorkout: Bool { kind != "meal" && kind != "weight" }

    static func workouts(_ data: WorkoutData, cardio: [CardioLog], includeImports: Bool) -> [MemoRecord] {
        let formatter = WorkoutHistoryRecord.dayFormatter()
        let imported = Dictionary((data.importedCardio ?? []).map { ($0.id, $0.sourceRecordID) },
                                  uniquingKeysWith: { first, _ in first })
        let strength = data.history.compactMap { row -> MemoRecord? in
            guard includeImports || row.importSource == nil else { return nil }
            return MemoRecord(id: (row.importSource?.recordID ?? row.id.uuidString).lowercased(),
                day: row.formattedRecordDay(formatter), kind: "strength", title: row.title,
                seconds: row.recordedDurationSeconds ?? 0, sets: Int32(clamping: row.setCount),
                volumeKg: row.volumeKg, kg: 0, calories: nil, protein: nil, carbs: nil, fat: nil, bpm: nil, meal: nil)
        }
        return strength + cardio.compactMap { row -> MemoRecord? in
            guard !row.isActive, includeImports || imported[row.id] == nil else { return nil }
            return MemoRecord(id: (imported[row.id] ?? row.id.uuidString).lowercased(),
                day: row.sourceDate ?? formatter.string(from: row.startedAt), kind: "cardio", title: row.title,
                seconds: Int32(clamping: (row.durationMillis ?? 0) / 1000), sets: 0, volumeKg: 0, kg: 0,
                calories: nil, protein: nil, carbs: nil, fat: nil, bpm: row.averageBpm.map { KotlinDouble(value: $0) }, meal: nil)
        }
    }
}

private struct MemoBinding: Codable {
    let account: String
    let device: String
}

private enum MemoFailure: LocalizedError {
    case changed, bound
    var errorDescription: String? {
        switch self {
        case .changed: return "Memo 계정이 바뀌었습니다. 다시 로그인해 주세요."
        case .bound: return "이 기기의 기록은 다른 Memo 계정에 연결되어 있습니다. 현재 계정은 조회만 가능합니다."
        }
    }
}

extension WorkoutCloudCredentials {
    var memoScope: String { host + "/" + owner }
}

@MainActor
final class MemoStore: ObservableObject {
    static let project = "https://ntuusosrowlgdsyvpqbf.supabase.co"
    @Published private(set) var account = WorkoutCloudSession.current(memo: true)
    @Published private(set) var records: [MemoRecord] = []
    @Published private(set) var busy = false
    @Published private(set) var message = ""
    private let directory = URL.applicationSupportDirectory.appendingPathComponent("FitnessMemo", isDirectory: true)
    private var bindingFile: URL { directory.appendingPathComponent("local-owner.json") }
    private func cache(_ user: WorkoutCloudCredentials) -> URL {
        directory.appendingPathComponent(user.owner + ".json")
    }

    init() { reload() }

#if DEBUG
    // UI tests feed a synthetic RPC page into the same shared decoder
    // and publish the resulting records while the existing home tab is mounted.
    func previewResponse() {
        let formatter = WorkoutHistoryRecord.dayFormatter()
        let today = formatter.string(from: Date())
        let yesterday = formatter.string(from: Date().addingTimeInterval(-86400))
        let tables = ["devices","workout_records","workout_exercises","workout_sets","meal_records","weight_records"]
        var rows = Dictionary(uniqueKeysWithValues: tables.map { ($0, [[String: Any]]()) })
        rows["meal_records"] = [
            ["id":"meal","user_id":"sample","date":today,"menu":"닭가슴살 덮밥","calories":620,
             "protein_grams":42,"carbs_grams":81,"fat_grams":15,
             "metadata":["eaten_at":"12:30","nutrition_status":"estimated"]],
            ["id":"old","user_id":"sample","date":yesterday,"menu":"어제 식단","protein_grams":10],
            ["id":"gone","user_id":"sample","date":today,"menu":"삭제","protein_grams":99,"deleted_at":today]
        ]
        rows["workout_records"] = [["id":"bench","user_id":"sample","date":today,"workout_type":"strength",
            "exercise_name":"가슴 운동","duration_seconds":2100,"metadata":["completed_sets":8,"volume_kg":2400]]]
        rows["weight_records"] = [["id":"weight","user_id":"sample","date":today,"weight_kg":72.5]]
        let page: [String: Any] = ["contract_version":1, "server_time":"2026-12-04T12:00:00Z", "rows":rows,
            "has_more":Dictionary(uniqueKeysWithValues:tables.map { ($0,false) }),
            "next_cursors":Dictionary(uniqueKeysWithValues:tables.map { ($0,NSNull()) })]
        let exchange = MemoExchange(account:"sample",owner:"sample",device:"read",local:[])
        let data = try! JSONSerialization.data(withJSONObject:page)
        _ = try! exchange.accept(response:String(decoding:data,as:UTF8.self))
        records = try! exchange.cached(raw:exchange.snapshot())
    }
#endif
    private func reload() {
        records = []
        account = WorkoutCloudSession.current(memo: true)
        guard let user = account, FileManager.default.fileExists(atPath: cache(user).path) else { return }
        do {
            let exchange = MemoExchange(account: user.memoScope, owner: user.owner, device: "read", local: [])
            records = try exchange.cached(raw: String(contentsOf: cache(user), encoding: .utf8))
        } catch { message = "저장된 Memo 기록을 열지 못했습니다. 다시 불러오세요." }
    }

    func perform(_ action: @escaping @MainActor () async throws -> Void) {
        guard !busy else { return }
        busy = true
        message = ""
        Task {
            defer { busy = false }
            do { try await action() }
            catch {
                if WorkoutCloudSession.current(memo: true)?.memoScope != account?.memoScope { reload() }
                message = (error as? LocalizedError)?.errorDescription ?? "Memo 연결이나 응답을 확인하지 못했습니다. 기기 기록은 유지됩니다. 다시 시도해 주세요."
            }
        }
    }

    func login(key: String, email: String, password: String) {
        perform {
            try await WorkoutCloudSession.memo.signIn(project: Self.project, key: key, email: email, password: password)
            self.reload()
            self.message = "로그인했습니다. 서버 기록을 불러오거나 기기 기록을 함께 보낼 수 있습니다."
        }
    }

    func logout() {
        perform {
            try await WorkoutCloudSession.memo.signOut()
            self.reload()
        }
    }

    // The iPhone's existing local store is a single profile. Bind before the first
    // write, including a partially successful network request. Signing out never
    // reassigns the same private history to the next account.
    private func device(for user: WorkoutCloudCredentials) throws -> String {
        if FileManager.default.fileExists(atPath: bindingFile.path) {
            let bound = try JSONDecoder().decode(MemoBinding.self, from: Data(contentsOf: bindingFile))
            guard bound.account == user.memoScope else { throw MemoFailure.bound }
            return bound.device
        }
        let bound = MemoBinding(account: user.memoScope, device: "ios-" + UUID().uuidString.lowercased())
        try JSONEncoder().encode(bound).write(to: bindingFile, options: [.atomic, .completeFileProtection])
        return bound.device
    }

    func sync(upload: Bool, store: WorkoutStore) {
        guard let user = account else { return }
        perform {
            try FileManager.default.createDirectory(at: self.directory, withIntermediateDirectories: true)
            var local: [MemoRecord] = []
            if upload {
                guard let data = store.data else { throw WorkoutError.dataUnavailable }
                local = MemoRecord.workouts(data, cardio: store.cardio.records.history, includeImports: false)
                local += try await BodyMetricsHostKt.allRecordedWeights()
            }
            let device = local.isEmpty ? "read" : try self.device(for: user)
            let result = try await Self.transfer(user, device: device, local: local, cache: self.cache(user))
            self.records = result.records
            self.message = "서버 기록 \(result.records.count)건 · 저장 확인 \(result.written)건"
            if result.conflicts > 0 { self.message += " · 충돌 \(result.conflicts)건은 덮어쓰지 않았습니다." }
        }
    }

    // Parse paged Android histories off the main actor. Replace the cache only
    // after the complete snapshot can be decoded for the signed-in account.
    private nonisolated static func transfer(_ user: WorkoutCloudCredentials, device: String,
        local: [MemoRecord], cache: URL) async throws -> (records: [MemoRecord], written: Int32, conflicts: Int32) {
        let exchange = MemoExchange(account: user.memoScope, owner: user.owner, device: device, local: local)
        var more = true
        while more {
            let response = try await WorkoutCloudSession.memo.rpc(owner: user.owner, host: user.host,
                function: exchange.functionName(), body: exchange.request())
            more = try exchange.accept(response: response)
        }
        guard WorkoutCloudSession.current(memo: true)?.memoScope == user.memoScope else { throw MemoFailure.changed }
        let raw = try exchange.snapshot()
        let records = try exchange.cached(raw: raw)
        try Data(raw.utf8).write(to: cache, options: [.atomic, .completeFileProtection])
        return (records, exchange.written, exchange.conflicts)
    }
}

struct MemoAccountView: View {
    private static var bundledKey: String? {
        guard let value = Bundle.main.object(forInfoDictionaryKey: "MemoPublishableKey") as? String,
              value.hasPrefix("sb_publishable_") else { return nil }
        return value
    }
    @EnvironmentObject private var memo: MemoStore
    @EnvironmentObject private var store: WorkoutStore
    @State private var key = ""
    @State private var email = ""
    @State private var password = ""
    @State private var confirm = false

    var body: some View {
        Form {
#if DEBUG
            if ProcessInfo.processInfo.arguments.contains("-SyntheticMemoPreview") {
                Button("합성 응답 불러오기") { memo.previewResponse() }
            }
#endif
            if let account = memo.account {
                Section(account.email) {
                    Button("서버 기록 불러오기") { memo.sync(upload: false, store: store) }
                    Button("운동·체중 보내고 불러오기") { confirm = true }
                    Button("로그아웃") { memo.logout() }
                }
                Text("기록 탭에서 날짜를 선택해 운동·식단·체중을 확인하세요. 서버 기록은 조회 전용입니다. 기기에서 삭제한 기록은 서버에서 자동 삭제되지 않습니다.")
            } else {
                Section("Android와 같은 Memo 계정") {
                    Text(MemoStore.project).font(.caption).textSelection(.enabled)
                    if Self.bundledKey == nil {
                        SecureField("Memo Publishable 또는 anon 키", text: $key)
                    }
                    TextField("이메일", text: $email).keyboardType(.emailAddress)
                    SecureField("비밀번호", text: $password)
                    Button("로그인") {
                        memo.login(key: Self.bundledKey ?? key, email: email, password: password)
                        password = ""
                        key = ""
                    }.disabled((Self.bundledKey == nil && key.isEmpty) || email.isEmpty || password.isEmpty)
                }.textInputAutocapitalization(.never).autocorrectionDisabled()
            }
            if memo.busy { ProgressView("처리 중") }
            if !memo.message.isEmpty { Text(memo.message) }
            if memo.account != nil && !memo.records.isEmpty {
                NavigationLink("서버 원본 보기 · \(memo.records.count)건") {
                    List {
                        ForEach(Set(memo.records.map(\.day)).sorted(by: >), id: \.self) { day in
                            Section(day) { MemoDayRows(records: memo.records.filter { $0.day == day }) }
                        }
                    }.navigationTitle("Memo 기록")
                }
            }
        }
        .disabled(memo.busy)
        .navigationTitle("Memo 기록 동기화")
        .confirmationDialog("이 기기의 기록을 \(memo.account?.email ?? "")에 연결할까요?", isPresented: $confirm, titleVisibility: .visible) {
            Button("연결하고 동기화") { memo.sync(upload: true, store: store) }
        } message: {
            Text("첫 전송부터 이 기기의 기록은 이 계정에만 보낼 수 있습니다. iPhone에서 완료한 운동 요약과 체중을 보냅니다. 가져온 운동, 세부 세트, 메모, 위치 경로와 식단은 보내지 않습니다.")
        }
    }
}
