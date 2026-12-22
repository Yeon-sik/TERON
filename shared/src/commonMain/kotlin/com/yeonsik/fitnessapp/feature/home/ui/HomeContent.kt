package com.yeonsik.fitnessapp.feature.home.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yeonsik.fitnessapp.core.ui.FitnessCard
import com.yeonsik.fitnessapp.core.ui.FitnessStrengthIcon
import com.yeonsik.fitnessapp.core.ui.FitnessCardioIcon
import com.yeonsik.fitnessapp.core.ui.FitnessBodyMetricIcon
import com.yeonsik.fitnessapp.core.ui.FitnessMealIcon
import com.yeonsik.fitnessapp.core.ui.FitnessSection
import com.yeonsik.fitnessapp.core.ui.FitnessShape
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit

/** Hosts supply navigation, surfaces and transitions. The order and interactive content live here. */
@Composable
fun HomeContent(
    heroStatus: HomeTodayHeroStatus?,
    onRetry: () -> Unit,
    onStrength: () -> Unit,
    onCardio: () -> Unit,
    onMeal: () -> Unit,
    onWeight: () -> Unit,
    activityState: HomeActivityUiState,
    activityDayDetails: HomeActivityDayDetailsUiState,
    preferredMassUnit: MassUnit,
    onActivityPrevious: () -> Unit,
    onActivityNext: () -> Unit,
    onActivitySelectPage: (Int) -> Unit,
    onActivityRetry: () -> Unit,
    onActivityDateSelected: (String) -> Unit,
    onActivityOpenRecords: (String) -> Unit,
    mealHint: String? = null,
    previewSheet: HomePreviewSheet? = null,
    section: @Composable (Int, @Composable () -> Unit) -> Unit = { _, content -> content() },
    panel: @Composable (Modifier, @Composable () -> Unit) -> Unit = { modifier, content ->
        FitnessCard(modifier) { content() }
    }
) {
    Column(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(FitnessSpacing.gap)
    ) {
        section(0) {
            FitnessSection("오늘 상태") {
                if (heroStatus != null) HomeHeroCard(heroStatus)
                else HomeStatusError(onRetry)
            }
        }
        section(1) {
            FitnessSection("빠른 이동") {}
        }
        section(2) {
            panel(Modifier.fillMaxWidth().testTag("home-quick-workout")) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    QuickItem("무산소", FitnessStrengthIcon, onStrength,
                        Modifier.weight(1f).testTag("home-quick-strength"))
                    Box(Modifier.width(1.dp).height(36.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)))
                    QuickItem("유산소", FitnessCardioIcon, onCardio,
                        Modifier.weight(1f).testTag("home-quick-cardio"))
                }
            }
        }
        section(3) {
            panel(Modifier.fillMaxWidth()) {
                QuickItem("식단", FitnessMealIcon, onMeal,
                    Modifier.fillMaxWidth().testTag("home-quick-meal"), mealHint)
            }
        }
        section(4) {
            panel(Modifier.fillMaxWidth()) {
                QuickItem("체중", FitnessBodyMetricIcon, onWeight,
                    Modifier.fillMaxWidth().testTag("home-quick-weight"))
            }
        }
        section(5) {
            HomeActivityHistorySection(
                state = activityState,
                previewSheet = previewSheet,
                onPrevious = onActivityPrevious,
                onNext = onActivityNext,
                onSelectPage = onActivitySelectPage,
                onRetry = onActivityRetry,
                dayDetails = activityDayDetails,
                onSelectDate = onActivityDateSelected,
                onOpenRecords = onActivityOpenRecords,
                preferredMassUnit = preferredMassUnit,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
fun HomeHeroCard(
    status: HomeTodayHeroStatus,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth().testTag("home-today-hero"),
        shape = FitnessShape.hero,
        color = colors.primary,
        contentColor = colors.onPrimary
    ) {
        HomeHeroContent(status)
    }
}

@Composable
private fun QuickItem(
    title: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier,
    hint: String? = null
) {
    Row(
        modifier.heightIn(min = 64.dp).clip(FitnessShape.card)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = listOfNotNull(title, hint).joinToString(", ") }
            .padding(horizontal = FitnessSpacing.card, vertical = FitnessSpacing.gap),
        horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.gap),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(24.dp))
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        if (hint != null) Text(hint, style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun HomeStatusError(onRetry: () -> Unit) {
    FitnessCard {
        Column(Modifier.fillMaxWidth().padding(FitnessSpacing.card),
            verticalArrangement = Arrangement.spacedBy(FitnessSpacing.small)) {
            Text("오늘 상태를 불러오지 못했어요.",
                modifier = Modifier.testTag("home-status-error")
                    .semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyLarge)
            Text("다시 시도하거나 아래에서 기록을 이어갈 수 있어요.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = onRetry,
                modifier = Modifier.heightIn(min = 48.dp).testTag("home-status-retry")) {
                Text("다시 시도", color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}
