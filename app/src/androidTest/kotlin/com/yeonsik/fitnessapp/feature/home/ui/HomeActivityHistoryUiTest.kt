package com.yeonsik.fitnessapp.feature.home.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.yeonsik.fitnessapp.core.ui.FitnessComposeTheme
import com.yeonsik.fitnessapp.feature.home.model.HomeActivityKind
import com.yeonsik.fitnessapp.feature.home.model.HomeActivityDayDetails
import com.yeonsik.fitnessapp.feature.home.model.HomeActivityRecordSummary
import com.yeonsik.fitnessapp.feature.home.model.HomeActivityWindowPolicy
import com.yeonsik.fitnessapp.feature.home.model.HomeSnapshot
import com.yeonsik.fitnessapp.state.FitnessScreen
import kotlinx.datetime.LocalDate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import kotlinx.coroutines.runBlocking

class HomeActivityHistoryUiTest {
    @get:Rule val compose = createComposeRule()
    private val cellMatcher = SemanticsMatcher("activity date cell") {
        it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("home-activity-cell-") == true
    }

    @Test fun todayIsInitiallyActiveWithoutSelectingOrRequestingPreviewAndDismissRestoresIt() {
        val requests = mutableListOf<String>()
        compose.setContent { FitnessComposeTheme(false) {
            HomeActivityHistorySection(ready(), {}, {}, {}, {}, onSelectDate = { requests += it })
        } }
        val active = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "활성")
        val today = compose.onNodeWithTag("home-activity-cell-$TODAY")
        today.assert(active)
        compose.onNodeWithContentDescription("2026년 10월 1일, 기록 없음, 0종 기록, 오늘").assertExists()
        compose.onNodeWithTag("home-activity-preview-$TODAY", useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle { assertTrue(requests.isEmpty()) }
        val yesterday = "2026-09-30"
        compose.onNodeWithTag("home-activity-cell-$yesterday").performClick().assert(active)
        compose.onNodeWithTag("home-activity-preview-$yesterday", useUnmergedTree = true).assertExists()
        today.assert(SemanticsMatcher("today is no longer active") {
            it.config.getOrNull(SemanticsProperties.StateDescription) != "활성"
        })
        compose.runOnIdle { assertEquals(listOf(yesterday), requests) }
        compose.onNodeWithTag("home-activity-cell-$yesterday").performClick()
        today.assert(active)
        compose.onNodeWithTag("home-activity-preview-$yesterday", useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(yesterday), requests) }
        compose.onNodeWithTag("home-activity-cell-2026-10-02").assertIsNotEnabled()
    }

    @Test fun historicalPageHasNoDefaultActiveCellAndReturningRestoresTodayWithoutARequest() {
        val state = mutableStateOf<HomeActivityUiState>(ready())
        var requests = 0
        compose.setContent { FitnessComposeTheme(false) {
            HomeActivityHistorySection(state.value, { state.value = ready(1) }, { state.value = ready() }, {}, {},
                onSelectDate = { requests++ })
        } }
        val active = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "활성")
        compose.onNodeWithTag("home-activity-previous").performClick()
        compose.onAllNodes(cellMatcher and active, useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodes(cellMatcher, useUnmergedTree = true).assertCountEquals(91)
        compose.onNodeWithTag("home-activity-cell-$TODAY").assertDoesNotExist()
        compose.onNodeWithTag("home-activity-next").performClick()
        compose.onNodeWithTag("home-activity-cell-$TODAY").assert(active)
        compose.onNodeWithTag("home-activity-preview-$TODAY", useUnmergedTree = true).assertDoesNotExist()
        compose.runOnIdle { assertEquals(0, requests) }
    }

    @Test fun activityHistoryIsBelowQuickActionsWithoutChangingTheirContent() {
        val snapshot = HomeSnapshot("owner", TODAY, emptyList(), null, emptyList(), emptyMap(), emptyMap(),
            null, emptyMap(), emptyMap(), emptyMap(), null, null, emptyList(), emptyList())
        compose.setContent {
            FitnessComposeTheme(false) {
                HomeDestination(HomeUiState.Ready(snapshot), "owner", TODAY, NoActions(), activityState = ready())
            }
        }
        compose.onNodeWithText("오늘 상태").assertExists()
        compose.onNodeWithText("빠른 이동").assertExists()
        compose.onNodeWithText("활동 내역").assertExists()
        val weight = compose.onNodeWithTag("home-quick-weight").fetchSemanticsNode().boundsInRoot
        val history = compose.onNodeWithTag("home-activity-history").fetchSemanticsNode().boundsInRoot
        assertTrue(history.top >= weight.bottom)
    }

    @Test fun gridHas13WeekColumnsAnd7WeekdayRowsAtNarrowWidthWithoutOverflow() {
        compose.setContent {
            FitnessComposeTheme(false) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 1.8f)) {
                    Box(Modifier.width(280.dp).testTag("narrow-history")) {
                        HomeActivityHistorySection(ready(), {}, {}, {}, {})
                    }
                }
            }
        }
        compose.onAllNodes(cellMatcher, useUnmergedTree = true).assertCountEquals(91)
        val bounds = compose.onNodeWithTag("narrow-history").fetchSemanticsNode().boundsInRoot
        val cells = ready().cells
        cells.forEach { cell ->
            val cellBounds = compose.onNodeWithTag("home-activity-cell-${cell.date}", useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot
            assertTrue(cellBounds.width > 0f)
            assertTrue(cellBounds.left >= bounds.left - 1f)
            assertTrue(cellBounds.right <= bounds.right + 1f)
        }
        val first = compose.onNodeWithTag("home-activity-cell-2026-07-06").fetchSemanticsNode().boundsInRoot
        val tuesday = compose.onNodeWithTag("home-activity-cell-2026-07-07").fetchSemanticsNode().boundsInRoot
        val nextMonday = compose.onNodeWithTag("home-activity-cell-2026-07-13").fetchSemanticsNode().boundsInRoot
        assertEquals(first.left, tuesday.left, 1f)
        assertEquals(first.top, nextMonday.top, 1f)
        assertTrue(tuesday.top > first.top)
        assertTrue(nextMonday.left > first.left)
    }

    @Test fun inlinePreviewStaysInsideNarrowScreenAtLargeFontScale() {
        val date = "2026-09-30"
        compose.setContent {
            FitnessComposeTheme(false) {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, 1.8f)) {
                    Box(Modifier.width(280.dp).testTag("narrow-preview-host")) {
                        HomeActivityHistorySection(
                            ready(kinds = mapOf(date to HomeActivityKind.entries.toSet())),
                            {}, {}, {}, {},
                            dayDetails = HomeActivityDayDetailsUiState.Ready(
                                "owner",
                                HomeActivityDayDetails(date, listOf(
                                    HomeActivityRecordSummary(
                                        HomeActivityKind.EXERCISE,
                                        name = "Long strength session title",
                                        category = List(16) { "등 · 가슴 · 이두 · 어깨" }.joinToString(" · "),
                                        workoutType = "strength"
                                    ),
                                    HomeActivityRecordSummary(
                                        HomeActivityKind.EXERCISE,
                                        name = "Long cardio title",
                                        workoutType = "cardio",
                                        durationSeconds = 5_400
                                    ),
                                    HomeActivityRecordSummary(HomeActivityKind.MEAL, name = "Long meal one"),
                                    HomeActivityRecordSummary(HomeActivityKind.MEAL, name = "Long meal two"),
                                    HomeActivityRecordSummary(HomeActivityKind.WEIGHT, weightKg = 88.4)
                                ))
                            )
                        )
                    }
                }
            }
        }

        compose.onNodeWithTag("home-activity-cell-$date").performClick()
        val host = compose.onNodeWithTag("narrow-preview-host").fetchSemanticsNode().boundsInRoot
        val preview = compose.onNodeWithTag("home-activity-preview-$date", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertTrue(preview.left >= host.left - 1f)
        assertTrue(preview.right <= host.right + 1f)
        compose.onNodeWithTag("home-activity-open-records").assertExists()
        val scroll = compose.onNodeWithTag("home-activity-preview-scroll").fetchSemanticsNode()
        assertTrue(scroll.boundsInRoot.height <= with(compose.density) { 180.dp.toPx() } + 1f)
        compose.onNodeWithTag("home-activity-preview-exercise", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("home-activity-preview-meal", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("home-activity-preview-weight", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
    }

    @Test fun currentNextAndOldestPreviousAreDisabledAndSelectorMovesBetweenPages() {
        val state = mutableStateOf<HomeActivityUiState>(ready())
        fun select(page: Int) { state.value = ready(page) }
        compose.setContent {
            FitnessComposeTheme(false) {
                HomeActivityHistorySection(
                    state.value,
                    { select((state.value as HomeActivityUiState.Ready).window.pageOffset + 1) },
                    { select((state.value as HomeActivityUiState.Ready).window.pageOffset - 1) },
                    ::select, {}
                )
            }
        }
        compose.onNodeWithText("2026 · 7–10월 ▾").assertExists()
        compose.onNodeWithTag("home-activity-month-2026-10").assertExists()
        compose.onNodeWithText("‹ 이전 13주").assertDoesNotExist()
        compose.onNodeWithText("다음 13주 ›").assertDoesNotExist()
        compose.onNodeWithTag("home-activity-next").assertIsNotEnabled()
        compose.onNodeWithTag("home-activity-previous").assertIsEnabled().performClick()
        assertEquals(1, (state.value as HomeActivityUiState.Ready).window.pageOffset)
        compose.onNodeWithTag("home-activity-next").assertIsEnabled()
        compose.onNodeWithTag("home-activity-period").performClick()
        val menu = compose.onNodeWithTag("home-activity-period-scroll").fetchSemanticsNode()
        assertTrue(menu.boundsInRoot.height <= with(compose.density) { 200.dp.toPx() } + 1f)
        compose.onNodeWithTag("home-activity-period-3").performScrollTo().performClick()
        assertEquals(3, (state.value as HomeActivityUiState.Ready).window.pageOffset)
        compose.onNodeWithTag("home-activity-previous").assertIsNotEnabled()
        compose.onNodeWithTag("home-activity-period").performClick()
        compose.onNodeWithTag("home-activity-period-0").performScrollTo().performClick()
        compose.onNodeWithTag("home-activity-next").assertIsNotEnabled()
    }

    @Test fun zeroOneTwoThreeKindsAndNonTrackingStatesHaveDistinctSemantics() {
        val state = ready(kinds = mapOf(
            "2026-09-28" to setOf(HomeActivityKind.EXERCISE),
            "2026-09-29" to setOf(HomeActivityKind.EXERCISE, HomeActivityKind.WEIGHT),
            "2026-09-30" to HomeActivityKind.entries.toSet()
        ))
        compose.setContent { FitnessComposeTheme(false) { HomeActivityHistorySection(state, {}, {}, {}, {}) } }
        listOf(
            "2026년 9월 27일, 기록 없음, 0종 기록",
            "2026년 9월 28일, 운동, 1종 기록",
            "2026년 9월 29일, 운동, 체중, 2종 기록",
            "2026년 9월 30일, 운동, 체중, 식단, 3종 기록"
        ).forEach { compose.onNodeWithContentDescription(it).assertExists() }
        compose.onNodeWithContentDescription("2026년 10월 2일, 미래 날짜").assertIsNotEnabled()
    }

    @Test fun beforeTrackingIsDistinctAndEmptyDoesNotRender91Cells() {
        val state = mutableStateOf<HomeActivityUiState>(ready(first = "2026-09-30"))
        compose.setContent { FitnessComposeTheme(false) { HomeActivityHistorySection(state.value, {}, {}, {}, {}) } }
        compose.onNodeWithContentDescription("2026년 9월 29일, 첫 기록 이전").assertExists()
        compose.onNodeWithContentDescription("2026년 9월 30일, 기록 없음, 0종 기록").assertExists()
        compose.onNodeWithTag("home-activity-previous").assertIsNotEnabled()
        compose.runOnIdle { state.value = HomeActivityUiState.Empty(HomeActivityRequestIdentity("owner", TODAY, 0)) }
        compose.onNodeWithText("아직 활동 기록이 없어요.").assertExists()
        compose.onAllNodes(cellMatcher, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test fun clickingTrackedCellShowsCompactInlinePreviewAndRecordsDateAction() {
        val date = "2026-09-30"
        val selectedDates = mutableListOf<String>()
        val openedRecords = mutableListOf<String>()
        val details = HomeActivityDayDetails(date, listOf(
            HomeActivityRecordSummary(
                HomeActivityKind.EXERCISE,
                name = "상체 루틴",
                category = "등 · 이두",
                workoutType = "strength"
            ),
            HomeActivityRecordSummary(
                HomeActivityKind.EXERCISE,
                name = "아침 달리기",
                workoutType = "cardio",
                durationSeconds = 1_920
            ),
            HomeActivityRecordSummary(HomeActivityKind.MEAL, name = "현미밥", category = "점심"),
            HomeActivityRecordSummary(HomeActivityKind.MEAL, name = "닭가슴살", category = "저녁"),
            HomeActivityRecordSummary(HomeActivityKind.WEIGHT, weightKg = 62.4),
            HomeActivityRecordSummary(HomeActivityKind.WEIGHT, weightKg = 63.0)
        ))
        val detailState = mutableStateOf<HomeActivityDayDetailsUiState>(
            HomeActivityDayDetailsUiState.Ready("owner", details)
        )
        compose.setContent {
            FitnessComposeTheme(false) {
                HomeActivityHistorySection(
                    ready(kinds = mapOf(date to HomeActivityKind.entries.toSet())),
                    {}, {}, {}, {},
                    dayDetails = detailState.value,
                    onSelectDate = { selected ->
                        selectedDates += selected
                        if (selected != date) {
                            detailState.value = HomeActivityDayDetailsUiState.Ready(
                                "owner", HomeActivityDayDetails(selected, emptyList())
                            )
                        }
                    },
                    onOpenRecords = openedRecords::add
                )
            }
        }

        compose.onNodeWithTag("home-activity-cell-$date").performClick()
        compose.onNodeWithTag("home-activity-preview-$date", useUnmergedTree = true).assertExists()
        assertTrue(
            compose.onNodeWithTag("home-activity-cell-$date").fetchSemanticsNode().config
                .getOrNull(SemanticsProperties.ContentDescription)
                .orEmpty().any { it.endsWith("선택됨") }
        )
        compose.onNodeWithText(date).assertExists()
        compose.onNodeWithText("등 · 이두 · 유산소 32분").assertExists()
        compose.onNodeWithText("2회").assertExists()
        compose.onNodeWithText("62.4kg").assertExists()
        compose.onNodeWithText("상체 루틴").assertDoesNotExist()
        compose.onNodeWithText("현미밥").assertDoesNotExist()
        val exerciseTop = compose.onNodeWithTag("home-activity-preview-exercise", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.top
        val mealTop = compose.onNodeWithTag("home-activity-preview-meal", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.top
        val weightTop = compose.onNodeWithTag("home-activity-preview-weight", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.top
        assertTrue(exerciseTop < mealTop && mealTop < weightTop)
        assertEquals(listOf(date), selectedDates)
        compose.onNodeWithTag("home-activity-open-records").performClick()
        assertEquals(listOf(date), openedRecords)

        compose.onNodeWithTag("home-activity-cell-$TODAY").performClick()
        compose.onNodeWithTag("home-activity-preview-$date", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("home-activity-preview-$TODAY", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("home-activity-preview-empty", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("home-activity-cell-2026-10-02").assertIsNotEnabled()
    }

    @Test fun tappingBlankSpaceDismissesInlinePreviewAndSelection() {
        val date = "2026-09-30"
        compose.setContent {
            FitnessComposeTheme(false) {
                HomeActivityHistorySection(
                    ready(kinds = mapOf(date to setOf(HomeActivityKind.WEIGHT))),
                    {}, {}, {}, {},
                    dayDetails = HomeActivityDayDetailsUiState.Ready(
                        "owner",
                        HomeActivityDayDetails(
                            date,
                            listOf(HomeActivityRecordSummary(HomeActivityKind.WEIGHT, weightKg = 62.4))
                        )
                    )
                )
            }
        }

        compose.onNodeWithTag("home-activity-cell-$date").performClick()
        compose.onNodeWithTag("home-activity-preview-$date", useUnmergedTree = true).assertExists()

        val historyWidth = compose.onNodeWithTag("home-activity-history")
            .fetchSemanticsNode().boundsInRoot.width
        compose.onNodeWithTag("home-activity-history")
            .performTouchInput { click(Offset(historyWidth - 4f, 4f)) }

        compose.onNodeWithTag("home-activity-preview-$date", useUnmergedTree = true).assertDoesNotExist()
        assertTrue(
            compose.onNodeWithTag("home-activity-cell-$date").fetchSemanticsNode().config
                .getOrNull(SemanticsProperties.ContentDescription)
                .orEmpty().none { it.endsWith("선택됨") }
        )
        compose.onNodeWithTag("home-activity-cell-$TODAY")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "활성"))
    }

    @Test fun sectionFailureProvidesRetry() {
        var retries = 0
        compose.setContent {
            FitnessComposeTheme(false) {
                HomeActivityHistorySection(
                    HomeActivityUiState.Error(HomeActivityRequestIdentity("owner", TODAY, 0), "read failed"),
                    {}, {}, {}, { retries++ }
                )
            }
        }
        compose.onNodeWithText("활동 내역을 불러오지 못했습니다.").assertExists()
        compose.onNodeWithTag("home-activity-retry").performClick()
        assertEquals(1, retries)
    }

    @Test fun pagingThroughLoadingFailureAndEmptyWindowsKeepsScrollAndSectionHeight() {
        val initial = ready(kinds = mapOf(TODAY to setOf(HomeActivityKind.WEIGHT)))
        val state = mutableStateOf<HomeActivityUiState>(initial)
        val scroll = ScrollState(0)
        compose.setContent {
            FitnessComposeTheme(false) {
                Column(Modifier.width(320.dp).height(420.dp).verticalScroll(scroll)) {
                    Spacer(Modifier.height(700.dp))
                    HomeActivityHistorySection(state.value, {}, {}, {}, {})
                }
            }
        }
        compose.runOnIdle { runBlocking { scroll.scrollTo(scroll.maxValue) } }
        val offset = scroll.value
        val bounds = compose.onNodeWithTag("home-activity-history").fetchSemanticsNode().boundsInRoot
        assertTrue(offset > 0)
        fun assertUnmoved() {
            compose.waitForIdle()
            val current = compose.onNodeWithTag("home-activity-history").fetchSemanticsNode().boundsInRoot
            assertEquals(offset, scroll.value)
            assertEquals(bounds.top, current.top, 1f)
            assertEquals(bounds.height, current.height, 1f)
        }
        val previousPage = ready(1)
        compose.runOnIdle {
            state.value = HomeActivityUiState.Loading(previousPage.identity, previousPage.window, initial)
        }
        compose.onNodeWithText("활동 내역을 불러오는 중입니다.").assertExists()
        compose.onNodeWithContentDescription("2026년 10월 1일, 체중, 1종 기록, 오늘").assertDoesNotExist()
        assertUnmoved()
        compose.runOnIdle {
            state.value = HomeActivityUiState.Error(previousPage.identity, "read failed", previousPage.window, initial)
        }
        compose.onNodeWithTag("home-activity-retry").assertExists()
        assertUnmoved()
        compose.runOnIdle { state.value = previousPage }
        compose.onAllNodes(cellMatcher, useUnmergedTree = true).assertCountEquals(91)
        assertUnmoved()
        compose.runOnIdle {
            state.value = HomeActivityUiState.Loading(initial.identity, initial.window, previousPage)
        }
        assertUnmoved()
        compose.runOnIdle { state.value = ready() }
        assertUnmoved()
    }

    private fun ready(
        page: Int = 0, first: String = "2026-01-01", kinds: Map<String, Set<HomeActivityKind>> = emptyMap()
    ): HomeActivityUiState.Ready {
        val window = HomeActivityWindowPolicy.window(LocalDate.parse(TODAY), LocalDate.parse(first), page)
        return HomeActivityUiState.Ready(HomeActivityRequestIdentity("owner", TODAY, page), window, window.cells(kinds))
    }

    private class NoActions : HomeScreenActions {
        override fun continueWorkout() = Unit
        override fun navigate(screen: FitnessScreen) = Unit
        override fun showBodyMetric() = Unit
        override fun openMealManagement(date: String, returnScreen: FitnessScreen) = Unit
    }
    private companion object { const val TODAY = "2026-10-01" }
}
