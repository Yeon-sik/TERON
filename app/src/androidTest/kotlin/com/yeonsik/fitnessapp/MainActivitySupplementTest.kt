package com.yeonsik.fitnessapp

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.yeonsik.fitnessapp.state.FitnessScreen
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate

class MainActivitySupplementTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun fitnessTabOpensSupplementDailyLog() {
        compose.chooseAppTab("피트니스")
        compose.awaitAppNode(hasText("생활 기록")).assertExists()
        compose.onNodeWithText("영양제").assertDoesNotExist()

        // HealthTrace now owns new doses. The legacy daily view is a retained
        // destination, no longer a top-level action on the Fitness screen.
        val activity = compose.activity
        val today = LocalDate.parse(activity.today())
        compose.runOnIdle { activity.navigate(FitnessScreen.SUPPLEMENTS) }
        compose.awaitAppNode(hasText("보충제 이전 기록")).assertIsDisplayed()
        compose.assertActiveAppTab("피트니스")
        compose.onNodeWithText("읽기 전용 · 새 기록은 HealthTrace").assertIsDisplayed()
        compose.onNodeWithText("HealthTrace에서 기록").assertHasClickAction()
        compose.onNodeWithText("이전 건강 자료 내보내기").assertHasClickAction()
        compose.awaitAppNode(hasText("최근 7일의 이전 복용 기록")).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("복용 계획 추가").assertDoesNotExist()
        compose.onNodeWithText("다음 날짜").assertIsNotEnabled()
        compose.onNodeWithText("이전 날짜").performScrollTo().performClick()
        compose.awaitAppNode(hasText(today.minusDays(1).toString())).assertIsDisplayed()
        compose.onNodeWithText("다음 날짜").assertIsEnabled().performClick()
        compose.awaitAppNode(hasText(today.toString())).assertIsDisplayed()
        compose.onNodeWithText("다음 날짜").assertIsNotEnabled()
    }
}
