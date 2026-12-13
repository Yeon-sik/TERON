@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.yeonsik.fitness.shared.core.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeUIViewController
import com.yeonsik.fitness.shared.feature.body.ui.rememberWeightToday
import com.yeonsik.fitness.shared.feature.settings.IosDisplaySettings
import com.yeonsik.fitness.shared.feature.settings.IosFitnessTheme
import com.yeonsik.fitness.shared.feature.workout.ui.WorkoutDisplayNumbers
import com.yeonsik.fitnessapp.core.ui.*
import com.yeonsik.fitnessapp.feature.home.ui.*
import com.yeonsik.fitnessapp.feature.workout.ui.WorkoutOverviewAction
import com.yeonsik.fitnessapp.feature.workout.ui.WorkoutOverviewHeading
import platform.UIKit.UIViewController

class NativeFitnessPalette(dark: Boolean) {
    val background = if (dark) FitnessComposeTokens.COLOR_D_BACKGROUND else FitnessComposeTokens.COLOR_BACKGROUND
    val surface = if (dark) FitnessComposeTokens.COLOR_D_SURFACE else FitnessComposeTokens.COLOR_SURFACE
    val action = FitnessComposeTokens.COLOR_BRAND_BLUE
    val onAction = if (dark) FitnessComposeTokens.COLOR_D_ON_PASTEL_BLUE else FitnessComposeTokens.COLOR_BLUE_INK
    val muted = if (dark) FitnessComposeTokens.COLOR_D_MUTED else FitnessComposeTokens.COLOR_MUTED
}

data class DashboardSnapshot(
    val day: String,
    val strengthTitle: String?,
    val activeCardio: Boolean,
    val completed: Int,
    val sets: Int,
    val volumeKg: Double,
    val meals: Int,
    val protein: String,
    val remoteWeight: Boolean,
    val weightRevision: Int
)

class IosDashboard(initial: DashboardSnapshot) {
    private var state by mutableStateOf(initial)
    fun update(snapshot: DashboardSnapshot) { state = snapshot }

    fun controller(home: Boolean, navigate: (String) -> Unit): UIViewController = ComposeUIViewController {
        IosFitnessTheme {
            val volume = WorkoutDisplayNumbers.withUnit(state.volumeKg, IosDisplaySettings.unit)
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(FitnessSpacing.page),
                    verticalArrangement = Arrangement.spacedBy(FitnessSpacing.gap)
                ) {
                    if (home) {
                        var retry by remember { mutableIntStateOf(0) }
                        val weight = rememberWeightToday(state.day, retry + state.weightRevision)
                        TodayDashboard(state, weight, volume, navigate) { retry++ }
                    } else {
                        FitnessDashboard(state, volume, navigate)
                    }
                }
            }
        }
    }
}

@Composable
private fun TodayDashboard(
    state: DashboardSnapshot, weight: Result<Boolean>?, volume: String, navigate: (String) -> Unit,
    retry: () -> Unit
) {
    val done = state.completed > 0
    val active = state.strengthTitle != null || state.activeCardio
    val workout = when {
        active -> "진행 중"
        done -> "완료"
        else -> "아직"
    }
    val weighed = state.remoteWeight || weight?.getOrNull() == true
    val weightValue = when {
        weighed -> "완료"
        weight == null -> "확인 중"
        weight.isFailure -> "확인 실패"
        else -> "아직"
    }
    val status = HomeTodayHeroStatus(
        listOf(
            HomeHeroDomainStatus("workout", "운동", workout,
                if (state.sets > 0) volume else if (done) "${state.completed}건" else null, done, workout),
            HomeHeroDomainStatus("meal", "식단", state.protein, "Memo 조회", state.meals > 0,
                "${state.meals}끼, ${state.protein}", mealCount = state.meals),
            HomeHeroDomainStatus("body", "체중", weightValue, null, weighed, weightValue)
        ), active
    )
    Spacer(Modifier.height(12.dp))
    Text("오늘 상태", style = MaterialTheme.typography.titleLarge)
    Surface(shape = FitnessShape.hero, color = MaterialTheme.colorScheme.primary) {
        HomeHeroContent(status, mealCriterion = "식단 기록")
    }
    if (weight?.isFailure == true) {
        TextButton(retry) { Text("체중 기록 다시 불러오기") }
    }
    if (active) {
        Button({ navigate(if (state.activeCardio) "cardio" else "resume") }, Modifier.fillMaxWidth()) {
            Text("진행 중 운동 계속")
        }
    }
    Spacer(Modifier.height(8.dp))
    Text("빠른 이동", style = MaterialTheme.typography.titleLarge)
    Surface(shape = FitnessShape.card) {
        Row {
            QuickAction("무산소", FitnessStrengthIcon, Modifier.weight(1f)) { navigate("strength") }
            QuickAction("유산소", FitnessCardioIcon, Modifier.weight(1f)) { navigate("cardio") }
        }
    }
    MealPlaceholder("식단")
    QuickAction("체중", FitnessBodyMetricIcon, Modifier.fillMaxWidth()) { navigate("weight") }
    TodayRecords(state, volume) { navigate("records") }
}

@Composable
private fun QuickAction(label: String, icon: ImageVector, modifier: Modifier, open: () -> Unit) {
    Surface(onClick = open, modifier = modifier.entry(label, label, open), shape = FitnessShape.card) {
        Row(Modifier.heightIn(min = 64.dp).padding(18.dp, 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.titleMedium)
        }
    }
}

// Expose one named action to VoiceOver even when the card also contains supporting text.
private fun Modifier.entry(id: String, label: String, open: () -> Unit) = clearAndSetSemantics {
    testTag = id
    role = Role.Button
    contentDescription = label
    onClick { open(); true }
}

@Composable
private fun FitnessDashboard(state: DashboardSnapshot, volume: String, navigate: (String) -> Unit) {
    Text("피트니스", style = MaterialTheme.typography.headlineLarge)
    Text(state.day, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(1.dp))
    WorkoutOverviewHeading("운동 기록")
    OutlinedButton({ navigate("daily") }, Modifier.fillMaxWidth()) { Text("하루 운동 기록·건강 데이터") }
    state.strengthTitle?.let { title ->
        WorkoutOverviewAction(title, "진행 중 · 이어하기", FitnessStrengthIcon, { navigate("resume") },
            "resume", Modifier.entry("resume-workout", "진행 중 운동 계속, $title") { navigate("resume") }, true)
    }
    WorkoutOverviewAction("무산소 운동", "루틴 선택 · 자유 운동", FitnessStrengthIcon, { navigate("strength") },
        "strength", Modifier.entry("무산소 운동", "무산소 운동") { navigate("strength") })
    val cardio = if (state.activeCardio) "유산소 운동 계속" else "유산소 운동"
    WorkoutOverviewAction(cardio, if (state.activeCardio) "진행 중 · 이어하기" else "종목 선택 · 실내/실외",
        FitnessCardioIcon, { navigate("cardio") }, "cardio",
        Modifier.entry("fitness-cardio", cardio) { navigate("cardio") }, state.activeCardio)
    WorkoutOverviewHeading("생활 기록")
    WorkoutOverviewAction("체중 기록", "오늘 체중 입력", FitnessBodyMetricIcon, { navigate("weight") },
        "weight", Modifier.entry("체중 기록", "체중 기록") { navigate("weight") })
    MealPlaceholder("식단 기록")
    TodayRecords(state, volume) { navigate("records") }
}

@Composable
private fun MealPlaceholder(label: String) {
    Surface(shape = FitnessShape.card, modifier = Modifier.fillMaxWidth().clearAndSetSemantics {
        role = Role.Button
        contentDescription = label
        stateDescription = "입력 비활성 · 기록 탭에서 조회"
        disabled()
    }) {
        Row(Modifier.heightIn(min = 64.dp).padding(18.dp, 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(FitnessMealIcon, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary.copy(alpha = .6f))
            Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text("조회 전용", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun TodayRecords(state: DashboardSnapshot, volume: String, open: () -> Unit) {
    WorkoutOverviewHeading("오늘 기록")
    Surface(onClick = open, shape = FitnessShape.card, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(FitnessSpacing.card), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("운동 ${state.completed}건", style = MaterialTheme.typography.titleMedium)
            Text("완료 ${state.sets}세트 · 총 볼륨 $volume", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
