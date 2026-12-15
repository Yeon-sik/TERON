package com.yeonsik.fitnessapp.feature.meal.ui

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.performScrollTo

// The footer moves into the form when the keyboard or font scale limits the viewport.
internal fun SemanticsNodeInteraction.revealMealFooter() = apply {
    if (!isDisplayed()) performScrollTo()
    assertIsDisplayed()
}
