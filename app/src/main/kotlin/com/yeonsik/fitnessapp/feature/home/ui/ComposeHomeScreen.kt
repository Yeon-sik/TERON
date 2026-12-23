package com.yeonsik.fitnessapp.feature.home.ui

import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kashif_e.backdrop.backdrops.layerBackdrop
import com.kashif_e.backdrop.backdrops.rememberLayerBackdrop
import com.kashif_e.backdrop.drawBackdrop
import com.kashif_e.backdrop.effects.blur
import com.kashif_e.backdrop.effects.lens
import com.kashif_e.backdrop.highlight.Highlight
import com.yeonsik.fitnessapp.core.ui.FitnessCard
import com.yeonsik.fitnessapp.core.ui.FitnessShape
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing
import com.yeonsik.fitnessapp.core.ui.TopLevelEntranceContent
import com.yeonsik.fitnessapp.core.ui.TopLevelEntranceState
import com.yeonsik.fitnessapp.core.ui.rememberTopLevelEntranceMotion
import com.yeonsik.fitnessapp.core.ui.rememberTopLevelEntranceState
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitnessapp.state.FitnessScreen

interface HomeScreenActions {
    fun continueWorkout()
    fun navigate(screen: FitnessScreen)
    fun showBodyMetric()
    fun openMealManagement(date: String, returnScreen: FitnessScreen)
}

@Composable
internal fun HomeDestination(
    homeState: HomeUiState,
    ownerId: String,
    today: String,
    actions: HomeScreenActions,
    activityState: HomeActivityUiState = HomeActivityUiState.Idle,
    onActivityPrevious: () -> Unit = {},
    onActivityNext: () -> Unit = {},
    onActivitySelectPage: (Int) -> Unit = {},
    onActivityRetry: () -> Unit = {},
    activityDayDetails: HomeActivityDayDetailsUiState = HomeActivityDayDetailsUiState.Idle,
    onActivityDateSelected: (String) -> Unit = {},
    onActivityOpenRecords: (String) -> Unit = {},
    entranceState: TopLevelEntranceState = rememberTopLevelEntranceState("HOME"),
    preferredMassUnit: MassUnit = MassUnit.KG,
    entranceToken: Long? = null,
    isActualActive: Boolean = true,
    onRetry: () -> Unit = {}
) {
    val ready = (homeState as? HomeUiState.Ready)?.takeIf {
        it.snapshot.ownerId == ownerId && it.snapshot.today == today
    }
    val failed = homeState is HomeUiState.Error && homeState.ownerId == ownerId &&
        (homeState.date == null || homeState.date == today)
    val entrance = rememberTopLevelEntranceMotion(
        entranceState, entranceToken, isActualActive, contentReady = ready != null || failed
    )
    if (ready == null && !failed) {
        LoadingHome()
        return
    }

    val context = LocalContext.current
    val highContrast = Build.VERSION.SDK_INT >= 36 &&
        context.getSystemService(AccessibilityManager::class.java)
            ?.isHighContrastTextEnabled == true
    val useGlass = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !highContrast
    val heroStatus = ready?.snapshot?.let { homeTodayHeroStatus(it, preferredMassUnit) }

    HomeContent(
        heroStatus = heroStatus, onRetry = onRetry,
        onStrength = { actions.navigate(FitnessScreen.STRENGTH) },
        onCardio = { actions.navigate(FitnessScreen.CARDIO) },
        onMeal = { actions.openMealManagement(today, FitnessScreen.HOME) },
        onWeight = actions::showBodyMetric,
        activityState = activityState.takeIf { it.identity?.ownerId == ownerId && it.identity?.today == today }
            ?: HomeActivityUiState.Idle,
        activityDayDetails = activityDayDetails,
        preferredMassUnit = preferredMassUnit,
        onActivityPrevious = onActivityPrevious,
        onActivityNext = onActivityNext,
        onActivitySelectPage = onActivitySelectPage,
        onActivityRetry = onActivityRetry,
        onActivityDateSelected = onActivityDateSelected,
        onActivityOpenRecords = onActivityOpenRecords,
        section = { order, content -> TopLevelEntranceContent(entrance, order, content = content) },
        panel = { modifier, content ->
            if (useGlass) HomeGlassPanel(modifier) { content() }
            else FitnessCard(modifier) { content() }
        }
    )
}

@Composable
private fun HomeGlassPanel(modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = FitnessShape.card
    val source = Brush.linearGradient(listOf(colors.surface, colors.surfaceContainerHigh))
    val tint = colors.surface.copy(alpha = 0.28f)
    // The navigation backdrop captures the whole page for the bottom bar. This local source
    // is drawn first so a Home panel never samples itself from that parent layer.
    val backdrop = rememberLayerBackdrop()
    val fullEffects = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    Box(modifier.clip(shape)) {
        Box(Modifier.matchParentSize().layerBackdrop(backdrop).background(source))
        Box(
            Modifier.drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    blur(5.dp.toPx())
                    if (fullEffects) {
                        lens(
                            3.dp.toPx(),
                            5.dp.toPx()
                        )
                    }
                },
                highlight = {
                    Highlight.Plain.copy(alpha = 0.35f)
                },
                onDrawSurface = { drawRect(tint) }
            ).matchParentSize()
        )
        content()
    }
}

@Composable
private fun LoadingHome() {
    Column(Modifier.fillMaxWidth().padding(vertical = FitnessSpacing.section)) {
        Text(
            "오늘 상태를 불러오는 중입니다.",
            modifier = Modifier.padding(top = FitnessSpacing.small),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
