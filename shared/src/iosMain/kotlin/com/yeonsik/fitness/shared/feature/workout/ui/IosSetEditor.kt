@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.yeonsik.fitness.shared.feature.workout.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeUIViewController
import com.yeonsik.fitness.shared.feature.settings.IosDisplaySettings
import com.yeonsik.fitness.shared.feature.settings.IosFitnessTheme
import com.yeonsik.fitnessapp.feature.workout.ui.WorkoutActiveExerciseHistory
import com.yeonsik.fitnessapp.feature.workout.ui.WorkoutSetDraftValues
import com.yeonsik.fitnessapp.feature.workout.ui.WorkoutSetReference
import com.yeonsik.fitnessapp.feature.workout.ui.initialWorkoutSetSuggestion
import com.yeonsik.fitnessapp.feature.workout.ui.precedingCompletedWorkoutSet
import com.yeonsik.fitnessapp.feature.workout.ui.previousWorkoutSet
import com.yeonsik.fitness.shared.feature.exercise.model.LoadState
import com.yeonsik.fitness.shared.feature.workout.model.*
import com.yeonsik.fitnessapp.core.ui.FitnessCard
import com.yeonsik.fitnessapp.core.ui.FitnessOutlinedButton
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing
import platform.UIKit.UIViewController

data class IosSetRow(
    val source: WorkoutSet, val unit: MassUnit, val weight: String, val reps: String, val rir: String,
    val storedKg: Double?, val duration: String, val untouched: Boolean
) {
    val id get() = source.id
    val completed get() = source.isCompleted
}

private data class SetText(val weight: String, val reps: String, val rir: String, val unit: MassUnit,
                           val duration: String, val state: LoadState?)
private fun IosSetRow.text() = SetText(weight, reps, rir, unit, duration, source.loadState)
private fun WorkoutSetDraftValues.text(unit: MassUnit, separator: String) =
    SetText(load.replace(".", separator), reps, rir, unit, duration, loadState)

interface IosSetWriteReply {
    fun finish(error: String?)
}

interface IosSetEditorStorage {
    fun add(reply: IosSetWriteReply)
    fun remove(id: String, reply: IosSetWriteReply)
    fun save(id: String, entry: WorkoutSetInput, unit: MassUnit, reply: IosSetWriteReply)
}

class IosSetEditorHost(private val decimalSeparator: String) {
    var showingOptions by mutableStateOf(false)
    private var name by mutableStateOf("")
    private var imageId by mutableStateOf("")
    private var metadata by mutableStateOf("")
    private var rows by mutableStateOf(emptyList<IosSetRow>())
    private var type by mutableStateOf(StrengthRecordType.WEIGHT_REPS)
    private var allowedStates by mutableStateOf(emptyList<LoadState>())
    private val drafts = mutableStateMapOf<String, SetText>()
    private var selectedId by mutableStateOf<String?>(null)
    private var writing by mutableStateOf(false)
    private var error by mutableStateOf<String?>(null)

    private var frameDurations by mutableStateOf(emptyList<Int>())

    fun updatePresentation(name: String, imageId: String, metadata: String, frameDurations: List<Int>) {
        this.frameDurations = frameDurations
        this.name = name
        this.imageId = imageId
        this.metadata = metadata
    }

    fun update(rows: List<IosSetRow>, recordType: String, allowedLoadStates: List<String>) {
        val nextType = StrengthRecordType.fromId(recordType)
        if (nextType != type) drafts.clear()
        type = nextType
        allowedStates = allowedLoadStates.mapNotNull(LoadState::fromId).ifEmpty { type.manualLoadChoices }
        this.rows = rows
        val ids = rows.mapTo(mutableSetOf()) { it.id }
        drafts.keys.toList().filterNot(ids::contains).forEach(drafts::remove)
        selectedId = selectedId?.takeIf(ids::contains)
    }

    private fun write(onSuccess: () -> Unit = {}, action: (IosSetWriteReply) -> Unit) {
        if (writing) return
        writing = true
        error = null
        action(object : IosSetWriteReply {
            override fun finish(error: String?) {
                writing = false
                this@IosSetEditorHost.error = error
                if (error == null) onSuccess()
            }
        })
    }

    fun controller(storage: IosSetEditorStorage, options: IosWorkoutStructureHost,
                   structure: IosWorkoutStructureStorage, history: ActiveExerciseHistory, previous: WorkoutExerciseHistory?,
                   onExercise: (String) -> Unit): UIViewController = ComposeUIViewController {
        IosFitnessTheme {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                val setsScroll = rememberScrollState()
                val optionsScroll = rememberScrollState()
                Column(Modifier.fillMaxSize().verticalScroll(if (showingOptions) optionsScroll else setsScroll)
                    .padding(horizontal = FitnessSpacing.page, vertical = FitnessSpacing.small),
                    verticalArrangement = Arrangement.spacedBy(FitnessSpacing.small)) {
                    if (!showingOptions) {
                        ExerciseIllustration(name, imageId, frameDurations)
                        Text(metadata, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FitnessCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(FitnessSpacing.small),
                            verticalArrangement = Arrangement.spacedBy(FitnessSpacing.micro)) {
                            // Keep one copy of native note and rest editors across both modes.
                            options.Controls(structure, if (showingOptions) null else type)
                            if (!showingOptions) SetTable(storage, previous)
                        }
                    }
                    if (!showingOptions) {
                        options.ExerciseNavigation(!writing, onExercise)
                        WorkoutActiveExerciseHistory(history.recentVolumes, history.bests, IosDisplaySettings.unit)
                    }
                }
            }
        }
    }

    @Composable
    private fun SetTable(storage: IosSetEditorStorage, previous: WorkoutExerciseHistory?) {
        val columns = workoutSetInputColumns(type.id, hasLoadState = false)
        val selected = selectedId ?: rows.firstOrNull { !it.completed }?.id ?: rows.lastOrNull()?.id
        val saved = remember(rows) { rows.map { it.source } }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val minimum = columns.minimumWidth * scale
            val width = if (scale > 1.3f) maxOf(maxWidth, minimum) else maxWidth
            val fitted = columns.copy(widthScale = (width / minimum).coerceAtMost(1f))
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                Column(Modifier.width(width), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WorkoutSetTableHeader(fitted)
                    rows.forEachIndexed { index, row ->
                        key(row.id) {
                            val current = selected == row.id
                            SetRowEditor(row, drafts[row.id], index + 1, fitted, type, allowedStates, writing, decimalSeparator,
                                OrdinarySetRules.canRemove(rows.size, index + 1L, index == 0),
                                previous = previousWorkoutSet(previous, row.source), previousDate = previous?.date.orEmpty(),
                                current = current,
                                preceding = if (current) precedingCompletedWorkoutSet(saved, row.source.setIndex) else null,
                                onSelect = { selectedId = row.id },
                                onEdit = { selectedId = row.id; drafts[row.id] = it },
                                onCancel = { drafts.remove(row.id) },
                                onInvalid = { error = "중량은 0 이상의 숫자, 횟수·시간·RIR은 0 이상의 정수로 입력하세요." },
                                onRemove = { write { storage.remove(row.id, it) } },
                                onSave = { entry, unit ->
                                    write({
                                        drafts.remove(row.id)
                                        if (entry.completed && !row.completed && current) {
                                            selectedId = rows.firstOrNull { !it.completed && it.source.setIndex > row.source.setIndex }?.id
                                                ?: rows.firstOrNull { !it.completed && it.id != row.id }?.id ?: row.id
                                        }
                                    }) { storage.save(row.id, entry, unit, it) }
                                })
                        }
                    }
                }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        FitnessOutlinedButton(onClick = { write({ selectedId = null }) { storage.add(it) } },
            enabled = !writing, modifier = Modifier.fillMaxWidth().testTag("add-set")) { Text("세트 추가") }
    }
}

@Composable
private fun ExerciseIllustration(name: String, imageId: String, durations: List<Int>) {
    val path = remember(imageId) { exerciseImagePath(imageId) } ?: return
    var enlarged by remember(path) { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        ExerciseImage(path, name, Modifier.fillMaxWidth().height(110.dp), MaterialTheme.colorScheme.background,
            if (enlarged) emptyList() else durations)
        TextButton(onClick = { enlarged = true }, modifier = Modifier.align(Alignment.BottomEnd)) {
            Text("확대")
        }
    }
    if (enlarged) AlertDialog(
        onDismissRequest = { enlarged = false },
        title = { Text(name) },
        text = { ExerciseImage(path, name, Modifier.fillMaxWidth().aspectRatio(1f), durations = durations) },
        confirmButton = { TextButton(onClick = { enlarged = false }) { Text("닫기") } }
    )
}

@Composable
private fun SetRowEditor(
    row: IosSetRow, draft: SetText?, number: Int, columns: WorkoutSetInputColumns, type: StrengthRecordType,
    allowed: List<LoadState>, writing: Boolean, separator: String, canRemove: Boolean,
    previous: WorkoutSet?, previousDate: String, current: Boolean, preceding: WorkoutSet?, onSelect: () -> Unit,
    onEdit: (SetText) -> Unit, onCancel: () -> Unit, onInvalid: () -> Unit, onRemove: () -> Unit,
    onSave: (WorkoutSetInput, MassUnit) -> Unit
) {
    // Suggestions stay in the editor. Only an explicit save or completion writes to the owner.
    val suggestion = remember(row, previous, type, allowed) {
        if (row.untouched) initialWorkoutSetSuggestion(row.source, previous, type.id, row.unit, allowed) else null
    }
    val text = draft ?: suggestion?.text(row.unit, separator) ?: row.text()
    val (weight, reps, rir, unit) = text
    val dirty = draft != null
    var menu by remember { mutableStateOf(false) }
    val description = "${number}세트"
    val setType = row.source.setType
    var loadMenu by remember { mutableStateOf(false) }
    val save: (Boolean) -> Unit = { completed ->
        if (!writing) {
            val sameLoad = unit == row.unit && text.state == row.source.loadState
            val entry = StrengthSetRules.read(type, text.state, weight.replace(separator, "."), reps, text.duration, rir, unit,
                if (sameLoad) row.weight.replace(separator, ".") else "", row.source.inputLoadValue, row.storedKg, completed)
            if (entry == null) onInvalid() else onSave(entry, unit)
        }
    }
    val finish by rememberUpdatedState { save(row.completed) }
    val fields = StrengthSetFields(type, text.state, unit, weight, reps, text.duration, rir,
        { onEdit(text.copy(weight = it)) }, { onEdit(text.copy(reps = it)) },
        { onEdit(text.copy(duration = it)) }, { onEdit(text.copy(rir = it)) },
        KeyboardActions.Default, KeyboardActions.Default, enabled = !writing)
    val select by rememberUpdatedState(onSelect)
    val keyboard = remember(fields.fieldLabels) { SetKeyboard(fields.fieldLabels, onFocus = { select() }) { finish() } }
    CompositionLocalProvider(LocalSetKeyboard provides keyboard) {
        WorkoutSetTableRow(columns,
            fields = fields,
            setContent = {
                Box {
                    TextButton(onClick = { onSelect(); menu = true }, enabled = !writing, contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.testTag("menu-set-$number").semantics { contentDescription = "$description 설정" }) {
                        Text(setType.marker.ifBlank { number.toString() })
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("입력 저장") }, onClick = { menu = false; save(row.completed) })
                        OrdinarySetOptions(unit, dirty, showUnits = type.hasMassColumn, onCancel = { menu = false; onCancel() }) { item ->
                            menu = false
                            if (unit != item) onEdit(text.copy(unit = item))
                        }
                    }
                }
            },
            completedContent = { WorkoutSetCompletionToggle(row.completed && !dirty, save, !writing, false,
                MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary, Modifier.testTag("complete-set-${row.id}").semantics {
                    contentDescription = "$description 완료"
                    stateDescription = if (dirty) "입력 변경됨, 체크하면 저장" else if (row.completed) "저장 및 완료됨" else "체크하면 저장"
                }) },
            loadContent = {},
            removeContent = { WorkoutSetRemoveButton("$description 삭제", canRemove && !writing, onRemove, Modifier.testTag("remove-set-$number")) }
        )
        if (allowed.size > 1) Box {
            TextButton(onClick = { onSelect(); loadMenu = true }, enabled = !writing, modifier = Modifier.testTag("load-set-$number")
                .semantics { contentDescription = "$description 부하 방식" }) {
                Text("부하 · ${text.state?.displayNameKo ?: "미지정"}")
            }
            DropdownMenu(loadMenu, { loadMenu = false }) {
                allowed.forEach { state ->
                    DropdownMenuItem(text = { Text(state.displayNameKo) }, onClick = {
                        if (text.state != state) onEdit(text.copy(state = state, weight = ""))
                        loadMenu = false
                    })
                }
            }
        }
        if (current) {
            WorkoutSetReference(row.source, previous, previousDate, preceding, type.id, unit, allowed, text.state,
                enabled = !writing, onFill = { onEdit(it.text(unit, separator)) })
        }
    }
}
