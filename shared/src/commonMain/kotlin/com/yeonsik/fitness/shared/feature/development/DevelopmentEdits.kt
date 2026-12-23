package com.yeonsik.fitness.shared.feature.development

import com.yeonsik.fitness.shared.feature.body.model.BodyProfile
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitness.shared.feature.workout.ui.WorkoutDisplayNumbers
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable

data class DevelopmentOption(val code: String, val label: String)

@Serializable
data class TrainingTarget(val objective: String, val sessions: Int, val focus: String, val effectiveFrom: String) {
    init {
        require(DevelopmentEdits.objectives.any { it.code == objective }) { "발전 목표를 선택해 주세요." }
        require(sessions in 1..7) { "주간 운동 목표 횟수는 1~7 범위여야 합니다." }
        require(DevelopmentEdits.parts.any { it.code == focus }) { "집중 부위를 선택해 주세요." }
        LocalDate.parse(effectiveFrom)
    }

    val summary: String get() {
        val goal = DevelopmentEdits.objectives.first { it.code == objective }.label
        val part = DevelopmentEdits.parts.first { it.code == focus }.label
        return "$goal · 주 ${sessions}회 · $part"
    }
}

@Serializable
data class TrainingCheckIn(val waterMl: Int, val readiness: Int?) {
    init {
        require(waterMl in 0..100_000) { "수분 섭취량은 0~100000ml 범위여야 합니다." }
        require(readiness == null || readiness in 1..5) { "훈련 준비도 점수는 1~5 범위여야 합니다." }
    }

    val readinessText get() = readiness?.toString().orEmpty()
}

class TrainingProfileEdit(val profile: BodyProfile?, val weightKg: Double?)

/** The date is the local day when this editor opened, independent of chart selection. */
object DevelopmentEdits {
    val objectives = listOf(
        DevelopmentOption("muscle_gain", "근비대"), DevelopmentOption("strength", "근력"),
        DevelopmentOption("fat_loss", "체지방 감량"), DevelopmentOption("endurance", "지구력"),
        DevelopmentOption("maintenance", "유지")
    )
    val parts = listOf(
        DevelopmentOption("chest", "가슴"), DevelopmentOption("back", "등"), DevelopmentOption("legs", "하체"),
        DevelopmentOption("shoulders", "어깨"), DevelopmentOption("arms", "팔"), DevelopmentOption("abs", "복근")
    )

    fun target(current: TrainingTarget?, today: String, objective: String, weekly: String, focus: String): TrainingTarget {
        val sessions = weekly.trim().toIntOrNull() ?: throw IllegalArgumentException("주간 세션은 숫자로 입력해 주세요.")
        if (current != null && current.objective == objective && current.sessions == sessions && current.focus == focus) {
            return current
        }
        return TrainingTarget(objective, sessions, focus, today)
    }

    fun checkIn(water: String, readiness: String): TrainingCheckIn {
        val ml = water.trim().toIntOrNull() ?: throw IllegalArgumentException("수분 섭취량을 숫자로 입력해 주세요.")
        val score = if (readiness.isBlank()) null else readiness.trim().toIntOrNull()
            ?: throw IllegalArgumentException("훈련 준비도 점수를 숫자로 입력해 주세요.")
        return TrainingCheckIn(ml, score)
    }

    fun inputWeight(kg: Double?, unit: MassUnit): String = kg?.let {
        WorkoutDisplayNumbers.decimal(unit.fromKg(it), grouped = false, digits = 2)
    }.orEmpty()

    fun profile(height: String, weight: String, unit: MassUnit, originalKg: Double?): TrainingProfileEdit {
        require(height.isNotBlank() || weight.isNotBlank()) { "키 또는 오늘 체중을 하나 이상 입력해 주세요." }
        val next = height.trim().takeIf { it.isNotEmpty() }?.let {
            BodyProfile(it.toIntOrNull() ?: throw IllegalArgumentException("숫자 형식이 올바르지 않습니다."), "", "")
        }
        val kg = weight.trim().takeIf { it.isNotEmpty() }?.let {
            val value = if (originalKg != null && it == inputWeight(originalKg, unit)) originalKg
                else unit.toKg(it.toDoubleOrNull() ?: throw IllegalArgumentException("숫자 형식이 올바르지 않습니다."))
            require(value.isFinite() && value in 20.0..400.0) { "체중은 20~400kg 범위로 입력해 주세요." }
            value
        }
        return TrainingProfileEdit(next, kg)
    }
}
