package com.yeonsik.fitness.shared.core.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.yeonsik.fitnessapp.core.ui.fitnessSemanticColors
import kotlin.test.Test
import kotlin.test.assertTrue

class FitnessReadabilityTest {
    @Test
    fun secondaryTextAndStatusMessagesHaveContrastOnBothThemes() {
        for (dark in listOf(false, true)) {
            val scheme = fitnessColorScheme(dark)
            val semantic = fitnessSemanticColors(dark)
            val backgrounds = listOf(scheme.surface, scheme.background, scheme.surfaceVariant, scheme.primaryContainer)
            for (ink in listOf(scheme.onSurfaceVariant, scheme.onPrimaryContainer, scheme.error,
                semantic.success, semantic.warning)) {
                backgrounds.forEach { checkContrast(ink, it) }
            }
            for (ink in listOf(semantic.success, semantic.warning)) {
                checkContrast(ink, ink.copy(alpha = 0.12f).compositeOver(scheme.surface))
            }
        }
    }

    @Test
    fun supportingCopyStaysLargerThanCompactChartLabels() {
        val type = fitnessTypography()
        assertTrue(type.labelSmall.fontSize.value >= 12f)
        assertTrue(type.labelMedium.fontSize.value >= 13f)
        assertTrue(type.bodySmall.fontSize.value >= 14f)
        assertTrue(type.bodySmall.fontSize.value > type.labelMedium.fontSize.value)
        assertTrue(type.bodySmall.lineHeight.value >= type.bodySmall.fontSize.value * 1.45f)
        assertTrue(type.bodyMedium.fontSize.value > type.bodySmall.fontSize.value)
    }

    private fun checkContrast(ink: Color, background: Color) {
        val foreground = ink.luminance()
        val surface = background.luminance()
        val ratio = (maxOf(foreground, surface) + 0.05f) / (minOf(foreground, surface) + 0.05f)
        assertTrue(ratio >= 4.5f, "Contrast $ratio for $ink on $background")
    }
}
