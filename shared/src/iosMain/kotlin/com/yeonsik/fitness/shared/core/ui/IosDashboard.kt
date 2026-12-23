@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.yeonsik.fitness.shared.core.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeUIViewController
import com.yeonsik.fitness.shared.feature.body.ui.allRecordedWeights
import com.yeonsik.fitness.shared.feature.memo.MemoRecord
import com.yeonsik.fitnessapp.feature.home.model.HomeRecordIndex
import com.yeonsik.fitnessapp.feature.workout.model.SummaryMuscle
import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate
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
    val local: List<MemoRecord>,
    val remote: List<MemoRecord>,
    val muscles: Map<String, List<SummaryMuscle>>,
    val weightRevision: Int
)

class IosDashboard(initial: DashboardSnapshot) {
    private var state by mutableStateOf(initial)
    fun update(snapshot: DashboardSnapshot) { state = snapshot }

    fun controller(home: Boolean, openRecords: (String) -> Unit, navigate: (String) -> Unit): UIViewController = ComposeUIViewController {
        IosFitnessTheme {
            val volume = WorkoutDisplayNumbers.withUnit(state.volumeKg, IosDisplaySettings.unit)
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(FitnessSpacing.page),
                    verticalArrangement = Arrangement.spacedBy(FitnessSpacing.gap)
                ) {
                    if (home) {
                        TodayDashboard(state, navigate, openRecords)
                    } else {
                        FitnessDashboard(state, volume, navigate)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TodayDashboard(
    state: DashboardSnapshot, navigate: (String) -> Unit, openRecords: (String) -> Unit
) {
    var retry by remember { mutableIntStateOf(0) }
    val weights by produceState<Result<List<MemoRecord>>?>(null, state.day, state.weightRevision, retry) {
        value = null
        value = try {
            Result.success(allRecordedWeights())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }
    val index = remember(state, weights) {
        HomeRecordIndex(state.local + weights?.getOrNull().orEmpty(), state.remote,
            state.muscles, LocalDate.parse(state.day))
    }
    val unit = IosDisplaySettings.unit
    val hero = remember(index, unit, weights) {
        val input = index.todayInput(state.strengthTitle != null || state.activeCardio)
        val status = homeTodayHeroStatus(input, unit)
        // A failed or pending local read must not masquerade as a missing weigh-in.
        if (weights?.isSuccess == true) status else {
            val label = if (weights == null) "확인 중" else "확인 실패"
            status.copy(domains = status.domains.map {
                if (it.key != "body") it else HomeHeroDomainStatus("body", "체중", label, null,
                    false, label, completionDescription = label)
            })
        }
    }
    var offset by remember(index) { mutableIntStateOf(0) }
    val page = remember(index, offset, weights) {
        val id = HomeActivityRequestIdentity("ios-local", state.day, offset)
        val window = index.window(offset)
        when {
            weights == null -> HomeActivityUiState.Loading(id)
            weights?.isFailure == true -> HomeActivityUiState.Error(id, "체중 기록 조회 실패")
            window == null -> HomeActivityUiState.Empty(id)
            else -> HomeActivityUiState.Ready(id, window, index.cells(window))
        }
    }
    var selected by remember(page) { mutableStateOf<String?>(null) }
    fun goToPage(target: Int) {
        offset = index.window(target)?.pageOffset ?: 0
    }
    HomeContent(
        heroStatus = hero,
        onRetry = { retry++ },
        onStrength = { navigate(if (state.strengthTitle != null) "resume" else "strength") },
        onCardio = { navigate("cardio") },
        onMeal = { openRecords(state.day) },
        mealHint = "조회 전용",
        onWeight = { navigate("weight") },
        activityState = page,
        activityDayDetails = selected?.let {
            HomeActivityDayDetailsUiState.Ready("ios-local", index.details(it))
        } ?: HomeActivityDayDetailsUiState.Idle,
        preferredMassUnit = unit,
        onActivityPrevious = { goToPage(offset + 1) },
        onActivityNext = { goToPage(offset - 1) },
        onActivitySelectPage = ::goToPage,
        onActivityRetry = { retry++ },
        onActivityDateSelected = { selected = it },
        onActivityOpenRecords = openRecords,
        previewSheet = { dismiss, content ->
            ModalBottomSheet(
                onDismissRequest = dismiss,
                containerColor = MaterialTheme.colorScheme.surface,
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ) {
                Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = FitnessSpacing.page, vertical = FitnessSpacing.gap)) {
                    content()
                }
            }
        }
    )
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
