package com.yeonsik.fitness.shared.feature.statistics

import com.yeonsik.fitness.shared.feature.workout.model.WorkoutExercisePerformancePoint
import com.yeonsik.fitnessapp.feature.statistics.model.StatisticsTrends
import kotlin.test.Test
import kotlin.test.assertEquals

class StatisticsTrendsTest {
    @Test fun dailyMaximumAndVolumeDoNotMixLoadStates() {
        val a = WorkoutExercisePerformancePoint("A", "벤치", "2026-12-09", 81.0, 120.0)
        val b = a.copy(performanceKey = "B", estimatedOneRepMaxKg = null)
        val result = StatisticsTrends.performanceTrends(listOf(
            a, b, a.copy(estimatedOneRepMaxKg = 88.0), b.copy(volumeKg = 130.0), a.copy(date = "2026-12-02")
        ))
        assertEquals(2, result.size)
        assertEquals(listOf("12/2", "12/9"), result.first().points.map { it.label })
        assertEquals(listOf(81.0, 88.0), result.first().points.map { it.value })
        assertEquals(250.0, result.last().points.single().value)
    }
}
