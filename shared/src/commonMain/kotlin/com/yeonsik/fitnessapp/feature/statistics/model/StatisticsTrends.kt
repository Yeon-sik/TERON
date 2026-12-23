package com.yeonsik.fitnessapp.feature.statistics.model

import com.yeonsik.fitness.shared.feature.workout.model.WorkoutExercisePerformancePoint
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutPerformanceCalculator
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutSessionExercise
import kotlinx.datetime.LocalDate
import kotlinx.datetime.number

enum class StatisticsPerformanceMetric {
    ESTIMATED_ONE_REP_MAX,
    SESSION_VOLUME
}

data class StatisticsTrendPoint(
    val label: String,
    val value: Double?,
    val date: String? = null
)

data class StatisticsPerformanceTrend(
    val performanceKey: String,
    val exerciseName: String,
    val metric: StatisticsPerformanceMetric,
    val points: List<StatisticsTrendPoint>
) {
    val metricLabel get() = if (metric == StatisticsPerformanceMetric.ESTIMATED_ONE_REP_MAX) "추정 1RM" else "운동 볼륨"
}

object StatisticsTrends {
    private const val MAX_PERFORMANCE_TRENDS = 3

    /** Convert a stored, completed session without merging distinct load states. */
    fun session(day: String, exercises: List<WorkoutSessionExercise>): List<WorkoutExercisePerformancePoint> =
        exercises.flatMap { exercise ->
            exercise.completedSets.filter { it.isCompleted }.groupBy { it.loadState }.map { (state, sets) ->
                val identity = exercise.exerciseId.takeUnless { it.isBlank() || it == "manual" }
                    ?: "manual|" + exercise.name
                val key = listOf(identity, exercise.recordType, state?.id() ?: "unknown").joinToString("|")
                val best = sets.map { set ->
                    val load = WorkoutPerformanceCalculator.performanceLoad(
                        state, set.weightKg, set.addedWeightKg, set.assistedWeightKg
                    )
                    WorkoutPerformanceCalculator.epleyE1rm(load, set.actualReps)
                }.filter { it.isFinite() && it > 0 }.maxOrNull()
                val volume = sets.mapNotNull { it.comparisonVolumeKg?.takeIf(Double::isFinite) }
                    .takeIf { it.isNotEmpty() }?.sum()?.takeIf { it.isFinite() }
                WorkoutExercisePerformancePoint(key, exercise.name, day, best, volume)
            }
        }

    fun performanceTrends(
        points: List<WorkoutExercisePerformancePoint>
    ): List<StatisticsPerformanceTrend> =
        points.groupBy { it.performanceKey }
            .mapNotNull { (key, rows) ->
                val hasE1rm = rows.any { it.estimatedOneRepMaxKg?.isFinite() == true }
                val hasVolume = rows.any { it.volumeKg?.isFinite() == true }
                val metric = when {
                    hasE1rm -> StatisticsPerformanceMetric.ESTIMATED_ONE_REP_MAX
                    hasVolume -> StatisticsPerformanceMetric.SESSION_VOLUME
                    else -> return@mapNotNull null
                }
                val trendPoints = rows
                    .mapNotNull { row -> runCatching { LocalDate.parse(row.date) }.getOrNull()?.let { it to row } }
                    .groupBy({ it.first }, { it.second })
                    .entries.sortedBy { it.key }
                    .map { (date, dayRows) ->
                        val value = when (metric) {
                            StatisticsPerformanceMetric.ESTIMATED_ONE_REP_MAX ->
                                dayRows.mapNotNull { it.estimatedOneRepMaxKg }
                                    .filter { it.isFinite() }
                                    .maxOrNull()
                            StatisticsPerformanceMetric.SESSION_VOLUME ->
                                dayRows.mapNotNull { it.volumeKg }
                                    .filter { it.isFinite() }
                                    .takeIf { it.isNotEmpty() }
                                    ?.sum()
                        }
                        StatisticsTrendPoint(
                            label = "${date.month.number}/${date.day}",
                            value = value,
                            date = date.toString()
                        )
                    }
                if (trendPoints.isEmpty()) return@mapNotNull null
                StatisticsPerformanceTrend(
                    performanceKey = key,
                    exerciseName = rows.maxByOrNull { it.date }?.exerciseName
                        ?.ifBlank { "운동" } ?: "운동",
                    metric = metric,
                    points = trendPoints
                )
            }
            .sortedWith(compareByDescending<StatisticsPerformanceTrend> { it.points.size }
                .thenBy { it.exerciseName })
            .take(MAX_PERFORMANCE_TRENDS)
}
