package com.yeonsik.fitnessapp.feature.development.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.saveable.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import com.yeonsik.fitness.shared.feature.development.DevelopmentEdits
import com.yeonsik.fitness.shared.feature.development.TrainingTarget
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitness.shared.feature.body.model.BodyProfile
import com.yeonsik.fitnessapp.development.DevelopmentGoal
import com.yeonsik.fitnessapp.BuildConfig
import com.yeonsik.fitnessapp.cardio.*
import com.yeonsik.fitnessapp.config.*
import com.yeonsik.fitnessapp.core.account.*
import com.yeonsik.fitnessapp.core.ui.*
import com.yeonsik.fitnessapp.data.*
import com.yeonsik.fitnessapp.development.DevelopmentInsight
import com.yeonsik.fitness.shared.feature.cardio.model.*
import com.yeonsik.fitnessapp.feature.cardio.ui.*
import com.yeonsik.fitnessapp.feature.development.ui.*
import com.yeonsik.fitnessapp.feature.exercise.ui.*
import com.yeonsik.fitnessapp.feature.home.ui.*
import com.yeonsik.fitnessapp.feature.meal.ui.*
import com.yeonsik.fitnessapp.feature.routine.ui.*
import com.yeonsik.fitnessapp.feature.supplement.ui.*
import com.yeonsik.fitness.shared.feature.workout.model.*
import com.yeonsik.fitnessapp.feature.workout.ui.*
import com.yeonsik.fitnessapp.state.FitnessScreen
import com.yeonsik.fitnessapp.ui.*
import kotlinx.coroutines.delay
import java.time.LocalDate

interface DevelopmentScreenActions {
    fun showBodyProfile()
    fun showGoal()
    fun showNutritionGoal()
    fun showRecoveryCheckIn()
    fun openInsightAction(insight: DevelopmentInsight)
    fun refresh() {}
    fun openExerciseRecord(recordId: String, exerciseOccurrenceId: String) {}
    fun openRoutine(routineId: String?) {}
    fun followExercises(keys: List<String>) {}
    fun startSuggestedWorkout(proposal: WorkoutSetCountProposal) {}
    fun openMeals() {}
    fun requestPaperAdvice() {}
}

private val reportLoadingMessages = listOf(
    "최근 기록을 정리하고 있어요",
    "운동·체중·회복 데이터를 확인하고 있어요",
    "발전 상태를 계산하고 있어요"
)

@Composable
internal fun DevelopmentScreen(
    state: DevelopmentUiState,
    paperAdviceState: PaperAdviceUiState,
    ownerId: String,
    unit: MassUnit,
    actions: DevelopmentScreenActions,
    startingWorkout: Boolean = false
) {
    val ready = state as? DevelopmentUiState.Ready
    if (ready == null || ready.ownerId != ownerId) {
        FitnessHeader("발전", "기록을 바탕으로 다음 할 일을 정리해요")
        val error = state as? DevelopmentUiState.Error
        if (error != null && error.ownerId == ownerId) {
            FitnessStatusMessage(FitnessSemanticStatus.ERROR, "기록을 불러오지 못했어요", error.message)
            FitnessOutlinedButton(actions::refresh, Modifier.fillMaxWidth()) { Text("다시 불러오기") }
        } else {
            OrbLoadingStatus(reportLoadingMessages)
        }
        return
    }
    DevelopmentOverviewContent(ready, paperAdviceState, unit, actions, startingWorkout = startingWorkout)
}

interface DevelopmentEditorActions {
    fun saveProfile(
        profile: BodyProfile?,
        weightRecordId: String?,
        date: String,
        weightKg: Double?,
        memo: String
    )

    fun saveGoal(goal: DevelopmentGoal)
    fun saveNutritionGoal(goal: AthleteNutritionGoal)
    fun saveRecoveryCheckIn(checkIn: AthleteDailyCheckIn)
    fun dismiss()
    fun dismissRecovery()
    fun notify(message: String)
}

@Composable
fun DevelopmentProfileEditorDialog(
    state: DevelopmentProfileEditorUiState,
    ownerId: String,
    unit: MassUnit,
    actions: DevelopmentEditorActions
) {
    val ready = state as? DevelopmentProfileEditorUiState.Ready
    if (ready == null || ready.ownerId != ownerId) return

    val editor = ready.editor
    var height by rememberSaveable(ready.requestId) {
        mutableStateOf(editor.profile?.heightCm?.toString() ?: "")
    }
    var weight by rememberSaveable(ready.requestId) {
        mutableStateOf(DevelopmentEdits.inputWeight(editor.weightKg, unit))
    }

    AlertDialog(
        onDismissRequest = actions::dismiss,
        title = { Text("바디 정보 수정") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                OutlinedTextField(
                    value = height,
                    onValueChange = { height = it },
                    label = { Text("키 cm") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = weight,
                    onValueChange = { weight = it },
                    label = { Text("오늘 체중 ${unit.symbol()}") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                try {
                    val edit = DevelopmentEdits.profile(height, weight, unit, editor.weightKg)
                    actions.saveProfile(
                        edit.profile, editor.weightRecordId, ready.date, edit.weightKg, editor.weightMemo
                    )
                } catch (error: IllegalArgumentException) {
                    actions.notify(error.message ?: "바디 정보를 저장하지 못했습니다.")
                }
            }) { Text("저장") }
        },
        dismissButton = { TextButton(onClick = actions::dismiss) { Text("취소") } }
    )
}

@Composable
fun DevelopmentGoalEditorDialog(
    state: DevelopmentGoalEditorUiState,
    ownerId: String,
    today: String,
    actions: DevelopmentEditorActions
) {
    val ready = state as? DevelopmentGoalEditorUiState.Ready
    if (ready == null || ready.ownerId != ownerId) return

    val currentGoal = ready.goal
    var objective by rememberSaveable(ready.requestId) {
        mutableStateOf(
            if (currentGoal.isConfigured()) currentGoal.objective
            else DevelopmentGoal.OBJECTIVE_MUSCLE_GAIN
        )
    }
    var focus by rememberSaveable(ready.requestId) {
        mutableStateOf(
            if (currentGoal.isConfigured()) currentGoal.focusBodyPart
            else DevelopmentGoal.BODY_PART_CHEST
        )
    }
    var weekly by rememberSaveable(ready.requestId) {
        mutableStateOf(currentGoal.weeklySessionsTarget?.toString() ?: "3")
    }
    var objectiveExpanded by remember { mutableStateOf(false) }
    var focusExpanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = actions::dismiss,
        title = { Text("발전 목표 수정") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                Box {
                    OutlinedButton(onClick = { objectiveExpanded = true }) {
                        Text("목표 · ${DevelopmentGoal.objectiveLabelKo(objective)}")
                    }
                    DropdownMenu(
                        expanded = objectiveExpanded,
                        onDismissRequest = { objectiveExpanded = false }
                    ) {
                        DevelopmentEdits.objectives.forEach { (code, label) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = {
                                    objective = code
                                    objectiveExpanded = false
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = weekly,
                    onValueChange = { weekly = it },
                    label = { Text("주간 운동 목표 1~7회") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Box {
                    OutlinedButton(onClick = { focusExpanded = true }) {
                        Text("집중 부위 · ${DevelopmentGoal.bodyPartLabelKo(focus)}")
                    }
                    DropdownMenu(
                        expanded = focusExpanded,
                        onDismissRequest = { focusExpanded = false }
                    ) {
                        DevelopmentEdits.parts.forEach { (code, label) ->
                            DropdownMenuItem(
                                text = { Text(label) },
                                onClick = {
                                    focus = code
                                    focusExpanded = false
                                }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                try {
                    val previous = if (currentGoal.isConfigured()) {
                        TrainingTarget(currentGoal.objective, currentGoal.weeklySessionsTarget,
                            currentGoal.focusBodyPart, currentGoal.effectiveFrom)
                    } else null
                    val edit = DevelopmentEdits.target(previous, today, objective, weekly, focus)
                    actions.saveGoal(DevelopmentGoal(
                        edit.objective, edit.sessions, edit.focus, edit.effectiveFrom, "", ""
                    ))
                } catch (error: IllegalArgumentException) {
                    actions.notify(error.message ?: "발전 목표를 저장하지 못했습니다.")
                }
            }) { Text("저장") }
        },
        dismissButton = { TextButton(onClick = actions::dismiss) { Text("취소") } }
    )
}

