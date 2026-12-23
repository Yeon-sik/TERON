package com.yeonsik.fitness.shared.feature.statistics

import com.yeonsik.fitness.shared.feature.memo.RecordDay
import com.yeonsik.fitness.shared.feature.memo.RecordInsights
import com.yeonsik.fitness.shared.feature.memo.RecordWeek
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitnessapp.feature.statistics.ui.StatisticsChartProjection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StatisticsChartProjectionTest {
    private val period = RecordInsights.period(emptyList(), "2026-10-21", 30, false)

    @Test fun partialWeekWithARealZeroAndMissingWeekAreDistinct() {
        val input = period.copy(weeks = listOf(RecordWeek("2026-09-22", 1, 0.0), RecordWeek("2026-09-28", 0, 0.0)))
        val values = StatisticsChartProjection.weekly(input, true, MassUnit.KG)
        assertEquals("2026-09-22 ~ 2026-09-27 · 일부 주", values.first().label)
        assertEquals(0.0, values.first().value)
        assertNull(values.last().value)
        assertNull(StatisticsChartProjection.weekly(input, false, MassUnit.KG).last().value)
    }

    @Test fun missingWeightsBreakTheLineAndKeepTheElapsedTime() {
        fun day(date: String, kg: Double?) = RecordDay(date, 0.0, 0.0, kg, 0)
        val input = period.copy(days = listOf(day("2026-09-22", 70.0), day("2026-09-23", 71.0),
            day("2026-09-24", null), day("2026-10-21", 73.0)))
        val values = StatisticsChartProjection.daily(input, true, MassUnit.LB)
        assertEquals(listOf(false, true, false, false), values.map { it.connectsToPrevious })
        assertEquals(listOf(0f, 1f / 29, 2f / 29, 1f), values.map { it.fraction })
        assertEquals(MassUnit.fromKg(71.0, MassUnit.LB), values[1].value)
    }
}
