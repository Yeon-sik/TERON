package com.yeonsik.fitness.shared.feature.workout.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import com.yeonsik.fitness.shared.core.ui.toNativeColor
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.delay
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.ComposeUIViewController
import com.yeonsik.fitness.shared.feature.exercise.model.LoadState
import com.yeonsik.fitness.shared.feature.exercise.model.BodyPart
import com.yeonsik.fitness.shared.feature.exercise.model.EquipmentType
import com.yeonsik.fitness.shared.feature.settings.IosDisplaySettings
import com.yeonsik.fitness.shared.feature.settings.IosFitnessTheme
import com.yeonsik.fitness.shared.feature.workout.model.*
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing
import com.yeonsik.fitnessapp.core.ui.FitnessSemanticStatus
import com.yeonsik.fitnessapp.core.ui.FitnessStatusBadge
import com.yeonsik.fitnessapp.feature.workout.ui.WorkoutNoteField
import platform.Foundation.NSBundle
import platform.UIKit.UIImage
import platform.UIKit.UIImageView
import platform.UIKit.UIViewContentMode
import platform.UIKit.UIViewController

fun iosExercisePart(bodyPart: String?): String =
    BodyPart.fromId(bodyPart)?.labelKo ?: bodyPart.orEmpty()

fun iosExerciseMetadata(bodyPart: String?, primaryPart: String?, equipment: String?, recordType: String): String =
    listOfNotNull(iosExercisePart(bodyPart), primaryPart, EquipmentType.fromId(equipment)?.labelKo ?: equipment,
        StrengthRecordType.fromId(recordType).label)
        .filter { it.isNotBlank() && it != "세부 부위 없음" }.distinct().joinToString(" · ")

fun iosElapsedLabel(seconds: Int): String =
    com.yeonsik.fitnessapp.feature.workout.ui.formatWorkoutElapsedSeconds(seconds)

fun iosSummarySet(id: String, index: Int, weightKg: Double?, inputWeight: Double?, unit: MassUnit?,
                  reps: Int?, rir: Int?, completed: Boolean, duration: Int?, distance: Double?, rest: Int?,
                  assistedKg: Double?, addedKg: Double?, loadState: String?, setType: String?,
                  dropParent: String?, storedVolumeKg: Double?) =
    WorkoutSet(id, index, weightKg ?: 0.0, reps ?: 0, rir, rest, completed, duration ?: 0, distance ?: 0.0,
        assistedKg ?: 0.0, addedKg ?: 0.0, LoadState.fromId(loadState), inputWeight, unit,
        WorkoutSetType.fromId(setType), dropParent, storedVolumeKg)

fun iosSummaryExercise(id: String, exerciseId: String, order: Int, name: String, bodyPart: String?,
                       primaryPart: String?, equipment: String?, recordType: String, laterality: String?,
                       implementMultiplier: Int, groupId: String?, groupType: String?, sets: List<WorkoutSet>): WorkoutSessionExercise {
    val completed = sets.filter { it.isCompleted }.map { set ->
        if (set.comparisonVolumeKg != null) set else set.copy(comparisonVolumeKg = StrengthSetRules.volume(
            recordType, set.loadState, set.weightKg, set.addedWeightKg, set.actualReps, laterality, implementMultiplier))
    }
    return WorkoutSessionExercise(id, exerciseId, order, name, BodyPart.fromId(bodyPart)?.labelKo ?: bodyPart.orEmpty(),
        EquipmentType.fromId(equipment)?.labelKo ?: equipment.orEmpty(), recordType, StrengthRecordType.fromId(recordType).label,
        null, completed.size, sets.size, completed,
        primarySubPart = primaryPart, totalVolumeKg = completed.sumOf { it.comparisonVolumeKg ?: 0.0 },
        supersetGroupId = groupId, groupType = WorkoutExerciseGroupType.fromId(groupType))
}

@Composable
private fun SummaryExerciseImage(exercise: WorkoutSessionExercise) {
    val path = remember(exercise.exerciseId) {
        exerciseImagePath(exercise.exerciseId)
    }
    val modifier = Modifier.size(72.dp)
    if (path == null) {
        FitnessStatusBadge(FitnessSemanticStatus.UNKNOWN, "운동 이미지 없음", modifier)
    } else {
        ExerciseImage(path, exercise.name, modifier)
    }
}

internal fun exerciseImagePath(id: String): String? =
    if (id.isBlank() || '/' in id) null else NSBundle.mainBundle.pathForResource(id, "png", "WorkoutSummary")

@Composable
internal fun ExerciseImage(path: String, name: String, modifier: Modifier,
                           background: Color = MaterialTheme.colorScheme.surface,
                           durations: List<Int> = emptyList()) {
    val image = remember(path) { UIImage.imageWithContentsOfFile(path) }
    val frames = remember(path, durations) {
        if (durations.size < 2 || image == null) emptyList() else {
            val root = path.substringBeforeLast('/')
            val file = path.substringAfterLast('/')
            val others = (1 until durations.size).mapNotNull { index ->
                UIImage.imageWithContentsOfFile("$root/Motion/$index/$file")
            }
            if (others.size == durations.size - 1) listOf(image) + others else emptyList()
        }
    }
    val frame = remember(frames) { mutableIntStateOf(0) }
    LaunchedEffect(frames, durations) {
        if (frames.size < 2) return@LaunchedEffect
        while (true) {
            delay(durations[frame.intValue].coerceAtLeast(1).toLong())
            frame.intValue = (frame.intValue + 1) % frames.size
        }
    }
    UIKitView(
        factory = { UIImageView().apply { contentMode = UIViewContentMode.UIViewContentModeScaleAspectFit } },
        update = {
            it.backgroundColor = background.toNativeColor()
            it.image = frames.getOrNull(frame.intValue) ?: image
        },
        modifier = modifier.semantics { contentDescription = "$name 운동 이미지" },
        properties = UIKitInteropProperties(interactionMode = null)
    )
}

fun iosWorkoutSnapshot(id: String, routineId: String?, title: String, startedAt: String, completedAt: String?,
                         durationSeconds: Int, exercises: List<WorkoutSessionExercise>, recent: List<WorkoutVolumePoint>,
                         previous: WorkoutRoutineComparison?, conditionNote: String): WorkoutSessionSnapshot {
    val totals = workoutRoutineTotals(exercises)
    val status = if (completedAt == null) "in_progress" else "completed"
    return WorkoutSessionSnapshot(id, title, status, startedAt, durationSeconds, exercises.sumOf { it.totalVolumeKg },
        exercises.sumOf { it.completedSetCount }, exercises, recent, routineId, previous, completedAt, totals, conditionNote)
}

fun iosPreviousRoutine(date: String, recordId: String, exercises: List<WorkoutSessionExercise>): WorkoutRoutineComparison {
    val totals = workoutRoutineTotals(exercises)
    return WorkoutRoutineComparison(date, exercises.sumOf { it.totalVolumeKg }, exercises.sumOf { it.completedSetCount }, totals, recordId)
}

fun makeWorkoutSummaryViewController(
    session: WorkoutSessionSnapshot,
    onExercise: (String) -> Unit,
    onRecords: () -> Unit,
    onSaveRoutine: (String) -> Unit
): UIViewController = ComposeUIViewController {
    IosFitnessTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(FitnessSpacing.page),
                verticalArrangement = Arrangement.spacedBy(FitnessSpacing.gap)) {
                CompletedWorkoutSummary(session, IosDisplaySettings.unit, onExercise, onRecords,
                    onSaveAsRoutine = { name, _ -> onSaveRoutine(name) },
                    conditionNote = { WorkoutNoteField("${session.recordId}:condition", "당일 컨디션", session.conditionNote,
                        "", "", true, onSave = { _, result -> result(false) }, tag = "workout-condition-note") },
                    exerciseImage = { SummaryExerciseImage(it) })
            }
        }
    }
}
