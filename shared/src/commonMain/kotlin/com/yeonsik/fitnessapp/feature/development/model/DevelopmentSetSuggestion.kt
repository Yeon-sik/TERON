package com.yeonsik.fitnessapp.feature.development.model

import com.yeonsik.fitness.shared.feature.workout.model.WorkoutSetCountProposal

enum class DevelopmentSetAdjustment { MAINTAIN, CONSIDER_ADD, CONSIDER_REDUCE, REVIEW }

data class DevelopmentSetSuggestion(
    val exerciseKey: String,
    val exerciseName: String,
    val adjustment: DevelopmentSetAdjustment,
    val baselineSets: Int,
    val suggestedSets: Int?,
    val reason: String,
    val evidence: List<String>,
    val proposal: WorkoutSetCountProposal?,
    val priority: Int = 0,
    val ruleVersion: String = "local-sets-v1"
)

data class DevelopmentCheckInSummary(
    val averageSleepHours: Double?,
    val sleepRecordedDays: Int,
    val lowEnergyOrReadinessDays: Int,
    val latestEnergyScore: Int?,
    val latestReadinessScore: Int?
)
