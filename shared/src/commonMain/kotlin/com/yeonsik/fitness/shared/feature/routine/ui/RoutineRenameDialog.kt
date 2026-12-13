package com.yeonsik.fitness.shared.feature.routine.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.yeonsik.fitness.shared.feature.routine.model.normalizedRoutineName
import com.yeonsik.fitnessapp.core.ui.FitnessTextField

@Composable
fun RoutineRenameDialog(
    routineId: String,
    name: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    saving: Boolean = false,
    error: String? = null,
    nameInput: @Composable (String, (String) -> Unit, String) -> Unit = { value, change, label ->
        FitnessTextField(value, change, Modifier.testTag("routine-rename-input"), label = { Text(label) })
    }
) {
    var draft by rememberSaveable(routineId, name) { mutableStateOf(name) }
    val updated = normalizedRoutineName(draft)
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("루틴 이름 변경") },
        text = {
            Column {
                nameInput(draft, { if (!saving) draft = it }, "루틴 이름")
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(onClick = { updated?.let(onSave) }, enabled = !saving && updated != null,
                modifier = Modifier.testTag("routine-rename-save")) { Text("이름 저장") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving,
                modifier = Modifier.testTag("routine-rename-cancel")) { Text("취소") }
        }
    )
}
