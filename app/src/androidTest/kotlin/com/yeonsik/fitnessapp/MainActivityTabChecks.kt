package com.yeonsik.fitnessapp

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.ComposeTestRule
import org.junit.Assert.assertTrue
import kotlin.math.abs

internal const val BOTTOM_TABS = "bottom-navigation"
internal const val RECORD_TABS = "records-hub-tabs"

internal fun ComposeTestRule.awaitAppNode(matcher: SemanticsMatcher): SemanticsNodeInteraction {
    // The activity loads records off the UI thread. Do not cross a transition
    // until its outgoing and incoming content have resolved to one node.
    waitUntil(15_000L) { onAllNodes(matcher).fetchSemanticsNodes().size == 1 }
    return onNode(matcher)
}

internal fun appTab(label: String, bar: String = BOTTOM_TABS): SemanticsMatcher =
    hasAnyAncestor(hasTestTag(bar)) and hasText(label)

internal fun ComposeTestRule.chooseAppTab(label: String, bar: String = BOTTOM_TABS) {
    awaitAppNode(appTab(label, bar)).assertIsDisplayed().performClick()
    assertActiveAppTab(label, bar)
}

internal fun ComposeTestRule.assertActiveAppTab(label: String, bar: String = BOTTOM_TABS) {
    val selected = awaitAppNode(appTab(label, bar) and isSelected())
    onAllNodes(hasAnyAncestor(hasTestTag(bar)) and isSelected()).assertCountEquals(1)
    waitForIdle()
    val tab = selected.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
    val marker = onNodeWithTag("$bar-indicator").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
    // Tab width varies with font scale. Compare centers in the same root after
    // the slide has settled, allowing for the Row's pixel rounding.
    assertTrue("Expected $label at $tab, got indicator $marker", abs(tab.center.x - marker.center.x) <= 2f)
}
