package com.yeonsik.fitnessapp.feature.development.model

data class DevelopmentWeekProgress(
    val completedSessions: Int,
    val completedDays: Int
)

data class DevelopmentCheckInStats(
    val recordedDays: Int,
    val lowEnergyOrReadinessDays: Int
)
