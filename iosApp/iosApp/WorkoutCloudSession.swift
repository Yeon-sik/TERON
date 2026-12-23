import Foundation
import Security
import SwiftUI
import YeonsikShared

private struct CloudError: LocalizedError {
    let message: String
    var errorDescription: String? { message }
    init(_ message: String) { self.message = message }
}

struct WorkoutCloudCredentials: Codable {
    let host: String
    let key: String
    let owner: String
    let email: String
    let access: String
    let refresh: String
}

private final class CloudRedirectPolicy: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}

struct WorkoutCloudConnection: Codable, Equatable, Sendable {
    let host: String
    let key: String

    init(project: String, key: String) throws {
        let raw = project.trimmingCharacters(in: .whitespacesAndNewlines)
        let url = URLComponents(string: raw)
        guard url?.scheme == "https", let host = url?.host?.lowercased(), host.count <= 100,
              host.range(of: "^[a-z0-9][a-z0-9.-]*[a-z0-9]$", options: .regularExpression) != nil,
              host.split(separator: ".", omittingEmptySubsequences: false).allSatisfy({
                  !$0.isEmpty && !$0.hasPrefix("-") && !$0.hasSuffix("-")
              }),
              url?.user == nil, url?.password == nil, url?.port == nil, url?.query == nil, url?.fragment == nil,
              raw.lowercased() == "https://" + host || raw.lowercased() == "https://" + host + "/"
        else { throw CloudError("경로가 없는 프로젝트 HTTPS 주소를 입력하세요.") }
        let publicKey = key.trimmingCharacters(in: .whitespacesAndNewlines)
        guard Self.isClientKey(publicKey) else { throw CloudError("공개 publishable 키 또는 anon 키를 입력하세요.") }
        self.host = host
        self.key = publicKey
    }

    private static func isClientKey(_ key: String) -> Bool {
        guard key.utf8.allSatisfy({ (33...126).contains($0) }) else { return false }
        if key.hasPrefix("sb_publishable_") { return key.count > "sb_publishable_".count }
        let parts = key.split(separator: ".", omittingEmptySubsequences: false)
        guard parts.count == 3, parts.allSatisfy({ !$0.isEmpty }) else { return false }
        var payload = parts[1].replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        payload += String(repeating: "=", count: (4 - payload.count % 4) % 4)
        guard let data = Data(base64Encoded: payload),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return false }
        return json["role"] as? String == "anon"
    }
}

/// The original Keychain item holds either the existing session JSON or just its two connection fields.
/// Replacing a session by a connection is one SecItemUpdate, never a token-bearing fallback in defaults.
struct CloudAccountStorage {
    let read: () throws -> Data?
    let write: (Data?) throws -> Void

    static func keychain(memo: Bool) -> Self {
        let keychain: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: memo ? "fitness.memo.v1" : "fitness.completed-workout-sync.v1",
            kSecAttrAccount as String: "fitness"
        ]
        return Self(read: {
            var query = keychain
            query[kSecReturnData as String] = true
            var value: CFTypeRef?
            let status = SecItemCopyMatching(query as CFDictionary, &value)
            if status == errSecItemNotFound { return nil }
            guard status == errSecSuccess, let data = value as? Data else {
                throw CloudError("기기 보안 저장소를 확인할 수 없습니다.")
            }
            return data
        }, write: { data in
            guard let data else {
                let status = SecItemDelete(keychain as CFDictionary)
                guard status == errSecSuccess || status == errSecItemNotFound else {
                    throw CloudError("연결을 지우지 못했습니다.")
                }
                return
            }
            let attributes: [String: Any] = [kSecValueData as String: data,
                kSecAttrAccessible as String: kSecAttrAccessibleWhenUnlockedThisDeviceOnly]
            var status = SecItemUpdate(keychain as CFDictionary, attributes as CFDictionary)
            if status == errSecItemNotFound {
                status = SecItemAdd(keychain.merging(attributes) { _, new in new } as CFDictionary, nil)
            }
            guard status == errSecSuccess else { throw CloudError("기기 보안 저장소에 연결을 저장하지 못했습니다.") }
        })
    }

    func credentials() throws -> WorkoutCloudCredentials? {
        guard let data = try read() else { return nil }
        guard let object = try JSONSerialization.jsonObject(with: data) as? [String: Any] else {
            throw CloudError("저장된 연결을 확인할 수 없습니다.")
        }
        if Set(object.keys) == ["host", "key"] { return nil }
        return try JSONDecoder().decode(WorkoutCloudCredentials.self, from: data)
    }
}

enum CloudRegistration: Equatable { case signedIn, confirmationRequired }

actor WorkoutCloudSession {
    static let shared = WorkoutCloudSession(isMemo: false, storage: .keychain(memo: false))
    static let memo = WorkoutCloudSession(isMemo: true, storage: .keychain(memo: true))
    private let isMemo: Bool
    private let storage: CloudAccountStorage
    typealias Transport = (URLRequest) async throws -> (Data, Int)
    private let transport: Transport
    private var generation = 0

    private init(isMemo: Bool, storage: CloudAccountStorage) {
        self.isMemo = isMemo
        self.storage = storage
        let configuration = URLSessionConfiguration.ephemeral
        configuration.httpCookieStorage = nil
        configuration.urlCredentialStorage = nil
        configuration.urlCache = nil
        let http = URLSession(configuration: configuration, delegate: CloudRedirectPolicy(), delegateQueue: nil)
        self.transport = { request in
            let (bytes, result) = try await http.data(for: request)
            guard let response = result as? HTTPURLResponse, response.url == request.url else {
                throw CloudError("연결한 프로젝트의 응답을 확인할 수 없습니다.")
            }
            return (bytes, response.statusCode)
        }
    }

    #if DEBUG
    init(isMemo: Bool, storage: CloudAccountStorage, transport: @escaping Transport) {
        self.isMemo = isMemo
        self.storage = storage
        self.transport = transport
    }
    #endif

    static func current(memo: Bool = false) -> WorkoutCloudCredentials? {
        try? CloudAccountStorage.keychain(memo: memo).credentials()
    }

    private func checked(project: String, key: String) throws -> WorkoutCloudConnection {
        let connection = try WorkoutCloudConnection(project: project, key: key)
        guard !isMemo || "https://" + connection.host == MemoStore.project else {
            throw CloudError("Memo 연결은 지정된 공통 DB에서만 사용할 수 있습니다.")
        }
        return connection
    }

    func connection() throws -> WorkoutCloudConnection? {
        guard let data = try storage.read() else { return nil }
        let stored = try JSONDecoder().decode(WorkoutCloudConnection.self, from: data)
        return try checked(project: "https://" + stored.host, key: stored.key)
    }

    func saveConnection(project: String, key: String) throws {
        let next = try checked(project: project, key: key)
        if let existing = try storage.credentials() {
            guard existing.host == next.host, existing.key == next.key else {
                throw CloudError("연결을 바꾸려면 먼저 로그아웃하세요.")
            }
            return
        }
        generation += 1
        try storage.write(JSONEncoder().encode(next))
    }

    func removeConnection() throws {
        guard try storage.credentials() == nil else { throw CloudError("연결을 지우려면 먼저 로그아웃하세요.") }
        generation += 1
        try storage.write(nil)
    }

    private func persist(_ session: WorkoutCloudCredentials) throws {
        try storage.write(JSONEncoder().encode(session))
    }

    func signOut() throws {
        generation += 1
        guard let previous = try connection() else { return }
        try storage.write(JSONEncoder().encode(previous))
    }

    func signIn(project: String, key: String, email: String, password: String) async throws {
        _ = try await authenticate(project: project, key: key, email: email, password: password, registration: false)
    }

    func signUp(project: String, key: String, email: String, password: String) async throws -> CloudRegistration {
        try await authenticate(project: project, key: key, email: email, password: password, registration: true)
    }

    private func authenticate(project: String, key: String, email: String, password: String,
                              registration: Bool) async throws -> CloudRegistration {
        let target = try checked(project: project, key: key)
        let address = email.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !address.isEmpty, !password.isEmpty else { throw CloudError("이메일과 비밀번호를 입력하세요.") }
        if registration && password.utf16.count < 8 { throw CloudError("비밀번호는 8자 이상 입력하세요.") }
        guard try storage.credentials() == nil else { throw CloudError("먼저 로그아웃한 뒤 다시 시도하세요.") }
        generation += 1
        let attempt = generation
        let path = registration ? "/auth/v1/signup" : "/auth/v1/token?grant_type=password"
        let reply = try await authenticateRequest(target: target, path: path, body: ["email": address, "password": password])
        guard generation == attempt else { throw CloudError("연결이나 계정이 변경되었습니다.") }
        if registration && reply.access_token == nil && reply.refresh_token == nil {
            guard reply.user?.id != nil || reply.id != nil else { throw CloudError("가입 응답을 확인할 수 없습니다.") }
            try storage.write(JSONEncoder().encode(target))
            return .confirmationRequired
        }
        try persist(reply.credentials(target: target, fallback: address))
        return .signedIn
    }

    private struct AuthReply: Decodable {
        struct User: Decodable { let id: UUID; let email: String? }
        let access_token: String?
        let refresh_token: String?
        let user: User?
        let id: UUID?

        func credentials(target: WorkoutCloudConnection, fallback: String) throws -> WorkoutCloudCredentials {
            guard let user, let access = access_token, let refresh = refresh_token,
                  !access.isEmpty, !refresh.isEmpty,
                  access.utf8.allSatisfy({ (33...126).contains($0) }),
                  refresh.utf8.allSatisfy({ (33...126).contains($0) }) else {
                throw CloudError("로그인 세션을 확인할 수 없습니다.")
            }
            return WorkoutCloudCredentials(host: target.host, key: target.key, owner: user.id.uuidString.lowercased(),
                email: user.email ?? fallback, access: access, refresh: refresh)
        }
    }

    private func authenticateRequest(target: WorkoutCloudConnection, path: String,
                                     body: [String: String]) async throws -> AuthReply {
        let (response, code) = try await post(host: target.host, path: path, key: target.key, jwt: nil,
                                              data: JSONEncoder().encode(body))
        guard (200..<300).contains(code) else {
            if code == 429 { throw CloudError("요청이 많습니다. 잠시 후 다시 시도하세요.") }
            throw CloudError(path == "/auth/v1/signup" ? "가입 요청을 완료할 수 없습니다. 이메일과 비밀번호를 확인하세요." :
                "로그인 정보를 확인하고 다시 로그인하세요.")
        }
        guard let reply = try? JSONDecoder().decode(AuthReply.self, from: response) else {
            throw CloudError("계정 응답을 확인할 수 없습니다.")
        }
        return reply
    }

    func rpc(owner: String, host: String, function: String, body: String) async throws -> String {
        let allowed = isMemo ? ["sync_fitness_data_v1"] :
            ["fitness_completed_workouts_v1", "fitness_save_completed_workout_v1", "fitness_completed_workout_summary_v1"]
        guard allowed.contains(function),
              let saved = try storage.credentials(), saved.owner == owner, saved.host == host else { throw CloudError("동기화 계정이 변경되었습니다.") }
        let target = try checked(project: "https://" + saved.host, key: saved.key)
        let attempt = generation
        let path = "/rest/v1/rpc/" + function
        let data = Data(body.utf8)
        var (response, code) = try await post(host: host, path: path, key: saved.key, jwt: saved.access, data: data)
        if code == 401 {
            guard generation == attempt else { throw CloudError("동기화 계정이 변경되었습니다.") }
            let refreshed = try await authenticateRequest(target: target, path: "/auth/v1/token?grant_type=refresh_token",
                body: ["refresh_token": saved.refresh])
            let session = try refreshed.credentials(target: target, fallback: saved.email)
            guard generation == attempt, session.owner == owner else { throw CloudError("다시 로그인하세요.") }
            try persist(session)
            (response, code) = try await post(host: host, path: path, key: session.key, jwt: session.access, data: data)
        }
        guard generation == attempt else { throw CloudError("동기화 계정이 변경되었습니다.") }
        if code == 404 { throw CloudError("이 서버에서 요청한 동기화 기능을 찾지 못했습니다.") }
        if code == 409 { throw CloudError("다른 기기의 변경이 있습니다. 다시 동기화해 확인하세요.") }
        guard (200..<300).contains(code), let text = String(data: response, encoding: .utf8) else { throw CloudError("Fitness 서버에서 운동을 확인하지 못했습니다.") }
        return text
    }

    private func post(host: String, path: String, key: String, jwt: String?, data: Data) async throws -> (Data, Int) {
        guard let url = URL(string: "https://" + host + path) else { throw CloudError("프로젝트 주소를 확인하세요.") }
        var request = URLRequest(url: url, timeoutInterval: 30)
        request.httpMethod = "POST"
        request.httpBody = data
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue(key, forHTTPHeaderField: "apikey")
        if let jwt { request.setValue("Bearer " + jwt, forHTTPHeaderField: "Authorization") }
        do { return try await transport(request) }
        catch { throw CloudError("프로젝트에 연결하지 못했습니다. 네트워크와 주소를 확인하세요.") }
    }
}

/// Shared presentation for two intentionally independent projects. Memo's bundled key never leaves its fixed host.
struct CloudConnectionForm: View {
    let session: WorkoutCloudSession
    let fixedProject: String?
    let bundledKey: String?
    @Binding var busy: Bool
    let onSignedIn: () -> Void
    @State private var stored: WorkoutCloudConnection?
    @State private var loaded = false
    @State private var project = ""
    @State private var key = ""
    @State private var email = ""
    @State private var password = ""
    @State private var message = ""
    @State private var signingUp = false
    @State private var removing = false

    private var address: String { fixedProject ?? project.trimmingCharacters(in: .whitespacesAndNewlines) }
    private var useSaved: Bool {
        guard let host = stored?.host else { return false }
        return ["https://" + host, "https://" + host + "/"].contains(address.lowercased())
    }
    private var publicKey: String {
        if fixedProject != nil, let bundledKey { return bundledKey }
        return key.isEmpty && useSaved ? stored?.key ?? "" : key
    }
    private var canConnect: Bool { loaded && !busy && !address.isEmpty && !publicKey.isEmpty }
    private var canAuthenticate: Bool {
        canConnect && !email.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && !password.isEmpty
    }

    var body: some View {
        Group {
            if let fixedProject {
                Text(fixedProject).font(.caption).textSelection(.enabled)
            } else {
                TextField("프로젝트 HTTPS 주소", text: $project).keyboardType(.URL)
                    .onChange(of: project) { _ in
                        key = ""
                        password = ""
                    }
            }
            if bundledKey == nil {
                SecureField(fixedProject == nil ? "Publishable 또는 anon 키" : "Memo Publishable 또는 anon 키", text: $key)
            }
            if let stored {
                Text("저장된 연결 · \(stored.host)").font(.caption)
                if useSaved && key.isEmpty && bundledKey == nil {
                    Text("새 키를 입력하지 않으면 저장된 공개 키를 사용합니다.").font(.caption)
                }
            }
            Button("연결 저장") { run(.save) }.disabled(!canConnect)
                .task { await loadConnection() }
            if stored != nil {
                Button("저장된 연결 지우기", role: .destructive) { removing = true }
                    .confirmationDialog("이 기기에 저장된 프로젝트 주소와 공개 키를 지울까요?",
                                        isPresented: $removing, titleVisibility: .visible) {
                        Button("연결 지우기", role: .destructive) { run(.remove) }
                    } message: { Text("서버 계정과 운동 기록은 유지됩니다.") }
            }
            TextField("이메일", text: $email).keyboardType(.emailAddress).textContentType(.username)
            SecureField("비밀번호", text: $password).textContentType(.password)
            Button("로그인") { run(.login) }.disabled(!canAuthenticate)
            Button("계정 만들기") { signingUp = true }
                .disabled(!canAuthenticate)
                .confirmationDialog("이 프로젝트에 계정을 만들까요?", isPresented: $signingUp, titleVisibility: .visible) {
                    Button("가입 요청") { run(.signup) }
                    Button("취소", role: .cancel) {}
                } message: {
                    Text("\(address)\n\(email)\n이메일과 8자 이상의 비밀번호를 이 프로젝트에 보냅니다. 운동 기록은 전송하지 않습니다.")
                }
            if !message.isEmpty { Text(message).font(.callout) }
        }
        .textInputAutocapitalization(.never).autocorrectionDisabled()
        .disabled(busy)
    }

    private func loadConnection() async {
        guard !loaded else { return }
        do {
            stored = try await session.connection()
            if let stored, project.isEmpty { project = "https://" + stored.host }
            loaded = true
        } catch { message = "저장된 연결을 확인할 수 없습니다. 잠금을 해제하고 화면을 다시 여세요." }
    }

    private enum Action { case save, remove, login, signup }

    private func run(_ action: Action) {
        guard !busy, loaded else { return }
        let target = address
        let clientKey = publicKey
        let account = email
        let secret = action == .login || action == .signup ? password : ""
        password = ""
        message = ""
        busy = true
        Task { @MainActor in
            defer { busy = false }
            do {
                switch action {
                case .save:
                    try await session.saveConnection(project: target, key: clientKey)
                    message = "이 기기에 연결을 저장했습니다. 로그인 후 동기화할 수 있습니다."
                case .remove:
                    try await session.removeConnection()
                    project = ""
                    email = ""
                    message = "저장된 연결을 지웠습니다."
                case .login:
                    try await session.signIn(project: target, key: clientKey, email: account, password: secret)
                    onSignedIn()
                    return
                case .signup:
                    let result = try await session.signUp(project: target, key: clientKey, email: account, password: secret)
                    if result == .signedIn { onSignedIn(); return }
                    message = "가입 확인 메일을 확인한 뒤 로그인하세요."
                }
                stored = try await session.connection()
                key = ""
            } catch { message = error.localizedDescription }
        }
    }
}

struct WorkoutCloudAccountView: View {
    @EnvironmentObject private var memo: MemoStore
    @Environment(\.dismiss) private var dismiss
    @State private var current = WorkoutCloudSession.current()
    @State private var message = ""
    @State private var busy = false
    @State private var confirmingLogout = false

    var body: some View {
        NavigationStack {
            Form {
                Section("Personal OS 공통 DB") {
                    NavigationLink("Memo 기록 동기화") { MemoAccountView().environmentObject(memo) }
                    Text("Memo와 완료 운동 동기화는 연결과 로그인을 따로 관리합니다.").font(.caption)
                }
                Section("Fitness · 완료 근력 운동") {
                    if let current {
                        LabeledContent("프로젝트", value: current.host)
                        LabeledContent("계정", value: current.email)
                        Button("로그아웃") { confirmingLogout = true }
                            .confirmationDialog("Fitness 계정에서 로그아웃할까요?", isPresented: $confirmingLogout,
                                                titleVisibility: .visible) {
                                Button("로그아웃", role: .destructive) { logout() }
                            } message: {
                                Text("\(current.email)\n이 기기의 세션만 지웁니다. 연결 설정, 운동 기록과 Memo 로그인은 유지됩니다.")
                            }
                    } else {
                        CloudConnectionForm(session: .shared, fixedProject: nil, bundledKey: nil, busy: $busy) {
                            current = WorkoutCloudSession.current()
                            message = current == nil ? "저장된 계정을 다시 확인하세요." : "로그인했습니다. 하루 운동 기록에서 동기화할 수 있습니다."
                        }
                    }
                }
                if busy { ProgressView("처리 중") }
                if !message.isEmpty { Text(message) }
            }.disabled(busy).navigationTitle("동기화 계정")
                .toolbar { Button("닫기") { dismiss() }.disabled(busy || memo.busy) }
        }
        .interactiveDismissDisabled(busy || memo.busy)
    }

    private func logout() {
        guard !busy else { return }
        busy = true
        Task { @MainActor in
            defer { busy = false }
            do {
                try await WorkoutCloudSession.shared.signOut()
                current = nil
                message = "로그아웃했습니다. 저장된 연결은 유지됩니다."
            } catch { message = error.localizedDescription }
        }
    }
}
