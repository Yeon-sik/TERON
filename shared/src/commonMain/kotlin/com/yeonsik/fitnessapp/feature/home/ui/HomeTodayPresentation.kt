package com.yeonsik.fitnessapp.feature.home.ui

import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitness.shared.feature.workout.ui.WorkoutDisplayNumbers
import com.yeonsik.fitnessapp.feature.home.model.HomeTodayWorkoutStatus
import kotlin.math.abs

data class HomeTodayInput(
    val workout: HomeTodayWorkoutStatus,
    val inProgress: Boolean,
    val todayKg: Double?,
    val yesterdayKg: Double?,
    val meals: Int,
    val proteinGrams: Double?,
    val proteinComplete: Boolean,
    val goalGrams: Double?
)

fun homeTodayHeroStatus(input: HomeTodayInput, unit: MassUnit): HomeTodayHeroStatus {
    val workout = input.workout
    val completedLines = buildList {
        if (workout.hasCompletedStrength) {
            val labels = workout.muscleLabels
            add(when {
                labels.isEmpty() -> "완료"
                labels.size <= 2 -> labels.joinToString(" · ")
                else -> "${labels.take(2).joinToString(" · ")} 외 ${labels.size - 2}"
            })
        }
        if (workout.hasCompletedCardio) add("유산소 ${workout.cardioDurationSeconds / 60}분")
        if (isEmpty() && workout.hasCompletedWorkout) add("완료")
    }
    val inProgress = input.inProgress
    val completedVolume = workout.completedStrengthVolumeKg
        .takeIf { workout.hasCompletedStrength && it.isFinite() && it >= 0.0 }
        ?.let { "${WorkoutDisplayNumbers.mass(it, unit)} ${unit.symbol()}" }
    val workoutValue = if (inProgress) "진행 중" else completedLines.firstOrNull() ?: "아직"
    val workoutDetail = if (inProgress) completedLines.takeIf { it.isNotEmpty() }?.joinToString(" · ")
        else completedVolume ?: completedLines.getOrNull(1)
    val workoutAdditionalDetail = if (inProgress) completedVolume
        else completedLines.getOrNull(1).takeIf { completedVolume != null }
    val completedAccessibility = buildList {
        if (workout.hasCompletedStrength) add(workout.muscleLabels.joinToString(" · ").ifBlank { "완료" })
        if (completedVolume != null) add("총 운동량 $completedVolume")
        if (workout.hasCompletedCardio) add("유산소 ${workout.cardioDurationSeconds / 60}분")
        if (isEmpty() && workout.hasCompletedWorkout) add("완료")
    }.joinToString(" · ")
    val workoutAccessibility = when {
        inProgress && completedAccessibility.isNotEmpty() -> "진행 중, 오늘 완료: $completedAccessibility"
        inProgress -> "진행 중"
        completedAccessibility.isNotEmpty() -> completedAccessibility
        else -> "아직"
    }
    val weight = input.todayKg?.takeIf { it.isFinite() && it > 0.0 }
    val weightValue = weight?.let { "${WorkoutDisplayNumbers.mass(it, unit)} ${unit.symbol()}" } ?: "아직"
    val yesterday = input.yesterdayKg?.takeIf { it.isFinite() && it > 0.0 }
    val delta = if (weight != null && yesterday != null) weight - yesterday else null
    // Use the displayed precision so an unchanged value never appears as +0 or -0.
    val deltaMagnitude = delta?.let { WorkoutDisplayNumbers.mass(abs(it), unit) }
    val direction = when {
        delta == null || deltaMagnitude == "0" -> HomeHeroDetailTone.DEFAULT
        delta > 0.0 -> HomeHeroDetailTone.INCREASE
        else -> HomeHeroDetailTone.DECREASE
    }
    val weightDetail = when {
        weight == null -> null
        deltaMagnitude == null -> "어제 기록 없음"
        else -> "어제보다 ${when (direction) {
            HomeHeroDetailTone.INCREASE -> "+"
            HomeHeroDetailTone.DECREASE -> "-"
            HomeHeroDetailTone.DEFAULT -> ""
        }}$deltaMagnitude ${unit.symbol()}"
    }
    return HomeTodayHeroStatus(
        domains = listOf(
            HomeHeroDomainStatus("workout", "운동", workoutValue, workoutDetail,
                workout.hasCompletedWorkout, workoutAccessibility, additionalDetail = workoutAdditionalDetail),
            homeMealHeroStatus(input),
            HomeHeroDomainStatus("body", "체중", weightValue, weightDetail, weight != null,
                listOfNotNull(weightValue, weightDetail).joinToString(", "), detailTone = direction)
        ),
        showContinue = inProgress
    )
}

/** Hero measures protein attainment; activity history continues to measure recorded meals. */
private fun homeMealHeroStatus(input: HomeTodayInput): HomeHeroDomainStatus {
    val mealCount = input.meals.coerceAtLeast(0)
    val hasMeals = mealCount > 0
    val protein = if (!hasMeals) 0.0 else input.proteinGrams?.takeIf { it.isFinite() && it >= 0.0 }
    val goal = input.goalGrams?.takeIf { it.isFinite() && it > 0.0 }
    val lowerBound = hasMeals && protein != null && !input.proteinComplete
    val prefix = if (lowerBound) "≥" else ""
    val percent = if (protein != null && goal != null) (protein / goal * 100).toInt() else null
    val current = protein?.let { "${prefix}${WorkoutDisplayNumbers.decimal(it, grouped = false)}g" } ?: "미확인"
    val value = "현재 : ${mealCount}끼, $current" + (percent?.let { " (${prefix}${it}%)" } ?: "")
    val detail = "목표 단백질 : " + (goal?.let { "${WorkoutDisplayNumbers.decimal(it, grouped = false)}g" } ?: "미설정")
    // A known subtotal is a lower bound; it can prove attainment without guessing missing values.
    val complete = protein != null && goal != null && protein >= goal
    val progress = if (protein != null && goal != null) (protein / goal).coerceIn(0.0, 1.0).toFloat() else 0f
    val description = when {
        goal == null -> "단백질 목표 미설정"
        protein == null -> "단백질 섭취량 미확인"
        complete -> "단백질 목표 달성"
        else -> "단백질 목표 달성률 ${prefix}${percent}%"
    }
    return HomeHeroDomainStatus("meal", "식단", value, detail, complete, "$detail, $value",
        progress, description, mealCount, intakeWithoutGoal = if (goal == null) "단백질 $current" else null)
}
