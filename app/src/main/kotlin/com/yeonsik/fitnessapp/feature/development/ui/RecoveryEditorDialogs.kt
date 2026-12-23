package com.yeonsik.fitnessapp.feature.development.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yeonsik.fitnessapp.core.ui.AppSpacing
import com.yeonsik.fitnessapp.core.ui.FitnessMealIcon
import com.yeonsik.fitnessapp.core.ui.FitnessRecoveryIcon
import com.yeonsik.fitness.shared.feature.development.DevelopmentEdits
import com.yeonsik.fitnessapp.data.AthleteDailyCheckIn
import com.yeonsik.fitnessapp.data.AthleteNutritionGoal

@Composable
internal fun RecoveryNutritionGoalEditorDialog(
    state: RecoveryEditorUiState,
    ownerId: String,
    actions: DevelopmentEditorActions
) {
    val ready = state as? RecoveryEditorUiState.Ready ?: return
    if (ready.ownerId != ownerId || ready.editor != RecoveryEditorKind.NUTRITION_GOAL) return

    val current = ready.nutritionGoal
    var phase by rememberSaveable(ready.requestId, "phase") {
        mutableStateOf(current?.phase ?: AthleteNutritionGoal.PHASE_MAINTENANCE)
    }
    var calories by rememberSaveable(ready.requestId, "calories") {
        mutableStateOf(current?.caloriesKcal?.toString().orEmpty())
    }
    var protein by rememberSaveable(ready.requestId, "protein") {
        mutableStateOf(current?.proteinGrams?.toString().orEmpty())
    }
    var carbs by rememberSaveable(ready.requestId, "carbs") {
        mutableStateOf(current?.carbsGrams?.toString().orEmpty())
    }
    var fat by rememberSaveable(ready.requestId, "fat") {
        mutableStateOf(current?.fatGrams?.toString().orEmpty())
    }
    var fiber by rememberSaveable(ready.requestId, "fiber") {
        mutableStateOf(current?.fiberGrams?.toString().orEmpty())
    }
    var sodium by rememberSaveable(ready.requestId, "sodium") {
        mutableStateOf(current?.sodiumMg?.toString().orEmpty())
    }
    var water by rememberSaveable(ready.requestId, "water") {
        mutableStateOf(current?.waterMl?.toString().orEmpty())
    }
    var phaseExpanded by rememberSaveable(ready.requestId, "phase-expanded") { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = actions::dismissRecovery,
        icon = { Icon(FitnessMealIcon, null) },
        title = { Text("영양·단백질 기준") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.small)
            ) {
                Text(
                    "직접 정한 하루 기준을 저장해요. 홈의 단백질 표시에도 사용해요.",
                    style = MaterialTheme.typography.bodySmall
                )
                androidx.compose.foundation.layout.Box {
                    OutlinedButton(onClick = { phaseExpanded = true }) {
                        Text("단계 · ${AthleteNutritionGoal.phaseLabel(phase)}")
                    }
                    DropdownMenu(
                        expanded = phaseExpanded,
                        onDismissRequest = { phaseExpanded = false }
                    ) {
                        AthleteNutritionGoal.PHASES.forEach { value ->
                            DropdownMenuItem(
                                text = { Text(AthleteNutritionGoal.phaseLabel(value)) },
                                onClick = {
                                    phase = value
                                    phaseExpanded = false
                                }
                            )
                        }
                    }
                }
                GoalNumberField("열량 kcal", calories) { calories = it }
                GoalNumberField("단백질 g", protein) { protein = it }
                GoalNumberField("탄수화물 g", carbs) { carbs = it }
                GoalNumberField("지방 g", fat) { fat = it }
                GoalNumberField("식이섬유 g", fiber) { fiber = it }
                GoalNumberField("나트륨 mg", sodium) { sodium = it }
                GoalNumberField("수분 목표 ml", water) { water = it }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                try {
                    actions.saveNutritionGoal(
                        AthleteNutritionGoal(
                            phase,
                            calories.requiredPositiveDouble("열량"),
                            protein.requiredPositiveDouble("단백질"),
                            carbs.requiredPositiveDouble("탄수화물"),
                            fat.requiredPositiveDouble("지방"),
                            fiber.requiredPositiveDouble("식이섬유"),
                            sodium.requiredPositiveDouble("나트륨"),
                            water.requiredPositiveInt("수분 목표")
                        )
                    )
                } catch (error: IllegalArgumentException) {
                    actions.notify(error.message ?: "영양 목표를 저장하지 못했습니다.")
                }
            }) { Text("저장") }
        },
        dismissButton = {
            TextButton(onClick = actions::dismissRecovery) { Text("취소") }
        }
    )
}

@Composable
internal fun RecoveryCheckInEditorDialog(
    state: RecoveryEditorUiState,
    ownerId: String,
    actions: DevelopmentEditorActions
) {
    val ready = state as? RecoveryEditorUiState.Ready ?: return
    if (ready.ownerId != ownerId || ready.editor != RecoveryEditorKind.CHECK_IN) return

    val current = ready.checkIn
    var water by rememberSaveable(ready.requestId, "check-in-water") {
        mutableStateOf(current.waterMl.toString())
    }
    var readiness by rememberSaveable(ready.requestId, "check-in-readiness") {
        mutableStateOf(current.trainingReadinessScore?.toString().orEmpty())
    }

    AlertDialog(
        onDismissRequest = actions::dismissRecovery,
        icon = { Icon(FitnessRecoveryIcon, null) },
        title = { Text("수분·운동 준비도 · ${ready.date}") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.small)
            ) {
                Text(
                    "점수는 선택 사항이에요. 비워두면 기록하지 않아요.",
                    style = MaterialTheme.typography.bodySmall
                )
                GoalNumberField("수분 섭취 ml", water) { water = it }
                GoalNumberField("운동 준비도 1~5(선택)", readiness) { readiness = it }
                Text("운동 준비도는 1에 가까울수록 준비가 덜 된 상태, 5에 가까울수록 충분히 준비된 상태예요.",
                    style = MaterialTheme.typography.bodySmall)
                Text("이전 건강 기록 · 읽기 전용", style = MaterialTheme.typography.titleSmall)
                Text("수면 ${current.sleepHours ?: "미기록"} · 에너지 ${current.energyScore ?: "미기록"} · 허기 ${current.hungerScore ?: "미기록"} · 소화 ${current.digestionScore ?: "미기록"}")
                if (current.note.isNotBlank()) Text(current.note)
                com.yeonsik.fitnessapp.integration.healthtrace.HealthOwnershipActions()
            }
        },
        confirmButton = {
            TextButton(onClick = {
                try {
                    val edit = DevelopmentEdits.checkIn(water, readiness)
                    actions.saveRecoveryCheckIn(
                        AthleteDailyCheckIn(
                            current.id,
                            ready.date,
                            edit.waterMl,
                            current.sleepHours,
                            current.energyScore,
                            current.hungerScore,
                            current.digestionScore,
                            edit.readiness,
                            current.note
                        )
                    )
                } catch (error: IllegalArgumentException) {
                    actions.notify(error.message ?: "회복 체크인을 저장하지 못했습니다.")
                }
            }) { Text("저장") }
        },
        dismissButton = {
            TextButton(onClick = actions::dismissRecovery) { Text("취소") }
        }
    )
}

@Composable
private fun GoalNumberField(label: String, value: String, onValueChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true
    )
}

private fun String.requiredPositiveDouble(label: String): Double {
    val value = trim().toDoubleOrNull()
        ?: throw IllegalArgumentException("$label 목표를 숫자로 입력해 주세요.")
    if (!value.isFinite() || value <= 0.0) {
        throw IllegalArgumentException("$label 목표는 0보다 커야 합니다.")
    }
    return value
}

private fun String.requiredPositiveInt(label: String): Int {
    val value = trim().toIntOrNull()
        ?: throw IllegalArgumentException("$label 목표를 숫자로 입력해 주세요.")
    if (value <= 0) throw IllegalArgumentException("$label 목표는 0보다 커야 합니다.")
    return value
}
