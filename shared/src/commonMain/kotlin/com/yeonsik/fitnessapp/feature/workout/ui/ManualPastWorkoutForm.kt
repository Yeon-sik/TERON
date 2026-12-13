package com.yeonsik.fitnessapp.feature.workout.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import com.yeonsik.fitness.shared.feature.routine.model.RoutineSummary
import com.yeonsik.fitness.shared.feature.workout.model.ManualPastPeriod
import com.yeonsik.fitness.shared.feature.workout.model.ManualPastWorkoutRules
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing
import kotlin.time.Clock

@Composable
fun ManualPastWorkoutForm(owner: String, routines: List<RoutineSummary>, initialRoutineId: String?,
                         onDismiss: () -> Unit, onError: (String) -> Unit, onStart: (ManualPastPeriod, RoutineSummary?) -> Unit,
                         saving: Boolean = false, error: String? = null,
                         input: @Composable (String, (String) -> Unit, String, Boolean) -> Unit = { value, edit, label, number ->
                             OutlinedTextField(value, edit, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                                 keyboardOptions = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text))
                         }) {
    var date by rememberSaveable(owner) { mutableStateOf(ManualPastWorkoutRules.defaultDay(Clock.System.now())) }
    var time by rememberSaveable(owner) { mutableStateOf("18:00") }
    var duration by rememberSaveable(owner) { mutableStateOf("60") }
    var routineId by rememberSaveable(owner) { mutableStateOf(initialRoutineId?.takeIf { id -> routines.any { it.id == id } }) }
    var expanded by remember { mutableStateOf(false) }
    val routine = routines.find { it.id == routineId }
    fun label(row: RoutineSummary?) = row?.let { "${it.name} · ${it.exerciseCount}종목" } ?: "루틴 없이 운동"
    AlertDialog(onDismissRequest = { if (!saving) onDismiss() }, title = { Text("지난 운동 수동 등록") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(FitnessSpacing.small)) {
            input(date, { if (!saving) date = it }, "운동 날짜 (YYYY-MM-DD)", false)
            input(time, { if (!saving) time = it }, "시작 시각 (HH:mm)", false)
            input(duration, { if (!saving) duration = it }, "운동 시간 (분)", true)
            Box {
                OutlinedButton({ expanded = true }, enabled = !saving) { Text(label(routine)) }
                DropdownMenu(expanded, { expanded = false }) {
                    DropdownMenuItem(text = { Text(label(null)) }, onClick = { routineId = null; expanded = false })
                    routines.forEach { row -> DropdownMenuItem(text = { Text(label(row)) }, onClick = { routineId = row.id; expanded = false }) }
                }
            }
            if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = {
        TextButton(onClick = {
            val period = try { ManualPastWorkoutRules.read(date, time, duration, Clock.System.now()) }
            catch (e: IllegalArgumentException) { onError(e.message ?: "지난 운동을 등록하지 못했습니다."); return@TextButton }
            onStart(period, routine)
        }, enabled = !saving) { Text("세트 입력으로 이동") }
    }, dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text("취소") } })
}
