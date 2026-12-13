package com.yeonsik.fitnessapp.feature.workout.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.yeonsik.fitnessapp.core.ui.*
import com.yeonsik.fitness.shared.feature.workout.model.*
import com.yeonsik.fitness.shared.feature.workout.ui.WorkoutSetValueField

fun workoutSetMarker(sets: List<WorkoutSet>, set: WorkoutSet): String {
    if (set.setType == WorkoutSetType.WARMUP) return "W"
    val groups = workoutSetGroups(sets).filter { it.root.setType != WorkoutSetType.WARMUP }
    val group = groups.firstOrNull { group -> group.sets.any { it.id == set.id } }
    val ordinal = groups.indexOfFirst { it.root.id == group?.root?.id } + 1
    return if (group?.isDropGroup == true) "${ordinal.coerceAtLeast(1)}D" else ordinal.coerceAtLeast(1).toString()
}

@Composable
fun WorkoutExerciseGroupDialog(recordId: String, active: WorkoutExercise, exercises: List<WorkoutExercise>,
                               onLink: (String?, WorkoutExerciseGroupType, (Boolean) -> Unit) -> Unit, onDismiss: () -> Unit) {
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var selectedTypeId by rememberSaveable(recordId, active.id, active.groupType) {
        mutableStateOf(active.groupType.id)
    }
    val selectedType = WorkoutExerciseGroupType.fromId(selectedTypeId)
    val currentMembers = exercises.filter { it.supersetGroupId != null &&
        it.supersetGroupId == active.supersetGroupId }.sortedBy { it.orderIndex }
    val connect: (String?) -> Unit = { partner ->
        saving = true
        error = null
        onLink(partner, selectedType) { ok ->
            saving = false
            if (ok) onDismiss()
            else error = "운동 연결을 저장하지 못했습니다. 다시 시도하세요."
        }
    }
    AlertDialog(onDismissRequest = { if (!saving) onDismiss() }, title = { Text("운동 연결 설정") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WorkoutExerciseGroupType.entries.forEach { type ->
                    Row(Modifier.fillMaxWidth().heightIn(min = FitnessSpacing.touch)
                        .selectable(selected = selectedType == type, enabled = !saving, role = Role.RadioButton,
                            onClick = { selectedTypeId = type.id })
                        .testTag("exercise-group-type-${type.id}"), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = selectedType == type, onClick = null)
                        Column(Modifier.weight(1f)) {
                            Text("${type.marker} · ${type.label}")
                            Text(if (type == WorkoutExerciseGroupType.COMPOUND) "같은 부위의 운동을 이어 수행" else "두 운동을 이어 수행",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Text("${active.name}와 이어 수행할 종목을 고르세요. 묶음의 마지막 종목을 마치면 휴식합니다.")
                if (currentMembers.isNotEmpty()) Text("현재 연결: ${currentMembers.joinToString(" → ") { it.name }}",
                    style = MaterialTheme.typography.bodySmall)
                if (currentMembers.size >= 2 && selectedType != active.groupType) {
                    TextButton({ connect(currentMembers.first { it.id != active.id }.id) }, enabled = !saving,
                        modifier = Modifier.testTag("exercise-group-change-type")) { Text("현재 묶음을 ${selectedType.label}로 변경") }
                }
                val partners = exercises.filter { it.id != active.id }
                if (partners.isEmpty()) Text("현재 운동에 종목을 하나 더 추가하면 연결할 수 있습니다.")
                partners.forEach { exercise ->
                    TextButton({ connect(exercise.id) }, enabled = !saving,
                        modifier = Modifier.fillMaxWidth().testTag("exercise-group-partner-${exercise.id}")
                            .semantics { contentDescription = "${exercise.name} 연결" }) {
                        Text(listOf(workoutExerciseGroupLabel(exercises, exercise), exercise.name).filter { it.isNotBlank() }.joinToString(" · "))
                    }
                }
                if (active.supersetGroupId != null) TextButton({ connect(null) }, enabled = !saving,
                    modifier = Modifier.testTag("exercise-group-unlink")) { Text("일반 운동으로 전환 (연결 해제)") }
                Text("연결을 바꾸거나 해제해도 각 세트의 유형·중량·횟수·완료 기록은 유지됩니다.", style = MaterialTheme.typography.bodySmall)
                if (currentMembers.size > 2) Text("연결을 해제하면 이 종목만 빠지고 나머지 종목의 연결은 유지됩니다.",
                    style = MaterialTheme.typography.bodySmall)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }, confirmButton = { TextButton(onDismiss, enabled = !saving) { Text("닫기") } })
}

@Composable
fun WorkoutSetTypeChoices(current: WorkoutSetType, linked: Boolean, enabled: Boolean, select: (WorkoutSetType) -> Unit) {
    WorkoutSetType.entries.forEach { type ->
        DropdownMenuItem(text = {
            Column {
                Text(if (type == WorkoutSetType.NORMAL) type.label else "${type.marker} · ${type.label}")
                if (type == WorkoutSetType.NORMAL && current == WorkoutSetType.DROP)
                    Text("하위 세트도 각각 일반 세트로 유지", style = MaterialTheme.typography.bodySmall)
                if (type == WorkoutSetType.NORMAL && linked)
                    Text("운동 연결은 연결 설정에서 해제", style = MaterialTheme.typography.bodySmall)
            }
        }, enabled = enabled, onClick = { select(type) },
            modifier = Modifier.testTag("workout-set-type-${type.id}").semantics { contentDescription = "세트 유형 변경 · ${type.label}" },
            leadingIcon = { RadioButton(selected = current == type, onClick = null) })
    }
}

@Composable
fun WorkoutExerciseRestField(identity: String, seconds: Int, onError: (String) -> Unit,
                             input: @Composable (String, (String) -> Unit, Boolean, () -> Unit) -> Unit =
                                 { draft, edit, enabled, apply -> RestSecondsInput(draft, edit, enabled, apply) },
                             save: (Int, (Boolean) -> Unit) -> Unit) {
    var draft by rememberSaveable(identity, seconds) { mutableStateOf(seconds.toString()) }
    var saving by remember(identity) { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val apply: () -> Unit = {
        val value = draft.toIntOrNull()?.takeIf { it >= 0 }
        if (value == null) onError("휴식 시간을 0 이상의 초로 입력하세요.")
        else if (!saving) {
            saving = true
            save(value) { ok ->
                saving = false
                if (ok) focus.clearFocus() else onError("운동 휴식 시간을 저장하지 못했습니다.")
            }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.small, Alignment.End)) {
        Text("휴식", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.width(64.dp)) {
            input(draft, { draft = it }, !saving, apply)
        }
        TextButton(onClick = apply, enabled = !saving,
            contentPadding = PaddingValues(horizontal = 4.dp)) { Text("적용") }
    }
}

@Composable
fun RestSecondsInput(draft: String, edit: (String) -> Unit, enabled: Boolean, apply: () -> Unit) {
    WorkoutSetValueField(draft, edit, "운동 휴식 시간", suffix = "초",
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { apply() }), enabled = enabled,
        modifier = Modifier.testTag("exercise-rest-seconds"))
}
