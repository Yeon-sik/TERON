package com.yeonsik.fitness.shared.feature.workout.model

import com.yeonsik.fitness.shared.feature.exercise.model.LoadState

/** Workout-owned performance facts.  The Epley estimate is only defined for positive load/reps. */
object WorkoutPerformanceCalculator {
    /** Compare the recorded implement load. This is independent of the volume multiplier. */
    fun performanceLoad(state: LoadState?, weightKg: Double, addedKg: Double, assistedKg: Double): Double =
        when (state) {
            LoadState.ADDED_WEIGHT -> addedKg
            LoadState.ASSISTED, LoadState.BAND_ASSISTED -> assistedKg
            LoadState.EXTERNAL_LOAD, LoadState.BAND_RESISTED -> weightKg
            LoadState.BODYWEIGHT, null -> 0.0
        }

    fun epleyE1rm(loadKg: Double, reps: Int): Double {
        if (!loadKg.isFinite() || loadKg <= 0.0 || reps <= 0) return 0.0
        return loadKg * (1.0 + reps / 30.0)
    }
}
