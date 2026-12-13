package com.yeonsik.fitness.shared.feature.memo

import kotlinx.datetime.LocalDate
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.minus

data class RecordTotals(
    val sessions: Int, val activeDays: Int, val seconds: Long, val sets: Int, val volumeKg: Double,
    val cardioSeconds: Long, val meals: Int, val calories: Double, val protein: Double,
    val averageKg: Double?, val weightChangeKg: Double?, val calorieCount: Int, val proteinCount: Int
)

data class RecordPeriod(val start: String, val end: String, val totals: RecordTotals, val days: List<RecordDay>,
                        val weeks: List<RecordWeek>)
data class RecordDay(val day: String, val minutes: Double, val volumeKg: Double, val kg: Double?, val sessions: Int)
data class RecordWeek(val start: String, val sessions: Int, val volumeKg: Double)

object RecordInsights {
    fun period(records: List<MemoRecord>, through: String, length: Int, previous: Boolean): RecordPeriod {
        require(length in 1..366)
        val end = LocalDate.parse(through).minus(if (previous) length else 0, DateTimeUnit.DAY)
        val start = end.minus(length - 1, DateTimeUnit.DAY)
        val selected = records.filter { it.day >= start.toString() && it.day <= end.toString() }
        val workouts = selected.filter { it.kind != "weight" && it.kind != "meal" }
        val meals = selected.filter { it.kind == "meal" }
        val grouped = selected.groupBy { it.day }
        val days = (length - 1 downTo 0).map { offset ->
            val day = end.minus(offset, DateTimeUnit.DAY).toString()
            val rows = grouped[day].orEmpty()
            val weights = rows.filter { it.kind == "weight" }.map { it.kg }
            RecordDay(day, rows.sumOf { it.seconds.toLong() } / 60.0, rows.sumOf { it.volumeKg },
                weights.takeIf { it.isNotEmpty() }?.average(), rows.count { it.kind != "meal" && it.kind != "weight" })
        }
        val weeks = days.groupBy {
            val date = LocalDate.parse(it.day)
            date.minus(date.dayOfWeek.ordinal, DateTimeUnit.DAY)
        }.map { (_, week) -> RecordWeek(week.first().day, week.sumOf { it.sessions }, week.sumOf { it.volumeKg }) }
        val weights = days.mapNotNull { it.kg }
        return RecordPeriod(start.toString(), end.toString(), RecordTotals(
            workouts.size, workouts.distinctBy { it.day }.size, workouts.sumOf { it.seconds.toLong() },
            workouts.sumOf { it.sets }, workouts.sumOf { it.volumeKg },
            workouts.filter { it.kind == "cardio" }.sumOf { it.seconds.toLong() },
            meals.size, meals.sumOf { it.calories ?: 0.0 }, meals.sumOf { it.protein ?: 0.0 },
            weights.takeIf { it.isNotEmpty() }?.average(),
            weights.takeIf { it.size > 1 }?.let { it.last() - it.first() },
            meals.count { it.calories != null }, meals.count { it.protein != null }
        ), days, weeks)
    }
}
