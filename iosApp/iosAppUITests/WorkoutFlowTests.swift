import XCTest
import UIKit

final class WorkoutFlowTests: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    @MainActor private func auditLaunch(_ theme: String) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        tap(app.tabBars.buttons["설정"])
        let appearance = bodyControl(app, identifier: "display-" + theme, label: theme == "dark" ? "어둡게" : "밝게")
        tap(appearance)
        assertSelected(appearance)
        tap(bodyControl(app, identifier: "display-lb", label: "파운드"))
        return app
    }

    @MainActor private func audit(_ label: String, theme: String, app: XCUIApplication, showing anchor: XCUIElement) {
        XCTAssertTrue(anchor.waitForExistence(timeout: 15), app.debugDescription)
        let shot = XCTAttachment(screenshot: app.screenshot())
        shot.name = "audit-" + theme + "-" + label
        shot.lifetime = .keepAlways
        add(shot)
    }


    @MainActor
    func testDevelopmentSettingsPersistAndCancelKeepsTarget() {
        // The development simulator phase restores the catalog checkpoint. Keep
        // this test independent of the order in which other test classes run.
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        func openSettings() {
            tap(app.tabBars.buttons["기록"])
            tap(app.buttons["record-section-발전"])
            tap(app.buttons["progress-settings"])
        }
        openSettings()
        let goal = app.descendants(matching: .any)["progress-goal"]
        tap(goal)
        tap(app.buttons["progress-save"])
        let summary = app.staticTexts["근비대 · 주 3회 · 가슴"].firstMatch
        XCTAssertTrue(summary.waitForExistence(timeout: 15), app.debugDescription)
        app.terminate()
        app.launch()
        openSettings()
        XCTAssertTrue(summary.waitForExistence(timeout: 15))
        tap(goal)
        tap(app.buttons["취소"])
        XCTAssertTrue(summary.waitForExistence(timeout: 15))
        tap(app.navigationBars["발전 설정"].buttons["닫기"])

        func item(_ prefix: String) -> XCUIElement {
            app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH %@", prefix)).firstMatch
        }
        func reveal(_ element: XCUIElement, file: StaticString = #filePath, line: UInt = #line) {
            guard element.waitForExistence(timeout: 15) else {
                XCTFail("Missing control: " + app.debugDescription, file: file, line: line)
                return
            }
            // A full swipe can jump past a short row. Move by at most a third
            // of the viewport, without coasting, and correct in either direction.
            let window = app.frame
            for _ in 0..<10 {
                let y = (element.frame.midY - window.minY) / window.height
                if (0.24...0.80).contains(y) && element.isHittable { return }
                let start: CGFloat = y > 0.5 ? 0.71 : 0.35
                let delta = min(0.34, max(-0.34, 0.51 - y))
                let from = app.coordinate(withNormalizedOffset: CGVector(dx: 0.47, dy: start))
                let to = app.coordinate(withNormalizedOffset: CGVector(dx: 0.47, dy: start + delta))
                from.press(forDuration: 0.06, thenDragTo: to, withVelocity: .slow, thenHoldForDuration: 0.25)
            }
            XCTAssertTrue(element.isHittable, app.debugDescription, file: file, line: line)
        }
        let picker = app.buttons["development-picker"]
        let choice = item("development-choice-")
        let progress = item("development-progress-")
        reveal(picker)
        tap(picker)
        XCTAssertTrue(choice.waitForExistence(timeout: 15))
        if choice.value as? String == "선택됨" { tap(choice) }
        tap(app.buttons["선택 저장"])
        XCTAssertTrue(app.buttons["비교할 운동 고르기"].waitForExistence(timeout: 15))
        app.terminate()
        app.launch()
        tap(app.tabBars.buttons["기록"])
        tap(app.buttons["record-section-발전"])
        let empty = app.buttons["비교할 운동 고르기"]
        reveal(empty)
        tap(empty)
        tap(choice)
        tap(app.buttons["선택 저장"])
        reveal(progress)
        tap(progress)
        let record = item("development-record-")
        reveal(record)
        let occurrence = String(record.identifier.dropFirst("development-record-".count))
        tap(record)
        XCTAssertTrue(app.descendants(matching: .any)["exercise-history-" + occurrence].waitForExistence(timeout: 15))
        tap(app.navigationBars.buttons.firstMatch)
        XCTAssertTrue(record.waitForExistence(timeout: 15))
        tap(app.navigationBars.buttons.firstMatch)

        let context = bodyControl(app, identifier: "development-context", label: "훈련 분포·기록 참고")
        reveal(context)
        tap(context)
        let evidence = bodyControl(app, identifier: "development-evidence", label: "연구 근거로 추가 점검")
        reveal(evidence)
        tap(evidence)
        XCTAssertTrue(app.staticTexts["development-evidence-loaded-0"].waitForExistence(timeout: 15), app.debugDescription)
        tap(app.buttons["development-refresh-evidence"])
        XCTAssertTrue(app.staticTexts["development-evidence-loaded-1"].waitForExistence(timeout: 15), app.debugDescription)
        tap(app.navigationBars["연구 근거로 추가 점검"].buttons["닫기"])

        app.terminate()
        app.launch()
        tap(app.tabBars.buttons["기록"])
        tap(app.buttons["record-section-발전"])
        XCTAssertTrue(progress.waitForExistence(timeout: 15))
        let detail = app.descendants(matching: .any)["development-suggestion-detail"]
        reveal(detail)
        tap(detail)
        let start = app.buttons["development-start"]
        reveal(start)
        tapEnabled(start)
        let finish = app.buttons["finish-workout"]
        XCTAssertTrue(finish.waitForExistence(timeout: 15), app.debugDescription)
        XCTAssertFalse(finish.isEnabled)
        let bench = app.descendants(matching: .any)["exercise-바벨 플랫 벤치 프레스"]
        XCTAssertTrue(bench.waitForExistence(timeout: 15))
        XCTAssertTrue(bench.label.contains("0/1세트"))
        XCTAssertTrue(app.descendants(matching: .any)["exercise-머신 디클라인 체스트 프레스"].exists)
        tap(app.buttons["진행 중 운동 삭제"])
        tap(app.buttons["운동 삭제"])
        waitUntilGone(finish)
        app.terminate()
    }

    @MainActor
    func testRootTabSwipesRespectHomeBoundary() {
        let app = XCUIApplication()
        app.launch()
        let home = app.tabBars.buttons["메인"]
        let fitness = app.tabBars.buttons["피트니스"]
        XCTAssertTrue(home.waitForExistence(timeout: 15))
        XCTAssertTrue(home.isSelected)
        app.swipeRight()
        XCTAssertTrue(home.isSelected)
        app.swipeLeft()
        assertSelected(fitness)
        app.swipeRight()
        assertSelected(home)
        app.terminate()
    }

    @MainActor func testPrepareTransfer() { auditLaunch("dark").terminate() }
    @MainActor func testAuditRoutesDark() { auditMemo("dark") }
    @MainActor func testAuditRoutesLight() { auditMemo("light") }
    @MainActor private func auditMemo(_ theme: String) {
        let app = auditLaunch(theme)
        func photo(_ name: String, _ anchor: XCUIElement) { audit(name, theme: theme, app: app, showing: anchor) }
        photo("settings", app.buttons["운동 가져오기"])
        tap(app.tabBars.buttons["메인"])
        photo("home", bodyControl(app, identifier: "home-quick-strength", label: "무산소"))
        tap(app.tabBars.buttons["피트니스"])
        photo("fitness", app.buttons["무산소 운동"])
        tap(app.tabBars.buttons["기록"])
        photo("records", app.buttons["records-open-day"])
        func openMemoSync() {
            let day = app.buttons["records-open-day"]
            XCTAssertTrue(day.waitForExistence(timeout: 15), app.debugDescription)
            pressToolbarButton(app.navigationBars["기록"].buttons["동기화 계정"], in: app)
            tap(app.buttons["Memo 기록 동기화"])
        }
        openMemoSync()
        photo("memo-login", app.textFields["이메일"])
        app.terminate()
        app.launchArguments += ["-SyntheticMemoPreview"]
        app.launch()
        tap(app.tabBars.buttons["기록"])
        openMemoSync()
        tap(app.buttons["합성 응답 불러오기"])
        tap(app.navigationBars.buttons.firstMatch)
        tap(app.buttons["닫기"])
        tap(app.tabBars.buttons["메인"])
        photo("sample-home", bodyControl(app, identifier: "home-quick-strength", label: "무산소"))
        verifyHomeHistory(app, theme: theme)
        tap(app.tabBars.buttons["기록"])
        photo("sample-records", app.buttons["records-open-day"])
        tap(app.buttons["records-open-day"])
        photo("sample-day", app.buttons["memo-meal-meal"])
        let meals = app.buttons.matching(identifier: "memo-meal-meal").allElementsBoundByIndex
        guard let visible = meals.last(where: { $0.isHittable }) else { XCTFail("No visible meal button"); return }
        visible.tap()
        photo("sample-meal", app.staticTexts["추정 영양 정보"])
        tap(app.buttons["memo-meal-close"])
        tap(app.buttons["닫기"])
        tap(app.buttons["record-section-발전"])
        photo("sample-progress", app.staticTexts["체중 변화"])
        tap(app.buttons["record-section-통계"])
        photo("sample-statistics", app.staticTexts["기간 요약"])
        app.terminate()
    }



    // The synthetic Memo page contains both today's workout and yesterday's meal.
    @MainActor private func verifyHomeHistory(_ app: XCUIApplication, theme: String) {
        let dates = bodyControl(app, identifier: "home-activity-date-list", label: "날짜 목록")
        // The date-list control can be visible while most of the calendar is still below the fold.
        app.swipeUp()
        for _ in 0..<2 where !dates.isHittable { app.swipeUp() }
        audit("home-history", theme: theme, app: app, showing: dates)
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.dateFormat = "yyyy-MM-dd"
        let yesterday = formatter.string(from: Date().addingTimeInterval(-86400))
        let option = app.descendants(matching: .any)["home-activity-date-option-" + yesterday]
        let open = bodyControl(app, identifier: "home-activity-open-records", label: "기록 보기 ›")
        tap(dates)
        tap(option)
        audit("home-preview", theme: theme, app: app, showing: open)
        tap(bodyControl(app, identifier: "home-activity-preview-close", label: "기록 요약 닫기"))
        waitUntilGone(open)
        tap(dates)
        tap(option)
        tap(open)
        let selected = app.buttons["records-day-" + yesterday]
        XCTAssertTrue(selected.waitForExistence(timeout: 15), app.debugDescription)
        XCTAssertTrue(selected.isSelected)
    }

    @MainActor
    func testImportAndroidBackupThroughFilesAndReopenHistory() {
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        tap(app.tabBars.buttons["설정"])
        tap(app.buttons["운동 가져오기"])

        func pickLocalBackup() {
            let list = app.buttons["list-local-backups"]
            for _ in 0..<3 where !list.isHittable { app.swipeDown() }
            tap(list)
            tap(app.buttons["local-backup-AndroidWorkoutFixture.json"])
            print("Android transfer selection route = Fitness Documents list")
        }
        func confirmBackup() {
            let confirm = app.buttons["confirm-workout-import"]
            XCTAssertTrue(confirm.waitForExistence(timeout: 15), app.debugDescription)
            for _ in 0..<4 where !confirm.isHittable { app.swipeUp() }
            tap(confirm)
        }
        func pickBackup() {
            tap(app.buttons["pick-workout-file"])
            let file = app.cells
                .matching(NSPredicate(format: "label BEGINSWITH[c] %@", "AndroidWorkoutFixture")).firstMatch
            if !file.waitForExistence(timeout: 2) {
                let browse = app.tabBars.buttons["Browse"]
                if browse.waitForExistence(timeout: 3) { browse.tap() }
                let local = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "On My iPhone")).firstMatch
                let folder = app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", "TERON")).firstMatch
                for _ in 0..<4 where !file.exists && !folder.exists && !local.exists {
                    let back = app.navigationBars.buttons.matching(NSPredicate(format:
                        "label IN %@", ["Browse", "Locations", "Back", "On My iPhone"])).firstMatch
                    if back.waitForExistence(timeout: 2) { back.tap() }
                    else if browse.exists { browse.tap() }
                }
                if !file.exists && !folder.exists { tap(local) }
                if !file.exists { tap(folder) }
            }
            XCTAssertTrue(file.waitForExistence(timeout: 15), app.debugDescription)
            // Files is hosted in a separate view hierarchy. On iOS 26 a tap
            // relative to its thumbnail can land outside the visible document.
            let thumbnail = file.images.firstMatch
            if thumbnail.exists {
                screenCenter(of: thumbnail, in: app).tap()
            } else {
                file.tap()
            }
            let open = app.buttons["Open"]
            if open.waitForExistence(timeout: 2), open.isEnabled { open.tap() }
            let confirm = app.buttons["confirm-workout-import"]
            if !confirm.waitForExistence(timeout: 4), file.exists {
                file.tap()
                if open.waitForExistence(timeout: 2), open.isEnabled { open.tap() }
            }
            // Some simulator Files providers keep the picker open after a
            // selection. Exercise the same public, user-confirmed preview from
            // the app's Documents list and record which route actually worked.
            if !confirm.waitForExistence(timeout: 5), file.exists {
                tap(app.buttons["Cancel"])
                pickLocalBackup()
            } else {
                print("Android transfer selection route = system picker")
            }
            confirmBackup()
        }

        let result = app.staticTexts["import-result"]
        pickBackup()
        XCTAssertTrue(result.waitForExistence(timeout: 15))
        XCTAssertTrue(result.label.contains("근력 1건"), result.label)
        pickLocalBackup()
        confirmBackup()
        XCTAssertTrue(result.waitForExistence(timeout: 15))
        XCTAssertTrue(result.label.contains("중복 2건"), result.label)
        app.terminate()
        app.launch()
        tap(app.tabBars.buttons["기록"])
        let history = app.buttons["history-Android Transfer Strength"]
        for _ in 0..<5 where !history.isHittable { app.swipeUp() }
        tap(history)
        XCTAssertTrue(app.staticTexts["100 lb · 10회"].waitForExistence(timeout: 15))
        let timedSet = app.staticTexts["체중 · 45초"]
        for _ in 0..<4 where !timedSet.exists { app.swipeUp() }
        XCTAssertTrue(timedSet.exists, app.debugDescription)
    }

    @MainActor
    func testCatalogAppendPreservesCompletedWorkout() {
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        let name = "ParityBench Edited"
        let added = "머신 디클라인 체스트 프레스"
        func openRoutine() {
            tap(app.tabBars.buttons["피트니스"])
            tap(app.buttons["무산소 운동"])
            tap(app.descendants(matching: .any).matching(identifier: "routine-\(name)").firstMatch)
        }
        app.launch()
        openRoutine()
        tap(app.buttons["add-catalog-exercise"])
        let recent = bodyControl(app, identifier: "catalog-sort-recent", label: "최근 사용")
        let byName = bodyControl(app, identifier: "catalog-sort-name", label: "이름")
        let results = app.buttons.matching(NSPredicate(
            format: "identifier BEGINSWITH %@ OR identifier BEGINSWITH %@", "catalog-family-", "catalog-select-"
        ))
        func expectFirst(_ identifier: String) {
            // UIKit image views can put a clipped bottom row first in the accessibility tree.
            // Compare the displayed result positions below the sort controls instead.
            let expected = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in
                guard recent.exists else { return false }
                let bounds = app.frame
                let listTop = recent.frame.maxY
                let first = results.allElementsBoundByIndex
                    .map { (button: $0, frame: $0.frame) }
                    .filter { !$0.frame.isEmpty && $0.frame.minY >= listTop && bounds.intersects($0.frame) }
                    .min { $0.frame.minY < $1.frame.minY }
                return first?.button.identifier == identifier
            }, object: nil)
            XCTAssertEqual(XCTWaiter.wait(for: [expected], timeout: 20), .completed, app.debugDescription)
        }
        expectFirst("catalog-family-bench_press")
        assertCatalogImage("chest_barbell_flat_bench_press", in: app, family: true)
        tap(byName)
        expectFirst("catalog-family-rollout")
        tap(recent)
        expectFirst("catalog-family-bench_press")
        searchCatalog("Machine Decline Chest Press", in: app)
        let pick = bodyControl(app, identifier: "catalog-select-chest_machine_decline_chest_press", label: "\(added) 선택")
        XCTAssertTrue(pick.waitForExistence(timeout: 15))
        assertCatalogImage("chest_machine_decline_chest_press", in: app)
        let toggle = bodyControl(app, identifier: "catalog-filters", label: "필터")
        tap(toggle)
        let equipment = bodyControl(app, identifier: "catalog-equipment", label: "기구")
        tap(equipment)
        tap(bodyControl(app, identifier: "catalog-equipment-free_weight", label: "프리웨이트"))
        let empty = app.descendants(matching: .any).matching(
            NSPredicate(format: "label BEGINSWITH %@", "검색 결과가 없습니다.")
        ).firstMatch
        XCTAssertTrue(empty.waitForExistence(timeout: 15))
        XCTAssertFalse(pick.exists)
        tap(equipment)
        tap(bodyControl(app, identifier: "catalog-equipment-machine", label: "머신"))
        tap(bodyControl(app, identifier: "catalog-filters", label: "필터 닫기"))
        tap(pick)
        tap(byName)
        XCTAssertTrue(pick.waitForExistence(timeout: 10))
        XCTAssertEqual(app.textFields["종목 검색"].value as? String, "Machine Decline Chest Press")
        tap(bodyControl(app, identifier: "catalog-reset", label: "필터 초기화"))
        expectFirst("catalog-family-bench_press")
        let cleared = app.textFields["종목 검색"]
        XCTAssertTrue(cleared.waitForExistence(timeout: 10))
        XCTAssertTrue((cleared.value as? String ?? "").isEmpty, cleared.debugDescription)
        tap(bodyControl(app, identifier: "exercise-picker-confirm", label: "1개 종목 추가"))
        XCTAssertTrue(app.staticTexts[added].waitForExistence(timeout: 15))
        app.terminate()
        app.launch()
        openRoutine()
        XCTAssertTrue(app.staticTexts["바벨 플랫 벤치 프레스"].exists)
        XCTAssertTrue(app.staticTexts[added].exists)
        tap(app.navigationBars.buttons.firstMatch)
        tap(app.tabBars.buttons["기록"])
        tap(revealHistory("ParityBench", in: app))
        XCTAssertTrue(app.staticTexts["100 lb · 10회"].exists)
        XCTAssertTrue(app.staticTexts["RIR 2"].exists)
        XCTAssertFalse(app.staticTexts[added].exists)
        app.terminate()
    }

    @MainActor
    func testTimedAndAssistedSetsSurviveRelaunch() {
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        tap(app.tabBars.buttons["설정"])
        tap(bodyControl(app, identifier: "display-lb", label: "파운드"))
        tap(app.tabBars.buttons["피트니스"])
        tap(app.buttons["무산소 운동"])
        tap(app.buttons["start-free-workout"])
        XCTAssertTrue(app.navigationBars["루틴 없이 운동"].waitForExistence(timeout: 15), app.debugDescription)

        let catalogBar = app.navigationBars["종목 선택"]
        func openWorkoutCatalog() {
            let add = app.navigationBars["루틴 없이 운동"].buttons["workout-add-exercise"]
            let ready = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in
                !catalogBar.exists && add.exists && add.isEnabled && add.isHittable
            }, object: nil)
            guard XCTWaiter.wait(for: [ready], timeout: 15) == .completed else {
                XCTFail("Workout toolbar not ready\n\(app.debugDescription)")
                return
            }
            screenCenter(of: add, in: app).tap()
            XCTAssertTrue(catalogBar.waitForExistence(timeout: 15), "Catalog did not open\n\(app.debugDescription)")
        }
        let done = app.buttons["catalog-variants-done"]
        func openVariants(_ search: String, family: String) {
            searchCatalog(search, in: app)
            waitUntilGone(app.keyboards.firstMatch)
            tapEnabled(app.buttons["catalog-family-\(family)"])
            // Wait for the modal accessibility tree before timing individual variant interactions.
            XCTAssertTrue(done.waitForExistence(timeout: 45), app.debugDescription)
        }
        func toggleVariant(_ preset: String, expectedCount: Int) {
            tapEnabled(app.buttons["catalog-select-\(preset)"])
            let updated = XCTNSPredicateExpectation(
                predicate: NSPredicate(format: "label CONTAINS %@", "\(expectedCount)개 담김"),
                object: done
            )
            XCTAssertEqual(XCTWaiter.wait(for: [updated], timeout: 10), .completed, done.debugDescription)
        }
        func completeAndReturn(_ name: String) {
            tap(app.buttons["입력 저장"])
            waitUntilGone(app.keyboards.firstMatch)
            let complete = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH %@", "complete-set-")).firstMatch
            tapEnabled(complete)
            tap(app.navigationBars.buttons.firstMatch)
            let saved = app.buttons.matching(NSPredicate(format: "identifier == %@ AND label CONTAINS %@",
                                                          "exercise-\(name)", "1/1세트")).firstMatch
            XCTAssertTrue(saved.waitForExistence(timeout: 10), app.debugDescription)
        }
        // Partial queries keep multiple variants visible. Exact names select a single preset.
        let plank = "abs_bodyweight_plank"
        let pullUp = "back_machine_assisted_pull_up"
        openWorkoutCatalog()
        openVariants("Plan", family: "plank")
        assertCatalogImage(plank, in: app)
        toggleVariant(plank, expectedCount: 1)
        toggleVariant(plank, expectedCount: 0)
        toggleVariant(plank, expectedCount: 1)
        tapEnabled(done)
        waitUntilGone(done)
        let queuedPlank = app.buttons["catalog-pending-remove-\(plank)"]
        XCTAssertTrue(queuedPlank.waitForExistence(timeout: 10))
        tap(app.buttons["catalog-reset"])
        openVariants("Assisted Pull", family: "pull_up")
        toggleVariant(pullUp, expectedCount: 2)
        tapEnabled(done)
        waitUntilGone(done)
        XCTAssertTrue(queuedPlank.waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["catalog-pending-remove-\(pullUp)"].waitForExistence(timeout: 10))
        // check-typed-workout.py also checks the persisted IDs in the order selected here.
        tapEnabled(app.buttons["exercise-picker-confirm"])
        XCTAssertTrue(app.buttons["exercise-플랭크"].waitForExistence(timeout: 15))
        XCTAssertTrue(app.buttons["exercise-어시스트 풀업"].waitForExistence(timeout: 15))

        // An existing preset remains visible both as an exact match and inside its family.
        openWorkoutCatalog()
        let existing = app.descendants(matching: .any).matching(identifier: "catalog-select-\(plank)").firstMatch
        func assertAlreadyAdded() {
            guard existing.waitForExistence(timeout: 15) else {
                XCTFail("Existing plank is missing\n\(app.debugDescription)")
                return
            }
            XCTAssertFalse(existing.isEnabled, existing.debugDescription)
            XCTAssertTrue(existing.label.contains("추가됨"), existing.debugDescription)
        }
        searchCatalog("Plank", in: app)
        waitUntilGone(app.keyboards.firstMatch)
        assertAlreadyAdded()
        tap(app.buttons["catalog-reset"])
        openVariants("Plan", family: "plank")
        assertAlreadyAdded()
        let side = "abs_bodyweight_side_plank"
        toggleVariant(side, expectedCount: 1)
        tapEnabled(done)
        waitUntilGone(done)
        XCTAssertTrue(app.buttons["catalog-pending-remove-\(side)"].waitForExistence(timeout: 10))
        XCTAssertFalse(queuedPlank.exists)
        tap(catalogBar.buttons["닫기"])
        waitUntilGone(catalogBar)
        tap(app.buttons["exercise-플랭크"])
        let seconds = app.textFields["시간(초)"]
        enterBodyWeight("45", into: seconds, in: app)
        XCTAssertFalse(app.textFields["RIR"].exists)
        completeAndReturn("플랭크")
        tap(app.buttons["exercise-어시스트 풀업"])
        enterBodyWeight("35", into: app.textFields["보조(lb)"], in: app)
        tap(app.buttons["다음"])
        tap(app.keyboards.keys["8"])
        assertFieldValue("8", in: app.textFields["횟수"])
        tap(app.buttons["다음"])
        completeAndReturn("어시스트 풀업")

        app.terminate()
        app.launch()
        tap(app.tabBars.buttons["피트니스"])
        tap(app.descendants(matching: .any)["resume-workout"])
        tap(app.buttons["exercise-플랭크"])
        assertFieldValue("45", in: seconds)
        tap(app.navigationBars.buttons.firstMatch)
        tap(app.buttons["exercise-어시스트 풀업"])
        assertFieldValue("35", in: app.textFields["보조(lb)"])
        assertFieldValue("8", in: app.textFields["횟수"])
        tap(app.navigationBars.buttons.firstMatch)
        tapEnabled(app.buttons["finish-workout"])
        XCTAssertTrue(app.navigationBars["운동 요약"].waitForExistence(timeout: 15))
        let records = bodyControl(app, identifier: "summary-records", label: "기록에서 보기")
        for _ in 0..<12 where !records.isHittable { app.swipeUp() }
        tap(records)
        tap(revealHistory("루틴 없이 운동", in: app))
        XCTAssertTrue(app.staticTexts["체중 · 45초"].waitForExistence(timeout: 15))
        XCTAssertTrue(app.staticTexts["보조 35 lb · 8회"].exists)
        XCTAssertFalse(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "추정 1RM")).firstMatch.exists)
        app.terminate()
    }

    @MainActor
    private func assertCatalogImage(_ id: String, in app: XCUIApplication, family: Bool = false,
                                    file: StaticString = #filePath, line: UInt = #line) {
        let prefix = family ? "catalog-group-image-" : "catalog-image-"
        let preview = app.descendants(matching: .any).matching(identifier: prefix + id).firstMatch
        XCTAssertTrue(preview.waitForExistence(timeout: 15), "Missing thumbnail for \(id)\n\(app.debugDescription)",
                      file: file, line: line)
        XCTAssertFalse(preview.frame.isEmpty, file: file, line: line)
    }

    @MainActor
    private func searchCatalog(_ query: String, in app: XCUIApplication) {
        let field = app.textFields["종목 검색"]
        guard field.waitForExistence(timeout: 15) else {
            XCTFail("Catalog search field missing\n\(app.debugDescription)")
            return
        }
        // XCTest can expose the embedded UITextField's frame without a hit point.
        // Require a real tap and keyboard focus before sending any input.
        if field.isHittable {
            field.tap()
        } else {
            print("Catalog search: tapping visible field center at \(field.frame)")
            screenCenter(of: field, in: app).tap()
        }
        guard app.keyboards.firstMatch.waitForExistence(timeout: 10) else {
            XCTFail("Catalog search did not receive focus\n\(app.debugDescription)")
            return
        }
        field.typeText(query + "\n")
        assertFieldValue(query, in: field)
        tap(app.buttons["검색"])
    }

    @MainActor
    func testDropGroupsNotesAndRestSurviveRelaunch() {
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        let routineName = "StructureLab-" + String(UUID().uuidString.prefix(8))
        let first = "머신 디클라인 체스트 프레스"
        let second = "StructurePartner"
        func node(_ id: String) -> XCUIElement { app.descendants(matching: .any).matching(identifier: id).firstMatch }
        func reveal(_ control: XCUIElement) {
            // Scroll in the sheet's outer gutter so embedded UIKit editors do not consume the drag.
            for _ in 0..<6 {
                if control.exists && control.isHittable { return }
                let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.03, dy: 0.75))
                let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.03, dy: 0.35))
                start.press(forDuration: 0.04, thenDragTo: end)
            }
        }
        func openStrength() {
            tap(app.tabBars.buttons["피트니스"])
            tap(app.buttons["무산소 운동"])
        }
        func writeNote(_ tag: String, title: String, value: String) {
            let toggle = node(tag + "-toggle")
            reveal(toggle)
            tap(toggle)
            let input = app.textViews[title]
            XCTAssertTrue(input.waitForExistence(timeout: 10))
            if !app.frame.contains(input.frame) { reveal(input) }
            if input.isHittable { tap(input) }
            else { screenCenter(of: input, in: app).tap() }
            // UIKit owns the first responder while the keyboard changes the editor height.
            XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 10), app.debugDescription)
            app.typeText(value)
            let done = app.buttons["입력 완료"]
            if done.isHittable { tap(done) }
            let save = app.buttons[tag + "-save"]
            reveal(save)
            // The keyboard transition can delay an accessibility snapshot longer
            // than the old combined exists/enabled predicate's entire timeout.
            XCTAssertTrue(save.waitForExistence(timeout: 30))
            if !save.isEnabled {
                let enabled = XCTNSPredicateExpectation(predicate: NSPredicate(format: "enabled == true"), object: save)
                XCTAssertEqual(XCTWaiter.wait(for: [enabled], timeout: 30), .completed, save.debugDescription)
            }
            save.tap()
            waitUntilGone(save)
            let preview = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", value)).firstMatch
            XCTAssertTrue(preview.waitForExistence(timeout: 10), app.debugDescription)
        }
        func completion(_ number: Int) -> XCUIElement {
            app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@ AND label == %@", "complete-set-", "\(number)세트 완료")).firstMatch
        }
        app.launch()
        openStrength()
        tap(app.buttons["create-routine"])
        enter(routineName, into: app.textFields["routine-name"])
        enter("Machine Decline Chest Press\n", into: app.textFields["exercise-name"])
        tap(app.buttons["종목 추가"])
        enter(second, into: app.textFields.matching(identifier: "exercise-name").element(boundBy: 1))
        tap(app.buttons["save-routine"])
        tap(node("routine-" + routineName))
        tap(app.buttons["start-workout"])
        tap(node("exercise-" + first))
        tapEnabled(bodyControl(app, identifier: "add-set", label: "세트 추가"))
        tap(app.buttons["운동 설정"])
        tap(node("structure-type-1"))
        tap(bodyControl(app, identifier: "workout-set-type-warmup", label: "세트 유형 변경 · 워밍업"))
        let changed = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label CONTAINS %@", "워밍업"),
                                                object: node("structure-type-1"))
        XCTAssertEqual(XCTWaiter.wait(for: [changed], timeout: 10), .completed)
        tap(node("structure-type-1"))
        tap(bodyControl(app, identifier: "workout-set-type-drop", label: "세트 유형 변경 · 드롭세트"))
        // Wait for the saved type to recompose before checking the new child action.
        let addDrop = node("structure-add-drop-1")
        XCTAssertTrue(addDrop.waitForExistence(timeout: 30))
        tapEnabled(addDrop)
        tap(node("workout-exercise-group"))
        tap(node("exercise-group-type-compound"))
        tap(app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH %@ AND label CONTAINS %@",
            "exercise-group-partner-", second)).firstMatch)
        writeNote("workout-setup-note", title: "기구 설정/메모", value: "Seat 4")
        writeNote("workout-condition-note", title: "오늘 컨디션", value: "Training day")
        tap(app.buttons["닫기"])
        let root = completion(1)
        let child = completion(2)
        XCTAssertTrue(root.waitForExistence(timeout: 15))
        let rootID = root.identifier
        let childID = child.identifier
        tapEnabled(root)
        assertSelected(root)
        XCTAssertTrue(app.navigationBars[first].exists)
        XCTAssertFalse(app.buttons["건너뛰기"].exists)
        tapEnabled(child)
        XCTAssertTrue(app.navigationBars[second].waitForExistence(timeout: 15), app.debugDescription)
        let partnerSet = completion(1)
        XCTAssertTrue(partnerSet.waitForExistence(timeout: 10))
        XCTAssertNotEqual(partnerSet.identifier, rootID)
        tap(app.buttons["운동 설정"])
        let rest = app.textFields["운동 휴식 시간"]
        let options = app.navigationBars["세트·운동 설정"]
        XCTAssertTrue(options.waitForExistence(timeout: 10))
        XCTAssertEqual(app.textFields.matching(NSPredicate(format: "label == %@", "운동 휴식 시간")).count, 1)
        enterBodyWeight("600", into: rest, in: app, replacing: "90")
        tap(app.buttons["입력 저장"])
        waitUntilGone(app.keyboards.firstMatch)
        assertFieldValue("600", in: rest)
        tapEnabled(app.buttons["닫기"])
        waitUntilGone(options)
        XCTAssertTrue(rest.waitForExistence(timeout: 10))
        assertFieldValue("600", in: rest)
        tapEnabled(partnerSet)
        XCTAssertTrue(app.navigationBars[first].waitForExistence(timeout: 15), app.debugDescription)
        assertSelected(app.buttons[rootID])
        assertSelected(app.buttons[childID])
        XCTAssertTrue(app.buttons["건너뛰기"].waitForExistence(timeout: 15))
        app.terminate()
        app.launch()
        tap(app.tabBars.buttons["피트니스"])
        tap(node("resume-workout"))
        tapEnabled(app.buttons["건너뛰기"])
        waitUntilGone(app.buttons["건너뛰기"])
        tap(node("exercise-" + first))
        tap(app.buttons["운동 설정"])
        XCTAssertTrue(node("structure-add-drop-1").waitForExistence(timeout: 10))
        XCTAssertTrue(node("workout-exercise-group").label.contains("컴파운드"))
        tap(app.buttons["닫기"])
        tap(app.navigationBars.buttons.firstMatch)
        tapEnabled(app.buttons["finish-workout"])
        let records = bodyControl(app, identifier: "summary-records", label: "기록에서 보기")
        for _ in 0..<12 where !records.isHittable { app.swipeUp() }
        tap(records)
        tap(revealHistory(routineName, in: app))
        XCTAssertTrue(app.staticTexts["Training day"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@ OR value == %@",
                                                                           "Seat 4", "Seat 4")).firstMatch.exists)
        openStrength()
        tap(node("routine-" + routineName))
        tap(app.buttons["start-workout"])
        tap(node("exercise-" + first))
        tap(app.buttons["운동 설정"])
        let setup = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Seat 4")).firstMatch
        reveal(setup)
        XCTAssertTrue(setup.waitForExistence(timeout: 10))
        XCTAssertFalse(app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "Training day")).firstMatch.exists)
        tap(app.buttons["닫기"])
        tap(app.navigationBars.buttons.firstMatch)
        let discard = app.buttons["진행 중 운동 삭제"]
        reveal(discard); tap(discard)
        tap(app.buttons["운동 삭제"])
        XCTAssertTrue(app.buttons["무산소 운동"].waitForExistence(timeout: 15))
        app.terminate()
    }

    @MainActor
    func testPastManualExerciseSurvivesRelaunch() {
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        let name = "StructurePastManual"
        app.launch()
        tap(app.tabBars.buttons["피트니스"])
        tap(app.buttons["무산소 운동"])
        tap(app.buttons["지난 운동 수동 등록"])
        let day = app.textFields["운동 날짜 (YYYY-MM-DD)"]
        XCTAssertTrue(day.waitForExistence(timeout: 15))
        XCTAssertEqual(app.textFields["시작 시각 (HH:mm)"].value as? String, "18:00")
        XCTAssertEqual(app.textFields["운동 시간 (분)"].value as? String, "60")
        let chosenDay = day.value as? String ?? ""
        XCTAssertEqual(chosenDay.count, 10)
        tap(app.buttons["세트 입력으로 이동"])
        tap(app.buttons["운동 직접 입력"])
        let save = app.buttons["운동 추가"]
        XCTAssertTrue(save.waitForExistence(timeout: 10))
        XCTAssertFalse(save.isEnabled)
        tap(app.textFields["운동명"])
        app.typeText(name + "\n")
        tap(bodyControl(app, identifier: "manual-choice-part", label: "부위: 선택"))
        tap(bodyControl(app, identifier: "manual-choice-part-legs", label: "하체"))
        tap(bodyControl(app, identifier: "manual-choice-equipment", label: "장비: 선택"))
        let kettlebell = bodyControl(app, identifier: "manual-choice-equipment-kettlebell", label: "케틀벨")
        let equipmentMenu = app.scrollViews.containing(.any, identifier: "manual-choice-equipment-kettlebell").firstMatch
        for _ in 0..<4 where !kettlebell.isHittable && equipmentMenu.exists { equipmentMenu.swipeUp() }
        tap(kettlebell)
        tap(bodyControl(app, identifier: "manual-choice-type", label: "기록 방식: 선택"))
        tap(bodyControl(app, identifier: "manual-choice-type-reps_only", label: "반복"))
        tapEnabled(save)
        let exercise = app.buttons["exercise-" + name]
        tap(exercise)
        enterBodyWeight("12", into: app.textFields["횟수"], in: app)
        tap(app.buttons["다음"])
        tap(app.buttons["입력 저장"])
        tapEnabled(app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH %@", "complete-set-")).firstMatch)
        tap(app.navigationBars.buttons.firstMatch)
        let completed = app.buttons.matching(NSPredicate(format: "identifier == %@ AND label CONTAINS %@", "exercise-" + name, "1/1세트")).firstMatch
        XCTAssertTrue(completed.waitForExistence(timeout: 15))
        app.terminate()
        app.launch()
        tap(app.tabBars.buttons["피트니스"])
        tap(app.descendants(matching: .any)["resume-workout"])
        tap(exercise)
        assertFieldValue("12", in: app.textFields["횟수"])
        tap(app.navigationBars.buttons.firstMatch)
        tapEnabled(app.buttons["finish-workout"])
        XCTAssertTrue(app.navigationBars["운동 요약"].waitForExistence(timeout: 15))
        app.terminate()
    }

    @MainActor
    func testRoutineRenamePreservesCompletedWorkout() throws {
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        let name = "ParityBench"
        let revised = "ParityBench Edited"
        tap(app.tabBars.buttons["피트니스"])
        tap(app.buttons["무산소 운동"])
        let routine = app.descendants(matching: .any).matching(identifier: "routine-\(name)").firstMatch
        // The simulator script completes and snapshots this workout before invoking this test.
        try XCTSkipUnless(routine.waitForExistence(timeout: 8), "Run scripts/ios/test-workout-simulator.sh to prepare the completed workout.")
        tap(routine)
        XCTAssertTrue(app.staticTexts["바벨 플랫 벤치 프레스"].waitForExistence(timeout: 10))
        func openRename() {
            tap(app.buttons["routine-management"])
            tap(app.buttons["이름 변경"])
        }
        let input = app.textFields.matching(NSPredicate(format: "label == %@", "루틴 이름")).firstMatch
        let save = bodyControl(app, identifier: "routine-rename-save", label: "이름 저장")
        func clearName() {
            tap(input)
            XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 10))
            input.coordinate(withNormalizedOffset: CGVector(dx: 0.92, dy: 0.5)).tap()
            input.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: name.count))
            let empty = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == nil OR value == %@", ""), object: input)
            XCTAssertEqual(XCTWaiter.wait(for: [empty], timeout: 5), .completed, input.debugDescription)
        }
        openRename()
        assertFieldValue(name, in: input)
        let editor = XCTAttachment(screenshot: app.screenshot())
        editor.name = "루틴 이름 변경"
        editor.lifetime = .keepAlways
        add(editor)
        clearName()
        XCTAssertFalse(save.isEnabled)
        input.typeText("Discard\n")
        tap(bodyControl(app, identifier: "routine-rename-cancel", label: "취소"))
        XCTAssertTrue(app.navigationBars[name].waitForExistence(timeout: 10))
        openRename()
        assertFieldValue(name, in: input)
        clearName()
        input.typeText(" \(revised) \n")
        tap(save)
        XCTAssertTrue(app.navigationBars[revised].waitForExistence(timeout: 15))

        app.terminate()
        app.launch()
        tap(app.tabBars.buttons["피트니스"])
        tap(app.buttons["무산소 운동"])
        XCTAssertTrue(app.descendants(matching: .any)["routine-\(revised)"].waitForExistence(timeout: 15))
        XCTAssertFalse(routine.exists)
        tap(app.tabBars.buttons["기록"])
        tap(revealHistory(name, in: app))
        XCTAssertTrue(app.staticTexts["바벨 플랫 벤치 프레스"].exists)
        XCTAssertTrue(app.staticTexts["100 lb · 10회"].exists)
        XCTAssertTrue(app.staticTexts["RIR 2"].exists)
        app.terminate()
    }

    @MainActor
    func testWorkoutSyncShowsAccountAndSignedOutState() {
        let app = XCUIApplication()
        app.launch()
        tap(app.tabBars.buttons["기록"])
        tap(app.buttons["record-section-발전"])
        XCTAssertTrue(app.staticTexts["체중 변화"].waitForExistence(timeout: 10))
        tap(app.buttons["record-section-통계"])
        XCTAssertTrue(app.staticTexts["기간 요약"].waitForExistence(timeout: 10))
        tap(app.buttons["record-section-기록"])
        tap(app.buttons["동기화 계정"])
        XCTAssertTrue(app.textFields["프로젝트 HTTPS 주소"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["로그인"].isEnabled)
        tap(app.buttons["Memo 기록 동기화"])
        XCTAssertTrue(app.secureTextFields["Memo Publishable 또는 anon 키"].waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["로그인"].isEnabled)
        tap(app.navigationBars.buttons.firstMatch)
        tap(app.buttons["닫기"])
        tap(app.buttons["하루 운동 기록"])
        let openSync = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "완료 운동 기기 간 동기화")).firstMatch
        tap(openSync)
        let signInInstructions = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "같은 Fitness 계정")).firstMatch
        XCTAssertTrue(signInInstructions.waitForExistence(timeout: 15))
        app.terminate()
    }

    @MainActor
    func testWorkoutRemainsAfterRelaunch() {
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()

        let name = "ParityBench"
        let exerciseName = "바벨 플랫 벤치 프레스"
        tap(app.tabBars.buttons["설정"])
        tap(bodyControl(app, identifier: "display-lb", label: "파운드"))
        tap(app.tabBars.buttons["피트니스"])
        tap(app.buttons["무산소 운동"])
        tap(app.buttons["create-routine"])
        enter(name, into: app.textFields["routine-name"])
        // An exact English or Korean preset name records the same canonical exercise as Android.
        enter("Barbell Flat Bench Press\n", into: app.textFields["exercise-name"])
        waitUntilGone(app.keyboards.firstMatch)
        let editor = app.navigationBars["루틴 만들기"]
        pressToolbarButton(editor.buttons["save-routine"], in: app)
        waitUntilGone(editor)
        let routines = app.descendants(matching: .any).matching(identifier: "routine-\(name)")
        XCTAssertTrue(routines.firstMatch.waitForExistence(timeout: 15))
        let routine = routines.element(boundBy: routines.count - 1)
        tap(routine)
        tap(app.buttons["start-workout"])

        let finish = app.buttons["finish-workout"]
        XCTAssertTrue(finish.waitForExistence(timeout: 15))
        XCTAssertFalse(finish.isEnabled)
        let exercise = app.descendants(matching: .any)["exercise-\(exerciseName)"]
        tap(exercise)
        func field(_ label: String, _ index: Int = 0) -> XCUIElement {
            app.textFields.matching(NSPredicate(format: "label == %@", label)).element(boundBy: index)
        }
        let menu = bodyControl(app, identifier: "menu-set-1", label: "1세트 설정")
        let completions = app.descendants(matching: .any).matching(NSPredicate(format: "identifier BEGINSWITH %@", "complete-set-"))
        let complete = completions.element(boundBy: 0)
        let firstRemove = bodyControl(app, identifier: "remove-set-1", label: "1세트 삭제")
        let weight = field("중량(lb)")
        let reps = field("횟수")
        let rir = field("RIR")
        XCTAssertTrue(firstRemove.waitForExistence(timeout: 10))
        assertFitnessTabHidden(in: app)
        XCTAssertFalse(firstRemove.isEnabled)
        tap(menu)
        tap(bodyControl(app, identifier: "set-unit-kg", label: "kg"))
        XCTAssertTrue(field("중량(kg)").waitForExistence(timeout: 10))
        tap(menu)
        tap(bodyControl(app, identifier: "set-unit-lb", label: "lb"))
        enterBodyWeight("95", into: weight, in: app)
        let keyboardScreen = XCTAttachment(screenshot: app.screenshot())
        keyboardScreen.name = "키보드를 연 일반 세트 편집기"
        keyboardScreen.lifetime = .keepAlways
        add(keyboardScreen)
        tap(app.buttons["다음"])
        tap(app.keyboards.keys["8"])
        assertFieldValue("8", in: reps)
        tap(app.buttons["다음"])
        tap(app.keyboards.keys["3"])
        assertFieldValue("3", in: rir)
        tap(app.buttons["입력 저장"])
        tapEnabled(complete)
        let screen = XCTAttachment(screenshot: app.screenshot())
        screen.name = "일반 세트 95lb 8회 RIR 3"
        screen.lifetime = .keepAlways
        add(screen)
        let firstID = complete.identifier
        XCTAssertTrue(firstID.hasPrefix("complete-set-"), complete.debugDescription)
        tap(app.navigationBars.buttons.firstMatch)
        let readyToFinish = XCTNSPredicateExpectation(predicate: NSPredicate(format: "enabled == true"), object: finish)
        XCTAssertEqual(XCTWaiter.wait(for: [readyToFinish], timeout: 15), .completed)

        app.terminate()
        app.launch()
        tap(app.tabBars.buttons["피트니스"])
        let resume = app.descendants(matching: .any)["resume-workout"]
        tap(resume)
        tap(exercise)
        XCTAssertEqual(complete.identifier, firstID)
        assertFieldValue("95", in: weight)
        assertFieldValue("8", in: reps)
        assertFieldValue("3", in: rir)
        enterBodyWeight("99", into: weight, in: app, replacing: "95")
        tap(app.navigationBars.buttons.firstMatch)
        tap(exercise)
        assertFieldValue("99", in: weight)
        tap(menu)
        tap(bodyControl(app, identifier: "set-discard-draft", label: "입력 취소"))
        assertFieldValue("95", in: weight)
        enterBodyWeight("100", into: weight, in: app, replacing: "95")
        enterBodyWeight("10", into: reps, in: app, replacing: "8")
        enterBodyWeight("2", into: rir, in: app, replacing: "3")
        tap(app.buttons["입력 저장"])
        tapEnabled(bodyControl(app, identifier: "add-set", label: "세트 추가"))
        let second = field("중량(lb)", 1)
        enterBodyWeight("50", into: second, in: app)
        enterBodyWeight("6", into: field("횟수", 1), in: app)
        enterBodyWeight("1", into: field("RIR", 1), in: app)
        tap(app.buttons["입력 저장"])
        tapEnabled(completions.element(boundBy: 1))
        XCTAssertFalse(firstRemove.isEnabled)
        tapEnabled(bodyControl(app, identifier: "remove-set-2", label: "2세트 삭제"))
        waitUntilGone(second)
        XCTAssertEqual(complete.identifier, firstID)
        assertFieldValue("100", in: weight)
        tap(app.navigationBars.buttons.firstMatch)
        app.terminate()
        app.launch()
        tap(app.tabBars.buttons["피트니스"])
        tap(resume)
        tap(finish)
        XCTAssertTrue(app.navigationBars["운동 요약"].waitForExistence(timeout: 15))
        let volume = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "1,000lb")).firstMatch
        XCTAssertTrue(volume.waitForExistence(timeout: 15), app.debugDescription)
        assertFitnessTabHidden(in: app)
        XCTAssertTrue(app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "완료 세트 1")).firstMatch.exists)
        let summary = XCTAttachment(screenshot: app.screenshot())
        summary.name = "완료 직후 운동 요약"
        summary.lifetime = .keepAlways
        add(summary)
        let recordsButton = bodyControl(app, identifier: "summary-records", label: "기록에서 보기")
        for _ in 0..<12 where !recordsButton.isHittable { app.swipeUp() }
        tap(recordsButton)
        tap(app.buttons["이전 달"])
        tap(app.buttons["records-today"])
        tap(app.buttons["records-open-day"])
        XCTAssertTrue(app.navigationBars["선택일 기록"].waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons.matching(identifier: "history-\(name)").firstMatch.waitForExistence(timeout: 10))
        tap(app.buttons["닫기"])
        let history = revealHistory(name, in: app)
        XCTAssertTrue(history.waitForExistence(timeout: 15))
        XCTAssertTrue(app.tabBars.buttons["기록"].isSelected)

        app.terminate()
        app.launch()
        tap(app.tabBars.buttons["피트니스"])
        tap(app.buttons["무산소 운동"])
        XCTAssertTrue(routine.waitForExistence(timeout: 15))
        XCTAssertFalse(resume.exists)
        tap(app.tabBars.buttons["기록"])
        tap(revealHistory(name, in: app))
        XCTAssertTrue(app.staticTexts[exerciseName].exists)
        XCTAssertTrue(app.staticTexts["100 lb · 10회"].exists)
        XCTAssertTrue(app.staticTexts["RIR 2"].exists)
        XCTAssertTrue(app.staticTexts["추정 1RM 60.5 kg"].exists)
        tap(app.tabBars.buttons["기록"])
        _ = revealHistory(name, in: app)
        XCTAssertTrue(history.waitForExistence(timeout: 15), app.debugDescription)
        XCTAssertFalse(app.staticTexts["100 lb · 10회"].exists)
        app.terminate()
    }

    @MainActor
    func testSharedBodyEditorPersistsAndBackCancels() {
        let app = XCUIApplication()
        app.launchArguments += ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()
        let recordsTab = app.tabBars.buttons["기록"]
        let add = bodyControl(app, identifier: "weight-add", label: "체중 기록 추가")
        let date = app.descendants(matching: .any).matching(
            NSPredicate(format: "identifier == %@ OR label BEGINSWITH %@", "weight-date", "날짜 선택")
        ).firstMatch
        let select = bodyControl(app, identifier: "weight-date-confirm", label: "선택")
        let input = app.textFields.matching(NSPredicate(format: "label BEGINSWITH %@", "체중 ")).firstMatch
        let save = bodyControl(app, identifier: "weight-save", label: "저장")
        let record = app.descendants(matching: .any).matching(NSPredicate(
            format: "identifier == %@ OR (label CONTAINS %@ AND label CONTAINS %@)",
            "weight-record", "kg", "수정"
        )).firstMatch

        XCTAssertTrue(app.tabBars.buttons["메인"].waitForExistence(timeout: 15))
        XCTAssertEqual(app.tabBars.buttons.allElementsBoundByIndex.map(\.label), ["메인", "피트니스", "기록", "설정"])
        XCTAssertTrue(app.tabBars.buttons["메인"].isSelected)
        tap(app.tabBars.buttons["피트니스"])
        tap(app.buttons["체중 기록"])
        XCTAssertTrue(date.waitForExistence(timeout: 15))
        tap(bodyControl(app, identifier: "weight-cancel", label: "취소"))
        waitUntilGone(date)
        tap(recordsTab)
        tap(app.buttons["체중 기록"])
        XCTAssertTrue(add.waitForExistence(timeout: 15), app.debugDescription)
        tap(add)
        tap(date)
        XCTAssertTrue(select.waitForExistence(timeout: 15))
        swipeBack(app)
        waitUntilGone(select)
        XCTAssertTrue(date.waitForExistence(timeout: 10), app.debugDescription)
        swipeBack(app)
        waitUntilGone(date)

        tap(add)
        enterBodyWeight("70.5", into: input, in: app)
        tap(save)
        waitUntilGone(date)
        XCTAssertTrue(record.waitForExistence(timeout: 15))

        app.terminate()
        app.launch()
        tap(recordsTab)
        tap(app.buttons["체중 기록"])
        tap(record)
        assertFieldValue("70.5", in: input)
        enterBodyWeight("72.5", into: input, in: app, replacing: "70.5")
        tap(save)
        waitUntilGone(date)
        tap(record)
        assertFieldValue("72.5", in: input)
        tap(bodyControl(app, identifier: "weight-delete", label: "이 기록 삭제"))
        waitUntilGone(record)

        tap(bodyControl(app, identifier: "weight-close", label: "닫기"))
        tap(app.tabBars.buttons["설정"])
        tap(bodyControl(app, identifier: "display-lb", label: "파운드"))
        tap(bodyControl(app, identifier: "display-light", label: "밝게"))
        app.terminate()
        app.launch()
        tap(app.tabBars.buttons["설정"])
        assertSelected(bodyControl(app, identifier: "display-lb", label: "파운드"))
        assertSelected(bodyControl(app, identifier: "display-light", label: "밝게"))
        tap(app.tabBars.buttons["메인"])
        let quickWeight = bodyControl(app, identifier: "home-quick-weight", label: "체중")
        for _ in 0..<3 where !quickWeight.isHittable { app.swipeUp() }
        tap(quickWeight)
        XCTAssertTrue(app.textFields["체중 lb"].waitForExistence(timeout: 15))
        enterBodyWeight("225", into: input, in: app)
        audit("weight-add", theme: "light", app: app, showing: save)
        tap(save)
        waitUntilGone(date)
        tap(app.tabBars.buttons["설정"])
        tap(bodyControl(app, identifier: "display-kg", label: "킬로그램"))
        tap(bodyControl(app, identifier: "display-system", label: "기기 설정"))
        assertSelected(bodyControl(app, identifier: "display-system", label: "기기 설정"))
        tap(bodyControl(app, identifier: "display-dark", label: "어둡게"))
        assertSelected(bodyControl(app, identifier: "display-dark", label: "어둡게"))
        tap(recordsTab)
        let weightRow = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "records-weight-entry-")).firstMatch
        let daySummary = app.staticTexts["records-day-counts"]
        let loaded = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label CONTAINS %@", "체중 기록"), object: daySummary)
        XCTAssertEqual(XCTWaiter.wait(for: [loaded], timeout: 15), .completed, app.debugDescription)
        // SwiftUI List materializes the weight row below the six-week calendar only after scrolling.
        for _ in 0..<3 where !weightRow.isHittable { app.swipeUp() }
        XCTAssertTrue(weightRow.isHittable, app.debugDescription)
        XCTAssertFalse(app.staticTexts["records-empty-day"].exists)
        XCTAssertEqual(weightRow.value as? String, "102.1kg")
        audit("weight-records", theme: "dark", app: app, showing: weightRow)
        tap(weightRow)
        assertFieldValue("102.06", in: input)
        audit("weight-edit", theme: "dark", app: app, showing: save)
        enterBodyWeight("0", into: input, in: app, replacing: "102.06")
        tap(save)
        let invalid = app.descendants(matching: .any).matching(
            NSPredicate(format: "label CONTAINS %@", "체중은 0보다 큰 숫자여야 합니다.")
        ).firstMatch
        XCTAssertTrue(invalid.waitForExistence(timeout: 10), app.debugDescription)
        assertFieldValue("0", in: input)
        tap(bodyControl(app, identifier: "weight-cancel", label: "취소"))
        waitUntilGone(date)
        let openDay = app.buttons["records-open-day"]
        let selector = app.buttons["record-section-통계"]
        // A partly visible cell can report hittable even when its center is behind the selector.
        for _ in 0..<3 {
            if openDay.isHittable && openDay.frame.minY >= selector.frame.maxY { break }
            app.swipeDown()
        }
        XCTAssertTrue(openDay.isHittable, app.debugDescription)
        XCTAssertGreaterThanOrEqual(openDay.frame.minY, selector.frame.maxY)
        tap(openDay)
        XCTAssertTrue(app.navigationBars["선택일 기록"].waitForExistence(timeout: 10), app.debugDescription)
        tap(weightRow)
        assertFieldValue("102.06", in: input)
        tap(bodyControl(app, identifier: "weight-cancel", label: "취소"))
        waitUntilGone(date)
        XCTAssertFalse(app.navigationBars["선택일 기록"].exists)
        let addRecord = app.buttons["records-add"]
        let weightKind = app.buttons["records-add-weight"]
        tap(addRecord)
        XCTAssertTrue(weightKind.waitForExistence(timeout: 10))
        XCTAssertEqual(weightKind.label, "체중")
        tap(addRecord)
        waitUntilGone(weightKind)
        tap(addRecord)
        tap(weightKind)
        assertFieldValue("102.06", in: input)
        tap(save)
        waitUntilGone(date)
        tap(app.buttons["체중 기록"])
        tap(record)
        assertFieldValue("102.06", in: input)
        tap(bodyControl(app, identifier: "weight-delete", label: "이 기록 삭제"))
        waitUntilGone(record)

        tap(add)
        enterBodyWeight("72.75", into: input, in: app)
        tap(save)
        waitUntilGone(date)
        XCTAssertTrue(record.waitForExistence(timeout: 15))
        app.terminate()
    }

    @MainActor
    private func assertSelected(_ element: XCUIElement, file: StaticString = #filePath, line: UInt = #line) {
        let selected = XCTNSPredicateExpectation(predicate: NSPredicate(format: "selected == true"), object: element)
        XCTAssertEqual(XCTWaiter.wait(for: [selected], timeout: 10), .completed, element.debugDescription, file: file, line: line)
    }

    @MainActor
    private func bodyControl(_ app: XCUIApplication, identifier: String, label: String) -> XCUIElement {
        app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier == %@ OR label == %@", identifier, label))
            .firstMatch
    }

    @MainActor
    private func swipeBack(_ app: XCUIApplication) {
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.008, dy: 0.50))
        let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.75, dy: 0.50))
        start.press(forDuration: 0.04, thenDragTo: end)
    }

    @MainActor
    private func assertFitnessTabHidden(in app: XCUIApplication, file: StaticString = #filePath, line: UInt = #line) {
        let button = app.tabBars.buttons["피트니스"]
        let hidden = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in !button.exists || !button.isHittable }, object: nil)
        XCTAssertEqual(XCTWaiter.wait(for: [hidden], timeout: 5), .completed, file: file, line: line)
    }

    @MainActor
    private func waitUntilGone(
        _ element: XCUIElement, file: StaticString = #filePath, line: UInt = #line
    ) {
        let gone = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: element)
        XCTAssertEqual(XCTWaiter.wait(for: [gone], timeout: 15), .completed, element.debugDescription, file: file, line: line)
    }

    @MainActor
    private func assertFieldValue(_ text: String, in field: XCUIElement) {
        XCTAssertTrue(field.waitForExistence(timeout: 10), field.debugDescription)
        // An accessibility snapshot can take several seconds on a loaded simulator.
        if field.value as? String == text { return }
        let committed = XCTNSPredicateExpectation(predicate: NSPredicate(format: "value == %@", text), object: field)
        XCTAssertEqual(XCTWaiter.wait(for: [committed], timeout: 15), .completed, field.debugDescription)
    }

    @MainActor
    private func enterBodyWeight(
        _ text: String, into field: XCUIElement, in app: XCUIApplication, replacing previous: String = ""
    ) {
        XCTAssertTrue(field.waitForExistence(timeout: 15))
        func tapField(atX x: CGFloat) {
            let point = CGPoint(x: x, y: field.frame.midY)
            XCTAssertFalse(field.frame.isEmpty, field.debugDescription)
            XCTAssertTrue(app.frame.contains(point), field.debugDescription)
            app.coordinate(withNormalizedOffset: .zero).withOffset(
                CGVector(dx: point.x - app.frame.minX, dy: point.y - app.frame.minY)
            ).tap()
        }
        if field.isHittable {
            field.tap()
        } else {
            tapField(atX: field.frame.midX)
        }
        XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 10), field.debugDescription)
        let keys = app.keyboards.firstMatch.keys
        if !previous.isEmpty {
            assertFieldValue(previous, in: field)
            // UIKit places the caret at the tapped glyph. A tap beyond the final digit puts it at the end.
            tapField(atX: field.frame.maxX - 2)
            for _ in previous { tap(keys["Delete"]) }
            // Query one value per snapshot. A predicate containing three value
            // lookups can time out on a busy simulator even after the field clears.
            let placeholder = field.placeholderValue
            let cleared = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in
                guard field.exists else { return false }
                let current = field.value as? String
                return current == nil || current == "" || current == placeholder
            }, object: nil)
            XCTAssertEqual(XCTWaiter.wait(for: [cleared], timeout: 20), .completed, field.debugDescription)
        }
        for character in text {
            tap(keys[String(character)])
        }
        assertFieldValue(text, in: field)
    }

    // Navigation items can exist in the accessibility tree before the bar accepts touches.
    @MainActor
    private func pressToolbarButton(_ button: XCUIElement, in app: XCUIApplication,
                                    file: StaticString = #filePath, line: UInt = #line) {
        let ready = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in
            button.exists && button.isEnabled && button.isHittable
        }, object: nil)
        XCTAssertEqual(XCTWaiter.wait(for: [ready], timeout: 15), .completed, app.debugDescription,
                       file: file, line: line)
        screenCenter(of: button, in: app).press(forDuration: 0.1)
    }

    @MainActor
    private func screenCenter(of element: XCUIElement, in app: XCUIApplication) -> XCUICoordinate {
        let frame = element.frame
        let point = CGPoint(x: frame.midX, y: frame.midY)
        XCTAssertFalse(frame.isEmpty, element.debugDescription)
        XCTAssertTrue(app.frame.contains(point), element.debugDescription)
        return app.coordinate(withNormalizedOffset: .zero).withOffset(
            CGVector(dx: point.x - app.frame.minX, dy: point.y - app.frame.minY)
        )
    }

    @MainActor
    private func enter(_ text: String, into field: XCUIElement) {
        tap(field)
        // Let the simulator finish changing first responder before sending a
        // long exercise name. Check the actual value before saving the routine.
        if field.identifier == "exercise-name" {
            let name = text.trimmingCharacters(in: .newlines)
            var typed = ""
            for word in name.split(separator: " ") {
                let part = (typed.isEmpty ? "" : " ") + word
                field.typeText(part)
                typed += part
                assertFieldValue(typed, in: field)
            }
            if text.hasSuffix("\n") { field.typeText("\n") }
        } else {
            field.typeText(text)
        }
    }

    @MainActor
    private func tapEnabled(_ element: XCUIElement, file: StaticString = #filePath, line: UInt = #line) {
        let enabled = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == true AND enabled == true"), object: element)
        XCTAssertEqual(XCTWaiter.wait(for: [enabled], timeout: 15), .completed, element.debugDescription, file: file, line: line)
        element.tap()
    }

    @MainActor
    private func revealHistory(_ title: String, in app: XCUIApplication) -> XCUIElement {
        let row = app.descendants(matching: .any).matching(identifier: "history-" + title).firstMatch
        for _ in 0..<5 where !row.isHittable { app.swipeUp() }
        return row
    }

    @MainActor
    private func tap(_ element: XCUIElement, file: StaticString = #filePath, line: UInt = #line) {
        XCTAssertTrue(element.waitForExistence(timeout: 15), "Missing \(element)\n\(XCUIApplication().debugDescription)", file: file, line: line)
        element.tap()
    }
}
