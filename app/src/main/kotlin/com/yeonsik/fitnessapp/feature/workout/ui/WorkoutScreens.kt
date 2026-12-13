package com.yeonsik.fitnessapp.feature.workout.ui

import com.yeonsik.fitness.shared.feature.workout.ui.CompletedWorkoutSummary
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.imeAction
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yeonsik.fitnessapp.core.ui.*
import com.yeonsik.fitnessapp.feature.home.ui.*
import com.yeonsik.fitnessapp.feature.routine.ui.*
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitness.shared.feature.workout.ui.WorkoutSetCompletionToggle
import com.yeonsik.fitness.shared.feature.workout.ui.WorkoutSetInputColumns
import com.yeonsik.fitness.shared.feature.workout.ui.WorkoutSetTableHeader
import com.yeonsik.fitness.shared.feature.workout.ui.WorkoutSetTableRow
import com.yeonsik.fitness.shared.feature.workout.ui.WorkoutSetRemoveButton
import com.yeonsik.fitness.shared.feature.workout.ui.OrdinarySetOptions
import com.yeonsik.fitness.shared.feature.workout.ui.StrengthSetFields
import com.yeonsik.fitness.shared.feature.workout.ui.workoutSetInputColumns
import com.yeonsik.fitness.shared.feature.workout.ui.WorkoutSetValueField
import com.yeonsik.fitnessapp.data.MassFormatter
import com.yeonsik.fitnessapp.data.FitnessRecordContract
import com.yeonsik.fitnessapp.feature.routine.ui.routineDominantMuscleLabel
import com.yeonsik.fitness.shared.feature.workout.model.*
import com.yeonsik.fitness.shared.feature.exercise.model.BodyPart
import com.yeonsik.fitness.shared.feature.exercise.model.EquipmentType
import com.yeonsik.fitness.shared.feature.exercise.model.LoadState
import com.yeonsik.fitnessapp.state.FitnessScreen
import com.yeonsik.fitnessapp.ui.WorkoutSetPresentation
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
internal fun StrengthScreen(
    home: HomeUiState,
    routine: RoutineEntryUiState,
    ownerId: String,
    actions: StrengthActions
) {
    val ready = home as? HomeUiState.Ready
    val routineReady = routine as? RoutineEntryUiState.Ready
    var newRoutineName by rememberSaveable(ownerId) { mutableStateOf("") }
    var creatingRoutine by rememberSaveable(ownerId) { mutableStateOf(false) }
    FitnessHeader("무산소", "루틴을 선택해 운동을 시작하세요.",
        back = { actions.navigate(FitnessScreen.WORKOUT) })
    if (ready == null || ready.snapshot.ownerId != ownerId || routineReady?.ownerId != ownerId) {
        val failed = (home is HomeUiState.Error && home.ownerId == ownerId) ||
            (routine is RoutineEntryUiState.Error && routine.ownerId == ownerId)
        Text(if (failed) "루틴을 불러오지 못했습니다." else "루틴을 불러오는 중입니다.",
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (failed) AppOutlinedButton(actions::retryRoutines,
            Modifier.fillMaxWidth().testTag("strength-retry")) { Text("다시 불러오기") }
        return
    }
    routineReady.notice?.let { Text(it, style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
    Text("내 루틴 · ${ready.snapshot.routines.size}개",
        Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold)
    if (ready.snapshot.routines.isEmpty()) {
        Text("저장한 루틴이 없습니다. 루틴 없이 시작하거나 새 루틴을 만들어 보세요.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    val bodyPartColor = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) {
        Color(0xFFFFD666)
    } else {
        Color(0xFF8A6900)
    }
    ready.snapshot.routines.forEach { routineRow ->
        val exercises = ready.snapshot.routineExercises[routineRow.id].orEmpty()
        val muscleLabel = routineDominantMuscleLabel(exercises)
        AppCard(Modifier.fillMaxWidth().testTag("strength-routine-${routineRow.id}").clickable(
            role = Role.Button, onClickLabel = "루틴 확인") {
            actions.selectRoutine(routineRow.id)
            actions.navigate(FitnessScreen.ROUTINE_DETAIL)
        }) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .heightIn(min = AppSpacing.touch)
                    .padding(AppSpacing.card),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            routineRow.name.ifBlank { "나만의 루틴" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            muscleLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = bodyPartColor
                        )
                    Text(
                        "${routineRow.exerciseCount}개 종목",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        routineLastWorkoutLabel(
                            ready.snapshot.latestRoutineDates[routineRow.id],
                            ready.snapshot.today
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    "›",
                    modifier = Modifier.padding(start = AppSpacing.small),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    AppButton(onClick = actions::startEmptyWorkout,
        Modifier.fillMaxWidth().testTag("strength-start-empty")) { Text("루틴 없이 운동 시작") }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    TextButton(onClick = { creatingRoutine = !creatingRoutine },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("strength-create-toggle")
            .semantics { stateDescription = if (creatingRoutine) "펼쳐짐" else "접힘" }) {
        Text(if (creatingRoutine) "새 루틴 만들기 닫기" else "새 루틴 만들기")
    }
    if (creatingRoutine) {
        AppTextField(newRoutineName, { newRoutineName = it },
            Modifier.fillMaxWidth().testTag("strength-routine-name"), label = { Text("새 루틴 이름") })
        AppOutlinedButton(onClick = { actions.createRoutine(newRoutineName); newRoutineName = "" },
            enabled = newRoutineName.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("루틴 만들기") }
    }
    AppOutlinedButton(onClick = actions::showPastWorkout,
        Modifier.fillMaxWidth().testTag("strength-past")) { Text("지난 운동 수동 등록") }
}

private fun routineLastWorkoutLabel(date: String?, today: String): String {
    if (date.isNullOrBlank()) return "마지막 운동 기록 없음"
    val daysAgo = runCatching {
        ChronoUnit.DAYS.between(LocalDate.parse(date), LocalDate.parse(today))
    }.getOrNull()
    val relative = when {
        daysAgo == null || daysAgo < 0 -> date
        daysAgo == 0L -> "오늘"
        else -> "${daysAgo}일 전"
    }
    return "마지막 운동 · $relative"
}


@Composable
internal fun WorkoutSessionScreen(
    state: WorkoutSessionUiState,
    ownerId: String,
    unit: MassUnit,
    onSaveCondition: (String, String, (Boolean) -> Unit) -> Unit = { _, _, result -> result(false) },
    recordWatch: @Composable (WorkoutSessionSnapshot) -> Unit = {
        com.yeonsik.fitnessapp.integration.wearable.WearableImportEntry(ownerId, it.recordId, it.startedAt.take(10))
    },
    onExercise: (String) -> Unit
) {
    val ready = state as? WorkoutSessionUiState.Ready
    if (ready == null || ready.ownerId != ownerId) {
        LocalWorkoutSessionPreview.current?.let { snapshot ->
            // Keep the exercise anchors on screen while completion/refresh is pending.
            AppWorkoutSessionContent(snapshot, ownerId, unit, onSaveCondition, onExercise, recordWatch, interactive = false)
            Text("저장된 기록을 확인하는 중입니다.", style = MaterialTheme.typography.bodySmall)
            return
        }
        FitnessStatusMessage(
            status = when (state) {
                is WorkoutSessionUiState.Error -> FitnessSemanticStatus.ERROR
                is WorkoutSessionUiState.Missing -> FitnessSemanticStatus.WARNING
                else -> FitnessSemanticStatus.INFO
            },
            title = "운동 진행",
            message = when (state) {
                is WorkoutSessionUiState.Error -> state.message
                is WorkoutSessionUiState.Missing -> "운동 기록을 찾지 못했습니다."
                is WorkoutSessionUiState.Cancelling -> "운동을 취소하는 중입니다."
                else -> "운동을 불러오는 중입니다."
            }
        )
        return
    }
    AppWorkoutSessionContent(ready.session, ownerId, unit, onSaveCondition, onExercise, recordWatch)
}

@Composable
internal fun WorkoutDetailScreen(
    state: WorkoutExerciseDetailUiState,
    ownerId: String,
    unit: MassUnit,
    actions: WorkoutDetailActions,
    previewExercise: WorkoutSessionExercise? = null,
    previewRecordId: String? = null
) {
    val drafts = rememberSaveableStateHolder()
    val ready = (state as? WorkoutExerciseDetailUiState.Ready)?.takeIf {
        it.ownerId == ownerId && (previewRecordId == null || it.detail.recordId == previewRecordId) &&
            (previewExercise == null || it.detail.activeExercise.id == previewExercise.id)
    }
    val title = ready?.detail?.activeExercise?.name ?: previewExercise?.name ?: "운동 종목"
    val imageRecordId = ready?.detail?.recordId ?: previewRecordId
    val imageOccurrenceId = ready?.detail?.activeExercise?.id ?: previewExercise?.id
    val imageExerciseId = ready?.detail?.activeExercise?.exerciseId ?: previewExercise?.exerciseId
    val imageIdentity = ready?.detail?.activeExercise?.familyIdentity ?: previewExercise?.familyIdentity
    val imageAnchor = if (imageRecordId != null && imageOccurrenceId != null)
        workoutSessionImageAnchor(imageRecordId, imageOccurrenceId) else null
    var showImageViewer by rememberSaveable(ownerId, imageRecordId, imageOccurrenceId) { mutableStateOf(false) }
    val titleStyle = MaterialTheme.typography.headlineLarge
    FitnessHeader(title, back = actions::back,
        titleStyle = titleStyle.copy(fontSize = titleStyle.fontSize * 0.7f,
            lineHeight = titleStyle.lineHeight * 0.7f),
        titleModifier = Modifier.workoutSharedElement(imageAnchor, "title"))
    var selectedRecordTab by rememberSaveable(imageOccurrenceId) { mutableStateOf(EXERCISE_RECORDS_TAB) }
    if (ready?.readOnly == true) {
        WorkoutExerciseRecordTabs(selected = selectedRecordTab, onSelected = { selectedRecordTab = it })
    }
    if (imageExerciseId != null) {
        val imageHeight = if (ready?.readOnly == true) 152.dp else 120.dp
        Box(Modifier.fillMaxWidth().height(imageHeight).testTag("exercise-detail-image"), contentAlignment = Alignment.Center) {
            WorkoutExerciseImage(imageExerciseId, imageIdentity, "$title 운동 이미지", Modifier.fillMaxWidth(),
                animate = ready != null && !ready.readOnly && !showImageViewer, sharedAnchor = imageAnchor,
                onClick = { showImageViewer = true }, maxImageHeight = imageHeight)
        }
        if (showImageViewer) WorkoutExerciseImageViewer(imageExerciseId, imageIdentity, title,
            animate = ready != null && !ready.readOnly) {
            showImageViewer = false
        }
    }
    if (ready == null || ready.ownerId != ownerId) {
        FitnessStatusMessage(
            status = when (state) {
                is WorkoutExerciseDetailUiState.Error -> FitnessSemanticStatus.ERROR
                is WorkoutExerciseDetailUiState.Missing -> FitnessSemanticStatus.WARNING
                else -> FitnessSemanticStatus.INFO
            },
            title = "운동 세트",
            message = when (state) {
                is WorkoutExerciseDetailUiState.Error -> state.message
                is WorkoutExerciseDetailUiState.Missing -> "운동 종목을 찾지 못했습니다."
                else -> "세트를 불러오는 중입니다."
            }
        )
        return
    }
    val detail = ready.detail
    val orderedExercises = stableWorkoutExercises(detail.exercises)
    val activeIndex = orderedExercises.indexOfFirst { it.id == detail.activeExercise.id }
    Text(
        workoutExerciseMetadata(detail.activeExercise),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    if (!ready.readOnly) {
        WorkoutSetRecordCard(detail, ownerId, unit, actions, drafts)
    }
    if (ready.readOnly) {
        WorkoutNoteField(
            identity = "$ownerId:${detail.recordId}:${detail.activeExercise.id}:setup",
            title = "당시 기구 설정", value = detail.notes.setup, hint = "", placeholder = "", readOnly = true,
            onSave = { _, result -> result(false) }, modifier = Modifier.fillMaxWidth(), tag = "workout-setup-note"
        )
    }
    WorkoutNoteField(
        identity = "$ownerId:${detail.recordId}:condition",
        title = "오늘 컨디션", value = detail.notes.condition,
        hint = "이 운동 세션에만 남는 메모입니다.", placeholder = "예: 수면 6시간, 어깨가 뻐근함",
        readOnly = ready.readOnly,
        onSave = { note, result -> actions.updateConditionNote(detail.recordId, note) { ok ->
            result(ok)
            if (ok) actions.refresh()
        } },
        modifier = Modifier.fillMaxWidth(), tag = "workout-condition-note"
    )
    WorkoutExerciseNavigation(orderedExercises, activeIndex, actions::openExercise)
    if (!ready.readOnly) FitnessStatusBadge(
        status = FitnessSemanticStatus.INFO,
        label = "진행 중 · 입력 가능",
        modifier = Modifier.fillMaxWidth()
    )
    if (ready.readOnly) {
        if (detail.activeExercise.exerciseId == "manual") {
            detail.activeExercise.familyIdentity?.let { identity ->
                Text("연결된 정식 운동: ${identity.presetNameKo}",
                    style = MaterialTheme.typography.bodySmall)
            }
            FitnessOutlinedButton(onClick = { actions.linkManualExercise(detail.activeExercise.id) },
                modifier = Modifier.fillMaxWidth()) { Text("정식 운동에 연결") }
        }
        when (selectedRecordTab) {
            EXERCISE_TRENDS_TAB -> WorkoutExerciseTrendsTab(detail, unit)
            else -> WorkoutExerciseRecordsTab(detail, unit)
        }
        return
    }
    if (detail.recentVolumes.isNotEmpty()) {
        FitnessSection("최근 종목 볼륨") {
            FitnessTrendChart(
                model = fitnessTrendPresentation(
                    detail.recentVolumes.map {
                        FitnessTrendPoint(
                            label = it.label.ifBlank { it.date },
                            value = MassUnit.fromKg(it.volumeKg, unit)
                        )
                    },
                    minimumPoints = 2
                ),
                unit = unit.symbol(),
                emptyLabel = "최근 종목 기록이 없습니다.",
                insufficientLabel = "최근 종목 기록이 부족합니다."
            )
        }
    }
    if (detail.bests.isNotEmpty()) {
        FitnessSection("개인 최고 기록") {
            detail.bests.forEach { best ->
                FitnessDataRow(
                    title = "${best.loadState?.id() ?: "상태 미상"} · ${best.maxWeightDate.ifBlank { "날짜 미상" }}",
                    detail = "최고 ${MassFormatter.withUnit(best.maxWeightKg, unit)} · ${best.repsAtMaxWeight}회 · " +
                        "E1RM ${MassFormatter.withUnit(best.bestE1rmKg, unit)} · " +
                        "최고 볼륨 ${MassFormatter.withUnit(best.bestSessionVolumeKg, unit)}"
                )
            }
        }
    }
    var confirmDelete by rememberSaveable(detail.recordId, detail.activeExercise.id) {
        mutableStateOf(false)
    }
    FitnessOutlinedButton(
        onClick = { confirmDelete = true },
        modifier = Modifier.fillMaxWidth(),
        destructive = true
    ) { Text("종목 삭제") }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("종목을 삭제할까요?") },
            text = { Text("이 종목의 세트 기록도 현재 세션에서 함께 삭제됩니다.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    actions.deleteExercise(detail.recordId, detail.activeExercise.id) { ok ->
                        if (ok) actions.back() else actions.toast("종목을 삭제하지 못했습니다.")
                    }
                }) { Text("삭제") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("취소") }
            }
        )
    }
}

/** One box per exercise occurrence. Adding a set appends a row inside this box. */
@Composable
private fun WorkoutSetRecordCard(
    detail: WorkoutExerciseDetail,
    ownerId: String,
    unit: MassUnit,
    actions: WorkoutDetailActions,
    drafts: SaveableStateHolder
) {
    val restSeconds = detail.exerciseRestSeconds ?: WorkoutStructureEdits.DEFAULT_REST_SECONDS
    val recordType = FitnessRecordContract.normalizeRecordType(detail.activeExercise.recordType)
    val allowedLoadStates = detail.allowedLoadStates[detail.activeExercise.id].orEmpty().ifEmpty {
        StrengthRecordType.fromId(recordType).manualLoadChoices
    }
    val hasLoadState = allowedLoadStates.isNotEmpty() || detail.sets.any { it.loadState != null }
    val columns = remember(recordType, hasLoadState) { workoutSetInputColumns(recordType, hasLoadState) }
    val orderedSets = remember(detail.sets) { detail.sets.sortedBy { it.setIndex } }
    val setGroups = remember(orderedSets) { workoutSetGroups(orderedSets) }
    var preparedSets by remember(ownerId, detail.recordId, detail.activeExercise.id) {
        mutableStateOf(emptySet<String>())
    }
    var initialRowsPrepared by remember(ownerId, detail.recordId, detail.activeExercise.id) { mutableStateOf(false) }
    LaunchedEffect(ownerId, detail.recordId, detail.activeExercise.id) {
        // Initial text layout is expensive on an unprimed Android process. Keep
        // the header/image responsive and prepare one row per display frame.
        // Later insertions are immediate; existing editor/focus identity is retained.
        orderedSets.forEach { set ->
            withFrameNanos { }
            preparedSets = preparedSets + set.id
        }
        initialRowsPrepared = true
    }
    var selectedSetId by rememberSaveable(ownerId, detail.recordId, detail.activeExercise.id) {
        mutableStateOf<String?>(null)
    }
    val currentSetId = selectedSetId?.takeIf { id -> orderedSets.any { it.id == id } }
        ?: orderedSets.firstOrNull { !it.isCompleted }?.id ?: orderedSets.lastOrNull()?.id
    val latestCurrentSetId by rememberUpdatedState(currentSetId)
    var addingSet by remember { mutableStateOf(false) }
    var addingDropRoot by remember { mutableStateOf<String?>(null) }
    var showExerciseGroupPicker by rememberSaveable(detail.recordId, detail.activeExercise.id) { mutableStateOf(false) }
    var showInputHelp by rememberSaveable(ownerId, detail.recordId, detail.activeExercise.id) { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    FitnessCard(Modifier.fillMaxWidth().testTag("workout-set-record-box")) {
        Column(Modifier.padding(FitnessSpacing.small),
            verticalArrangement = Arrangement.spacedBy(FitnessSpacing.small)) {
            TextButton(onClick = { showExerciseGroupPicker = true }, modifier = Modifier.testTag("workout-exercise-group")) {
                Text(workoutExerciseGroupLabel(detail.exercises, detail.activeExercise).takeIf { it.isNotBlank() }
                    ?.let { "$it · ${detail.activeExercise.groupType.label} · 연결 관리" } ?: "S / C · 운동 연결")
            }
            WorkoutNoteField(
                identity = "$ownerId:${detail.recordId}:${detail.activeExercise.id}:${detail.activeExercise.exerciseId}:" +
                    "${detail.activeExercise.familyIdentity?.canonicalVariantKey}:setup",
                title = "기구 설정/메모", value = detail.notes.setup,
                hint = "",
                placeholder = "예: 시트 4 / 등받이 2 / 벤치 30도", readOnly = false,
                onSave = { note, result -> actions.updateSetupNote(detail.recordId, detail.activeExercise.id, note) { ok ->
                    result(ok)
                    if (ok) actions.refresh()
                } },
                modifier = Modifier.fillMaxWidth(), tag = "workout-setup-note",
                headerTrailing = {
                    TextButton(onClick = { showInputHelp = true },
                        contentPadding = PaddingValues(horizontal = 4.dp),
                        modifier = Modifier.testTag("workout-input-help")
                            .semantics { contentDescription = "세트 기록 도움말" }) {
                        Text("세트 기록 방식 ?", style = MaterialTheme.typography.labelMedium)
                    }
                }
            )
            WorkoutExerciseRestField("$ownerId:${detail.recordId}:${detail.activeExercise.id}", restSeconds, actions::toast) { seconds, result ->
                actions.updateExerciseRestSeconds(detail.recordId, detail.activeExercise.id, seconds) { ok ->
                    result(ok)
                    if (ok) actions.refresh()
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                // Keep every input/action visible on compact screens; the load selector
                // gets its own line when all columns would exceed the card's width.
                val fittedColumns = columns.copy(hasLoadState = hasLoadState && maxWidth >= columns.minimumWidth * fontScale)
                // Normal text fits the available width. Large accessibility text retains scrolling.
                val tableWidth = if (fontScale > 1.3f) maxWidth.coerceAtLeast(fittedColumns.minimumWidth * fontScale) else maxWidth
                val tableColumns = fittedColumns.copy(widthScale =
                    (tableWidth / (fittedColumns.minimumWidth * fontScale)).coerceAtMost(1f))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    Column(
                        Modifier.width(tableWidth),
                        verticalArrangement = Arrangement.spacedBy(FitnessSpacing.small)
                    ) {
                        WorkoutSetTableHeader(tableColumns)
                        setGroups.forEach { group ->
                            key(group.root.id) {
                                WorkoutDropSetGroup(group, workoutSetMarker(orderedSets, group.root), onAdd = {
                                    if (addingDropRoot == null && !addingSet) {
                                        addingDropRoot = group.root.id
                                        focus.clearFocus()
                                        actions.addDropSet(detail.recordId, detail.activeExercise.id, group.root.id) { ok ->
                                            addingDropRoot = null
                                            if (ok) actions.refresh() else actions.toast("하위 세트를 추가하지 못했습니다.")
                                        }
                                    }
                                }, enabled = addingDropRoot == null && !addingSet) {
                                    group.sets.forEach { set ->
                                        key(set.id) {
                                            if (!initialRowsPrepared && set.id !in preparedSets) {
                                                Spacer(Modifier.fillMaxWidth().height(
                                                    if (set.id == currentSetId) 96.dp else FitnessSpacing.touch))
                                            } else {
                                            drafts.SaveableStateProvider("$ownerId:${detail.recordId}:${set.id}") {
                                                WorkoutSetEditor(actions, detail.recordId, detail.activeExercise.recordType,
                                                    allowedLoadStates, set, unit, restSeconds, tableColumns, detail, group,
                                                    onExerciseGroup = { showExerciseGroupPicker = true },
                                                    mayAdvance = { latestCurrentSetId == set.id },
                                                    previousSet = previousWorkoutSet(detail.lastHistory, set),
                                                    previousDate = detail.lastHistory?.date.orEmpty(),
                                                    precedingSet = precedingCompletedWorkoutSet(orderedSets, set.setIndex),
                                                    isCurrent = currentSetId == set.id,
                                                    onSelect = { selectedSetId = set.id },
                                                    onCompleted = {
                                                        if (latestCurrentSetId == set.id) {
                                                            selectedSetId = orderedSets.firstOrNull {
                                                                it.id != set.id && !it.isCompleted && it.setIndex > set.setIndex
                                                            }?.id ?: orderedSets.firstOrNull {
                                                                it.id != set.id && !it.isCompleted
                                                            }?.id ?: set.id
                                                        }
                                                    })
                                            }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            OutlinedButton(
                onClick = {
                    addingSet = true
                    val next = (detail.sets.maxOfOrNull { it.setIndex } ?: 0) + 1
                    actions.addSet(detail.recordId, detail.activeExercise.id, next,
                        WorkoutSetInput(null, null, null, null, null, null, null, null, false, null, null, unit)) { ok ->
                        addingSet = false
                        if (ok) actions.refresh() else actions.toast("세트를 추가하지 못했습니다.")
                    }
                },
                enabled = !addingSet && addingDropRoot == null,
                modifier = Modifier.fillMaxWidth().heightIn(min = FitnessSpacing.touch)
                    .testTag("workout-add-set")
                    .semantics { contentDescription = "세트 추가" },
                shape = FitnessShape.input,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Text("세트 추가")
            }
        }
    }
    if (showExerciseGroupPicker) WorkoutExerciseGroupDialog(detail.recordId, detail.activeExercise, detail.exercises,
        onLink = { partner, type, result ->
            actions.linkExerciseGroup(detail.recordId, detail.activeExercise.id, partner, type) { ok ->
                result(ok)
                if (ok) actions.refresh()
            }
        }, onDismiss = { showExerciseGroupPicker = false })
    if (showInputHelp) WorkoutInputHelpDialog(recordType, detail.inputBasis,
        detail.sets.map { it.inputLoadUnit ?: unit }.ifEmpty { listOf(unit) }.distinct().singleOrNull()) {
        showInputHelp = false
    }
}

@Composable
private fun WorkoutInputHelpDialog(recordType: String, basis: WorkoutInputBasis, unit: MassUnit?, onDismiss: () -> Unit) {
    val guidance = workoutInputGuidanceText(recordType, basis, unit)
    val titleStyle = MaterialTheme.typography.headlineSmall
    val bodyStyle = MaterialTheme.typography.bodyMedium
    val buttonStyle = MaterialTheme.typography.labelLarge
    val textStyle = bodyStyle.copy(fontSize = bodyStyle.fontSize * 1.2f, lineHeight = bodyStyle.lineHeight * 1.2f)
    val loadColor = LocalFitnessColors.current.success
    val performanceColor = if (FitnessRecordContract.supportsRir(recordType)) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.onSurface
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("세트 기록 안내", style = titleStyle.copy(
            fontSize = titleStyle.fontSize * 1.2f, lineHeight = titleStyle.lineHeight * 1.2f)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).testTag("workout-input-guidance"),
                verticalArrangement = Arrangement.spacedBy(FitnessSpacing.small)) {
                Text(buildAnnotatedString {
                    guidance.load?.let { load ->
                        withStyle(SpanStyle(color = loadColor)) { append(load) }
                        append(" · ")
                    }
                    withStyle(SpanStyle(color = performanceColor)) { append(guidance.performance) }
                }, style = textStyle)
                if (FitnessRecordContract.supportsRir(recordType)) Text(
                    "RIR은 세트를 마친 뒤 더 할 수 있을 것 같은 반복 횟수입니다. 선택 사항이므로 비워두어도 됩니다.",
                    style = textStyle)
                if (guidance.accounting.isNotBlank()) Text(guidance.accounting, style = textStyle)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("확인", style = buttonStyle.copy(
            fontSize = buttonStyle.fontSize * 1.2f, lineHeight = buttonStyle.lineHeight * 1.2f)) } }
    )
}

private const val EXERCISE_RECORDS_TAB = "records"
private const val EXERCISE_TRENDS_TAB = "trends"

/** Read-only history content shared by workout detail and routine browsing. */
@Composable
internal fun WorkoutExerciseHistoryContent(detail: WorkoutExerciseDetail, unit: MassUnit) {
    var tab by rememberSaveable(detail.activeExercise.id) { mutableStateOf(EXERCISE_RECORDS_TAB) }
    WorkoutExerciseRecordTabs(tab) { tab = it }
    if (tab == EXERCISE_RECORDS_TAB) WorkoutExerciseRecordsTab(detail, unit)
    else WorkoutExerciseTrendsTab(detail, unit)
}

@Composable
private fun WorkoutExerciseRecordTabs(
    selected: String,
    onSelected: (String) -> Unit
) {
    val tabs = listOf(EXERCISE_RECORDS_TAB, EXERCISE_TRENDS_TAB)
    FitnessTextTabs(labels = listOf("종목 기록", "종목 변화"), selectedIndex = tabs.indexOf(selected),
        onSelected = { onSelected(tabs[it]) }, tag = "exercise-record-tabs")
}

@Composable
private fun WorkoutExerciseRecordsTab(detail: WorkoutExerciseDetail, unit: MassUnit) {
    FitnessSection("운동 기록") {
        val latestFirst = detail.recentHistories.asReversed()
        if (latestFirst.isEmpty()) {
            FitnessStatusMessage(
                status = FitnessSemanticStatus.UNKNOWN,
                title = "운동 기록 없음",
                message = "이 종목의 완료된 세트 기록이 없습니다."
            )
        } else {
            key(detail.activeExercise.id) {
                WorkoutHistoryCards(latestFirst, detail.activeExercise.name, detail.activeExercise.recordType, unit)
            }
        }
    }
    FitnessSection("개인 최고 기록") {
        val bests = detail.personalBests
        val bestOneRepMax = bests?.estimatedOneRepMaxKg?.takeIf { it.isFinite() && it > 0.0 }
        val bestVolume = bests?.totalVolumeKg?.takeIf { it.isFinite() && it > 0.0 }
        if (bestOneRepMax == null && bestVolume == null) {
            FitnessStatusMessage(
                status = FitnessSemanticStatus.UNKNOWN,
                title = "개인 최고 기록 없음",
                message = "중량 기반 1RM 또는 운동 볼륨을 계산할 수 있는 완료 기록이 없습니다."
            )
        } else {
            FitnessFactRow(
                first = {
                    FitnessFactCard(
                        "최고 추정 1RM",
                        bestOneRepMax?.let { MassFormatter.withUnit(it, unit) } ?: "기록 없음",
                        bests.estimatedOneRepMaxDate ?: ""
                    )
                },
                second = {
                    FitnessFactCard(
                        "최고 종목 볼륨",
                        bestVolume?.let { MassFormatter.withUnit(it, unit) } ?: "기록 없음",
                        bests.totalVolumeDate ?: ""
                    )
                }
            )
        }
    }
}

@Composable
private fun WorkoutExerciseTrendsTab(detail: WorkoutExerciseDetail, unit: MassUnit) {
    FitnessSection("최근 ${EXERCISE_HISTORY_LIMIT}회 추세") {
        val points = workoutExerciseTrendPoints(detail.recentHistories)
        if (points.isEmpty()) {
            FitnessStatusMessage(
                status = FitnessSemanticStatus.UNKNOWN,
                title = "추세 데이터 없음",
                message = "완료된 운동 기록이 쌓이면 1RM과 종목 볼륨 추세를 표시합니다."
            )
        } else {
            WorkoutExerciseDualTrendChart(points, unit, Modifier.fillMaxWidth())
            if (points.size < 2) {
                Text(
                    "기록이 더 쌓이면 추세선이 이어집니다.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun WorkoutExerciseDualTrendChart(
    points: List<WorkoutExerciseTrendPoint>,
    unit: MassUnit,
    modifier: Modifier = Modifier
) {
    val oneRepMaxValues = points.mapNotNull { it.estimatedOneRepMaxKg }
    val volumeValues = points.map { it.totalVolumeKg }.filter { it.isFinite() && it > 0.0 }
    val oneRepColor = MaterialTheme.colorScheme.primary
    val volumeColor = MaterialTheme.colorScheme.tertiary
    val outlineColor = MaterialTheme.colorScheme.outlineVariant
    val spokenSummary = points.joinToString(separator = "; ") { point ->
        val e1rm = point.estimatedOneRepMaxKg?.let { MassFormatter.withUnit(it, unit) } ?: "1RM 미기록"
        "${point.date}, $e1rm, 볼륨 ${MassFormatter.withUnit(point.totalVolumeKg, unit)}"
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
        Column(verticalArrangement = Arrangement.spacedBy(FitnessSpacing.micro)) {
            WorkoutExerciseTrendLegend(
                color = oneRepColor,
                label = "1RM · ${metricRange(oneRepMaxValues, unit)}",
                circular = true
            )
            WorkoutExerciseTrendLegend(
                color = volumeColor,
                label = "볼륨 · ${metricRange(volumeValues, unit)}",
                circular = false
            )
        }
        Canvas(
            modifier = Modifier.fillMaxWidth().height(160.dp).semantics {
                contentDescription = "최근 운동 선 그래프. 원은 추정 1RM, 사각형은 운동 볼륨입니다. $spokenSummary"
            }
        ) {
            val left = 8.dp.toPx()
            val right = size.width - 8.dp.toPx()
            val top = 8.dp.toPx()
            val bottom = size.height - 8.dp.toPx()
            val plotHeight = (bottom - top).coerceAtLeast(1f)
            val plotWidth = (right - left).coerceAtLeast(1f)
            for (step in 0..2) {
                val y = top + plotHeight * step / 2f
                drawLine(
                    color = outlineColor,
                    start = Offset(left, y),
                    end = Offset(right, y),
                    strokeWidth = 1.dp.toPx()
                )
            }

            fun drawSeries(values: List<Double?>, color: Color, circular: Boolean) {
                val numeric = values.filterNotNull().filter { it.isFinite() }
                if (numeric.isEmpty()) return
                val minimum = numeric.minOrNull() ?: return
                val maximum = numeric.maxOrNull() ?: return
                val range = (maximum - minimum).takeIf { it > 0.0 } ?: 1.0
                val plotted = values.mapIndexedNotNull { index, value ->
                    value?.takeIf { it.isFinite() }?.let {
                        val ratio = if (maximum == minimum) 0.5f
                        else ((it - minimum) / range).toFloat().coerceIn(0f, 1f)
                        val x = if (points.size == 1) left + plotWidth / 2f
                        else left + plotWidth * index / (points.size - 1).toFloat()
                        index to Offset(x, bottom - plotHeight * ratio)
                    }
                }
                plotted.zipWithNext().forEach { (start, end) ->
                    if (end.first == start.first + 1) {
                        drawLine(color, start.second, end.second, strokeWidth = 2.dp.toPx())
                    }
                }
                plotted.forEach { (_, point) ->
                    if (circular) {
                        drawCircle(color, radius = 4.dp.toPx(), center = point)
                    } else {
                        val side = 8.dp.toPx()
                        drawRect(color, topLeft = Offset(point.x - side / 2f, point.y - side / 2f), size = Size(side, side))
                    }
                }
            }

            drawSeries(points.map { it.estimatedOneRepMaxKg }, oneRepColor, circular = true)
            drawSeries(points.map { it.totalVolumeKg.takeIf { volume -> volume.isFinite() && volume > 0.0 } }, volumeColor, circular = false)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            // Keep all points in the plot and give the endpoint dates room on a phone.
            val axisPoints = if (points.size > 1) listOf(points.first(), points.last()) else points
            axisPoints.forEach { point ->
                Text(
                    point.date.takeLast(5),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun WorkoutExerciseTrendLegend(color: Color, label: String, circular: Boolean) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.small),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(9.dp)
                .clip(if (circular) androidx.compose.foundation.shape.CircleShape else FitnessShape.input)
                .background(color)
        )
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

private fun metricRange(values: List<Double>, unit: MassUnit): String =
    if (values.isEmpty()) {
        "계산 불가"
    } else {
        "${MassFormatter.withUnit(values.minOrNull() ?: 0.0, unit)}–${MassFormatter.withUnit(values.maxOrNull() ?: 0.0, unit)}"
    }

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun WorkoutExerciseNavigation(
    exercises: List<WorkoutExercise>,
    activeIndex: Int,
    onExercise: (String) -> Unit
) {
    if (activeIndex < 0 || exercises.size < 2) return
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.small),
        verticalArrangement = Arrangement.spacedBy(FitnessSpacing.small)
    ) {
        FitnessOutlinedButton(
            onClick = { onExercise(exercises[activeIndex - 1].id) },
            enabled = activeIndex > 0
        ) { Text("이전 종목") }
        FitnessOutlinedButton(
            onClick = { onExercise(exercises[activeIndex + 1].id) },
            enabled = activeIndex < exercises.lastIndex
        ) { Text("다음 종목") }
    }
}

private fun workoutExerciseMetadata(exercise: WorkoutExercise): String = listOfNotNull(
    exercise.uiPart.takeIf { it.isNotBlank() }?.let {
        BodyPart.fromId(it)?.labelKo() ?: it
    },
    exercise.equipment.takeIf { it.isNotBlank() }?.let {
        EquipmentType.fromId(it)?.labelKo() ?: it
    },
    FitnessRecordContract.displayRecordTypeKo(exercise.recordType)
).joinToString(" · ")

@Composable
private fun WorkoutSetEditor(
    actions: WorkoutDetailActions,
    recordId: String,
    rawRecordType: String,
    allowedLoadStates: List<com.yeonsik.fitness.shared.feature.exercise.model.LoadState>,
    set: WorkoutSet,
    unit: MassUnit,
    exerciseRestSeconds: Int,
    columns: WorkoutSetInputColumns,
    detail: WorkoutExerciseDetail,
    group: WorkoutSetGroup,
    onExerciseGroup: () -> Unit,
    mayAdvance: () -> Boolean,
    previousSet: WorkoutSet?,
    previousDate: String,
    precedingSet: WorkoutSet?,
    isCurrent: Boolean,
    onSelect: () -> Unit,
    onCompleted: () -> Unit
) {
    val recordType = FitnessRecordContract.normalizeRecordType(rawRecordType)
    val childNumber = group.sets.indexOfFirst { it.id == set.id } + 1
    val setDescription = if (group.isDropGroup) "${workoutSetMarker(detail.sets, group.root)} ${childNumber}번째 하위 세트"
        else "${set.setIndex}세트"
    val storedUnit = editableMassUnit(set.inputLoadUnit, unit)
    var selectedUnit by rememberSaveable(set.id) { mutableStateOf<String?>(null) }
    val inputUnit = MassUnit.parse(selectedUnit) ?: storedUnit
    val initialSuggestion = remember(set.id, inputUnit) {
        initialWorkoutSetSuggestion(set, previousSet, recordType, inputUnit, allowedLoadStates)
    }
    val initialLoad = initialMassInputValue(
        recordType,
        set.weightKg,
        set.assistedWeightKg,
        set.addedWeightKg,
        set.inputLoadValue,
        set.inputLoadUnit,
        storedUnit
    )
    var weight by rememberSaveable(set.id, storedUnit) { mutableStateOf(initialSuggestion?.load ?: initialLoad) }
    var reps by rememberSaveable(set.id) { mutableStateOf(initialSuggestion?.reps ?: set.actualReps.takeIf { it > 0 }?.toString().orEmpty()) }
    var duration by rememberSaveable(set.id) { mutableStateOf(initialSuggestion?.duration ?: set.durationSeconds.takeIf { it > 0 }?.toString().orEmpty()) }
    var rir by rememberSaveable(set.id) { mutableStateOf(initialSuggestion?.rir ?: set.rir?.toString().orEmpty()) }
    var loadState by rememberSaveable(set.id) { mutableStateOf(initialSuggestion?.loadState ?: set.loadState) }
    var completed by rememberSaveable(set.id) { mutableStateOf(set.isCompleted) }
    var showSetMenu by remember(set.id) { mutableStateOf(false) }
    var showLoadMenu by remember(set.id) { mutableStateOf(false) }
    var saving by remember(set.id) { mutableStateOf(false) }
    var draftRevision by rememberSaveable(set.id) { mutableIntStateOf(0) }
    var savedRevision by rememberSaveable(set.id) { mutableIntStateOf(0) }
    var saveFailed by remember(set.id) { mutableStateOf(false) }
    var deleting by remember(set.id) { mutableStateOf(false) }
    val canDelete = canRemoveWorkoutSet(detail.sets, set) && !saving && !deleting
    val focus = LocalFocusManager.current
    val nextAction = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Next) })
    val type = StrengthRecordType.fromId(recordType)
    val saveCurrentSet: (Boolean) -> Unit = save@ { nextCompleted ->
        if (saving) return@save
        val originalKg = when (set.loadState) {
            LoadState.ASSISTED, LoadState.BAND_ASSISTED -> set.assistedWeightKg
            LoadState.ADDED_WEIGHT -> set.addedWeightKg
            else -> when (type) {
                StrengthRecordType.ASSISTED -> set.assistedWeightKg
                StrengthRecordType.ADDED -> set.addedWeightKg
                else -> set.weightKg
            }
        }
        val sameLoad = storedUnit == inputUnit && set.loadState == loadState
        val parsed = StrengthSetRules.read(type, loadState, weight, reps, duration, rir, inputUnit,
            initialLoad.takeIf { sameLoad }.orEmpty(), set.inputLoadValue.takeIf { set.inputLoadUnit == inputUnit },
            originalKg, nextCompleted)
        if (parsed == null) {
            saveFailed = true
            actions.toast("중량은 0 이상의 숫자, 횟수·시간·RIR은 0 이상의 정수로 입력하세요.")
            return@save
        }
        val input = parsed.copy(
            reps = if (type.timed) set.actualReps.takeIf { it > 0 } else parsed.reps,
            durationSeconds = if (type.timed) parsed.durationSeconds else set.durationSeconds.takeIf { it > 0 },
            rir = if (type.timed) set.rir else parsed.rir,
            distanceMeters = set.distanceMeters.takeIf { it > 0.0 },
            restSeconds = set.restSeconds
        )
        saving = true
        saveFailed = false
        val revisionToSave = draftRevision
        actions.updateSet(recordId, set.id, input) { ok ->
            saving = false
            if (ok) {
                val newlyCompleted = nextCompleted && !completed
                completed = nextCompleted
                savedRevision = revisionToSave
                val advanceSelected = mayAdvance() && draftRevision == revisionToSave
                if (nextCompleted && advanceSelected) onCompleted()
                if (newlyCompleted) {
                    val advance = workoutSetAdvance(detail, set.id)
                    actions.startRestTimer(if (advance.startRest) exerciseRestSeconds else 0)
                    if (advanceSelected) advance.exerciseId?.let(actions::openExercise)
                }
                actions.refresh()
            } else {
                saveFailed = true
                actions.toast("세트를 저장하지 못했습니다. 입력은 유지됩니다.")
            }
        }
    }
    val doneAction = KeyboardActions(onDone = { saveCurrentSet(completed); focus.clearFocus() })
    val previousDraft = previousSet?.let {
        workoutSetDraftValues(it, recordType, inputUnit, allowedLoadStates, loadState)
    }
    val precedingDraft = precedingSet?.let {
        workoutSetDraftValues(it, recordType, inputUnit, allowedLoadStates, loadState)
    }
    val fillDraft: (WorkoutSetDraftValues) -> Unit = { values ->
        weight = values.load
        reps = values.reps
        duration = values.duration
        rir = values.rir
        loadState = values.loadState
        draftRevision++
        saveFailed = false
        onSelect()
    }
    val removeSet: () -> Unit = {
        if (canDelete) {
            deleting = true
            showSetMenu = false
            focus.clearFocus()
            actions.deleteSet(recordId, set.id) { ok ->
                deleting = false
                if (ok) actions.refresh() else actions.toast("세트를 삭제하지 못했습니다.")
            }
        }
    }
    val rowColor by animateColorAsState(
        if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else Color.Transparent,
        label = "current-set"
    )
    Column(Modifier.fillMaxWidth().animateContentSize(tween(160)).background(rowColor, FitnessShape.input)
        .border(1.dp, if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
            else Color.Transparent, FitnessShape.input)
        .onFocusChanged { if (it.hasFocus) onSelect() }.focusGroup()) {
        WorkoutSetTableRow(
            columns = columns,
            modifier = Modifier.testTag("workout-set-${set.id}"),
            fields = StrengthSetFields(type, loadState, inputUnit, weight, reps, duration, rir,
                { weight = it; draftRevision++ }, { reps = it; draftRevision++ },
                { duration = it; draftRevision++ }, { rir = it; draftRevision++ }, nextAction, doneAction),
            setContent = {
                Box(Modifier.fillMaxWidth()) {
                    TextButton(
                        onClick = { onSelect(); showSetMenu = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = FitnessSpacing.touch)
                            .semantics { contentDescription = "$setDescription 설정" },
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text(if (group.isDropGroup) childNumber.toString() else workoutSetMarker(detail.sets, set), style = MaterialTheme.typography.bodyMedium)
                        WorkoutSetMenuIndicator()
                    }
                    DropdownMenu(expanded = showSetMenu, onDismissRequest = { showSetMenu = false }) {
                        if (set.id == group.root.id) WorkoutSetTypeChoices(
                            if (group.isDropGroup) WorkoutSetType.DROP else set.setType,
                            detail.activeExercise.supersetGroupId != null, !saving
                        ) { type ->
                            showSetMenu = false
                            focus.clearFocus()
                            actions.updateSetType(recordId, set.id, type) { ok ->
                                if (ok) actions.refresh() else actions.toast("세트 유형을 바꾸지 못했습니다.")
                            }
                        }
                        if (set.id == group.root.id) DropdownMenuItem(text = { Text("슈퍼·컴파운드 연결 설정") }, enabled = !saving,
                            onClick = { showSetMenu = false; onExerciseGroup() })
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("입력 저장") },
                            enabled = !saving,
                            onClick = { showSetMenu = false; saveCurrentSet(completed) }
                        )
                        if (type.hasMassColumn || draftRevision != savedRevision) {
                            OrdinarySetOptions(inputUnit, draftRevision != savedRevision, showUnits = type.hasMassColumn, onCancel = {
                                showSetMenu = false
                                selectedUnit = null
                                weight = initialLoad
                                reps = set.actualReps.takeIf { it > 0 }?.toString().orEmpty()
                                rir = set.rir?.toString().orEmpty()
                                duration = set.durationSeconds.takeIf { it > 0 }?.toString().orEmpty()
                                loadState = set.loadState
                                draftRevision = savedRevision
                                saveFailed = false
                                focus.clearFocus()
                            }) { newUnit ->
                                showSetMenu = false
                                if (newUnit != inputUnit) { selectedUnit = newUnit.id; draftRevision++ }
                            }
                        }
                        DropdownMenuItem(
                            text = { Text(if (group.isDropGroup) "하위 세트 삭제" else "세트 삭제", color = MaterialTheme.colorScheme.error) },
                            enabled = canDelete,
                            onClick = removeSet
                        )
                    }
                }
            },
            completedContent = {
                WorkoutSetCompletionToggle(
                    checked = completed && draftRevision == savedRevision,
                    onCheckedChange = saveCurrentSet,
                    actionColor = LocalFitnessColors.current.action,
                    onActionColor = LocalFitnessColors.current.onAction,
                    enabled = !saving,
                    saving = saving,
                    modifier = Modifier
                        .semantics {
                            contentDescription = "$setDescription 완료"
                            stateDescription = when {
                                saving -> "저장 중"
                                draftRevision != savedRevision -> "입력 변경됨, 체크하면 저장"
                                completed -> "저장 및 완료됨"
                                else -> "체크하면 저장"
                            }
                        }
                )
            },
            removeContent = {
                WorkoutSetRemoveButton("$setDescription 삭제", canDelete, removeSet,
                    Modifier.testTag("workout-set-remove-${set.id}"))
            },
            loadContent = {
                Box(Modifier.fillMaxWidth()) {
                    TextButton(
                        onClick = { onSelect(); showLoadMenu = true },
                        enabled = allowedLoadStates.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().heightIn(min = FitnessSpacing.touch)
                            .testTag("workout-set-load-state-${set.id}")
                            .semantics { contentDescription = "$setDescription 부하 방식" },
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text(loadState?.displayNameKo ?: "미지정",
                            style = MaterialTheme.typography.labelSmall, maxLines = 1, softWrap = false)
                    }
                    DropdownMenu(expanded = showLoadMenu, onDismissRequest = { showLoadMenu = false }) {
                        allowedLoadStates.forEach { state ->
                            DropdownMenuItem(
                                text = { Text(state.displayNameKo) },
                                onClick = {
                                    if (loadState != state) { loadState = state; draftRevision++ }
                                    showLoadMenu = false
                                },
                                leadingIcon = { RadioButton(selected = loadState == state, onClick = null) }
                            )
                        }
                    }
                }
            }
        )
        if (!columns.hasLoadState && allowedLoadStates.isNotEmpty()) {
            Box(Modifier.padding(horizontal = FitnessSpacing.small)) {
                TextButton(onClick = { onSelect(); showLoadMenu = true }, enabled = !saving,
                    modifier = Modifier.testTag("workout-set-load-state-${set.id}")
                        .semantics { contentDescription = "$setDescription 부하 방식" }) {
                    Text("부하 · ${loadState?.displayNameKo ?: "미지정"}",
                        style = MaterialTheme.typography.labelSmall)
                }
                DropdownMenu(expanded = showLoadMenu, onDismissRequest = { showLoadMenu = false }) {
                    allowedLoadStates.forEach { state ->
                        DropdownMenuItem(text = { Text(state.displayNameKo) }, onClick = {
                            if (loadState != state) { loadState = state; draftRevision++ }
                            showLoadMenu = false
                        }, leadingIcon = { RadioButton(selected = loadState == state, onClick = null) })
                    }
                }
            }
        }
        if (isCurrent || saving || saveFailed || draftRevision != savedRevision) {
            Column(Modifier.fillMaxWidth().padding(horizontal = FitnessSpacing.small, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (saving || saveFailed || draftRevision != savedRevision) {
                    Text(
                        when {
                            saving -> "저장 중…"
                            saveFailed -> "저장 실패 · 입력 유지됨"
                            else -> "입력 변경됨"
                        },
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (saveFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (isCurrent) {
                    Text(if (previousSet != null)
                        "지난 ${previousDate.ifBlank { "기록" }} - ${set.setIndex}세트 - " +
                            workoutSetReferenceLabel(previousSet, recordType, inputUnit, compact = true)
                        else "같은 번호·유형의 지난 완료 값이 없습니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, softWrap = false,
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                            .testTag("workout-set-reference-${set.id}"))
                    if (previousSet != null && previousDraft == null) {
                        Text("부하 방식이 달라 직접 입력해야 합니다.", style = MaterialTheme.typography.labelSmall)
                    }
                    if (precedingDraft != null && precedingSet != null) {
                        TextButton(onClick = { fillDraft(precedingDraft) }, enabled = !saving,
                            modifier = Modifier.heightIn(min = FitnessSpacing.touch).testTag("workout-set-fill-preceding-${set.id}"),
                            contentPadding = PaddingValues(horizontal = 4.dp)) {
                            Text("직전 ${precedingSet.setIndex}세트 값으로 채우기 · " +
                                workoutSetReferenceLabel(precedingSet, recordType, inputUnit),
                                style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkoutSetMenuIndicator() {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.padding(start = 2.dp).size(8.dp).clearAndSetSemantics {}) {
        val middle = Offset(size.width / 2f, size.height * 0.7f)
        drawLine(color, Offset(0f, size.height * 0.3f), middle, strokeWidth = 1.5.dp.toPx())
        drawLine(color, middle, Offset(size.width, size.height * 0.3f), strokeWidth = 1.5.dp.toPx())
    }
}

@Composable
internal fun WorkoutSummaryScreen(
    state: WorkoutSessionUiState,
    ownerId: String,
    unit: MassUnit,
    onBack: () -> Unit,
    onExercise: (String) -> Unit,
    onRecords: () -> Unit = {},
    recordWatch: @Composable (WorkoutSessionSnapshot) -> Unit = {
        com.yeonsik.fitnessapp.integration.wearable.WearableImportEntry(ownerId, it.recordId, it.startedAt.take(10))
    },
    onSaveAsRoutine: (String, List<WorkoutSessionExercise>) -> Unit = { _, _ -> }
) {
    val ready = state as? WorkoutSessionUiState.Ready
    AppHeader("운동 요약", back = onBack)
    if (ready == null || ready.ownerId != ownerId) {
        Text(when (state) {
            is WorkoutSessionUiState.Error -> state.message
            is WorkoutSessionUiState.Missing -> "완료 기록을 찾지 못했습니다."
            else -> "저장된 완료 요약을 불러오는 중입니다."
        })
        LocalWorkoutSessionPreview.current?.let { snapshot ->
            stableWorkoutSessionExercises(snapshot.exercises).forEach { exercise ->
                FitnessCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(FitnessSpacing.card),
                        horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.gap),
                        verticalAlignment = Alignment.CenterVertically) {
                        WorkoutExerciseImage(exercise.exerciseId, exercise.familyIdentity,
                            "${exercise.name} 운동 이미지",
                            Modifier.size(72.dp))
                        Text(exercise.name, Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
        }
        return
    }

    val session = ready.session
    CompletedWorkoutSummary(session, unit, onExercise, onRecords, onSaveAsRoutine,
        recordWatch = { recordWatch(session) },
        conditionNote = {
            WorkoutNoteField(
                identity = "$ownerId:${session.recordId}:condition", title = "당일 컨디션", value = session.conditionNote,
                hint = "", placeholder = "", readOnly = true, onSave = { _, result -> result(false) },
                modifier = Modifier.fillMaxWidth(), tag = "workout-condition-note"
            )
        },
        exerciseImage = { exercise ->
            WorkoutExerciseImage(exercise.exerciseId, exercise.familyIdentity, "${exercise.name} 운동 이미지", Modifier.size(72.dp))
        })
}

@Composable
private fun WorkoutElapsedTimeCard(recordId: String, startedAt: String, status: String, durationSeconds: Int) {
    var nowMillis by remember(recordId, status, startedAt) {
        mutableStateOf(System.currentTimeMillis())
    }
    val pageActive = LocalWorkoutPageActive.current
    LaunchedEffect(recordId, status, startedAt, pageActive) {
        if (!pageActive || status != "in_progress") return@LaunchedEffect
        while (isActive) {
            nowMillis = System.currentTimeMillis()
            delay(1000L)
        }
    }
    val isInProgress = status == "in_progress"
    val displayedDurationSeconds = if (isInProgress) {
        workoutElapsedSeconds(
            startedAt,
            durationSeconds,
            status,
            nowMillis
        )
    } else {
        durationSeconds
    }
    FitnessFactCard(
        if (isInProgress) "경과 시간" else "운동 시간",
        formatWorkoutElapsedSeconds(displayedDurationSeconds),
        if (isInProgress) "현재 운동" else "기록된 운동 시간"
    )
}

@Composable
private fun AppWorkoutSessionContent(
    session: WorkoutSessionSnapshot,
    ownerId: String,
    unit: MassUnit,
    onSaveCondition: (String, String, (Boolean) -> Unit) -> Unit,
    onExercise: (String) -> Unit,
    recordWatch: @Composable (WorkoutSessionSnapshot) -> Unit,
    interactive: Boolean = true
) {
    val orderedExercises = stableWorkoutSessionExercises(session.exercises)
    val groupLabels = workoutSessionGroupLabels(orderedExercises)
    val isInProgress = session.status == "in_progress"
    val isCompleted = session.status == "completed"
    FitnessHeader(session.title, if (isCompleted) null else "${orderedExercises.size}개 종목",
        titleModifier = Modifier.workoutSharedElement(workoutSessionTitleAnchor(session.recordId), "title"))
    if (interactive) recordWatch(session)
    if (isCompleted) {
        WorkoutSessionMetrics(session, Modifier.fillMaxWidth())
        WorkoutSessionVolumeHistory(session, unit)
    } else {
        FitnessStatusBadge(
            status = if (isInProgress) FitnessSemanticStatus.INFO else FitnessSemanticStatus.UNKNOWN,
            label = if (isInProgress) "진행 중" else "상태 미상",
            modifier = Modifier.fillMaxWidth()
        )
        FitnessProgressBar(workoutSessionProgress(orderedExercises), title = "세션 세트 진행")
    }
    FitnessSection("운동 종목") {
        if (orderedExercises.isEmpty()) {
            FitnessStatusMessage(
                status = FitnessSemanticStatus.UNKNOWN,
                title = "종목 없음",
                message = "종목을 추가해 운동을 기록하세요."
            )
        }
        orderedExercises.forEach { exercise ->
            key(exercise.id) {
                val anchor = workoutSessionListAnchor(session.recordId, exercise.id)
                FitnessCard(
                    Modifier.fillMaxWidth().testTag("workout-session-exercise-${exercise.id}"),
                    onClick = if (interactive) ({ onExercise(exercise.id) }) else null
                ) {
                    Column(
                        Modifier.padding(FitnessSpacing.card * 0.6f),
                        verticalArrangement = Arrangement.spacedBy(FitnessSpacing.small * 0.6f)
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.gap * 0.6f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            WorkoutExerciseImage(
                                exerciseId = exercise.exerciseId,
                                identity = exercise.familyIdentity,
                                contentDescription = "${exercise.name} 운동 이미지",
                                modifier = Modifier.size(64.dp), sharedAnchor = anchor
                            )
                            Column(
                                Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(FitnessSpacing.micro)
                            ) {
                                Text(listOf(groupLabels[exercise.id].orEmpty(), exercise.name).filter { it.isNotBlank() }.joinToString(" · "),
                                    modifier = Modifier.workoutSharedElement(anchor, "title"), style = MaterialTheme.typography.titleSmall)
                                Text(exercise.recordTypeLabel, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                WorkoutExerciseProgressCompact(exercise)
                            }
                        }
                        WorkoutExerciseSetTable(sets = exercise.completedSets, recordType = exercise.recordType,
                            unit = unit, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
    if (!isCompleted) {
        FitnessFactRow(
            first = { FitnessFactCard("완료 세트", session.completedSetCount.toString(), "현재 운동") },
            second = { WorkoutElapsedTimeCard(session.recordId, session.startedAt, session.status, session.durationSeconds) }
        )
    }
    WorkoutRoutineComparisonCard(session, unit)
    WorkoutNoteField(
        identity = "$ownerId:${session.recordId}:condition", title = "오늘 컨디션", value = session.conditionNote,
        hint = "이 운동 세션에만 남는 메모입니다.", placeholder = "예: 수면 6시간, 어깨가 뻐근함",
        readOnly = !isInProgress || !interactive,
        onSave = { note, result -> onSaveCondition(session.recordId, note, result) },
        modifier = Modifier.fillMaxWidth(), tag = "workout-condition-note"
    )
    if (!isCompleted) {
        FitnessFactCard("총 볼륨", MassFormatter.withUnit(session.totalVolumeKg, unit),
            "저장 기준 kg · 표시 ${unit.symbol()}")
        WorkoutSessionVolumeHistory(session, unit)
    }
}

@Composable
internal fun WorkoutSessionVolumeHistory(session: WorkoutSessionSnapshot, unit: MassUnit) {
    if (session.recentVolumes.isEmpty()) return
    FitnessSection("이전 운동 볼륨") {
        FitnessTrendChart(
            model = fitnessTrendPresentation(
                session.recentVolumes.map {
                    FitnessTrendPoint(
                        value = MassUnit.fromKg(it.volumeKg, unit),
                        detailLabel = listOf(it.label, it.date).filter(String::isNotBlank).distinct().joinToString(" · ")
                    )
                },
                minimumPoints = 1
            ),
            unit = unit.symbol(),
            emptyLabel = "이전 운동 볼륨이 없습니다.",
            selectNearestOnTap = true
        )
    }
}

@Composable
private fun WorkoutExerciseProgressCompact(exercise: WorkoutSessionExercise) {
    val progress = workoutExerciseProgress(exercise)
    val fraction = progress.fraction.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 0f
    val status = when {
        exercise.totalSetCount > 0 && exercise.completedSetCount >= exercise.totalSetCount ->
            FitnessSemanticStatus.SUCCESS
        exercise.completedSetCount > 0 -> FitnessSemanticStatus.INFO
        else -> FitnessSemanticStatus.UNKNOWN
    }
    val statusColor = when (status) {
        FitnessSemanticStatus.SUCCESS -> LocalFitnessColors.current.success
        FitnessSemanticStatus.WARNING -> LocalFitnessColors.current.warning
        FitnessSemanticStatus.ERROR -> MaterialTheme.colorScheme.error
        FitnessSemanticStatus.INFO -> MaterialTheme.colorScheme.primary
        FitnessSemanticStatus.UNKNOWN -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Column(
        Modifier.fillMaxWidth().semantics {
            contentDescription = "종목 진행, 세트 ${progress.label}"
            progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
        },
        verticalArrangement = Arrangement.spacedBy(FitnessSpacing.micro)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.micro),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(status.glyph(), color = statusColor, style = MaterialTheme.typography.labelSmall)
            Text("세트 ${progress.label}", color = statusColor, style = MaterialTheme.typography.labelSmall)
        }
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth().height(3.dp),
            color = statusColor,
            trackColor = MaterialTheme.colorScheme.surfaceVariant
        )
    }
}

internal fun completedSetSummaryLines(
    exercise: WorkoutSessionExercise,
    unit: MassUnit
): List<String> = exercise.completedSets.map { set ->
    "${set.setIndex}세트 " + WorkoutSetPresentation.completedSetSummary(
        exercise.recordType,
        set.weightKg,
        set.actualReps,
        set.durationSeconds,
        set.assistedWeightKg,
        set.addedWeightKg,
        set.loadState,
        unit
    )
}
