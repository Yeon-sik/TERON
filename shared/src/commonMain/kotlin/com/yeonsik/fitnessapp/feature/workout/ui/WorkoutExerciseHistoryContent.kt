package com.yeonsik.fitnessapp.feature.workout.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yeonsik.fitness.shared.feature.workout.model.*
import com.yeonsik.fitness.shared.feature.workout.ui.WorkoutDisplayNumbers
import com.yeonsik.fitnessapp.core.ui.*

val exerciseHistoryTabs = listOf("종목 기록", "종목 변화")

data class WorkoutExerciseTrendPoint(
    val date: String,
    val estimatedOneRepMaxKg: Double?,
    val totalVolumeKg: Double
)

fun workoutExerciseTrendPoints(
    histories: List<WorkoutExerciseHistory>
): List<WorkoutExerciseTrendPoint> = histories.map { history ->
    WorkoutExerciseTrendPoint(
        date = history.date,
        estimatedOneRepMaxKg = history.estimatedOneRepMaxKg?.takeIf { it.isFinite() && it > 0.0 },
        totalVolumeKg = history.totalVolumeKg.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
    )
}

@Composable
fun WorkoutExerciseRecordsTab(
    detail: ExerciseHistoryViewData, unit: MassUnit, onRecord: ((String) -> Unit)? = null
) {
    FitnessSection("운동 기록") {
        val latestFirst = detail.recentHistories.asReversed()
        if (latestFirst.isEmpty()) {
            FitnessStatusMessage(
                status = FitnessSemanticStatus.UNKNOWN,
                title = "운동 기록 없음",
                message = "이 종목의 완료된 세트 기록이 없습니다."
            )
        } else {
            key(detail.exerciseId) {
                WorkoutHistoryCards(latestFirst, detail.name, detail.recordType, unit, onRecord = onRecord)
            }
        }
    }
    FitnessSection("개인 최고 기록") {
        val bests = detail.personalBests
        val bestOneRepMax = bests?.estimatedOneRepMaxKg?.takeIf { it.isFinite() && it > 0.0 }
        val bestVolume = bests?.totalVolumeKg?.takeIf { it.isFinite() && it > 0.0 }
        if (bestOneRepMax == null && bestVolume == null) {
            FitnessStatusMessage(
                status = FitnessSemanticStatus.UNKNOWN,
                title = "개인 최고 기록 없음",
                message = "중량 기반 1RM 또는 운동 볼륨을 계산할 수 있는 완료 기록이 없습니다."
            )
        } else {
            FitnessFactRow(
                first = {
                    FitnessFactCard(
                        "최고 추정 1RM",
                        bestOneRepMax?.let { WorkoutDisplayNumbers.withUnit(it, unit) } ?: "기록 없음",
                        bests.estimatedOneRepMaxDate ?: ""
                    )
                },
                second = {
                    FitnessFactCard(
                        "최고 종목 볼륨",
                        bestVolume?.let { WorkoutDisplayNumbers.withUnit(it, unit) } ?: "기록 없음",
                        bests.totalVolumeDate ?: ""
                    )
                }
            )
        }
    }
}

@Composable
fun WorkoutExerciseTrendsTab(detail: ExerciseHistoryViewData, unit: MassUnit) {
    FitnessSection("최근 ${EXERCISE_HISTORY_LIMIT}회 추세") {
        val points = workoutExerciseTrendPoints(detail.recentHistories)
        if (points.isEmpty()) {
            FitnessStatusMessage(
                status = FitnessSemanticStatus.UNKNOWN,
                title = "추세 데이터 없음",
                message = "완료된 운동 기록이 쌓이면 1RM과 종목 볼륨 추세를 표시합니다."
            )
        } else {
            WorkoutExerciseDualTrendChart(points, unit, Modifier.fillMaxWidth())
            if (points.size < 2) {
                Text(
                    "기록이 더 쌓이면 추세선이 이어집니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun WorkoutExerciseDualTrendChart(
    points: List<WorkoutExerciseTrendPoint>,
    unit: MassUnit,
    modifier: Modifier = Modifier
) {
    val oneRepMaxValues = points.mapNotNull { it.estimatedOneRepMaxKg }
    val volumeValues = points.map { it.totalVolumeKg }.filter { it.isFinite() && it > 0.0 }
    val oneRepColor = MaterialTheme.colorScheme.primary
    val volumeColor = MaterialTheme.colorScheme.tertiary
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val spokenSummary = points.joinToString(separator = "; ") { point ->
        val e1rm = point.estimatedOneRepMaxKg?.let { WorkoutDisplayNumbers.withUnit(it, unit) } ?: "1RM 미기록"
        "${point.date}, $e1rm, 볼륨 ${WorkoutDisplayNumbers.withUnit(point.totalVolumeKg, unit)}"
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(FitnessSpacing.small)) {
        Column(verticalArrangement = Arrangement.spacedBy(FitnessSpacing.micro)) {
            WorkoutExerciseTrendLegend(
                color = oneRepColor,
                label = "1RM · ${metricRange(oneRepMaxValues, unit)}",
                circular = true
            )
            WorkoutExerciseTrendLegend(
                color = volumeColor,
                label = "볼륨 · ${metricRange(volumeValues, unit)}",
                circular = false
            )
        }
        Canvas(
            modifier = Modifier.fillMaxWidth().height(160.dp).semantics {
                contentDescription = "최근 운동 선 그래프. 원은 추정 1RM, 사각형은 운동 볼륨입니다. $spokenSummary"
            }
        ) {
            val left = 8.dp.toPx()
            val right = size.width - 8.dp.toPx()
            val top = 8.dp.toPx()
            val bottom = size.height - 8.dp.toPx()
            val plotHeight = (bottom - top).coerceAtLeast(1f)
            val plotWidth = (right - left).coerceAtLeast(1f)
            for (step in 0..2) {
                val y = top + plotHeight * step / 2f
                drawLine(
                    color = outlineColor,
                    start = Offset(left, y),
                    end = Offset(right, y),
                    strokeWidth = 1.dp.toPx()
                )
            }

            fun drawSeries(values: List<Double?>, color: Color, circular: Boolean) {
                val numeric = values.filterNotNull().filter { it.isFinite() }
                if (numeric.isEmpty()) return
                val minimum = numeric.minOrNull() ?: return
                val maximum = numeric.maxOrNull() ?: return
                val range = (maximum - minimum).takeIf { it > 0.0 } ?: 1.0
                val plotted = values.mapIndexedNotNull { index, value ->
                    value?.takeIf { it.isFinite() }?.let {
                        val ratio = if (maximum == minimum) 0.5f
                        else ((it - minimum) / range).toFloat().coerceIn(0f, 1f)
                        val x = if (points.size == 1) left + plotWidth / 2f
                        else left + plotWidth * index / (points.size - 1).toFloat()
                        index to Offset(x, bottom - plotHeight * ratio)
                    }
                }
                plotted.zipWithNext().forEach { (start, end) ->
                    if (end.first == start.first + 1) {
                        drawLine(color, start.second, end.second, strokeWidth = 2.dp.toPx())
                    }
                }
                plotted.forEach { (_, point) ->
                    if (circular) {
                        drawCircle(color, radius = 4.dp.toPx(), center = point)
                    } else {
                        val side = 8.dp.toPx()
                        drawRect(color, topLeft = Offset(point.x - side / 2f, point.y - side / 2f), size = Size(side, side))
                    }
                }
            }

            drawSeries(points.map { it.estimatedOneRepMaxKg }, oneRepColor, circular = true)
            drawSeries(points.map { it.totalVolumeKg.takeIf { volume -> volume.isFinite() && volume > 0.0 } }, volumeColor, circular = false)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            // Keep all points in the plot and give the endpoint dates room on a phone.
            val axisPoints = if (points.size > 1) listOf(points.first(), points.last()) else points
            axisPoints.forEach { point ->
                Text(
                    point.date.takeLast(5),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun WorkoutExerciseTrendLegend(color: Color, label: String, circular: Boolean) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.small),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(9.dp)
                .clip(if (circular) androidx.compose.foundation.shape.CircleShape else FitnessShape.input)
                .background(color)
        )
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

private fun metricRange(values: List<Double>, unit: MassUnit): String =
    if (values.isEmpty()) {
        "계산 불가"
    } else {
        "${WorkoutDisplayNumbers.withUnit(values.minOrNull() ?: 0.0, unit)}–${WorkoutDisplayNumbers.withUnit(values.maxOrNull() ?: 0.0, unit)}"
    }

@Composable
@OptIn(ExperimentalLayoutApi::class)
fun WorkoutExerciseNavigation(
    exerciseIds: List<String>,
    activeId: String,
    onExercise: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val neighbors = WorkoutExerciseHistoryRules.neighbors(exerciseIds, activeId)
    if (neighbors.previous == null && neighbors.next == null) return
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.small),
        verticalArrangement = Arrangement.spacedBy(FitnessSpacing.small)
    ) {
        FitnessOutlinedButton(
            onClick = { neighbors.previous?.let(onExercise) },
            enabled = enabled && neighbors.previous != null
        ) { Text("이전 종목") }
        FitnessOutlinedButton(
            onClick = { neighbors.next?.let(onExercise) },
            enabled = enabled && neighbors.next != null
        ) { Text("다음 종목") }
    }
}

@Composable
fun WorkoutActiveSessionVolume(session: WorkoutSessionSnapshot, unit: MassUnit) {
    FitnessFactCard("총 볼륨", WorkoutDisplayNumbers.withUnit(session.totalVolumeKg, unit),
        "저장 기준 kg · 표시 ${unit.symbol()}")
    WorkoutSessionVolumeHistory(session, unit)
}

@Composable
fun WorkoutSessionVolumeHistory(session: WorkoutSessionSnapshot, unit: MassUnit) {
    if (session.recentVolumes.isEmpty()) return
    FitnessSection("이전 운동 볼륨") {
        FitnessTrendChart(
            model = fitnessTrendPresentation(
                session.recentVolumes.map {
                    FitnessTrendPoint(
                        value = MassUnit.fromKg(it.volumeKg, unit),
                        detailLabel = listOf(it.label, it.date).filter(String::isNotBlank).distinct().joinToString(" · ")
                    )
                },
                minimumPoints = 1
            ),
            unit = unit.symbol(),
            emptyLabel = "이전 운동 볼륨이 없습니다.",
            selectNearestOnTap = true
        )
    }
}

@Composable
fun WorkoutActiveExerciseHistory(
    recentVolumes: List<WorkoutVolumePoint>, bests: List<WorkoutExerciseBests>, unit: MassUnit
) {
    if (recentVolumes.isNotEmpty()) {
        FitnessSection("최근 종목 볼륨") {
            FitnessTrendChart(
                model = fitnessTrendPresentation(
                    recentVolumes.map {
                        FitnessTrendPoint(
                            label = it.label.ifBlank { it.date },
                            value = MassUnit.fromKg(it.volumeKg, unit)
                        )
                    },
                    minimumPoints = 2
                ),
                unit = unit.symbol(),
                emptyLabel = "최근 종목 기록이 없습니다.",
                insufficientLabel = "최근 종목 기록이 부족합니다."
            )
        }
    }
    if (bests.isNotEmpty()) {
        FitnessSection("개인 최고 기록") {
            bests.forEach { best ->
                WorkoutBestRow(
                    title = "${best.loadState?.id() ?: "상태 미상"} · ${best.maxWeightDate.ifBlank { "날짜 미상" }}",
                    detail = "최고 ${WorkoutDisplayNumbers.withUnit(best.maxWeightKg, unit)} · ${best.repsAtMaxWeight}회 · " +
                        "E1RM ${WorkoutDisplayNumbers.withUnit(best.bestE1rmKg, unit)} · " +
                        "최고 볼륨 ${WorkoutDisplayNumbers.withUnit(best.bestSessionVolumeKg, unit)}"
                )
            }
        }
    }
}

@Composable
private fun WorkoutBestRow(title: String, detail: String) {
    FitnessCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(FitnessSpacing.card), verticalArrangement = Arrangement.spacedBy(FitnessSpacing.micro)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
