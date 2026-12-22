package com.yeonsik.fitnessapp.feature.home.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yeonsik.fitnessapp.core.ui.FitnessRecordMarkerColors
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing

enum class HomeHeroDetailTone { DEFAULT, INCREASE, DECREASE }

data class HomeHeroDomainStatus(
    val key: String,
    val label: String,
    val value: String,
    val detail: String?,
    val recorded: Boolean,
    val accessibilityValue: String,
    val progress: Float = if (recorded) 1f else 0f,
    val completionDescription: String = if (recorded) "기록 완료" else "미기록",
    val mealCount: Int? = null,
    val additionalDetail: String? = null,
    val detailTone: HomeHeroDetailTone = HomeHeroDetailTone.DEFAULT,
    val intakeWithoutGoal: String? = null
)

data class HomeTodayHeroStatus(
    val domains: List<HomeHeroDomainStatus>,
    val showContinue: Boolean
) {
    val completedDomainCount: Int get() = domains.count { it.recorded }
    val progress: Float get() = domains.map { it.progress }.average().toFloat()
}

private const val HERO_STATUS_MOTION_MILLIS = 220
// Hero keeps a blue surface in both themes; these tones stay legible on that surface.
val HomeHeroWeightIncreaseColor = Color(0xFF0B4020)
val HomeHeroWeightDecreaseColor = Color(0xFF7F1D1D)

@Composable
fun HomeHeroContent(
    status: HomeTodayHeroStatus,
    modifier: Modifier = Modifier,
    mealCriterion: String = "단백질 목표"
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("오늘", style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.testTag("home-hero-title"))
            Text("${status.completedDomainCount}/${status.domains.size} 달성",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onPrimary,
                modifier = Modifier.testTag("home-hero-completion-count"))
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.small)
        ) {
            status.domains.forEach { domain ->
                HeroDomainStatus(domain, Modifier.weight(1f))
            }
        }
        HeroRecordSummary(status, mealCriterion)
    }
}

@Composable
private fun HeroRecordSummary(status: HomeTodayHeroStatus, mealCriterion: String) {
    val colors = MaterialTheme.colorScheme
    val stackCriteria = LocalDensity.current.fontScale >= 1.5f
    Column(verticalArrangement = Arrangement.spacedBy(FitnessSpacing.small)) {
        Row(
            Modifier.fillMaxWidth().testTag("home-hero-progress").semantics {
                contentDescription = "오늘 ${status.completedDomainCount}/${status.domains.size} 영역 완료"
                progressBarRangeInfo = ProgressBarRangeInfo(status.progress, 0f..1f)
            },
            horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.small)
        ) {
            status.domains.forEach { domain ->
                val fill = animateFloatAsState(
                    domain.progress,
                    animationSpec = tween(HERO_STATUS_MOTION_MILLIS), label = "home-progress-${domain.key}"
                )
                val marker = FitnessRecordMarkerColors.byKey.getValue(domain.key)
                val track = colors.onPrimary.copy(alpha = 0.18f)
                Box(Modifier.weight(1f).height(4.dp).testTag("home-hero-segment-${domain.key}")
                    .semantics {
                        contentDescription = "${domain.label} 진행률"
                        progressBarRangeInfo = ProgressBarRangeInfo(domain.progress, 0f..1f)
                    }.drawBehind {
                        drawRoundRect(track, cornerRadius = CornerRadius(2.dp.toPx()))
                        if (fill.value > 0f) drawRoundRect(marker,
                            size = Size(size.width * fill.value, size.height),
                            cornerRadius = CornerRadius(2.dp.toPx()))
                    })
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(FitnessSpacing.small)) {
            status.domains.forEach { domain ->
                val label = when (domain.key) {
                    "workout" -> "운동 완료"
                    "meal" -> mealCriterion
                    else -> "체중 기록"
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(FitnessSpacing.micro)) {
                    HeroCompletionMarker(domain)
                    Text(
                        if (stackCriteria) label.replace(" ", "\n") else label,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onPrimary,
                        modifier = Modifier.fillMaxWidth().testTag("home-hero-criterion-${domain.key}"),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroCompletionMarker(domain: HomeHeroDomainStatus) {
    val progress = animateFloatAsState(
        if (domain.recorded) 1f else 0f,
        animationSpec = tween(HERO_STATUS_MOTION_MILLIS), label = "home-marker-${domain.key}"
    )
    val marker = FitnessRecordMarkerColors.byKey.getValue(domain.key)
    val outline = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.55f)
    Box(Modifier.size(10.dp).testTag("home-hero-marker-${domain.key}")
        .semantics {
            contentDescription = "${domain.label} 기록 표시"
            stateDescription = domain.completionDescription
        }
        .graphicsLayer {
            scaleX = 0.9f + progress.value * 0.1f
            scaleY = scaleX
        }
        .drawBehind {
            drawCircle(marker.copy(alpha = progress.value))
            drawCircle(if (domain.recorded) marker else outline,
                radius = size.minDimension / 2 - 0.5.dp.toPx(),
                style = Stroke(1.dp.toPx()))
        })
}

@Composable
private fun HeroDomainStatus(domain: HomeHeroDomainStatus, modifier: Modifier = Modifier) {
    val muted = MaterialTheme.colorScheme.onPrimary
    val typography = MaterialTheme.typography
    val valueHeight = with(LocalDensity.current) {
        typography.titleLarge.lineHeight.toDp() + typography.bodySmall.lineHeight.toDp()
    } + FitnessSpacing.micro
    Column(
        modifier.clipToBounds().testTag("home-hero-domain-${domain.key}").semantics(mergeDescendants = true) {
            contentDescription = "${domain.label}, ${domain.accessibilityValue}"
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(FitnessSpacing.micro)
    ) {
        Text(domain.label, style = typography.labelLarge, color = muted)
        AnimatedContent(
            targetState = domain,
            modifier = Modifier.fillMaxWidth().heightIn(min = valueHeight),
            transitionSpec = {
                (fadeIn(tween(HERO_STATUS_MOTION_MILLIS)) + slideInVertically { it / 12 }) togetherWith
                    (fadeOut(tween(180)) + slideOutVertically { -it / 12 })
            },
            label = "home-value-${domain.key}"
        ) { displayed ->
            val value = displayed.mealCount?.let { "${it}끼" } ?: displayed.value
            val detail = displayed.detail.takeIf { displayed.mealCount == null }
            val detailColor = when (displayed.detailTone) {
                HomeHeroDetailTone.INCREASE -> HomeHeroWeightIncreaseColor
                HomeHeroDetailTone.DECREASE -> HomeHeroWeightDecreaseColor
                HomeHeroDetailTone.DEFAULT -> muted
            }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(FitnessSpacing.micro)) {
                Text(value, style = typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                    modifier = Modifier.fillMaxWidth().testTag("home-hero-value-${domain.key}"),
                    textAlign = TextAlign.Center)
                if (displayed.mealCount != null) {
                    val intake = displayed.intakeWithoutGoal
                    if (displayed.detail != null) Text(if (intake == null) displayed.detail else "목표 미설정",
                        style = typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = muted, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().testTag("home-hero-protein-target"))
                    Text(intake ?: displayed.value.replace(" (", "\u00A0("),
                        style = typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = muted, textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().testTag("home-hero-protein-current"))
                }
                if (detail != null) Text(detail, style = typography.bodySmall, color = detailColor,
                    modifier = Modifier.fillMaxWidth().testTag("home-hero-detail-${domain.key}"),
                    textAlign = TextAlign.Center)
                if (displayed.additionalDetail != null) Text(displayed.additionalDetail,
                    style = typography.bodySmall, color = muted,
                    modifier = Modifier.fillMaxWidth().testTag("home-hero-additional-detail-${domain.key}"),
                    textAlign = TextAlign.Center)
            }
        }
    }
}
