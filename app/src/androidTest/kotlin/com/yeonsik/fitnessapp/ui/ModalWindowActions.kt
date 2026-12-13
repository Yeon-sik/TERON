package com.yeonsik.fitnessapp.ui

import android.accessibilityservice.AccessibilityService
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue

fun ComposeTestRule.dismissWindowWithBack(content: SemanticsNodeInteraction) {
    // A Compose popup or dialog can expose its content before Android gives its window focus.
    val view = (content.fetchSemanticsNode().root as ViewRootForTest).view
    waitUntil(5_000) { runOnUiThread { view.hasWindowFocus() } }
    val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    assertTrue("Android must accept the system Back action",
        automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK))
    waitUntil(5_000) { runOnUiThread { !view.isAttachedToWindow } }
}
