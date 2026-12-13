package com.yeonsik.fitnessapp

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import com.kashif_e.backdrop.backdrops.rememberLayerBackdrop
import com.yeonsik.fitnessapp.app.navigation.BottomNavigation
import com.yeonsik.fitnessapp.feature.home.model.HomeSnapshot
import com.yeonsik.fitnessapp.feature.home.ui.HomeUiState
import com.yeonsik.fitnessapp.state.FitnessScreen
import org.junit.Rule
import org.junit.Test

class MainActivityBottomNavigationTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun activeMarkerAndSelectedStateMoveBetweenTabs() {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.assertActiveAppTab("메인")
            compose.onNode(appTab("발전")).assertDoesNotExist()
            compose.onNode(appTab("통계")).assertDoesNotExist()
            compose.chooseAppTab("피트니스")
            compose.onNode(appTab("메인")).assertIsNotSelected()
            compose.chooseAppTab("기록")
            compose.onNode(appTab("피트니스")).assertIsNotSelected()
            compose.chooseAppTab("설정")
            compose.onNode(appTab("기록")).assertIsNotSelected()
            compose.awaitAppNode(hasText("계정과 기록 관리")).assertIsDisplayed()
        }
    }

    @Test fun recordsHubExposesDevelopmentAndStatisticsAsInnerTabs() {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.chooseAppTab("기록")
            compose.assertActiveAppTab("기록", RECORD_TABS)
            compose.chooseAppTab("발전", RECORD_TABS)
            compose.awaitAppNode(hasTestTag("development-settings")).assertIsDisplayed()
            compose.assertActiveAppTab("기록")
            compose.chooseAppTab("통계", RECORD_TABS)
            compose.onNode(appTab("발전", RECORD_TABS)).assertIsNotSelected()
            compose.awaitAppNode(hasText("주별 운동 볼륨")).performScrollTo().assertIsDisplayed()
            compose.assertActiveAppTab("기록")
        }
    }

    @Test fun workoutProgressMarkerIsIndependentFromActiveMarker() {
        // Exercise the real bar with an active session, without inserting a
        // workout into the installed account's database.
        val screen = mutableStateOf(FitnessScreen.HOME)
        val snapshot = HomeSnapshot(
            ownerId = "navigation-test", today = "2026-10-01", todaySessions = emptyList(),
            activeRoutineId = null, routines = emptyList(), routineExercises = emptyMap(),
            latestRoutineDates = emptyMap(), inProgressSessionId = "active",
            dayMetrics = emptyMap(), mealCounts = emptyMap(), mealNutritionTotals = emptyMap(),
            nutritionGoal = null, todayWeight = null, todayBodyMetrics = emptyList(), todayMeals = emptyList()
        )
        val home = mutableStateOf(HomeUiState.Ready(snapshot))
        val progress = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "운동 진행 중")
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    MaterialTheme {
                        BottomNavigation(
                            home.value, screen.value, onTabSelected = { screen.value = it },
                            dark = false, itemHeight = 56.dp, backdrop = rememberLayerBackdrop(),
                            useBackdropGlass = false, highContrastEnabled = false
                        )
                    }
                }
            }
            compose.assertActiveAppTab("메인")
            compose.onNode(appTab("메인") and progress).assertDoesNotExist()
            compose.onNode(appTab("피트니스") and progress).assertIsNotSelected()
            compose.chooseAppTab("피트니스")
            compose.onNode(appTab("메인")).assertIsNotSelected()
            compose.onNode(appTab("피트니스") and progress).assertIsSelected()
            compose.runOnIdle { home.value = HomeUiState.Ready(snapshot.copy(inProgressSessionId = null)) }
            compose.onNode(appTab("피트니스") and progress).assertDoesNotExist()
            compose.assertActiveAppTab("피트니스")
        }
    }
}
