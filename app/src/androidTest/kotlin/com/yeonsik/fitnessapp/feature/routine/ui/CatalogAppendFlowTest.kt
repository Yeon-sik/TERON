package com.yeonsik.fitnessapp.feature.routine.ui

import android.content.Context
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.yeonsik.fitness.shared.core.account.AccountScope
import com.yeonsik.fitness.shared.feature.exercise.model.LoadState
import com.yeonsik.fitness.shared.feature.workout.api.WorkoutCompletion
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutSetInput
import com.yeonsik.fitnessapp.MainActivity
import com.yeonsik.fitnessapp.config.SupabaseConfig
import com.yeonsik.fitnessapp.core.database.FitnessDatabaseContract
import com.yeonsik.fitnessapp.core.database.FitnessRoomDatabase
import com.yeonsik.fitnessapp.exercise.ExerciseFamilyCatalog
import com.yeonsik.fitnessapp.exercise.ExerciseMasterAdapter
import com.yeonsik.fitnessapp.feature.routine.data.RoutineRepository
import com.yeonsik.fitnessapp.feature.workout.data.WorkoutRepositoryImplementation
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Run fixture steps in separate app processes against an isolated test installation. */
class CatalogAppendFlowTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val name = "CatalogBench"
    private val added = "머신 디클라인 체스트 프레스"

    @Before fun requireFixture() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("catalogFixture") == "true")
    }

    @Test fun prepareCompletedWorkout() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val room = Room.databaseBuilder(context, FitnessRoomDatabase::class.java, FitnessDatabaseContract.NAME).build()
        try {
            val owner = AccountScope(SupabaseConfig.DEFAULT_USER_ID)
            val routines = RoutineRepository(room, context, owner.ownerId)
            val routine = requireNotNull(routines.createRoutine(owner, name))
            val preset = requireNotNull(ExerciseFamilyCatalog.load(context).runtimeCatalog().preset("chest_barbell_flat_bench_press"))
            assertTrue(routines.addExercise(owner, routine, ExerciseMasterAdapter.toRoutineExerciseDraft(preset)))
            val workouts = WorkoutRepositoryImplementation(room, context)
            val record = workouts.createSessionFromRoutine(owner, "2026-11-27", name, routine, routines.routineExercises(owner, routine))
            val exercise = requireNotNull(workouts.loadSession(owner, record)).exercises.single().id
            workouts.ensureInitialSet(owner, record, exercise)
            val set = requireNotNull(workouts.loadExerciseDetail(owner, record, exercise)).sets.single().id
            assertTrue(workouts.updateTypedSet(owner, record, set, WorkoutSetInput(45.359237, 10, null, null, null,
                null, 2, null, true, LoadState.EXTERNAL_LOAD, 100.0, MassUnit.LB)))
            assertEquals(WorkoutCompletion.COMPLETED, workouts.completeIfEligible(owner, record))
        } finally { room.close() }
    }

    private fun click(text: String) {
        val match = hasText(text) and hasClickAction()
        compose.waitUntil(20000) { compose.onAllNodes(match).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(match).onFirst().performClick()
    }

    private fun openRoutine() {
        click("피트니스")
        click("무산소 운동")
        click(name)
    }

    @Test fun switchCatalogSortOrder() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openRoutine()
            click("종목 추가")
            val input = hasSetTextAction()
            compose.waitUntil(20000) { compose.onAllNodes(input).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(input).performImeAction()
            val list = compose.onAllNodes(hasScrollToIndexAction()).onFirst()
            fun expectFirst(title: String) {
                // Routine picker starts with the header, search, filters and result count.
                list.performScrollToIndex(4)
                compose.onAllNodes(hasText("벤치 프레스") or hasText("롤아웃")).onFirst().assertTextEquals(title)
            }
            fun sort(tag: String) {
                list.performScrollToNode(hasTestTag(tag))
                compose.onNodeWithTag(tag).performClick().assertIsSelected()
            }
            expectFirst("벤치 프레스")
            sort("catalog-sort-name")
            expectFirst("롤아웃")
            sort("catalog-sort-recent")
            expectFirst("벤치 프레스")
        }
    }

    @Test fun selectOneCatalogExercise() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openRoutine()
            click("종목 추가")
            val input = hasSetTextAction()
            compose.waitUntil(20000) { compose.onAllNodes(input).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(input).performTextReplacement(added)
            compose.onNode(input).performImeAction()
            val select = hasContentDescription(added, substring = true) and hasContentDescription("선택", substring = true) and hasClickAction()
            compose.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToNode(select)
            compose.onNode(select).performClick()
            compose.onNodeWithTag("exercise-picker-confirm").performClick()
            compose.waitUntil(20000) { compose.onAllNodesWithTag("routine-start-workout").fetchSemanticsNodes().isNotEmpty() }
        }
    }

    @Test fun reopenEditedRoutine() {
        ActivityScenario.launch(MainActivity::class.java).use {
            openRoutine()
            compose.onNodeWithText("바벨 플랫 벤치 프레스").assertExists()
            compose.onNodeWithText(added).assertExists()
        }
    }
}
