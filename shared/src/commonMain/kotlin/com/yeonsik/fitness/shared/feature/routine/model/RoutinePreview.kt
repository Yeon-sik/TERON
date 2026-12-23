package com.yeonsik.fitness.shared.feature.routine.model

import com.yeonsik.fitness.shared.feature.exercise.model.BodyPart
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil

data class RoutineMuscle(val uiPart: String, val primarySubPart: String, val defaultPart: String?)

object RoutinePreview {
    val needsExerciseMessage = "운동 종목을 추가하면 이 루틴으로 바로 운동을 시작할 수 있습니다."
    fun canStart(exerciseCount: Int) = exerciseCount > 0

    val emptyMessage = "저장한 루틴이 없습니다. 루틴 없이 시작하거나 새 루틴을 만들어 보세요."

    fun lastPerformed(date: String?, today: String): String {
        if (date.isNullOrBlank()) return "마지막 운동 기록 없음"
        val daysAgo = runCatching {
            LocalDate.parse(date).daysUntil(LocalDate.parse(today))
        }.getOrNull()
        val relative = when {
            daysAgo == null || daysAgo < 0 -> date
            daysAgo == 0 -> "오늘"
            else -> "${daysAgo}일 전"
        }
        return "마지막 운동 · $relative"
    }

    /** Counts exercise occurrences; ties follow the saved routine order. */
    fun dominantMuscle(exercises: List<RoutineMuscle>): String {
        val parts = exercises.mapNotNull { exercise ->
            val storedPart = exercise.uiPart.trim()
            val part = BodyPart.fromId(storedPart)
                ?: BodyPart.entries.firstOrNull { it.labelKo() == storedPart }
                ?: BodyPart.fromId(exercise.defaultPart)
                ?: return@mapNotNull null
            val subPart = exercise.primarySubPart.trim().takeIf {
                it.isNotEmpty() && it != "세부 부위 없음" && it != "미설정"
            }
            part to subPart
        }
        val dominantPart = parts.map { it.first }.mostFrequent() ?: return "부위 미설정"
        val dominantSubPart = parts.filter { it.first == dominantPart }.mapNotNull { it.second }.mostFrequent()
        return listOfNotNull(dominantPart.labelKo(), dominantSubPart).joinToString(" - ")
    }

    private fun <T> List<T>.mostFrequent(): T? {
        val counts = groupingBy { it }.eachCount()
        return counts.maxByOrNull { it.value }?.key
    }
}
