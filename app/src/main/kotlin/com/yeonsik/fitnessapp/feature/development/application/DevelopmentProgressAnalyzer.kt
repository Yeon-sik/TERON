package com.yeonsik.fitnessapp.feature.development.application

import com.yeonsik.fitness.shared.feature.development.TrainingProgressAnalyzer
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutProgressSession
import com.yeonsik.fitnessapp.feature.development.model.*
import java.time.LocalDate

internal object DevelopmentProgressAnalyzer {
    fun build(
        referenceDate: LocalDate,
        sessions: List<WorkoutProgressSession>,
        completedDates: List<String>
    ): DevelopmentTrainingOverview {
        val report = TrainingProgressAnalyzer.build(referenceDate.toString(), sessions, completedDates)
        return DevelopmentTrainingOverview(
            LocalDate.parse(report.windowStart), referenceDate, report.exercises, report.bodyParts,
            report.completedDates, report.unlinkedExerciseCount, report.unlinkedEvidence
        )
    }

    fun compare(previous: DevelopmentPerformanceSample?, current: DevelopmentPerformanceSample) =
        TrainingProgressAnalyzer.compare(previous, current)
}
