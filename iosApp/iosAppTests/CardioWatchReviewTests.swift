import Foundation
import XCTest
import YeonsikShared
@testable import YeonsikIosProof

final class CardioWatchReviewTests: XCTestCase {
    @MainActor
    func testWatchReviewIncludesTheActiveTargetAndSameDayCompletedWorkoutsWithoutChangingDailyExport() throws {
        let day = "2026-06-01"
        let formatter = WorkoutHistoryRecord.dayFormatter()
        let start = try XCTUnwrap(formatter.date(from: day))
        let active = LoggedWorkout(id: UUID(), routineID: nil, title: "현재 운동", startedAt: start, exercises: [])
        let completed = LoggedWorkout(id: UUID(), routineID: nil, title: "같은 날 운동", startedAt: start,
                                      completedAt: start.addingTimeInterval(1200), exercises: [])
        let previous = LoggedWorkout(id: UUID(), routineID: nil, title: "이전 운동", startedAt: start,
                                     completedAt: start.addingTimeInterval(900), exercises: [], manualDay: "2026-05-31")
        let cardio = CardioLog(activityID: "running", environmentID: "indoor", title: "달리기", startedAt: start,
                               status: "completed", durationMillis: 1_200_000, manualMeters: 3250, averageBpm: 145)
        let history = [active, completed, previous]
        let review = DailyWorkoutView.sourcesByDay(history: history, cardio: [cardio], formatter: formatter,
                                                   watchRecord: active)
        XCTAssertEqual(Set(review.keys), [day])
        let rows = try XCTUnwrap(review[day])
        XCTAssertEqual(rows.map(\.id), [completed.id.uuidString, active.id.uuidString, cardio.id.uuidString.lowercased()])
        XCTAssertNil(rows[1].endMillis)
        XCTAssertNil(rows[1].durationSeconds)
        XCTAssertEqual(rows[2].manualHeartRateBpm?.doubleValue, 145)
        XCTAssertEqual(rows[2].distanceMeters?.doubleValue, 3250)
        let daily = DailyWorkoutView.sourcesByDay(history: history, cardio: [cardio], formatter: formatter)
        XCTAssertEqual(daily[day]?.count, 2)
        XCTAssertEqual(daily["2026-05-31"]?.first?.id, previous.id.uuidString)
        XCTAssertFalse(daily.values.joined().contains { $0.id == active.id.uuidString })
    }

    @MainActor
    func testCompletedWatchTargetUsesTheImportedDayOnceAndPreservesItsIdentity() throws {
        let date = "2026-11-09"
        let source = WorkoutImportSource(owner: "test", app: "android", recordID: "123", day: date)
        let workout = LoggedWorkout(id: UUID(), routineID: nil, title: "가져온 운동",
                                    startedAt: Date(timeIntervalSince1970: 1_700_000_000),
                                    completedAt: Date(timeIntervalSince1970: 1_700_000_300),
                                    exercises: [], importSource: source)
        let formatter = WorkoutHistoryRecord.dayFormatter()
        let review = DailyWorkoutView.sourcesByDay(history: [workout], cardio: [], formatter: formatter,
                                                   watchRecord: workout)
        let daily = DailyWorkoutView.sourcesByDay(history: [workout], cardio: [], formatter: formatter)
        XCTAssertEqual(Set(review.keys), [date])
        XCTAssertEqual(review[date]?.count, 1)
        let selected = try XCTUnwrap(review[date]?.first)
        XCTAssertEqual(selected.id, daily[date]?.first?.id)
        XCTAssertNil(selected.startMillis)
        XCTAssertNil(selected.endMillis)
    }
}
