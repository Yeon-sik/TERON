import XCTest

final class CardioRecordingTests: XCTestCase {
    override func setUpWithError() throws { continueAfterFailure = false }

    @MainActor private func control(_ app: XCUIApplication, _ text: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "identifier == %@ OR label == %@", text, text)).firstMatch
    }

    @MainActor private func tap(_ element: XCUIElement, file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertTrue(element.waitForExistence(timeout: 12), element.debugDescription, file: file, line: line)
        for _ in 0..<3 where !element.isHittable { XCUIApplication().swipeUp() }
        element.tap()
    }

    @MainActor private func choose(_ app: XCUIApplication, id: String, label: String, environment: String? = nil) {
        let tagged = control(app, "cardio_activity_" + id)
        if tagged.waitForExistence(timeout: 3) { tagged.tap() }
        else { tap(control(app, label)) }
        if let environment { tap(control(app, environment)) }
        let start = control(app, "cardio_start")
        if start.exists { start.tap() } else { tap(control(app, "운동 시작")) }
    }

    @MainActor func testOutdoorLocationDenialStillCompletesWithoutDistance() {
        let app = XCUIApplication()
        app.resetAuthorizationStatus(for: .location)
        app.launch()
        tap(app.tabBars.buttons["피트니스"])
        tap(app.buttons["fitness-cardio"])
        choose(app, id: "walking", label: "걷기", environment: "실외")
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        let deny = springboard.alerts.buttons.matching(NSPredicate(format: "label IN %@",
            ["Don’t Allow", "Don't Allow", "허용 안 함", "허용하지 않음"])).firstMatch
        XCTAssertTrue(deny.waitForExistence(timeout: 15))
        deny.tap()
        let status = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "위치 권한 필요")).firstMatch
        XCTAssertTrue(status.waitForExistence(timeout: 15), app.debugDescription)
        let finish = control(app, "완료")
        if !finish.isHittable { app.swipeUp() }
        tap(finish)
        tap(control(app, "운동 완료"))
        XCTAssertTrue(app.navigationBars["유산소 요약"].waitForExistence(timeout: 15))
        app.terminate()
    }

    @MainActor func testIndoorPauseRestartFinish() {
        let app = XCUIApplication()
        app.launch()
        tap(app.tabBars.buttons["피트니스"])
        tap(app.buttons["fitness-cardio"])
        choose(app, id: "stair_stepper", label: "스텝밀")
        tap(control(app, "일시정지"))
        XCTAssertTrue(control(app, "계속").waitForExistence(timeout: 12))
        app.terminate(); app.launch()
        tap(app.tabBars.buttons["피트니스"])
        tap(app.buttons["fitness-cardio"])
        tap(control(app, "계속"))
        tap(control(app, "완료"))
        tap(control(app, "운동 완료"))
        XCTAssertTrue(app.navigationBars["유산소 요약"].waitForExistence(timeout: 15), app.debugDescription)
        let completed = app.descendants(matching: .any).matching(
            NSPredicate(format: "label CONTAINS %@", "완료 · 실내")
        ).firstMatch
        XCTAssertTrue(completed.waitForExistence(timeout: 10), app.debugDescription)
        app.terminate(); app.launch()
        tap(app.tabBars.buttons["기록"])
        let row = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@ AND label CONTAINS %@", "cardio-history-", "스텝밀")).firstMatch
        for _ in 0..<5 where !row.isHittable { app.swipeUp() }
        tap(row)
        let unmeasured = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "미측정")).firstMatch
        XCTAssertTrue(unmeasured.waitForExistence(timeout: 10))
        app.terminate()
    }

    @MainActor func testPastIndoorDistanceAndPulseSurviveRestart() {
        let app = XCUIApplication()
        app.launch()
        tap(app.tabBars.buttons["기록"])
        tap(app.buttons["records-add"])
        tap(app.buttons["records-add-cardio"])
        choose(app, id: "rowing", label: "로잉머신")
        for (id, value) in [("past-cardio-minutes", "20"), ("past-cardio-distance", "3.25"), ("past-cardio-bpm", "145")] {
            let field = app.textFields[id]
            tap(field)
            field.typeText(value)
        }
        tap(app.buttons["save-past-cardio"])
        XCTAssertTrue(app.navigationBars["유산소 요약"].waitForExistence(timeout: 15), app.debugDescription)
        app.terminate(); app.launch()
        tap(app.tabBars.buttons["기록"])
        let row = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@ AND label CONTAINS %@", "cardio-history-", "로잉머신")).firstMatch
        for _ in 0..<5 where !row.isHittable { app.swipeUp() }
        tap(row)
        for value in ["00:20:00", "3.25 km", "145 bpm"] {
            let label = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", value)).firstMatch
            XCTAssertTrue(label.waitForExistence(timeout: 10), app.debugDescription)
        }
        app.terminate()
    }
}
