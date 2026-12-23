package com.yeonsik.fitness.shared.feature.settings

import com.yeonsik.fitness.shared.feature.dailyworkout.DailyWorkoutExercise
import com.yeonsik.fitness.shared.feature.dailyworkout.parseFleekDailyWorkouts
import com.yeonsik.fitness.shared.feature.dailyworkout.readFleekCsvRows

class SettingsFleekSession(
    val key: String, val day: String, val hasTime: Boolean, val title: String,
    val duration: Int, val exercises: List<DailyWorkoutExercise>
)

/** Same session timestamps as the daily report, same set classification as Android's full import. */
object SettingsFleek {
    fun title(firstName: String, names: Int): String =
        if (names > 1) "FLEEK · $firstName 외 " + (names - 1) + "종목" else "FLEEK · $firstName"

    fun recordType(masterType: String, weighted: Boolean, timed: Boolean, assisted: Boolean): String = when {
        timed -> if (weighted) "weight_time" else "time"
        !weighted -> "reps_only"
        masterType == "assisted_weight_reps" || assisted -> "assisted_weight_reps"
        masterType == "bodyweight_added_weight_reps" -> masterType
        else -> "weight_reps"
    }

    @Throws(Exception::class)
    fun sessions(text: String): List<SettingsFleekSession> {
        val rows = readFleekCsvRows(text)
        val header = rows.firstOrNull().orEmpty().map { it.trim().removePrefix("\uFEFF").lowercase() }
        val fields = listOf("weight(kg)", "duration(s)", "distance(m)", "rpe", "reps")
        val data = rows.drop(1).filter { row -> row.any { it.isNotBlank() } }
        require(data.isNotEmpty() && header.containsAll(listOf("date", "exercise", "reps"))) {
            "FLEEK CSV의 date, exercise, reps 열과 기록을 확인해 주세요."
        }
        for (row in data) {
            for (name in fields) {
                val value = row.getOrNull(header.indexOf(name))?.trim().orEmpty()
                if (value.isEmpty() || value == "-") continue
                val valid = when (name) {
                    "duration(s)", "reps", "rpe" -> value.toIntOrNull()?.let { it >= 0 && (name != "rpe" || it <= 10) }
                    else -> value.toDoubleOrNull()?.let { it.isFinite() && it >= 0 }
                }
                require(valid == true) { "FLEEK CSV의 $name 값을 확인해 주세요." }
            }
        }
        val result = parseFleekDailyWorkouts(text).map { entry ->
            val source = entry.workout
            val names = source.exercises.map { it.name }.distinct()
            val sets = source.exercises.flatMap { it.sets }
            require(sets.all { it.reps != null || it.durationSeconds != null }) { "횟수 또는 시간이 필요합니다." }
            val total = sets.sumOf { it.durationSeconds?.toLong() ?: 0L }
            require(total <= Int.MAX_VALUE) { "운동 시간이 너무 깁니다." }
            SettingsFleekSession(
                source.id, entry.date, source.startMillis != null, title(names.first(), names.size),
                total.toInt(), source.exercises
            )
        }
        require(result.sumOf { it.exercises.sumOf { exercise -> exercise.sets.size } } == data.size) {
            "읽지 못한 행이 있습니다. 날짜·운동명·횟수와 시간을 확인한 뒤 다시 선택하세요."
        }
        return result
    }
}
