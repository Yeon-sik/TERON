package com.yeonsik.fitnessapp.feature.home.model

import com.yeonsik.fitness.shared.feature.memo.MemoProtocol
import com.yeonsik.fitness.shared.feature.memo.MemoRecord
import com.yeonsik.fitnessapp.feature.home.ui.HomeTodayInput
import com.yeonsik.fitnessapp.feature.workout.model.SummaryMuscle
import com.yeonsik.fitnessapp.feature.workout.model.summaryMuscleLabels
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/** Read-only projection of local history and the active account's Memo snapshot. */
internal class HomeRecordIndex(
    local: List<MemoRecord>,
    remote: List<MemoRecord>,
    muscles: Map<String, List<SummaryMuscle>>,
    val today: LocalDate
) {
    private val records = (local + MemoProtocol.additionalRecords(local, remote))
        .filter { it.day <= today.toString() && (it.kind != "weight" || it.kg.isFinite() && it.kg > 0) }
        .groupBy { it.day }
    private val labels = muscles.mapValues { summaryMuscleLabels(it.value) }
    private val first = records.keys.minOrNull()?.let { LocalDate.parse(it) }
    private val kinds = records.mapValues { (_, rows) -> rows.mapTo(mutableSetOf()) { it.activityKind } }

    fun window(offset: Int): HomeActivityWindow? = first?.let {
        HomeActivityWindowPolicy.window(today, it,
            offset.coerceIn(0, HomeActivityWindowPolicy.lastPageOffset(today, it)))
    }

    fun cells(window: HomeActivityWindow) = window.cells(kinds)

    fun details(day: String) = HomeActivityDayDetails(day, records[day].orEmpty().map {
        HomeActivityRecordSummary(
            kind = it.activityKind,
            workoutType = it.kind,
            category = if (it.kind == "strength") labels[it.id]?.joinToString(" · ") else null,
            durationSeconds = it.seconds,
            weightKg = if (it.kind == "weight") it.kg else null
        )
    })

    private fun weight(day: LocalDate) = records[day.toString()]?.firstOrNull { it.kind == "weight" }?.kg

    fun todayInput(active: Boolean): HomeTodayInput {
        val rows = records[today.toString()].orEmpty()
        val strength = rows.filter { it.kind == "strength" }
        val cardio = rows.filter { it.kind == "cardio" }
        val meals = rows.filter { it.kind == "meal" }
        val grams = meals.mapNotNull { it.protein?.takeIf { amount -> amount.isFinite() && amount >= 0 } }
        return HomeTodayInput(
            workout = HomeTodayWorkoutStatus(
                hasCompletedWorkout = rows.any { it.activityKind == HomeActivityKind.EXERCISE },
                hasCompletedStrength = strength.isNotEmpty(),
                muscleLabels = strength.flatMap { labels[it.id].orEmpty() }.distinct(),
                hasCompletedCardio = cardio.isNotEmpty(),
                cardioDurationSeconds = cardio.sumOf { it.seconds.coerceAtLeast(0).toLong() },
                completedStrengthVolumeKg = strength.sumOf { it.volumeKg }
            ),
            inProgress = active,
            todayKg = weight(today),
            yesterdayKg = weight(today.minus(1, DateTimeUnit.DAY)),
            meals = meals.size,
            proteinGrams = grams.takeIf { it.isNotEmpty() }?.sum(),
            proteinComplete = grams.size == meals.size,
            goalGrams = null // Memo has intakes, but no daily protein target.
        )
    }

    private val MemoRecord.activityKind: HomeActivityKind get() = when (kind) {
        "weight" -> HomeActivityKind.WEIGHT
        "meal" -> HomeActivityKind.MEAL
        else -> HomeActivityKind.EXERCISE
    }
}
