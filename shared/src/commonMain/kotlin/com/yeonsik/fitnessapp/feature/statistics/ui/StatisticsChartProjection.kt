package com.yeonsik.fitnessapp.feature.statistics.ui

import com.yeonsik.fitness.shared.feature.memo.RecordPeriod
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitnessapp.feature.statistics.model.StatisticsTrendPoint
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus

data class StatisticsChartEntry(
    val label: String,
    val value: Double?,
    val day: Long?,
    val fraction: Float?,
    val connectsToPrevious: Boolean
)

object StatisticsChartProjection {
    private fun monday(date: LocalDate) = date.minus(date.dayOfWeek.ordinal, DateTimeUnit.DAY)

    fun weekly(period: RecordPeriod, volume: Boolean, unit: MassUnit): List<StatisticsChartEntry> {
        val points = period.weeks.map { week ->
            val date = monday(LocalDate.parse(week.start)).toString()
            val value = when {
                week.sessions == 0 -> null
                volume -> week.volumeKg
                else -> week.sessions.toDouble()
            }
            StatisticsTrendPoint(date, value, date)
        }
        return entries(points, period.start, period.end, true, if (volume) unit else null)
    }

    fun daily(period: RecordPeriod, weight: Boolean, unit: MassUnit): List<StatisticsChartEntry> {
        val points = period.days.map { day ->
            val value = if (weight) day.kg else day.minutes.takeIf { day.sessions > 0 }
            StatisticsTrendPoint(day.day, value, day.day)
        }
        return entries(points, period.start, period.end, false, if (weight) unit else null)
    }

    /** Keeps absent observations and elapsed time; never interpolates or changes an aggregate. */
    fun entries(
        points: List<StatisticsTrendPoint>,
        startDate: String, endDate: String,
        weekly: Boolean,
        massUnit: MassUnit? = null
    ): List<StatisticsChartEntry> {
        val start = LocalDate.parse(startDate)
        val end = LocalDate.parse(endDate)
        val axisStart = if (weekly) monday(start) else start
        val axisEnd = if (weekly) monday(end) else end
        val span = (axisEnd.toEpochDays().toLong() - axisStart.toEpochDays().toLong()).coerceAtLeast(1)
        var previousDay: Long? = null
        var previousValue: Double? = null
        return points.map { point ->
            val date = runCatching { point.date?.let { LocalDate.parse(it) } }.getOrNull()
            val day = date?.toEpochDays()?.toLong()
            val value = point.value?.takeIf { it.isFinite() }?.let {
                if (massUnit == null) it else MassUnit.fromKg(it, massUnit)
            }?.takeIf { it.isFinite() }
            val fraction = day?.takeIf { it in axisStart.toEpochDays().toLong()..axisEnd.toEpochDays().toLong() }
                ?.let { if (axisStart == axisEnd) .5f else ((it - axisStart.toEpochDays().toLong()).toDouble() / span).toFloat() }
            val label = if (weekly && date != null) {
                val first = maxOf(date, start)
                val last = minOf(date.plus(6, DateTimeUnit.DAY), end)
                "$first ~ $last" + if (first != date || last != date.plus(6, DateTimeUnit.DAY)) " · 일부 주" else ""
            } else date?.toString() ?: point.label
            val entry = StatisticsChartEntry(label, value, day, fraction,
                fraction != null && value != null && previousValue != null && previousDay != null &&
                    day - previousDay == if (weekly) 7L else 1L)
            previousDay = day.takeIf { fraction != null }
            previousValue = value.takeIf { fraction != null }
            entry
        }
    }
}
