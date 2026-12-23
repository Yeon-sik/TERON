package com.yeonsik.fitnessapp.feature.development.ui

import com.yeonsik.fitness.shared.feature.development.TrainingProgressAnalyzer
import com.yeonsik.fitness.shared.feature.exercise.model.LoadState
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitness.shared.feature.workout.model.StrengthRecordType
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutProgressSession
import com.yeonsik.fitness.shared.feature.workout.ui.WorkoutDisplayNumbers
import com.yeonsik.fitnessapp.feature.development.model.*
import kotlinx.datetime.LocalDate

fun developmentComparisonValues(comparison: DevelopmentExerciseComparison, unit: MassUnit): String {
    if (comparison.state == DevelopmentComparisonState.COMPARABLE &&
        comparison.previousValue != null && comparison.currentValue != null && comparison.metric != null) {
        fun value(number: Double): String = when (comparison.metric) {
            DevelopmentComparisonMetric.LOAD -> WorkoutDisplayNumbers.withUnit(number, unit)
            DevelopmentComparisonMetric.DURATION -> "${number.toInt()}초"
            else -> "${number.toInt()}회"
        }
        return "이전 ${value(comparison.previousValue)} → 최근 ${value(comparison.currentValue)}"
    }
    val current = comparison.current.normalSets.size
    val previous = comparison.previous?.normalSets?.size
    return if (previous == null) "최근 일반 세트 ${current}개"
        else "일반 세트 · 이전 ${previous}개 / 최근 ${current}개"
}

fun shortDateLabel(date: String): String = runCatching {
    LocalDate.parse(date)
    date.substring(5, 7).toInt().toString() + "/" + date.substring(8, 10).toInt()
}.getOrDefault(date)

fun sessionContext(session: WorkoutProgressSession): String = listOfNotNull(
    when (session.loadState) {
        LoadState.EXTERNAL_LOAD -> "외부 중량"
        LoadState.ADDED_WEIGHT -> "추가 중량"
        LoadState.ASSISTED -> "보조 중량"
        LoadState.BODYWEIGHT -> "맨몸"
        LoadState.BAND_ASSISTED -> "밴드 보조"
        LoadState.BAND_RESISTED -> "밴드 저항"
        null -> if (session.recordType == StrengthRecordType.TIME.id) "시간 기록" else "반복수 기록"
    }, session.groupType?.label).joinToString(" · ")

fun sampleSummary(sample: DevelopmentPerformanceSample, unit: MassUnit): String {
    if (sample.ambiguousOccurrence) return "같은 세션에 동일 운동이 여러 번 있어요. 기록에서 구성을 확인하세요."
    if (sample.normalSets.isEmpty()) return "비교할 일반 본세트가 없어요."
    val timed = sample.session.recordType == StrengthRecordType.TIME.id ||
        sample.session.recordType == StrengthRecordType.WEIGHT_TIME.id
    return sample.normalSets.joinToString(" · ") { set ->
        val load = set.loadKg?.let { WorkoutDisplayNumbers.withUnit(it, unit) + " × " }.orEmpty()
        load + (if (timed) "${set.durationSeconds}초" else "${set.repetitions}회") +
            (set.rir?.let { " (여유 $it)" }.orEmpty())
    }
}

fun comparisonHeadline(comparison: DevelopmentExerciseComparison, unit: MassUnit): String {
    return when (comparison.state) {
        DevelopmentComparisonState.FIRST_RECORD -> "다음 비교의 기준이 생겼어요"
        DevelopmentComparisonState.DIFFERENT_CONDITIONS -> "조건이 달라 직접 비교하기 어려워요"
        DevelopmentComparisonState.UNAVAILABLE -> "비교할 조건을 확인해 주세요"
        DevelopmentComparisonState.COMPARABLE -> {
            val delta = requireNotNull(comparison.currentValue) - requireNotNull(comparison.previousValue)
            if (delta == 0.0) return "비교한 수행 기록을 유지했어요"
            val direction = if (delta > 0) "늘었어요" else "줄었어요"
            when (comparison.metric) {
                DevelopmentComparisonMetric.REPETITIONS -> "총 반복수가 ${kotlin.math.abs(delta).toInt()}회 $direction"
                DevelopmentComparisonMetric.DURATION -> "기록된 수행 시간이 ${kotlin.math.abs(delta).toInt()}초 $direction"
                DevelopmentComparisonMetric.LOAD -> {
                    val label = if (comparison.current.session.loadState == LoadState.ASSISTED) "보조 중량" else "기록 중량"
                    "${label}이 ${WorkoutDisplayNumbers.withUnit(kotlin.math.abs(delta), unit)} $direction"
                }
                null -> "최근 기록을 확인하세요"
            }
        }
    }
}

fun comparisonBasis(comparison: DevelopmentExerciseComparison, unit: MassUnit): String {
    val sets = comparison.current.normalSets.size
    return when (comparison.metric) {
        DevelopmentComparisonMetric.LOAD -> "같은 세트별 반복수 · 일반 본세트 ${sets}개 기준"
        else -> (comparison.referenceLoadKg?.let { "같은 ${WorkoutDisplayNumbers.withUnit(it, unit)} · " }.orEmpty()) +
            "일반 본세트 ${sets}개의 합계 기준"
    }
}

fun progressSelectionLabel(count: Int): String =
    "$count/${TrainingProgressAnalyzer.MAX_FOLLOWED}개 선택 · 최근 8주에 기록한 운동이에요."

fun progressSubtitle(progress: DevelopmentExerciseProgress, unit: MassUnit): String =
    "${developmentComparisonValues(progress.comparison, unit)}\n" +
        "${comparisonHeadline(progress.comparison, unit)}\n" +
        "${shortDateLabel(progress.comparison.current.session.date)} · ${sessionContext(progress.comparison.current.session)}"

fun progressCoverage(current: DevelopmentPerformanceSample): String {
    val normal = current.normalSets
    val rir = normal.count { it.rir != null }
    val rest = normal.count { it.restSeconds != null }
    return "비교한 일반 세트 ${normal.size}개 · 여유 반복수 ${rir}개 · 휴식 ${rest}개 기록"
}

data class TrainingProgressTrend(val points: List<TrainingProgressPoint>, val unit: String)
data class TrainingProgressPoint(val date: String, val value: Double)

fun progressTrend(progress: DevelopmentExerciseProgress, unit: MassUnit): TrainingProgressTrend? {
    if (progress.trendValues.count { it != null } < 3) return null
    val metric = progress.comparison.metric
    val points = progress.history.mapIndexedNotNull { index, sample ->
        progress.trendValues[index]?.let {
            TrainingProgressPoint(sample.session.date, if (metric == DevelopmentComparisonMetric.LOAD) unit.fromKg(it) else it)
        }
    }
    val symbol = when (metric) {
        DevelopmentComparisonMetric.LOAD -> unit.symbol()
        DevelopmentComparisonMetric.DURATION -> "초"
        else -> "회"
    }
    return TrainingProgressTrend(points, symbol)
}

/** Presentation only: the advisor remains the authority for set counts and comparisons. */
fun developmentSetSummary(suggestion: DevelopmentSetSuggestion): String = when {
    suggestion.suggestedSets == null -> "최근 세트 구성 확인"
    suggestion.suggestedSets == suggestion.baselineSets -> "${suggestion.suggestedSets}세트 유지 제안"
    else -> "${suggestion.baselineSets} → ${suggestion.suggestedSets}세트 제안"
}
