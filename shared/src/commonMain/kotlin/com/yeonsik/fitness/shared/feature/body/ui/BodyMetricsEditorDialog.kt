package com.yeonsik.fitness.shared.feature.body.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yeonsik.fitness.shared.core.account.AccountScope
import com.yeonsik.fitness.shared.core.ui.FitnessComposeTokens
import com.yeonsik.fitness.shared.feature.body.application.BodyMetricsApplicationService
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitness.shared.feature.workout.ui.WorkoutDisplayNumbers
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

@Composable
fun BodyMetricsEditorDialog(
    controller: BodyMetricsEditorController,
    account: AccountScope,
    unit: MassUnit,
    onRecordsChanged: () -> Unit,
    notify: (String) -> Unit,
    onCancel: () -> Unit = {}
) {
    val state by controller.state.collectAsState()
    LaunchedEffect(state, account) {
        val result = state as? BodyMetricsEditorState.Finished ?: return@LaunchedEffect
        if (result.account == account) {
            notify(result.notice)
            if (result.recordsChanged) onRecordsChanged()
        }
        controller.acknowledge(result)
    }

    val ready = state as? BodyMetricsEditorState.Ready ?: return
    if (ready.account != account) return
    BodyMetricsEditorContent(
        editor = ready.editor,
        requestId = ready.requestId,
        unit = unit,
        writing = ready.writing,
        writeError = ready.writeError,
        onSave = { date, weightKg -> controller.save(ready, date, weightKg) },
        onDelete = { controller.delete(ready) },
        onDismiss = { if (controller.dismiss(ready)) onCancel() },
        notify = notify
    )
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun BodyMetricsEditorContent(
    editor: BodyMetricsApplicationService.Editor,
    requestId: Long,
    unit: MassUnit,
    writing: Boolean,
    writeError: String?,
    onSave: (String, Double) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    notify: (String) -> Unit
) {
    var date by rememberSaveable(requestId) { mutableStateOf(editor.date) }
    var showDatePicker by rememberSaveable(requestId) { mutableStateOf(false) }
    val unitId = rememberSaveable(requestId) { unit.id }
    val editUnit = MassUnit.orDefault(MassUnit.parse(unitId))
    val originalText = remember(requestId, editor, editUnit) {
        if (editor.exists()) WorkoutDisplayNumbers.decimal(editUnit.fromKg(editor.weightKg), grouped = false, digits = 2) else ""
    }
    var weight by rememberSaveable(requestId) { mutableStateOf(originalText) }
    var weightSaveAttempted by rememberSaveable(requestId) { mutableStateOf(false) }
    val weightKg = bodyWeightKilograms(weight, editUnit, originalText, editor.weightKg.takeIf { editor.exists() })
    val weightErrorMessage = bodyMetricsWeightErrorMessage(weight, weightSaveAttempted)

    BodyEditorSurface(
        onDismissRequest = onDismiss,
        showDatePicker = showDatePicker,
        writing = writing,
        title = { Text(if (editor.exists()) "체중 수정" else "체중 기록") },
        text = {
            if (!showDatePicker) BodyDialogBackGesture(onDismiss)
            Column(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(FitnessComposeTokens.FORM_ITEM_GAP_DP.dp)
            ) {
                OutlinedButton(
                    enabled = !writing,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                    onClick = { showDatePicker = true },
                    modifier = Modifier.fillMaxWidth().testTag("weight-date")
                ) { Text("날짜 선택  ·  $date") }
                BodyWeightInput(
                    enabled = !writing,
                    value = weight,
                    onValueChange = { weight = it },
                    label = "체중 ${editUnit.symbol()}",
                    error = weightErrorMessage,
                    modifier = Modifier.fillMaxWidth()
                )
                if (writeError != null) {
                    Text(writeError, color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("weight-write-error")
                            .semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !writing,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onPrimaryContainer),
                modifier = Modifier.testTag("weight-save"),
                onClick = {
                    val selectedDate = runCatching { LocalDate.parse(date) }.getOrNull()
                    when {
                        selectedDate == null -> notify("달력에서 날짜를 선택하세요.")
                        weightKg == null -> weightSaveAttempted = true
                        else -> onSave(selectedDate.toString(), weightKg)
                    }
                }
            ) { Text("저장") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !writing,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                modifier = Modifier.testTag("weight-cancel")) { Text("취소") }
        },
        deleteButton = if (!editor.exists()) null else ({
            OutlinedButton(onClick = onDelete, enabled = !writing,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.testTag("weight-delete")) { Text("이 기록 삭제") }
        })
    )

    if (showDatePicker) {
        val closeDatePicker = { showDatePicker = false }
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = dateToUtcMillis(date)
        )
        DatePickerDialog(
            onDismissRequest = closeDatePicker,
            confirmButton = {
                TextButton(
                    enabled = datePickerState.selectedDateMillis != null,
                    modifier = Modifier.testTag("weight-date-confirm"),
                    onClick = {
                        datePickerState.selectedDateMillis?.let { selectedMillis ->
                            date = dateFromUtcMillis(selectedMillis)
                        }
                        closeDatePicker()
                    }
                ) { Text("선택") }
            },
            dismissButton = {
                TextButton(
                    onClick = closeDatePicker,
                    modifier = Modifier.testTag("weight-date-cancel")
                ) { Text("취소") }
            }
        ) {
            BodyDialogBackGesture(closeDatePicker)
            DatePicker(state = datePickerState, showModeToggle = false)
        }
    }
}

@Composable
internal expect fun BodyDialogBackGesture(onBack: () -> Unit)

@Composable
internal expect fun BodyEditorSurface(
    onDismissRequest: () -> Unit,
    showDatePicker: Boolean,
    writing: Boolean,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
    deleteButton: (@Composable () -> Unit)?
)

@Composable
internal expect fun BodyWeightInput(
    value: String, onValueChange: (String) -> Unit, label: String, error: String?, enabled: Boolean, modifier: Modifier
)

internal fun bodyWeightKilograms(input: String, unit: MassUnit, originalText: String, originalKg: Double?): Double? {
    val text = input.trim()
    if (originalKg != null && text == originalText) return originalKg
    return text.toDoubleOrNull()?.let(unit::toKg)?.takeIf { it.isFinite() && it > 0.0 }
}

internal fun bodyMetricsWeightErrorMessage(value: String, saveAttempted: Boolean): String? {
    val input = value.trim()
    val parsed = input.toDoubleOrNull()
    return when {
        parsed != null && parsed.isFinite() && parsed <= 0 -> "체중은 0보다 큰 숫자여야 합니다."
        parsed != null && parsed.isFinite() -> null
        input.isEmpty() && !saveAttempted -> null
        input.isEmpty() -> "체중을 입력하세요."
        ',' in input -> "소수점은 쉼표(,) 대신 마침표(.)를 사용해 주세요. 예: 90.9"
        else -> "체중을 숫자로 입력해 주세요."
    }
}

internal fun dateToUtcMillis(date: String): Long? = runCatching {
    LocalDate.parse(date).toEpochDays() * 86_400_000L
}.getOrNull()

internal fun dateFromUtcMillis(millis: Long): String =
    Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.UTC).date.toString()
