import Foundation
import XCTest
@testable import YeonsikIosProof

final class CloudAccountTests: XCTestCase {
    private let project = "https://fitness.example.invalid"
    private let key = "sb_publishable_fixture"
    private let email = "demo@example.invalid"
    private let sample = "sample-fixture-01"
    private let owner = "00000000-0000-0000-0000-000000000001"

    private final class Fake {
        var data: Data?
        var requests = [URLRequest]()
        var results = [(String, Int)]()
        var failWrite = false
        var storage: CloudAccountStorage {
            CloudAccountStorage(read: { self.data }, write: { data in
                if self.failWrite { throw CocoaError(.fileWriteUnknown) }
                self.data = data
            })
        }
        func session(memo: Bool = false) -> WorkoutCloudSession {
            WorkoutCloudSession(isMemo: memo, storage: storage) { request in
                self.requests.append(request)
                guard !self.results.isEmpty else { throw CocoaError(.fileReadUnknown) }
                let (text, code) = self.results.removeFirst()
                return (Data(text.utf8), code)
            }
        }
    }

    private var valid: String {
        #"{"access_token":"fake-access","refresh_token":"fake-refresh","user":{"id":"\#(owner)","email":"\#(email)"}}"#
    }

    func testOnlyValidatedHttpsProjectsAndPublicKeysAreAccepted() throws {
        let target = try WorkoutCloudConnection(project: project + "/", key: " " + key)
        XCTAssertEqual(target.host, "fitness.example.invalid")
        XCTAssertEqual(target.key, key)
        for address in ["http://example.invalid", project + "/auth/v1", project + ":443", project + "?x=1",
                        project + "#fragment", "https://name@example.invalid", "https://example..invalid"] {
            XCTAssertThrowsError(try WorkoutCloudConnection(project: address, key: key))
        }
        for raw in ["sb_secret_fixture", "sb_publishable_", "x.y.z", "sb_publishable_test\nheader", ""] {
            XCTAssertThrowsError(try WorkoutCloudConnection(project: project, key: raw))
        }
        let anon = Data(#"{"role":"anon"}"#.utf8).base64EncodedString()
        let elevated = Data(#"{"role":"service_role"}"#.utf8).base64EncodedString()
        XCTAssertNoThrow(try WorkoutCloudConnection(project: project, key: "x." + anon + ".y"))
        XCTAssertThrowsError(try WorkoutCloudConnection(project: project, key: "x." + elevated + ".y"))
    }

    func testOfflineSaveReopenAndRemovalDoNotAuthenticate() async throws {
        let fake = Fake()
        try await fake.session().saveConnection(project: project, key: key)
        let reopened = fake.session()
        let saved = try await reopened.connection()
        XCTAssertEqual(saved?.host, "fitness.example.invalid")
        XCTAssertNil(try fake.storage.credentials())
        try await reopened.removeConnection()
        XCTAssertNil(fake.data)
        XCTAssertTrue(fake.requests.isEmpty)
    }

    func testSignupRequiringConfirmationDoesNotPersistASession() async throws {
        let fake = Fake()
        fake.results = [(#"{"id":"\#(owner)"}"#, 200), (#"{"user":{"id":"\#(owner)"}}"#, 201)]
        for _ in 0..<2 {
            let status = try await fake.session().signUp(project: project, key: key, email: email, password: sample)
            XCTAssertEqual(status, .confirmationRequired)
            XCTAssertNil(try fake.storage.credentials())
            let request = try XCTUnwrap(fake.requests.last)
            XCTAssertEqual(request.url?.path, "/auth/v1/signup")
            XCTAssertNil(request.value(forHTTPHeaderField: "Authorization"))
            XCTAssertEqual(request.value(forHTTPHeaderField: "apikey"), key)
            let json = try XCTUnwrap(JSONSerialization.jsonObject(with: XCTUnwrap(request.httpBody)) as? [String: String])
            XCTAssertEqual(Set(json.keys), ["email", "password"])
        }
        let stored = try XCTUnwrap(fake.data)
        XCTAssertFalse(String(decoding: stored, as: UTF8.self).contains(sample))
    }

    func testImmediateSignupPreservesLegacySessionShapeAndSignoutRetainsOnlyConnection() async throws {
        let fake = Fake()
        fake.results = [(valid, 200)]
        let subject = fake.session()
        let result = try await subject.signUp(project: project, key: key, email: email, password: sample)
        XCTAssertEqual(result, .signedIn)
        let current = try JSONDecoder().decode(WorkoutCloudCredentials.self, from: XCTUnwrap(fake.data))
        XCTAssertEqual(current.owner, owner)
        let attempted = try await fake.session().connection()
        XCTAssertEqual(attempted?.host, current.host)
        try await subject.signOut()
        XCTAssertNil(try fake.storage.credentials())
        let raw = try XCTUnwrap(JSONSerialization.jsonObject(with: XCTUnwrap(fake.data)) as? [String: String])
        XCTAssertEqual(raw, ["host": current.host, "key": key])
        XCTAssertEqual(fake.requests.count, 1)
    }

    func testRejectedSignupAndPartialTokensDoNotReplaceSavedConnection() async throws {
        let fake = Fake()
        let session = fake.session()
        try await session.saveConnection(project: project, key: key)
        let old = try XCTUnwrap(fake.data)
        fake.results = [(#"{"id":"\#(owner)","access_token":"fake"}"#, 200), ("{}", 200), ("private response", 422)]
        for _ in 0..<3 {
            do {
                _ = try await session.signUp(project: project, key: key, email: email, password: sample)
                XCTFail("Unexpected signup")
            } catch { XCTAssertFalse(error.localizedDescription.contains("private response")) }
            XCTAssertEqual(fake.data, old)
        }
        do {
            _ = try await session.signUp(project: project, key: key, email: email, password: "short")
            XCTFail("Short password accepted")
        } catch {}
        XCTAssertEqual(fake.requests.count, 3)
    }

    func testScopesRejectDifferentProjectsOwnersAndRpcFunctionsBeforeRequest() async throws {
        let fake = Fake()
        let session = fake.session()
        let memo = Fake()
        do {
            try await memo.session(memo: true).signIn(project: project, key: key, email: email, password: sample)
            XCTFail("Memo should be bound to its own project")
        } catch {}
        XCTAssertTrue(memo.requests.isEmpty)
        fake.results = [(valid, 200)]
        try await session.signIn(project: project, key: key, email: email, password: sample)
        let saved = try XCTUnwrap(fake.storage.credentials())
        for (id, host, function) in [(owner, saved.host, "sync_fitness_data_v1"),
            ("different", saved.host, "fitness_completed_workouts_v1"),
            (owner, "other.invalid", "fitness_completed_workouts_v1")] {
            do {
                _ = try await session.rpc(owner: id, host: host, function: function, body: "{}")
                XCTFail("Unexpected RPC")
            } catch {}
        }
        do {
            try await session.saveConnection(project: "https://other.invalid", key: key)
            XCTFail("Connection changed under active session")
        } catch {}
        XCTAssertEqual(fake.requests.count, 1)
        XCTAssertEqual(try fake.storage.credentials()?.owner, owner)
        XCTAssertNil(memo.data)
    }

    func testRefreshCannotChangeOwnerOrReplaceSessionAfterFailedVaultWrite() async throws {
        let fake = Fake()
        let session = fake.session()
        let alternate = valid.replacingOccurrences(of: owner, with: "00000000-0000-0000-0000-000000000002")
        fake.results = [(valid, 200), ("", 401), (alternate, 200)]
        try await session.signIn(project: project, key: key, email: email, password: sample)
        let previous = try XCTUnwrap(fake.data)
        do {
            _ = try await session.rpc(owner: owner, host: "fitness.example.invalid",
                                      function: "fitness_completed_workouts_v1", body: "{}")
            XCTFail("Owner changed on refresh")
        } catch {}
        XCTAssertEqual(fake.data, previous)
        XCTAssertEqual(fake.requests.count, 3)
        fake.failWrite = true
        do {
            try await session.signOut()
            XCTFail("Signout ignored a write failure")
        } catch {}
        XCTAssertEqual(fake.data, previous)
    }
}
