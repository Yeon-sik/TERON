package com.yeonsik.fitness.shared.feature.development

import com.yeonsik.fitness.shared.feature.exercise.model.LoadState
import com.yeonsik.fitness.shared.feature.workout.model.*
import com.yeonsik.fitnessapp.feature.development.model.*
import com.yeonsik.fitnessapp.feature.development.ui.developmentSetSummary
import kotlin.test.*

class TrainingSetAdvisorTest {
    private val today = "2026-12-15"
    private val ready = TrainingSetAdvisor.readiness(today, mapOf(today to TrainingCheckIn(500, 4)))
    private val sets = (1..2).map {
        WorkoutProgressSet("set-$it", it, WorkoutSetType.NORMAL, null, 40.0, 8, 0, 2, 90)
    }
    private fun session(day: String, reps: Int = 8) = WorkoutProgressSession(
        "session-$day", "bench-$day", day, day, "routine", "벤치 프레스", "chest", "weight_reps",
        "bench|flat|external_load|weight_reps|single", LoadState.EXTERNAL_LOAD, null,
        sets.map { it.copy(repetitions = reps) }
    )
    private val history = listOf(session("2026-11-18"), session("2026-12-13"), session(today))
    private fun report(rows: List<WorkoutProgressSession>) = TrainingProgressAnalyzer.build(today, rows, emptyList())
    private fun suggest(rows: List<WorkoutProgressSession>, condition: DevelopmentCheckInSummary? = ready) =
        TrainingSetAdvisor.suggestions(report(rows).exercises, today, condition).single()

    @Test fun latestWaterOnlyEntryAndMissingReservePreventAddingSets() {
        val logged = TrainingSetAdvisor.readiness(today, mapOf(
            "2026-12-08" to TrainingCheckIn(300, 1),
            "2026-12-09" to TrainingCheckIn(300, 2),
            "2026-12-14" to TrainingCheckIn(300, 4),
            today to TrainingCheckIn(500, null),
            "2026-12-16" to TrainingCheckIn(300, 1)
        ))
        assertNull(logged.averageSleepHours)
        assertNull(logged.latestEnergyScore)
        assertNull(logged.latestReadinessScore)
        assertEquals(1, logged.lowEnergyOrReadinessDays)
        assertEquals(2, suggest(history, logged).suggestedSets)
        assertEquals(2, suggest(history, null).suggestedSets)
        val missing = history.last().copy(sets = sets.map { it.copy(rir = null) })
        assertEquals(2, suggest(history.dropLast(1) + missing).suggestedSets)
        assertEquals("2 → 3세트 제안", developmentSetSummary(suggest(history)))
        assertEquals(2, suggest(history.drop(1)).suggestedSets)
    }

    @Test fun recoveryAndComparableDeclineReduceByOneWhileAmbiguousOrOldRecordsRequireReview() {
        val low = TrainingSetAdvisor.readiness(today, mapOf(
            "2026-12-09" to TrainingCheckIn(300, 1), today to TrainingCheckIn(300, 2)
        ))
        val decline = listOf(session("2026-12-10", 10), session("2026-12-13", 9), session(today))
        assertEquals(1, suggest(decline, low).proposal?.normalSetCount)
        assertEquals(2, suggest(decline).proposal?.normalSetCount)
        assertNull(suggest(history + history.last()).proposal)
        assertNull(suggest(listOf(session("2026-12-01"))).proposal)
        assertNotNull(suggest(listOf(session("2026-12-02"))).proposal)
        assertNull(suggest(listOf(session(today).copy(routineId = null))).proposal)
        val drop = sets.last().copy(type = WorkoutSetType.DROP, dropParentSetId = sets.first().id)
        assertNull(suggest(listOf(session(today).copy(sets = listOf(sets.first(), drop)))).proposal)
    }

    @Test fun acceptingRequiresTheSameRuleEvidenceAndComputedSetCount() {
        val proposal = assertNotNull(suggest(history).proposal)
        val snapshot = report(history)
        assertNotNull(TrainingSetAdvisor.confirmedSample(snapshot, ready, proposal))
        assertNull(TrainingSetAdvisor.confirmedSample(snapshot, ready, proposal.copy(normalSetCount = 2)))
        assertNull(TrainingSetAdvisor.confirmedSample(snapshot, ready, proposal.copy(ruleVersion = "other")))
        assertNull(TrainingSetAdvisor.confirmedSample(snapshot, ready, proposal.copy(referenceDate = "2026-12-16")))
        assertNull(TrainingSetAdvisor.confirmedSample(snapshot, ready, proposal.copy(sourceSignature = "edited")))
        assertNull(TrainingSetAdvisor.confirmedSample(snapshot, TrainingSetAdvisor.readiness(today, emptyMap()), proposal))
        val newer = session(today).copy(recordId = "second", performedAt = today + "T20:00")
        assertNull(TrainingSetAdvisor.confirmedSample(report(history + newer), ready, proposal))
    }
}
