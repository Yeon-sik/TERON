package com.yeonsik.fitness.shared.feature.workout.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.window.ComposeUIViewController
import com.yeonsik.fitness.shared.feature.settings.IosFitnessTheme
import com.yeonsik.fitness.shared.feature.workout.model.*
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing
import com.yeonsik.fitnessapp.feature.workout.ui.*
import platform.UIKit.UIViewController

interface IosWorkoutStructureStorage {
    fun setType(id: String, type: WorkoutSetType, reply: IosSetWriteReply)
    fun addDrop(id: String, reply: IosSetWriteReply)
    fun link(partnerId: String?, type: WorkoutExerciseGroupType, reply: IosSetWriteReply)
    fun configureRest(seconds: Int, reply: IosSetWriteReply)
    fun saveNote(setup: Boolean, text: String, reply: IosSetWriteReply)
}

class IosWorkoutStructureHost(private val workoutId: String, private val exerciseId: String?) {
    private var members by mutableStateOf(emptyList<WorkoutStructureMember>())
    private var setup by mutableStateOf("")
    private var condition by mutableStateOf("")
    private var seconds by mutableStateOf(WorkoutStructureEdits.DEFAULT_REST_SECONDS)

    fun update(members: List<WorkoutStructureMember>, setup: String, condition: String, restSeconds: Int?) {
        this.members = members
        this.setup = setup
        this.condition = condition
        this.seconds = WorkoutStructureEdits.restDuration(restSeconds)
    }

    fun controller(storage: IosWorkoutStructureStorage): UIViewController = ComposeUIViewController {
        IosFitnessTheme {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(FitnessSpacing.card),
                    verticalArrangement = Arrangement.spacedBy(FitnessSpacing.gap)) {
                    Controls(storage)
                }
            }
        }
    }

    @Composable
    internal fun ExerciseNavigation(enabled: Boolean, onExercise: (String) -> Unit) {
        val id = exerciseId ?: return
        WorkoutExerciseNavigation(members.map { it.id }, id, onExercise, enabled = enabled)
    }

    @Composable
    internal fun Controls(storage: IosWorkoutStructureStorage, recordType: StrengthRecordType? = null) {
        val inEditor = recordType != null
        var failure by remember { mutableStateOf<String?>(null) }
        var writing by remember { mutableStateOf(false) }
        var grouping by rememberSaveable { mutableStateOf(false) }
        val active = members.find { it.id == exerciseId }
        val references = remember(members) { members.mapIndexed { index, member ->
            WorkoutExercise(member.id, member.id, index, member.name, recordType = "", supersetGroupId = member.groupId,
                groupType = WorkoutExerciseGroupType.fromId(member.groupTypeId))
        } }
        val reference = references.find { it.id == exerciseId }
        fun reply(done: (Boolean) -> Unit = {}): IosSetWriteReply = object : IosSetWriteReply {
            override fun finish(error: String?) { writing = false; failure = error; done(error == null) }
        }
        fun write(done: (Boolean) -> Unit = {}, action: (IosSetWriteReply) -> Unit) {
            if (writing) { done(false); return }
            writing = true
            failure = null
            action(reply(done))
        }
        if (active != null && reference != null) {
            TextButton(onClick = { grouping = true }, enabled = !writing, modifier = Modifier.testTag("workout-exercise-group")) {
                Text(workoutExerciseGroupLabel(references, reference).takeIf { it.isNotEmpty() }
                    ?.let { "$it · ${reference.groupType.label} · 연결 관리" } ?: "S / C · 운동 연결")
            }
            if (!inEditor) {
                active.rows.forEachIndexed { index, row -> key(row.id) {
                    StructureSetChoice(row, index + 1, active.groupId != null, !writing,
                        select = { type -> write { storage.setType(row.id, type, it) } },
                        addDrop = { write { storage.addDrop(row.id, it) } })
                } }
            }
            val help: (@Composable () -> Unit)? = if (recordType == null) null else {
                { SetInputHelp(recordType) }
            }
            WorkoutNoteField("$workoutId:$exerciseId:setup", "기구 설정/메모", setup, "",
                "예: 시트 4 / 등받이 2 / 벤치 30도", false,
                onSave = { text, done -> write(done) { storage.saveNote(true, text, it) } },
                tag = "workout-setup-note", headerTrailing = help)
            WorkoutExerciseRestField("$workoutId:$exerciseId", seconds, { failure = it }, input = { text, edit, enabled, apply ->
                val latest by rememberUpdatedState(apply)
                val keyboard = remember { SetKeyboard(listOf("운동 휴식 시간")) { latest() } }
                CompositionLocalProvider(LocalSetKeyboard provides keyboard) { RestSecondsInput(text, edit, enabled, apply) }
            }) { value, done ->
                write(done) { storage.configureRest(value, it) }
            }
        }
        if (!inEditor) {
            WorkoutNoteField("$workoutId:condition", "오늘 컨디션", condition, "이 운동 세션에만 남는 메모입니다.",
                "예: 수면 6시간, 어깨가 뻐근함", false,
                onSave = { text, done -> write(done) { storage.saveNote(false, text, it) } }, tag = "workout-condition-note")
        }
        failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (grouping && reference != null) WorkoutExerciseGroupDialog(workoutId, reference, references,
            onLink = { partner, type, done -> write(done) { storage.link(partner, type, it) } }, onDismiss = { grouping = false })
    }
}

@Composable
private fun SetInputHelp(type: StrengthRecordType) {
    var visible by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { visible = true }, contentPadding = PaddingValues(horizontal = FitnessSpacing.micro)) {
        Text("세트 기록 방식 ?", style = MaterialTheme.typography.labelMedium)
    }
    if (visible) AlertDialog(
        onDismissRequest = { visible = false },
        title = { Text("세트 기록 안내") },
        text = {
            val measure = if (type.timed) "운동 시간은 초 단위로 입력하세요."
                else "완료한 반복 횟수를 입력하세요. RIR에는 세트를 마친 뒤 더 할 수 있는 횟수를 선택적으로 기록합니다."
            Text("${type.label}\n\n$measure\n\n세트 번호를 눌러 입력을 저장하거나 변경을 취소할 수 있습니다. 완료한 세트는 완료 칸을 체크하세요.")
        },
        confirmButton = { TextButton(onClick = { visible = false }) { Text("확인") } }
    )
}

@Composable
private fun StructureSetChoice(row: WorkoutStructureRow, number: Int, linked: Boolean, enabled: Boolean,
                               select: (WorkoutSetType) -> Unit, addDrop: () -> Unit) {
    if (row.parentId != null) {
        Text("$number · 하위 드롭세트", style = MaterialTheme.typography.bodyMedium)
        return
    }
    var expanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            TextButton({ expanded = true }, enabled = enabled, modifier = Modifier.testTag("structure-type-$number")) {
                Text("$number · ${row.type.label}")
            }
            DropdownMenu(expanded, { expanded = false }) {
                WorkoutSetTypeChoices(row.type, linked, enabled) { expanded = false; select(it) }
            }
        }
        if (row.type == WorkoutSetType.DROP) TextButton(addDrop, enabled = enabled,
            modifier = Modifier.testTag("structure-add-drop-$number")) { Text("하위 세트 추가") }
    }
}
