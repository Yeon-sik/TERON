package com.yeonsik.fitnessapp.feature.statistics.ui

import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitnessapp.data.MassFormatter
import com.yeonsik.fitnessapp.feature.statistics.model.*
import java.util.Locale
import kotlin.math.roundToInt

internal fun statisticsChartEntries(
    points: List<StatisticsTrendPoint>,
    window: StatisticsPeriodWindow,
    weekly: Boolean,
    massUnit: MassUnit? = null
): List<StatisticsChartEntry> =
    StatisticsChartProjection.entries(points, window.startDate, window.endDate, weekly, massUnit)

internal fun statisticsMetricUnit(metric: StatisticsComparisonMetric): String =
    if (metric.label.endsWith("일수")) "일" else "회"

internal fun statisticsMetricValue(value: Double?, metric: StatisticsComparisonMetric, unit: MassUnit): String {
    if (value == null || !value.isFinite()) return "미기록"
    return when (metric.kind) {
        StatisticsValueKind.COUNT -> "${value.roundToInt()}${statisticsMetricUnit(metric)}"
        StatisticsValueKind.MASS_KG -> MassFormatter.withUnit(value, unit)
    }
}

internal fun statisticsMetricDifference(metric: StatisticsComparisonMetric, unit: MassUnit): String {
    val value = metric.difference?.takeIf { it.isFinite() } ?: return "비교할 기록 없음"
    return when (metric.kind) {
        StatisticsValueKind.COUNT -> String.format(Locale.ROOT, "%+.0f%s", value, statisticsMetricUnit(metric))
        StatisticsValueKind.MASS_KG -> String.format(Locale.ROOT, "%+,.1f %s", MassUnit.fromKg(value, unit), unit.symbol())
    }
}
