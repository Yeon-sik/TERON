package com.yeonsik.fitnessapp.feature.development.application

import com.yeonsik.fitness.shared.feature.development.TrainingSetAdvisor
import com.yeonsik.fitnessapp.feature.development.model.DevelopmentCheckInSummary
import com.yeonsik.fitnessapp.feature.development.model.DevelopmentTrainingOverview

internal object DevelopmentSetAdvisor {
    fun suggest(overview: DevelopmentTrainingOverview, checkIn: DevelopmentCheckInSummary?) =
        TrainingSetAdvisor.suggestions(overview.exercises, overview.windowEnd.toString(), checkIn)
}
