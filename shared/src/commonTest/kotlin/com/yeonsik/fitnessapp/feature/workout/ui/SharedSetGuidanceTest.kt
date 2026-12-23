package com.yeonsik.fitnessapp.feature.workout.ui

import com.yeonsik.fitness.shared.feature.exercise.model.LoadState
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutExerciseHistory
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutSet
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutSetType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SharedSetGuidanceTest {
    private val completed = WorkoutSet("past", 3, 45.359237, 10, 2, 90, true,
        0, 0.0, 0.0, 0.0, LoadState.EXTERNAL_LOAD, 100.0, MassUnit.LB)
    private val blank = WorkoutSet("current", 3, 0.0, 0, null, null, false,
        0, 0.0, 0.0, 0.0, LoadState.EXTERNAL_LOAD, null, null)

    @Test fun sparseHistoryRequiresOneCompletedNumberAndMatchingTypeAndDropRole() {
        val history = WorkoutExerciseHistory("2026-03-02", 0.0, listOf(completed))
        assertEquals(completed, previousWorkoutSet(history, blank))
        assertNull(previousWorkoutSet(history, blank.copy(setIndex = 1)))
        assertNull(previousWorkoutSet(history, blank.copy(setType = WorkoutSetType.WARMUP)))
        assertNull(previousWorkoutSet(history.copy(sets = listOf(completed, completed)), blank))
        assertNull(previousWorkoutSet(history.copy(sets = listOf(completed.copy(isCompleted = false))), blank))
        val child = completed.copy(setType = WorkoutSetType.DROP, dropParentSetId = "old-root")
        val root = blank.copy(setType = WorkoutSetType.DROP)
        val dropHistory = history.copy(sets = listOf(child))
        assertNull(previousWorkoutSet(dropHistory, root))
        assertEquals(child, previousWorkoutSet(dropHistory, root.copy(dropParentSetId = "new-root")))
    }

    @Test fun precedingCopiesOnlySavedEditableValuesInTheTargetsUnit() {
        val earlier = completed.copy(id = "first", setIndex = 1, actualReps = 6)
        val rows = listOf(completed, blank.copy(setIndex = 4), earlier, completed.copy(id = "later", setIndex = 6))
        val source = requireNotNull(precedingCompletedWorkoutSet(rows, 5))
        assertEquals(completed, source)
        assertNull(precedingCompletedWorkoutSet(rows, 1))
        assertEquals(WorkoutSetDraftValues("45.36", "10", "", "2", LoadState.EXTERNAL_LOAD),
            workoutSetDraftValues(source, "weight_reps", MassUnit.KG, emptyList(), LoadState.EXTERNAL_LOAD))
        assertEquals("100lb - 10회", workoutSetReferenceLabel(source, "weight_reps", MassUnit.LB, compact = true))
        assertEquals("100 lb · 10회 · RIR 2", workoutSetReferenceLabel(source, "weight_reps", MassUnit.LB))
        assertEquals(90, source.restSeconds)
        assertEquals(false, rows[1].isCompleted)
    }

    @Test fun autoFillLeavesStoredValuesAloneAndAnUnsupportedModeIsReferenceOnly() {
        fun seed(target: WorkoutSet) = initialWorkoutSetSuggestion(target, completed, "weight_reps",
            MassUnit.KG, listOf(LoadState.EXTERNAL_LOAD))
        assertEquals("45.36", seed(blank)?.load)
        assertNull(seed(blank.copy(inputLoadValue = 0.0)))
        assertNull(seed(blank.copy(rir = 0)))
        assertNull(seed(blank.copy(isCompleted = true)))
        val assistance = completed.copy(loadState = LoadState.BAND_ASSISTED,
            inputLoadUnit = null, inputLoadValue = null, assistedWeightKg = 5.0)
        assertNull(workoutSetDraftValues(assistance, "assisted_weight_reps", MassUnit.KG,
            listOf(LoadState.ASSISTED), LoadState.ASSISTED))
        assertEquals("밴드 보조 5kg - 10회",
            workoutSetReferenceLabel(assistance, "assisted_weight_reps", MassUnit.KG, compact = true))
        val timed = completed.copy(loadState = null, durationSeconds = 80)
        assertEquals(WorkoutSetDraftValues("", "", "80", "", null),
            workoutSetDraftValues(timed, "time", MassUnit.LB, emptyList(), null))
    }
}
