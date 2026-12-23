package com.yeonsik.fitness.shared.feature.records.model

import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitness.shared.feature.workout.ui.WorkoutDisplayNumbers
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/** A fixed six-week grid anchored on Monday, with adjacent dates selectable. */
object RecordPresentation {
    const val calendarCellCount = 42

    fun calendarDays(firstOfMonth: String): List<String> {
        val first = LocalDate.parse(firstOfMonth)
        require(first.day == 1)
        val monday = first.minus(first.dayOfWeek.ordinal, DateTimeUnit.DAY)
        return List(calendarCellCount) { monday.plus(it, DateTimeUnit.DAY).toString() }
    }

    fun workoutLine(type: String, seconds: Int, sets: Int, volumeKg: Double, unit: MassUnit): String {
        val duration = if (seconds > 0) "${seconds / 60}분" else "시간 미기록"
        val label = when (type) {
            "strength" -> "근력"
            "cardio" -> "유산소"
            else -> type.ifBlank { "운동" }
        }
        return "$label · $duration · 세트 ${sets}개 · 볼륨 " + WorkoutDisplayNumbers.withUnit(volumeKg, unit)
    }
}
