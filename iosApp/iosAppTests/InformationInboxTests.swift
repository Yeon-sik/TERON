import Foundation
import XCTest
import YeonsikShared
@testable import YeonsikIosProof

final class InformationInboxTests: XCTestCase {
    private let original = """
    {"schema_version":"information-record.v1","record_id":"12345678-1234-4234-8234-1234567890ab",
    "owner_app":"fitness","record_type":"fitness.observation","title":"테스트 관찰",
    "captured_at":"2026-01-01T12:00:00Z","sources":[{"source_id":"s","kind":"manual"}],
    "fields":[{"key":"evidence","value_type":"json","value":{"raw":12345678901234567890.1200}}],
    "references":[]}
    """

    func testApprovalDraftReplayConflictAndOwnershipSurviveRestart() async throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: dir) }
        let url = dir.appendingPathComponent("inbox.json")
        let inbox = InformationInbox(file: url)
        try await inbox.saveDraft(original, parent: nil)
        let draft = try await InformationInbox(file: url).load()
        XCTAssertEqual(draft.draft, original)
        XCTAssertTrue(draft.records.isEmpty)
        do {
            _ = try await inbox.insert(original, ownerReviewed: false)
            XCTFail("An unchecked source must not be stored.")
        } catch {}
        let first = try await inbox.insert(original, ownerReviewed: true)
        let second = try await inbox.insert(original + " ", ownerReviewed: true)
        XCTAssertTrue(first)
        XCTAssertFalse(second)
        for invalid in [original.replacingOccurrences(of: "fitness", with: "healthtrace"),
                        original.replacingOccurrences(of: "테스트 관찰", with: "다른 내용")] {
            do {
                _ = try await inbox.insert(invalid, ownerReviewed: true)
                XCTFail("Rejected record was accepted.")
            } catch {}
        }
        let initial = try await inbox.load()
        XCTAssertNil(initial.draft)
        let item = try XCTUnwrap(initial.records.first)
        try await inbox.status(id: item.id, next: .reviewed)
        let stored = try await InformationInbox(file: url).load()
        XCTAssertEqual(stored.records.count, 1)
        XCTAssertNil(stored.records.first?.receipt)
        XCTAssertEqual(stored.records.first?.status, .reviewed)
        let exported = try await inbox.export(item: item)
        XCTAssertTrue(exported.contains("12345678901234567890.1200"))
    }

    @MainActor
    func testInterruptedWorkoutCommitIsRecoverableAndCorrectionCannotDoubleCount() async throws {
        let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: dir) }
        let url = dir.appendingPathComponent("inbox.json")
        let inbox = InformationInbox(file: url)
        _ = try await inbox.insert(original, ownerReviewed: true)
        let initial = try await inbox.load()
        let item = try XCTUnwrap(initial.records.first)
        let reviewed = try InformationMapping(kind: "workout", values: [
            "date": "2020-05-15", "activity_name": "완료 세트", "mode": "resistance", "start_time": "11:00",
            "duration_seconds": "600", "sets": "3", "reps": "8", "load_kg": "20.0", "memo": "테스트"
        ])
        let repository = WorkoutFileRepository(url: dir.appendingPathComponent("workouts.json"))
        let store = WorkoutStore(repository: repository, cardio: CardioTracker(databaseDirectory: dir))
        await store.load()
        do {
            try await InformationWriter.apply(inbox: inbox, store: store, item: item, mapping: reviewed, approved: false)
            XCTFail("An unconfirmed preview cannot write a workout.")
        } catch {}
        XCTAssertEqual(store.data?.history.count, 0)
        let stale = try InformationItem(original.replacingOccurrences(of: "테스트 관찰", with: "수정된 관찰"))
        do {
            _ = try await inbox.prepare(selected: stale, mapping: reviewed, confirmed: true)
            XCTFail("A stale source preview must not be applied.")
        } catch {}
        let (reservation, retry) = try await inbox.prepare(selected: item, mapping: reviewed, confirmed: true)
        XCTAssertFalse(retry)
        try await InformationWriter.writeWorkout(reservation, retry: false, store: store)
        // Simulate an interruption after the owner commit and before the receipt is closed.
        let restored = WorkoutStore(repository: repository, cardio: CardioTracker(databaseDirectory: dir))
        await restored.load()
        let journal = InformationInbox(file: url)
        try await InformationWriter.apply(inbox: journal, store: restored, item: item, mapping: reviewed, approved: true)
        XCTAssertEqual(restored.data?.history.count, 1)
        let result = try XCTUnwrap(restored.data?.history.first)
        XCTAssertEqual(result.exercises.first?.sets.count, 3)
        XCTAssertEqual(result.exercises.first?.sets.first?.weightKg, 20)
        XCTAssertEqual(result.exercises.first?.sets.first?.reps, 8)
        XCTAssertEqual(result.sessionNote, "테스트")
        try await restored.deleteCompletedWorkout(result.id)
        let amended = try ActivityInformation.shared.draft(newId: UUID().uuidString.lowercased(), original: item.source)
        _ = try await journal.insert(amended, ownerReviewed: true, parent: item.id)
        let after = try await journal.load()
        XCTAssertEqual(after.records.count, 2)
        XCTAssertNotNil(after.records.last?.receipt?.appliedAt)
        for row in after.records {
            do {
                try await InformationWriter.apply(inbox: journal, store: restored, item: row, mapping: reviewed, approved: true)
                XCTFail("The same source lineage cannot be reapplied after native deletion.")
            } catch {}
        }
        XCTAssertEqual(restored.data?.history.count, 0)
    }
}
