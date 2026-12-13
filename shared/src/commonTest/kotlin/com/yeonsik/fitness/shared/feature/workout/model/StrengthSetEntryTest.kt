package com.yeonsik.fitness.shared.feature.workout.model

import com.yeonsik.fitness.shared.feature.dailyworkout.recordedDailySet
import com.yeonsik.fitness.shared.feature.exercise.model.LoadState
import com.yeonsik.fitness.shared.feature.workout.ui.workoutSetInputColumns
import kotlin.test.*

class StrengthSetEntryTest {
    private fun read(type: StrengthRecordType, state: LoadState? = null, weight: String = "10",
                     reps: String = "8", duration: String = "30", rir: String = "1") =
        StrengthSetRules.read(type, state, weight, reps, duration, rir, MassUnit.LB, "", null, null, true)

    @Test fun separateTimedAndRepetitionMeasurements() {
        for (type in StrengthRecordType.entries) {
            val entry = assertNotNull(read(type))
            assertEquals(if (type.timed) 30 else null, entry.durationSeconds)
            assertEquals(if (type.timed) null else 8, entry.reps)
            assertEquals(if (type.timed) null else 1, entry.rir)
            val columns = workoutSetInputColumns(type.id, false)
            assertEquals(!type.timed, columns.hasRir)
            assertEquals(type.hasMassColumn, columns.secondLabel != null)
            assertEquals(if (type.hasMassColumn) 10.0 else null, entry.inputLoadValue)
            assertEquals(if (type.hasMassColumn) MassUnit.LB else null, entry.inputLoadUnit)
        }
        assertNull(read(StrengthRecordType.WEIGHT_TIME, duration = "-3"))
        assertNull(read(StrengthRecordType.TIME, duration = "3.5"))
        assertNull(read(StrengthRecordType.REPS_ONLY, reps = "2x"))
        assertNull(read(StrengthRecordType.ASSISTED, weight = "NaN"))
    }

    @Test fun captureOriginalMassInExactlyOneLoadColumn() {
        for (state in LoadState.entries) {
            val input = assertNotNull(read(StrengthRecordType.ADDED, state))
            val expected = MassUnit.LB.toKg(10.0)
            assertEquals(expected.takeIf { state == LoadState.EXTERNAL_LOAD || state == LoadState.BAND_RESISTED }, input.weightKg)
            assertEquals(expected.takeIf { state == LoadState.ASSISTED || state == LoadState.BAND_ASSISTED }, input.assistedWeightKg)
            assertEquals(expected.takeIf { state == LoadState.ADDED_WEIGHT }, input.addedWeightKg)
            assertEquals(10.0.takeUnless { state == LoadState.BODYWEIGHT }, input.inputLoadValue)
            assertEquals(state, input.loadState)
        }
        val precise = 10.12345
        val exact = StrengthSetRules.read(StrengthRecordType.ASSISTED, LoadState.ASSISTED, "10.1", "8",
            "", "", MassUnit.LB, "10.1", precise, MassUnit.LB.toKg(precise), true)
        assertEquals(precise, exact?.inputLoadValue)
        assertEquals(MassUnit.LB.toKg(precise), exact?.assistedWeightKg)
    }

    @Test fun weightedVolumeAndDailyRecordsUseLoadSemantics() {
        assertEquals(160.0, StrengthSetRules.volume("weight_reps", LoadState.EXTERNAL_LOAD, 10.0, 0.0, 8, "bilateral", 2))
        assertEquals(160.0, StrengthSetRules.volume("weight_reps", LoadState.EXTERNAL_LOAD, 10.0, 0.0, 8, "unilateral", 1))
        assertEquals(40.0, StrengthSetRules.volume("assisted_weight_reps", LoadState.ADDED_WEIGHT, 0.0, 5.0, 8, null, 1))
        assertEquals(0.0, StrengthSetRules.volume("weight_reps", LoadState.BAND_ASSISTED, 12.0, 0.0, 8, null, 1))
        assertEquals(0.0, StrengthSetRules.volume("weight_time", LoadState.EXTERNAL_LOAD, 10.0, 0.0, 8, null, 1))
        val set = WorkoutSet("step", 2, 0.0, 8, 2, null, true, 0, 0.0, 4.5359237, 0.0,
            LoadState.BAND_ASSISTED, 10.0, MassUnit.LB, WorkoutSetType.DROP, "root")
        val daily = recordedDailySet(set, set.id)
        assertEquals(4.5359237, daily.weightKg)
        assertEquals("band_assisted", daily.loadState)
        assertEquals("drop", daily.setType)
        assertEquals("lb", daily.inputUnit)
    }
}
