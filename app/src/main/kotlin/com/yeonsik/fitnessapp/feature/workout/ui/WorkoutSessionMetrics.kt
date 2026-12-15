package com.yeonsik.fitnessapp.feature.workout.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutSessionSnapshot
import com.yeonsik.fitnessapp.core.ui.FitnessCard
import com.yeonsik.fitnessapp.core.ui.FitnessFactRow
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing
import com.yeonsik.fitnessapp.data.MassFormatter

@Composable
internal fun WorkoutSessionMetrics(session: WorkoutSessionSnapshot, modifier: Modifier = Modifier) {
    Column(modifier.testTag("workout-session-metrics"), verticalArrangement = Arrangement.spacedBy(FitnessSpacing.gap)) {
        FitnessFactRow(
            first = {
                WorkoutSessionMetric(
                    "운동 시각", formatWorkoutStartDateTime(session.recordedStartAt),
                    valueStyle = MaterialTheme.typography.titleSmall,
                    supportingText = formatCompletedWorkoutDuration(session.durationSeconds)
                )
            },
            second = { WorkoutSessionMetric("운동 종목", "${session.exercises.size}개") }
        )
        FitnessFactRow(
            first = { WorkoutSessionMetric("진행 세트", "${session.completedSetCount}세트") },
            second = { WorkoutSessionMetric("총 볼륨", "${MassFormatter.format(session.totalVolumeKg, MassUnit.KG)} kg") }
        )
    }
}

@Composable
private fun WorkoutSessionMetric(
    label: String,
    value: String,
    valueStyle: TextStyle = MaterialTheme.typography.titleMedium,
    supportingText: String? = null
) {
    FitnessCard(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Column(Modifier.padding(horizontal = FitnessSpacing.small, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                label, Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(value, Modifier.fillMaxWidth(), style = valueStyle.copy(fontFeatureSettings = "tnum"))
            if (supportingText != null) {
                Text(
                    supportingText,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
