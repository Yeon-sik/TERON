package com.yeonsik.fitness.shared.feature.workout.model

import com.yeonsik.fitness.shared.feature.exercise.model.LoadState
import com.yeonsik.fitness.shared.feature.routine.model.RoutineMuscle
import com.yeonsik.fitness.shared.feature.routine.model.RoutinePreview
import com.yeonsik.fitnessapp.feature.workout.ui.workoutExerciseTrendPoints
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkoutExerciseHistoryRulesTest {
    private val rules = WorkoutExerciseHistoryRules
    private val load = WorkoutSet("set", 1, 45.359237, 10, 2, 60, true, 0, 0.0, 0.0, 0.0,
        LoadState.EXTERNAL_LOAD, 100.0, MassUnit.LB, comparisonVolumeKg = 453.59237)
    private val exercise = WorkoutSessionExercise("row", "bench", 0, "벤치 프레스", "chest", "barbell",
        "weight_reps", "중량", null, 1, 2, listOf(load, load.copy(isCompleted = false, weightKg = 999.0)),
        totalVolumeKg = 453.59237)

    @Test fun storedLoadAndVolumeRemainIndependentOfDisplayedUnitsAndUnfinishedRows() {
        val record = requireNotNull(rules.entry("record", "2026-12-01", exercise))
        assertEquals(60.47898266666666, requireNotNull(record.estimatedOneRepMaxKg), 0.000001)
        assertEquals(453.59237, record.totalVolumeKg)
        assertEquals(load, record.sets.single())
        assertNull(rules.entry("empty", "2026-12-01", exercise.copy(completedSets = listOf(load.copy(isCompleted = false)))))
        val assisted = load.copy(assistedWeightKg = 15.0, loadState = LoadState.ASSISTED)
        val other = rules.entry("other", "2026-12-01", exercise.copy(completedSets = listOf(assisted), totalVolumeKg = 0.0))
        assertEquals(20.0, other?.estimatedOneRepMaxKg)
        assertEquals(0.0, other?.totalVolumeKg)
    }

    @Test fun selectedWorkoutBoundsTrendButBestsIncludeOtherDatesAndPreferSelectedOnTies() {
        val history = (14 downTo 1).map { day ->
            WorkoutExerciseHistory("2026-12-" + day.toString().padStart(2, '0'),
                if (day == 14) 600.0 else 450.0, listOf(load), "session-$day", 60.0)
        }
        val display = rules.overview("row", "벤치", "weight_reps", history + history, "session-12")
        assertEquals((3..12).map { "session-$it" }, display.recentHistories.map { it.recordId })
        assertEquals("2026-12-12", display.personalBests?.estimatedOneRepMaxDate)
        assertEquals("2026-12-14", display.personalBests?.totalVolumeDate)
        assertEquals("2026-12-12", workoutExerciseTrendPoints(display.recentHistories).last().date)
        assertTrue(rules.overview("row", "벤치", "weight_reps", history, "missing").recentHistories.isEmpty())
        val active = rules.active(history, mapOf("session-10" to "상체"), "2026-12-10")
        assertEquals(8, active.recentVolumes.size)
        assertEquals("상체", active.recentVolumes.last().label)
        assertEquals(14, active.bests.single().sessionCount)
    }

    @Test fun activeBestsSeparateLoadStatesAndSumSetsWithinOneSession() {
        val assistance = load.copy(loadState = LoadState.ASSISTED, assistedWeightKg = 30.0, comparisonVolumeKg = 0.0)
        val active = rules.active(listOf(WorkoutExerciseHistory("2026-12-01", 907.18474,
            listOf(load, load.copy(id = "second"), assistance), "session")), emptyMap(), "2026-12-01")
        val bests = active.bests.associateBy { it.loadState }
        assertEquals(907.18474, bests.getValue(LoadState.EXTERNAL_LOAD).bestSessionVolumeKg)
        assertEquals(30.0, bests.getValue(LoadState.ASSISTED).maxWeightKg)
        assertEquals(0.0, bests.getValue(LoadState.ASSISTED).bestSessionVolumeKg)
    }

    @Test fun orderedNavigationDoesNotWrapOrGuessWhenAnExerciseWasRemoved() {
        val ids = listOf("b", "a", "c")
        assertEquals(ExerciseNeighbors(null, "a"), rules.neighbors(ids, "b"))
        assertEquals(ExerciseNeighbors("b", "c"), rules.neighbors(ids, "a"))
        assertEquals(ExerciseNeighbors("a", null), rules.neighbors(ids, "c"))
        assertEquals(ExerciseNeighbors(null, null), rules.neighbors(ids, "missing"))
    }

    @Test fun routinePreviewFollowsSavedOrderAndGregorianDates() {
        assertEquals("가슴 - 중부 가슴", RoutinePreview.dominantMuscle(listOf(
            RoutineMuscle("chest", "중부 가슴", null), RoutineMuscle("등", "미설정", null),
            RoutineMuscle("", "상부 가슴", "chest"), RoutineMuscle("back", "", null)
        )))
        assertEquals("부위 미설정", RoutinePreview.dominantMuscle(emptyList()))
        assertEquals("마지막 운동 · 오늘", RoutinePreview.lastPerformed("2026-12-01", "2026-12-01"))
        assertEquals("마지막 운동 · 2일 전", RoutinePreview.lastPerformed("2024-02-28", "2024-03-01"))
        assertEquals("마지막 운동 · 2026-12-02", RoutinePreview.lastPerformed("2026-12-02", "2026-12-01"))
        assertEquals("마지막 운동 기록 없음", RoutinePreview.lastPerformed(null, "2026-12-01"))
    }
}
