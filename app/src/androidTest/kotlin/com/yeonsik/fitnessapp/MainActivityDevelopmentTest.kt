package com.yeonsik.fitnessapp

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class MainActivityDevelopmentTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun developmentBottomTabOpensMvpSections() {
        compose.chooseAppTab("기록")
        compose.chooseAppTab("발전", RECORD_TABS)
        compose.awaitAppNode(hasTestTag("development-settings")).assertIsDisplayed().performClick()
        compose.awaitAppNode(hasText("발전 설정")).assertIsDisplayed()
        for (label in listOf("영양·단백질 기준", "체중·신체 정보", "오늘 컨디션", "기존 운동 목표")) {
            compose.onNode(hasText(label) and hasAnyAncestor(isDialog()))
                .performScrollTo().assertIsDisplayed().assertHasClickAction()
        }
        compose.onNode(hasText("닫기") and hasAnyAncestor(isDialog())).performClick()

        // A physical tap in the last row can land in the floating tab bar.
        // Exercise the visible row's accessibility action and verify the expanded content.
        val disclosure = compose.awaitAppNode(hasTestTag("development-context"))
        disclosure.performScrollTo().assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        disclosure.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "펼쳐짐"))
        compose.onNodeWithText("운동 변화를 불러오지 못했어요").assertDoesNotExist()
        // Scope each label to its expanded card, independent of the disclosure subtitle.
        assertCardText("development-weekly-body-parts", "부위별 세트")
        assertCardText("development-record-coverage", "기록 현황", "식사 기록", "체중 기록", "컨디션 기록")
        compose.onNodeWithText("연구 근거로 추가 점검").performScrollTo().assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.awaitAppNode(hasText("Readiness · 검토 후보")).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("기록된 source가 없는 입력은 추정하지 않고 미기록으로 남깁니다.")
            .performScrollTo().assertIsDisplayed()
    }

    private fun assertCardText(tag: String, vararg labels: String) {
        compose.onNodeWithTag(tag, useUnmergedTree = true).assertExists()
        for (label in labels) {
            compose.onNode(hasAnyAncestor(hasTestTag(tag)) and hasText(label), useUnmergedTree = true)
                .assertExists().performScrollTo().assertIsDisplayed()
        }
    }
}
