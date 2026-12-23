package com.yeonsik.fitness.shared.feature.cardio.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import com.yeonsik.fitness.shared.feature.cardio.model.CardioSessionSnapshot
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing

@Composable
fun CardioMeasurementDialog(
    session: CardioSessionSnapshot, elapsedSeconds: Int, finishing: Boolean,
    distance: String, distanceError: String?, bpm: String, bpmError: String?,
    onDistanceChange: (String) -> Unit, onBpmChange: (String) -> Unit,
    onSave: () -> Unit, onDismiss: () -> Unit, saving: Boolean = false
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(CardioDisplay.measurementTitle(session, finishing)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(FitnessSpacing.small)
            ) {
                Text(CardioDisplay.measurementDescription(session, elapsedSeconds))
                if (finishing && session.canInputManualDistance) {
                    OutlinedTextField(
                        value = distance,
                        onValueChange = onDistanceChange,
                        label = { Text("기구 거리 km (선택)") },
                        isError = distanceError != null,
                        supportingText = distanceError?.let { message -> { Text(message) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    Text("기구에 표시된 거리를 입력하세요. 비워두면 미측정으로 저장합니다.")
                }
                OutlinedTextField(
                    value = bpm,
                    onValueChange = onBpmChange,
                    label = { Text("평균 심박수 bpm (선택)") },
                    supportingText = bpmError?.let { message ->
                        { Text(message) }
                    },
                    isError = bpmError != null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("시계·밴드 등에서 확인한 평균값을 직접 입력하세요. 측정값이 없으면 비워둘 수 있습니다.")
            }
        },
        confirmButton = {
            TextButton(onClick = onSave, enabled = !saving) {
                Text(if (finishing) "운동 완료" else "저장")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text("취소") }
        }
    )
}

@Composable
fun CardioCancellationDialog(summary: String, onConfirm: () -> Unit, onDismiss: () -> Unit, saving: Boolean = false) {
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("유산소 기록 취소") },
        text = { Text(summary) },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !saving) { Text("기록 취소") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text("돌아가기") }
        }
    )
}
