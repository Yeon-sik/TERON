package com.yeonsik.fitness.shared.feature.development

import com.yeonsik.fitness.shared.feature.body.model.BodyReadEntry
import com.yeonsik.fitness.shared.feature.body.model.BodyWeightWindow
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitness.shared.feature.workout.ui.WorkoutDisplayNumbers
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/** References are the app's existing paper identifiers. An empty list stays empty. */
data class TrainingEvidenceCard(
    val adviceId: String,
    val category: String,
    val titleKo: String,
    val observationKo: String,
    val recommendationKo: String,
    val limitationKo: String,
    val confidence: String,
    val status: String,
    val evidenceRefs: List<String> = emptyList()
) {
    val statusLine get() = TrainingEvidenceRules.statusLine(status, category, adviceId)
    val confidenceLabel get() = TrainingEvidenceRules.confidenceLabel(confidence)
}

data class TrainingEvidenceReport(
    val day: String, val recentStart: String, val recentDataDays: Int,
    val workoutDays: Int, val weightDays: Int, val conditionDays: Int, val lowReadinessDays: Int,
    val latestWeight: String?, val currentWindow: BodyWeightWindow, val previousWindow: BodyWeightWindow,
    val cards: List<TrainingEvidenceCard>
)

object TrainingEvidenceRules {
    fun statusLine(status: String, category: String, id: String): String {
        val label = when (status) {
            "ACTIONABLE" -> "행동 검토 가능"
            "INFORMATIONAL" -> "정보 제공"
            "INSUFFICIENT_DATA" -> "데이터 부족"
            "SAFETY_REVIEW" -> "안전 검토 우선"
            else -> "알 수 없음"
        }
        return "상태 · $label · 분류 $category · ID $id"
    }

    fun confidenceLabel(confidence: String) = when (confidence.trim().lowercase()) {
        "high" -> "높음"
        "moderate" -> "중간"
        "low" -> "낮음"
        else -> "알 수 없음"
    }

    fun insufficient(includeNutrition: Boolean) = TrainingEvidenceCard(
        "DATA_COVERAGE_001", "coverage", "조언을 만들 최근 기록이 부족합니다",
        if (includeNutrition) "최근 기록일이 0일이어서 사용자의 상태와 훈련·영양·회복 추세를 비교할 수 없습니다."
        else "최근 기록일이 0일이어서 사용자의 상태와 훈련·회복 추세를 비교할 수 없습니다.",
        if (includeNutrition) "체중, 식단, 운동, 수면·준비도 중 가능한 항목을 같은 날짜 기준으로 기록한 뒤 다시 평가하세요."
        else "체중, 운동, 준비도 중 가능한 항목을 같은 날짜 기준으로 기록한 뒤 다시 평가하세요.",
        if (includeNutrition) "기록 부재는 미섭취·미운동·회복 실패를 의미하지 않습니다."
        else "기록 부재는 미운동·회복 실패를 의미하지 않습니다.", "unknown", "INSUFFICIENT_DATA"
    )

    fun missingGoal() = TrainingEvidenceCard(
        "GOAL_CONTEXT_001", "planning", "목표가 없어 논문 근거를 좁히기 어렵습니다",
        "현재 기록은 있지만 목표가 비어 있어 근비대·근력·감량·지구력 중 어떤 outcome을 우선할지 정할 수 없습니다.",
        "우선 목표와 기간을 저장한 뒤 같은 기록을 다시 평가하세요.",
        "목표가 없을 때 특정 outcome을 임의로 우선하지 않습니다.", "unknown", "INSUFFICIENT_DATA"
    )

    fun recovery(sleepHours: Double?, sleepRecordedDays: Int, lowDays: Int): TrainingEvidenceCard? {
        val shortSleep = sleepHours != null && sleepRecordedDays >= 3 && sleepHours < 7.0
        val lowReadiness = lowDays >= 2
        if (!shortSleep && !lowReadiness) return null
        val observation = if (shortSleep) {
            val hours = WorkoutDisplayNumbers.fixed(requireNotNull(sleepHours), 1)
            "최근 7일 수면 기록 ${sleepRecordedDays}일의 평균이 ${hours}시간" +
                if (lowReadiness) "이고, 에너지 또는 준비도 2 이하가 ${lowDays}일입니다." else "입니다."
        } else "최근 7일 에너지 또는 훈련 준비도 2 이하가 ${lowDays}일입니다."
        return TrainingEvidenceCard(
            "REC_SLEEP_001", "recovery", "오늘의 readiness를 보수적으로 조절하세요", observation,
            "기술 복잡도·세션량·고강도 노출을 조절할 후보로 표시하고, 하루 수치만으로 훈련을 자동 취소하지 마세요.",
            "수면·수행 연구는 평균적인 단기 효과를 보여주며 개인별 수면 필요량과 원인을 확정하지 않습니다.",
            "high", "ACTIONABLE", listOf("09#1", "09#2", "09#3")
        )
    }

    fun weeklyWeightChangePct(current: BodyWeightWindow, previous: BodyWeightWindow): Double? {
        if (current.recordedDays < 4 || previous.recordedDays < 4) return null
        val now = current.averageKg ?: return null
        val prior = previous.averageKg?.takeIf { it > 0.0 } ?: return null
        return ((now - prior) / prior * 100.0).takeIf { it.isFinite() }
    }

    fun weightRate(goal: String, weeklyWeightChangePct: Double?, includeNutrition: Boolean): TrainingEvidenceCard? {
        if (goal != "fat_loss" || weeklyWeightChangePct == null || !weeklyWeightChangePct.isFinite() ||
            weeklyWeightChangePct >= -1.0) return null
        val change = WorkoutDisplayNumbers.fixed(weeklyWeightChangePct, 2)
        return TrainingEvidenceCard(
            "FAT_RATE_003", "weight", "감량 속도를 보수적으로 검토하세요",
            "각 4일 이상 기록된 두 7일 평균 체중을 비교했을 때 주간 변화율이 ${change}%입니다.",
            (if (includeNutrition) "식단 기록 누락, " else "") +
                "수행 저하, 허기와 회복 상태를 함께 확인하고 감량 속도를 낮출 필요가 있는지 검토하세요.",
            "7일 평균끼리의 단기 비교이며 체지방·제지방 변화나 에너지 적자의 원인을 확정하지 않습니다.",
            "moderate", "ACTIONABLE", listOf("03#6", "03#7")
        )
    }

    fun recentStart(day: String) = LocalDate.parse(day).minus(13, DateTimeUnit.DAY).toString()

    /** Local strength, cardio, body and daily check-ins. The iOS store has no sleep or energy fields. */
    fun report(
        day: String, workoutDates: List<String>, weights: List<BodyReadEntry>, latestWeight: BodyReadEntry?,
        target: TrainingTarget?, checkIns: Map<String, TrainingCheckIn>, unit: MassUnit
    ): TrainingEvidenceReport {
        val first = recentStart(day)
        val currentStart = LocalDate.parse(day).minus(6, DateTimeUnit.DAY).toString()
        val days = first..day
        val training = workoutDates.filter { it in days }.toSet()
        val body = weights.filter { it.date in days }
        val weightDays = body.map { it.date }.toSet()
        val logged = checkIns.filterKeys { it in days }
        val low = logged.count { (date, entry) -> date >= currentStart && entry.readiness?.let { it <= 2 } == true }
        val coverage = (training + weightDays + logged.keys).size
        fun window(rows: List<BodyReadEntry>) = BodyWeightWindow(
            rows.takeIf { it.isNotEmpty() }?.map { it.weightKg }?.average(), rows.distinctBy { it.date }.size
        )
        val current = window(body.filter { it.date >= currentStart })
        val previous = window(body.filter { it.date < currentStart })
        val cards = if (coverage == 0) listOf(insufficient(false)) else buildList<TrainingEvidenceCard> {
            recovery(null, 0, low)?.let { add(it) }
            weightRate(target?.objective.orEmpty(), weeklyWeightChangePct(current, previous), false)?.let { add(it) }
            if (isEmpty() && target == null) add(missingGoal())
        }
        val latest = latestWeight?.takeIf { it.date <= day }?.let { WorkoutDisplayNumbers.withUnit(it.weightKg, unit) }
        return TrainingEvidenceReport(day, first, coverage, training.size, weightDays.size, logged.size, low,
            latest, current, previous, cards)
    }
}
