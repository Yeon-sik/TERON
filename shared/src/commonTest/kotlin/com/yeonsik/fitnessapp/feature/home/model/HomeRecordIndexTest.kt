package com.yeonsik.fitnessapp.feature.home.model

import com.yeonsik.fitness.shared.feature.memo.MemoRecord
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitnessapp.feature.home.ui.homeActivityPreviewRows
import com.yeonsik.fitnessapp.feature.home.ui.homeTodayHeroStatus
import com.yeonsik.fitnessapp.feature.workout.model.SummaryMuscle
import kotlinx.datetime.LocalDate
import kotlin.test.*

class HomeRecordIndexTest {
    private val day = "2026-01-01"
    private val today = LocalDate.parse(day)
    private val bench = MemoRecord("bench", day, "strength", "벤치", volumeKg = 1250.5)
    private val weight = MemoRecord("weight", day, "weight", "체중", kg = 72.5)
    private val meal = MemoRecord("lunch", day, "meal", "점심", protein = 42.0)

    @Test fun sameInputMatchesAndroidAndLocalRowsTakePrecedence() {
        val index = HomeRecordIndex(
            listOf(bench, weight, weight.copy(id = "before", day = "2025-12-31", kg = 73.0)),
            listOf(bench.copy(id = "BENCH"), weight.copy(kg = 100.0), meal,
                MemoRecord("run", day, "cardio", "달리기", seconds = 1920)),
            mapOf("bench" to listOf(SummaryMuscle("arms", "biceps"), SummaryMuscle("chest", null))),
            today
        )
        val input = index.todayInput(false)
        val status = homeTodayHeroStatus(input, MassUnit.KG)
        assertEquals(2, status.completedDomainCount)
        assertEquals("가슴 · 이두", status.domains[0].value)
        assertEquals("1,250.5 kg", status.domains[0].detail)
        assertEquals("유산소 32분", status.domains[0].additionalDetail)
        assertEquals("목표 단백질 : 미설정", status.domains[1].detail)
        assertEquals("단백질 42g", status.domains[1].intakeWithoutGoal)
        assertEquals("어제보다 -0.5 kg", status.domains[2].detail)
        assertEquals(4, index.details(day).records.size)
        assertEquals(listOf("가슴 · 이두 · 유산소 32분", "1회", "72.5kg"),
            homeActivityPreviewRows(index.details(day), MassUnit.KG).map { it.summary })
        assertTrue(homeTodayHeroStatus(input.copy(goalGrams = 42.0), MassUnit.KG).domains[1].recorded)
    }

    @Test fun unknownProteinAndNonAdjacentWeightsNeverInventProgress() {
        val index = HomeRecordIndex(listOf(weight, weight.copy(id = "old", day = "2025-12-30")),
            listOf(meal, meal.copy(id = "snack", protein = null)), emptyMap(), today)
        val status = homeTodayHeroStatus(index.todayInput(true), MassUnit.LB)
        assertEquals("진행 중", status.domains.first().value)
        assertFalse(status.domains.first().recorded)
        assertEquals("현재 : 2끼, ≥42g", status.domains[1].value)
        assertFalse(status.domains[1].recorded)
        assertEquals("어제 기록 없음", status.domains.last().detail)
    }

    @Test fun emptyHistoryAndCalendarBoundariesAreDistinct() {
        val future = bench.copy(day = "2026-01-02")
        assertNull(HomeRecordIndex(listOf(future), emptyList(), emptyMap(), today).window(0))
        val index = HomeRecordIndex(listOf(bench.copy(day = "2025-10-05"), future),
            listOf(meal, weight), emptyMap(), today)
        val current = assertNotNull(index.window(0))
        val previous = assertNotNull(index.window(7))
        assertEquals(1, previous.pageOffset)
        assertEquals("2025-10-05", previous.end.toString())
        assertEquals("2025-10-06", current.start.toString())
        assertEquals(91, index.cells(current).size)
        assertEquals(HomeActivityCellState.BEFORE_TRACKING, index.cells(previous).first().state)
        assertEquals(HomeActivityCellState.FUTURE, index.cells(current).last().state)
        assertEquals(setOf(HomeActivityKind.MEAL, HomeActivityKind.WEIGHT),
            index.cells(current).single { it.date == today }.kinds)
        assertTrue(index.details("2025-10-06").records.isEmpty())
    }
}
