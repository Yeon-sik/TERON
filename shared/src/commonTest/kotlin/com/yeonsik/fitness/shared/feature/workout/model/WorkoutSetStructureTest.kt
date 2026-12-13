package com.yeonsik.fitness.shared.feature.workout.model

import com.yeonsik.fitness.shared.feature.exercise.model.LoadState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WorkoutSetStructureTest {
    private fun set(id: String, index: Int, completed: Boolean = true) = WorkoutSet(id, index,
        20.0, 10, null, null, completed, 0, 0.0, 0.0, 0.0, LoadState.EXTERNAL_LOAD, 20.0, MassUnit.KG)
    private fun exercise(id: String, order: Int = 0) = WorkoutExercise(id, id, order, id,
        recordType = "weight_reps", supersetGroupId = "group")
    private fun sessionExercise(sets: List<WorkoutSet>, recordType: String = "weight_reps") = WorkoutSessionExercise(
        "exercise", "bench", 0, "벤치프레스", "chest", "barbell", recordType, recordType, null,
        sets.count { it.isCompleted }, sets.size, completedSets = sets)

    @Test fun aDropRootIsAnIndependentGroupAndAllItsInputsStayTogether() {
        val first = set("first", 1)
        val root = set("root", 2).copy(setType = WorkoutSetType.DROP)
        val child = set("child", 3).copy(setType = WorkoutSetType.DROP, dropParentSetId = root.id)
        val last = set("last", 4)
        val groups = workoutSetGroups(listOf(first, root, child, last))
        assertEquals(listOf("first", "root", "last"), groups.map { it.root.id })
        assertEquals(listOf("root", "child"), groups[1].sets.map { it.id })
        assertEquals(true, groups[1].isDropGroup)
        assertEquals(true, workoutSetGroups(listOf(root)).single().isDropGroup)
        val totals = workoutRoutineTotals(listOf(sessionExercise(listOf(first, root, child, last))))
        assertEquals(3, totals.workingSetCount)
        assertEquals(1, totals.dropStepCount)
        assertEquals(800.0, totals.volumeKg)
    }

    @Test fun separateDropGroupsHaveARestBetweenThem() {
        val first = set("first", 1, false).copy(setType = WorkoutSetType.DROP)
        val second = set("second", 2, false).copy(setType = WorkoutSetType.DROP)
        val exercise = exercise("a").copy(supersetGroupId = null)
        val detail = WorkoutExerciseDetail("record", exercise, listOf(exercise), listOf(first, second))
        assertEquals(WorkoutSetAdvance(), workoutSetAdvance(detail, first.id))
    }

    @Test fun onlyCompletedWorkingSetsCountAndEveryDropStepContributesOnce() {
        val totals = workoutRoutineTotals(listOf(sessionExercise(listOf(
            set("warmup", 1).copy(setType = WorkoutSetType.WARMUP),
            set("normal", 2),
            set("drop", 3).copy(weightKg = 10.0, setType = WorkoutSetType.DROP, dropParentSetId = "normal"),
            set("pending", 4, completed = false)
        ))))
        assertEquals(1, totals.workingSetCount)
        assertEquals(1, totals.dropStepCount)
        assertEquals(300.0, totals.volumeKg)
        assertEquals(20, totals.repetitions)
    }

    @Test fun assistedBodyweightAndTimedWorkAreNotExternalLoadVolume() {
        val totals = workoutRoutineTotals(listOf(
            sessionExercise(listOf(set("assisted", 1).copy(loadState = LoadState.ASSISTED, assistedWeightKg = 30.0))),
            sessionExercise(listOf(set("bodyweight", 2).copy(loadState = LoadState.BODYWEIGHT)), "reps_only"),
            sessionExercise(listOf(set("timed", 3).copy(durationSeconds = 60)), "weight_time")
        ))
        assertEquals(0.0, totals.volumeKg)
        assertEquals(60, totals.durationSeconds)
    }

    @Test fun supersetAndCompoundAdvanceWithoutRestAndRestAtTheEndOfARound() {
        WorkoutExerciseGroupType.entries.forEach { type ->
            val a = exercise("a").copy(groupType = type)
            val b = exercise("b", 1).copy(groupType = type)
            val a1 = set("a1", 1, false)
            val a2 = set("a2", 2, false)
            val b1 = set("b1", 1, false)
            val b2 = set("b2", 2, false)
            val detail = WorkoutExerciseDetail("record", a, listOf(a, b), listOf(a1, a2),
                sessionSets = mapOf("a" to listOf(a1, a2), "b" to listOf(b1, b2)))
            assertEquals(WorkoutSetAdvance("b", false), workoutSetAdvance(detail, "a1"))
            val onB = detail.copy(activeExercise = b, sets = listOf(b1, b2),
                sessionSets = mapOf("a" to listOf(a1.copy(isCompleted = true), a2), "b" to listOf(b1, b2)))
            assertEquals(WorkoutSetAdvance("a", true), workoutSetAdvance(onB, "b1"))
        }
    }

    @Test fun aCompoundRoundCountsEachExercisesWorkingSet() {
        val first = sessionExercise(listOf(set("a1", 1))).copy(
            id = "a", supersetGroupId = "compound", groupType = WorkoutExerciseGroupType.COMPOUND)
        val second = sessionExercise(listOf(set("b1", 1))).copy(
            id = "b", supersetGroupId = "compound", groupType = WorkoutExerciseGroupType.COMPOUND)
        val totals = workoutRoutineTotals(listOf(first, second))
        assertEquals(2, totals.workingSetCount)
        assertEquals(400.0, totals.volumeKg)
    }

    @Test fun aDropStepTakesPriorityOverSupersetNavigationAndWarmupStaysOnItsExercise() {
        val a = exercise("a")
        val b = exercise("b", 1)
        val root = set("root", 1, false)
        val drop = set("drop", 2, false).copy(setType = WorkoutSetType.DROP, dropParentSetId = "root")
        val detail = WorkoutExerciseDetail("record", a, listOf(a, b), listOf(root, drop),
            sessionSets = mapOf("b" to listOf(set("b1", 1, false))))
        assertEquals(WorkoutSetAdvance(startRest = false), workoutSetAdvance(detail, "root"))
        assertEquals(WorkoutSetAdvance("b", false), workoutSetAdvance(detail.copy(
            sets = listOf(root.copy(isCompleted = true), drop)), "drop"))
        assertEquals(WorkoutSetAdvance(), workoutSetAdvance(detail.copy(sets = listOf(root.copy(setType = WorkoutSetType.WARMUP))), "root"))
    }

    @Test fun editingAndRemovingDropRootsDoesNotRenumberOrRemoveOtherRecords() {
        fun row(id: String) = WorkoutStructureRow(id, null, null, true)
        val inputs = listOf(row("first"), row("root"), row("last"))
        val firstDrop = WorkoutStructureEdits.addDrop(inputs, "root", "one")!!
        val twoDrops = WorkoutStructureEdits.addDrop(firstDrop, "one", "two")!!
        assertEquals(listOf("first", "root", "one", "two", "last"), twoDrops.map { it.id })
        assertEquals(listOf("root", "root"), twoDrops.slice(2..3).map { it.parentId })
        val warmup = WorkoutStructureEdits.changeType(twoDrops, "root", WorkoutSetType.WARMUP)!!
        assertEquals(WorkoutSetType.WARMUP, warmup[1].type)
        assertEquals(listOf(WorkoutSetType.NORMAL, WorkoutSetType.NORMAL), warmup.slice(2..3).map { it.type })
        assertNull(WorkoutStructureEdits.addDrop(warmup, "root", "no"))
        val removed = WorkoutStructureEdits.remove(twoDrops, "root")!!
        assertEquals(listOf("first", "one", "two", "last"), removed.map { it.id })
        assertNull(removed[1].parentId)
        assertEquals("one", removed[2].parentId)
        assertEquals(false, removed[2].completed)
        assertNull(WorkoutStructureEdits.remove(removed, "first"))
        assertNull(WorkoutStructureEdits.remove(removed, "missing"))
    }

    @Test fun groupMergingAndUnlinkingPreserveOtherExercisesAndCompletedSets() {
        val original = listOf("a", "b", "c", "d", "e").map {
            WorkoutStructureMember(it, it, null, null, listOf(WorkoutStructureRow(it + "1", null, null, true)))
        }
        val s = WorkoutExerciseGroupType.SUPERSET
        val c = WorkoutExerciseGroupType.COMPOUND
        val ab = WorkoutStructureEdits.link(original, "a", "b", s, "ab")!!
        val twoGroups = WorkoutStructureEdits.link(ab, "c", "d", c, "cd")!!
        val merged = WorkoutStructureEdits.link(twoGroups, "a", "c", s, "unused")!!
        assertEquals(listOf("cd", "cd", "cd", "cd", null), merged.map { it.groupId })
        assertEquals(setOf("superset"), merged.take(4).map { it.groupTypeId }.toSet())
        val keepThree = WorkoutStructureEdits.link(merged, "a", null, s, "unused")!!
        val keepTwo = WorkoutStructureEdits.link(keepThree, "b", null, s, "unused")!!
        val dissolved = WorkoutStructureEdits.link(keepTwo, "c", null, s, "unused")!!
        assertEquals(original, dissolved)
        assertNull(WorkoutStructureEdits.link(original, "a", "a", s, "bad"))
        assertNull(WorkoutStructureEdits.link(original, "a", "unknown", s, "bad"))
    }

    @Test fun restAndNotesUseTheAndroidBoundsIncludingDisablingRestAndClearingANote() {
        assertEquals(90, WorkoutStructureEdits.restDuration(null))
        assertEquals(0, WorkoutStructureEdits.restDuration(0))
        assertEquals("", WorkoutStructureEdits.validNote("  "))
        assertEquals("시트 4", WorkoutStructureEdits.validNote("  시트 4  "))
        assertEquals(1000, WorkoutStructureEdits.validNote("가".repeat(1000))?.length)
        assertNull(WorkoutStructureEdits.validNote("가".repeat(1001)))
    }
}
