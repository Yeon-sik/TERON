package com.yeonsik.fitnessapp.feature.workout.ui

import com.yeonsik.fitness.shared.feature.exercise.model.LoadState
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitness.shared.feature.workout.model.OrdinarySetRules
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutExerciseHistory
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutSet
import com.yeonsik.fitness.shared.feature.workout.model.StrengthRecordType
import com.yeonsik.fitness.shared.feature.workout.ui.WorkoutDisplayNumbers
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** Match the actual set number, never the position in a possibly sparse history. */
fun previousWorkoutSet(history: WorkoutExerciseHistory?, setIndex: Int): WorkoutSet? =
    history?.sets?.filter { it.isCompleted && it.setIndex == setIndex }?.singleOrNull()

fun previousWorkoutSet(history: WorkoutExerciseHistory?, current: WorkoutSet): WorkoutSet? =
    previousWorkoutSet(history, current.setIndex)?.takeIf {
        it.setType == current.setType && (it.dropParentSetId == null) == (current.dropParentSetId == null)
    }

fun precedingCompletedWorkoutSet(sets: List<WorkoutSet>, setIndex: Int): WorkoutSet? =
    sets.filter { it.isCompleted && it.setIndex < setIndex }.maxByOrNull { it.setIndex }

/** A suggestion contains editable values only. Completion, rest and identity are never copied. */
data class WorkoutSetDraftValues(
    val load: String,
    val reps: String,
    val duration: String,
    val rir: String,
    val loadState: LoadState?
)

fun workoutSetDraftValues(
    source: WorkoutSet,
    rawRecordType: String,
    inputUnit: MassUnit,
    allowedLoadStates: List<LoadState>,
    currentLoadState: LoadState?
): WorkoutSetDraftValues? {
    if (!source.isCompleted) return null
    val type = StrengthRecordType.fromId(rawRecordType.trim().lowercase())
    val state = source.loadState
    // Do not reinterpret assistance as added weight, or silently change an unavailable load mode.
    if (state != null && state != currentLoadState && state !in allowedLoadStates) return null
    val effectiveState = state ?: when (type) {
        StrengthRecordType.ASSISTED -> LoadState.ASSISTED
        StrengthRecordType.ADDED ->
            if (source.addedWeightKg > 0.0 || source.inputLoadValue != null) LoadState.ADDED_WEIGHT
            else LoadState.BODYWEIGHT
        StrengthRecordType.WEIGHT_REPS, StrengthRecordType.WEIGHT_TIME -> LoadState.EXTERNAL_LOAD
        else -> null
    }
    if (state == null && currentLoadState != null && currentLoadState != effectiveState &&
        effectiveState !in allowedLoadStates) return null
    val supportsLoad = type.hasMassColumn && effectiveState != LoadState.BODYWEIGHT
    val canonicalLoad = when (effectiveState) {
        LoadState.ASSISTED, LoadState.BAND_ASSISTED -> source.assistedWeightKg
        LoadState.ADDED_WEIGHT -> source.addedWeightKg
        else -> source.weightKg
    }
    val sourceValue = source.inputLoadValue?.takeIf { it.isFinite() && it >= 0.0 }
    val sourceUnit = source.inputLoadUnit
    val load = when {
        !supportsLoad -> ""
        sourceValue != null && sourceUnit != null ->
            WorkoutDisplayNumbers.decimal(MassUnit.convert(sourceValue, sourceUnit, inputUnit), false, 2)
        canonicalLoad.isFinite() && canonicalLoad > 0.0 -> WorkoutDisplayNumbers.decimal(inputUnit.fromKg(canonicalLoad), false, 2)
        else -> ""
    }
    return WorkoutSetDraftValues(
        load = load,
        reps = if (!type.timed) source.actualReps.takeIf { it >= 0 }?.toString().orEmpty() else "",
        duration = if (type.timed) source.durationSeconds.takeIf { it >= 0 }?.toString().orEmpty() else "",
        rir = if (!type.timed) source.rir?.toString().orEmpty() else "",
        loadState = state ?: effectiveState?.takeIf { it == currentLoadState || it in allowedLoadStates }
    )
}

/** Seed only untouched empty rows; saved entries and restored editor drafts always win. */
fun initialWorkoutSetSuggestion(
    current: WorkoutSet,
    previous: WorkoutSet?,
    recordType: String,
    unit: MassUnit,
    allowedLoadStates: List<LoadState>
): WorkoutSetDraftValues? {
    if (current.isCompleted || current.inputLoadValue != null || current.weightKg != 0.0 ||
        current.assistedWeightKg != 0.0 || current.addedWeightKg != 0.0 || current.actualReps != 0 ||
        current.durationSeconds != 0 || current.distanceMeters != 0.0 || current.rir != null) return null
    return previous?.let { workoutSetDraftValues(it, recordType, unit, allowedLoadStates, current.loadState) }
}

fun canRemoveWorkoutSet(sets: List<WorkoutSet>, set: WorkoutSet): Boolean =
    OrdinarySetRules.canRemove(sets.size, set.setIndex.toLong(), sets.minByOrNull { it.setIndex }?.id == set.id)

fun workoutSetReferenceLabel(source: WorkoutSet, rawRecordType: String, unit: MassUnit,
                             compact: Boolean = false): String {
    val values = workoutSetDraftValues(source, rawRecordType, unit, LoadState.entries, source.loadState)
        ?: return "비교할 완료 값 없음"
    val type = StrengthRecordType.fromId(rawRecordType.trim().lowercase())
    val loadLabel = when (values.loadState) {
        LoadState.BODYWEIGHT -> "체중"
        LoadState.ASSISTED -> "보조 "
        LoadState.BAND_ASSISTED -> "밴드 보조 "
        LoadState.ADDED_WEIGHT -> "추가 "
        LoadState.BAND_RESISTED -> "밴드 저항 "
        else -> ""
    }
    val load = if (!type.hasMassColumn) null
        else if (values.loadState == LoadState.BODYWEIGHT) loadLabel
        else loadLabel + if (values.load.isBlank()) "중량 미기록"
            else values.load + (if (compact) "" else " ") + unit.symbol()
    val performance = if (type.timed)
        "${values.duration.ifBlank { "—" }}초" else "${values.reps.ifBlank { "—" }}회"
    return listOfNotNull(load, performance,
        values.rir.takeIf { !compact && it.isNotBlank() }?.let { "RIR $it" })
        .joinToString(if (compact) " - " else " · ")
}

/** The same controls edit a draft on either host. Saving and completion stay with the editor. */
@Composable
fun WorkoutSetReference(
    set: WorkoutSet, previousSet: WorkoutSet?, previousDate: String, precedingSet: WorkoutSet?,
    recordType: String, inputUnit: MassUnit, allowedLoadStates: List<LoadState>, loadState: LoadState?,
    enabled: Boolean, onFill: (WorkoutSetDraftValues) -> Unit
) {
    fun editable(source: WorkoutSet) =
        workoutSetDraftValues(source, recordType, inputUnit, allowedLoadStates, loadState)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (previousSet != null)
            "지난 ${previousDate.ifBlank { "기록" }} - ${set.setIndex}세트 - " +
                workoutSetReferenceLabel(previousSet, recordType, inputUnit, compact = true)
            else "같은 번호·유형의 지난 완료 값이 없습니다.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, softWrap = false,
            modifier = Modifier.horizontalScroll(rememberScrollState())
                .testTag("workout-set-reference-${set.id}"))
        if (previousSet != null && editable(previousSet) == null) {
            Text("부하 방식이 달라 직접 입력해야 합니다.", style = MaterialTheme.typography.bodySmall)
        }
        val precedingDraft = precedingSet?.let { editable(it) }
        if (precedingDraft != null && precedingSet != null) {
            TextButton(onClick = { onFill(precedingDraft) }, enabled = enabled,
                modifier = Modifier.heightIn(min = FitnessSpacing.touch).testTag("workout-set-fill-preceding-${set.id}"),
                contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text("직전 ${precedingSet.setIndex}세트 값으로 채우기 · " +
                    workoutSetReferenceLabel(precedingSet, recordType, inputUnit),
                    style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
