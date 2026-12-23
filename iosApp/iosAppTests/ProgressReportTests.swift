import Foundation
import XCTest
import YeonsikShared
@testable import YeonsikIosProof

final class ProgressReportTests: XCTestCase {
    @MainActor
    func testCanonicalAndLinkedExerciseCompareWithoutMatchingByName() throws {
        let catalog = try XCTUnwrap(OrdinaryExerciseCatalog.byID["chest_barbell_flat_bench_press"])
        let start = Date(timeIntervalSince1970: 1_800_000_000)
        func workout(_ day: String, _ reps: Int32, preset: Bool, link: Bool = false) -> LoggedWorkout {
            var exercise = LoggedExercise(id: UUID(), routineExerciseID: nil, name: "Bench",
                catalog: preset ? catalog : nil,
                sets: [LoggedSet(unit: .kg, weightKg: 20, reps: reps, completed: true),
                       LoggedSet(unit: .kg, weightKg: 999, reps: 100, completed: false)])
            if link { exercise.linkedCatalogID = catalog.id }
            return LoggedWorkout(id: UUID(), routineID: nil, title: "Upper", startedAt: start,
                completedAt: start, exercises: [exercise], manualDay: day)
        }
        let original = workout("2026-12-14", 8, preset: true)
        let linked = workout("2026-12-15", 10, preset: false, link: true)
        let manual = workout("2026-12-15", 50, preset: false)
        var incomplete = workout("2026-12-15", 30, preset: true)
        incomplete.completedAt = nil
        let report = ProgressReportSource.report(workouts: [manual, linked, incomplete, original], day: "2026-12-15")
        XCTAssertEqual(report.unlinkedExerciseCount, 1)
        XCTAssertEqual(report.unlinkedEvidence?.recordId, manual.id.uuidString)
        XCTAssertEqual(report.exercises.count, 1)
        let item = try XCTUnwrap(report.exercises.first)
        XCTAssertEqual(item.history.count, 2)
        XCTAssertEqual(item.comparison.current.session.recordId, linked.id.uuidString)
        XCTAssertEqual(ProgressPresentationKt.developmentComparisonValues(comparison: item.comparison, unit: .kg),
                       "이전 8회 → 최근 10회")
        let chest = try XCTUnwrap(report.bodyParts.first(where: { $0.bodyPart == "chest" }))
        XCTAssertEqual(chest.currentSets, 2)
    }
}
