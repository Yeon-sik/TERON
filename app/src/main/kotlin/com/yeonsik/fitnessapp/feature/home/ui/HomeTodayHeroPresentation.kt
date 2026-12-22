package com.yeonsik.fitnessapp.feature.home.ui

import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitnessapp.data.NutritionProfile
import com.yeonsik.fitnessapp.feature.home.model.HomeSnapshot
import java.time.LocalDate

internal fun homeTodayHeroStatus(snapshot: HomeSnapshot, unit: MassUnit = MassUnit.KG): HomeTodayHeroStatus {
    val total = snapshot.mealNutritionTotals[snapshot.today]?.total(NutritionProfile.PROTEIN_GRAMS)
    return homeTodayHeroStatus(
        HomeTodayInput(
            workout = snapshot.todayWorkoutStatus,
            inProgress = snapshot.inProgressSessionId != null,
            todayKg = snapshot.todayWeight?.weightKg,
            yesterdayKg = snapshot.yesterdayWeight?.takeIf {
                it.date == LocalDate.parse(snapshot.today).minusDays(1).toString()
            }?.weightKg,
            meals = snapshot.mealCounts[snapshot.today] ?: 0,
            proteinGrams = total?.takeIf { it.knownCount() > 0 }?.knownSum(),
            proteinComplete = total?.isComplete() == true,
            goalGrams = snapshot.nutritionGoal?.proteinGrams
        ), unit
    )
}
