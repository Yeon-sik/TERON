package com.yeonsik.fitnessapp.feature.development.model

import com.yeonsik.fitness.shared.feature.workout.model.WorkoutProgressSession
import java.time.LocalDate

data class DevelopmentTrainingOverview(
    val windowStart: LocalDate,
    val windowEnd: LocalDate,
    val exercises: List<DevelopmentExerciseProgress> = emptyList(),
    val bodyParts: List<DevelopmentBodyPartProgress> = emptyList(),
    val completedDates: Set<String> = emptySet(),
    val unlinkedExerciseCount: Int = 0,
    val unlinkedEvidence: WorkoutProgressSession? = null
) {
    companion object {
        fun empty(date: LocalDate) = DevelopmentTrainingOverview(date.minusDays(55), date)
    }
}
