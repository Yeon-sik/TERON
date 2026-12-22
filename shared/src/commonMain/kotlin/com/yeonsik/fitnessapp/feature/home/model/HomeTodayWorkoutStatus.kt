package com.yeonsik.fitnessapp.feature.home.model

/** Read-only values rendered by the home feature. */
data class HomeTodayWorkoutStatus(
    val hasCompletedWorkout: Boolean = false,
    val hasCompletedStrength: Boolean = false,
    val muscleLabels: List<String> = emptyList(),
    val hasCompletedCardio: Boolean = false,
    val cardioDurationSeconds: Long = 0,
    val completedStrengthVolumeKg: Double = 0.0
)
