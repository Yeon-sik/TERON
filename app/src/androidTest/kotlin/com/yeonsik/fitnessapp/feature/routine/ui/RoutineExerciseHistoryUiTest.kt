package com.yeonsik.fitnessapp.feature.routine.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.yeonsik.fitness.shared.feature.routine.model.RoutineExerciseInstance
import com.yeonsik.fitness.shared.feature.routine.model.RoutineSummary
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitnessapp.core.ui.FitnessComposeTheme
import com.yeonsik.fitnessapp.feature.home.model.HomeSnapshot
import com.yeonsik.fitnessapp.feature.home.ui.HomeUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.lang.reflect.Proxy

class RoutineExerciseHistoryUiTest {
    @get:Rule val compose = createComposeRule()
    private val exercise = RoutineExerciseInstance("routine-item", "exercise-id", "기록 테스트 운동",
        "chest", "가슴", "barbell", "weight_reps", 1, null)

    @Test fun renameDiscardsCancelledInputAndSavesTheTrimmedNameToTheSameRoutine() {
        val name = mutableStateOf("ParityBench")
        val writes = mutableListOf<Pair<String, String>>()
        val actions = Proxy.newProxyInstance(RoutineDetailActions::class.java.classLoader,
            arrayOf(RoutineDetailActions::class.java)) { proxy, method, args ->
            when (method.name) {
                "equals" -> proxy === args?.get(0)
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "Routine rename callbacks"
                "rename" -> {
                    val arguments = requireNotNull(args)
                    val id = arguments[0] as String
                    val updated = arguments[1] as String
                    writes.add(id to updated)
                    name.value = updated
                    null
                }
                else -> null
            }
        } as RoutineDetailActions
        compose.setContent {
            val home = HomeSnapshot("owner", "2026-11-30", emptyList(), "routine",
                listOf(RoutineSummary("routine", "ParityBench", 1)), mapOf("routine" to listOf(exercise)),
                emptyMap(), null, emptyMap(), emptyMap(), emptyMap(), null, null, emptyList(), emptyList())
            val saved = RoutineEntryUiState.Ready("owner", "routine", listOf(RoutineSummary("routine", name.value, 1)))
            FitnessComposeTheme(false) {
                RoutineDetailScreen(HomeUiState.Ready(home), "owner", "routine", actions, routineState = saved)
            }
        }
        fun openRename() {
            compose.onNodeWithText("더보기").performClick()
            compose.onNodeWithText("이름 변경").performClick()
        }
        openRename()
        val input = compose.onNodeWithTag("routine-rename-input")
        input.performTextReplacement("   ")
        compose.onNodeWithTag("routine-rename-save").assertIsNotEnabled()
        input.performTextReplacement("Discard")
        compose.onNodeWithTag("routine-rename-cancel").performClick()
        compose.runOnIdle { assertEquals(emptyList<Pair<String, String>>(), writes) }
        openRename()
        input.assertTextContains("ParityBench").performTextReplacement("  ParityBench Edited  ")
        compose.onNodeWithTag("routine-rename-save").performClick()
        compose.onNodeWithText("ParityBench Edited").assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf("routine" to "ParityBench Edited"), writes) }
    }

    @Test fun tappingTheRoutineExerciseOpensItsReadOnlyHistoryAndBackClosesIt() {
        val history = mutableStateOf<RoutineExerciseHistoryUiState?>(null)
        var clicked: RoutineExerciseInstance? = null
        val actions = Proxy.newProxyInstance(RoutineDetailActions::class.java.classLoader,
            arrayOf(RoutineDetailActions::class.java)) { proxy, method, args ->
            when (method.name) {
                "equals" -> proxy === args?.get(0)
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "Routine history callbacks"
                "openExerciseHistory" -> {
                    clicked = args!![0] as RoutineExerciseInstance
                    history.value = RoutineExerciseHistoryUiState("owner", clicked!!, loading = false)
                    null
                }
                "closeExerciseHistory" -> { history.value = null; null }
                else -> null
            }
        } as RoutineDetailActions
        val home = HomeSnapshot("owner", "2026-10-09", emptyList(), "routine",
            listOf(RoutineSummary("routine", "테스트 루틴", 1)), mapOf("routine" to listOf(exercise)),
            emptyMap(), null, emptyMap(), emptyMap(), emptyMap(), null, null, emptyList(), emptyList())
        compose.setContent {
            FitnessComposeTheme(false) {
                Column(Modifier.fillMaxSize()) {
                    RoutineDetailScreen(HomeUiState.Ready(home), "owner", "routine", actions, history.value)
                }
            }
        }
        compose.onNodeWithTag("routine-exercise-routine-item").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(exercise, clicked) }
        compose.onNodeWithTag("routine-exercise-history").assertIsDisplayed()
        compose.onNodeWithText("이 종목의 완료된 운동 기록이 없습니다.").assertIsDisplayed()
        compose.onNodeWithText("세트 추가").assertDoesNotExist()
        compose.onNode(hasText("‹ 뒤로") and hasAnyAncestor(hasTestTag("routine-exercise-history"))).performClick()
        compose.onNodeWithTag("routine-exercise-history").assertDoesNotExist()
        compose.onNodeWithTag("routine-exercise-routine-item").assertExists()
    }

    @Test fun historyFailureShowsRetryAndKeepsTheExerciseIdentity() {
        var retried = false
        compose.setContent {
            FitnessComposeTheme(false) {
                RoutineExerciseHistoryDialog(RoutineExerciseHistoryUiState("owner", exercise,
                    loading = false, error = "기록 조회 오류"), MassUnit.KG, {}, { retried = true })
            }
        }
        compose.onNodeWithText(exercise.nameKo).assertIsDisplayed()
        compose.onNodeWithText("다시 불러오기").performClick()
        compose.runOnIdle { assertEquals(true, retried) }
    }

    @Test fun startStaysVisibleAcrossTheListAndIsDisabledUntilTheStartFinishes() {
        val starting = mutableStateOf(false)
        var starts = 0
        val exercises = (1..12).map { exercise.copy(id = "item-$it", order = it) }
        val home = HomeSnapshot("owner", "2026-10-17", emptyList(), "routine",
            listOf(RoutineSummary("routine", "테스트 루틴", exercises.size)), mapOf("routine" to exercises),
            emptyMap(), null, emptyMap(), emptyMap(), emptyMap(), null, null, emptyList(), emptyList())
        val actions = Proxy.newProxyInstance(RoutineDetailActions::class.java.classLoader,
            arrayOf(RoutineDetailActions::class.java)) { proxy, method, args ->
            when (method.name) {
                "equals" -> proxy === args?.get(0)
                "hashCode" -> System.identityHashCode(proxy)
                "toString" -> "Routine start callbacks"
                "startWorkout" -> { starts++; starting.value = true; null }
                else -> null
            }
        } as RoutineDetailActions
        compose.setContent {
            FitnessComposeTheme(false) {
                RoutineDetailScreen(HomeUiState.Ready(home), "owner", "routine", actions, starting = starting.value)
            }
        }
        compose.onNodeWithTag("routine-start-workout").assertIsDisplayed()
        compose.onNodeWithText("루틴 이름").assertDoesNotExist()
        compose.onNodeWithTag("routine-exercise-item-12").performScrollTo()
        compose.onNodeWithTag("routine-start-workout").assertIsDisplayed().performClick().assertIsNotEnabled()
        compose.onNodeWithText("시작하는 중…").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, starts); starting.value = false }
        compose.onNodeWithTag("routine-start-workout").assertIsEnabled()
    }
}
