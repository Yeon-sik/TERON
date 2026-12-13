package com.yeonsik.fitnessapp.feature.cardio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import com.yeonsik.fitnessapp.cardio.CardioMetrics
import com.yeonsik.fitness.shared.feature.cardio.ui.CardioMeasurementDialog

interface CardioHeartRateEditorActions {
    fun updateDistanceInput(value: String)
    fun updateInput(value: String)
    fun save(value: String)
    fun dismiss()
}

@Composable
fun CardioHeartRateEditorDialog(
    state: CardioHeartRateEditorUiState,
    ownerId: String,
    actions: CardioHeartRateEditorActions
) {
    val ready = state as? CardioHeartRateEditorUiState.Ready
    if (ready == null || ready.ownerId != ownerId) return

    val title = if (ready.finishAfterSave) {
        "${ready.session.activityLabel} 완료"
    } else {
        "평균 심박수 수정"
    }
    CardioMeasurementDialog(
        title = title, description = (ready.session.recordedDistanceMeters?.let {
            "${CardioMetrics.formatDistanceKilometers(it)}km · "
        } ?: "") + CardioMetrics.formatElapsed(ready.session.elapsedSeconds(System.currentTimeMillis())),
        finishing = ready.finishAfterSave, canEnterDistance = ready.session.canInputManualDistance,
        distance = ready.distanceInput, distanceError = ready.distanceErrorMessage, bpm = ready.input,
        bpmError = ready.errorMessage, onDistanceChange = actions::updateDistanceInput,
        onBpmChange = actions::updateInput, onSave = { actions.save(ready.input) }, onDismiss = actions::dismiss
    )
}

interface CardioCancelConfirmationActions {
    fun confirm()
    fun dismiss()
}

@Composable
fun CardioCancelConfirmationDialog(
    state: CardioCancelConfirmationUiState,
    ownerId: String,
    actions: CardioCancelConfirmationActions
) {
    val ready = state as? CardioCancelConfirmationUiState.Ready
    if (ready == null || ready.ownerId != ownerId) return

    AlertDialog(
        onDismissRequest = actions::dismiss,
        title = { Text("유산소 기록 취소") },
        text = { Text(ready.summary) },
        confirmButton = {
            TextButton(onClick = actions::confirm) { Text("기록 취소") }
        },
        dismissButton = {
            TextButton(onClick = actions::dismiss) { Text("돌아가기") }
        }
    )
}
