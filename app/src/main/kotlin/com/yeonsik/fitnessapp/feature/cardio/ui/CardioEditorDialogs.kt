package com.yeonsik.fitnessapp.feature.cardio.ui

import androidx.compose.runtime.Composable
import com.yeonsik.fitness.shared.feature.cardio.ui.CardioCancellationDialog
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

    CardioMeasurementDialog(
        session = ready.session, elapsedSeconds = ready.session.elapsedSeconds(System.currentTimeMillis()),
        finishing = ready.finishAfterSave,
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

    CardioCancellationDialog(ready.summary, actions::confirm, actions::dismiss)
}
