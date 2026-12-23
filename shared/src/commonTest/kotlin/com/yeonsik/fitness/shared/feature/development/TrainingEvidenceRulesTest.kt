package com.yeonsik.fitness.shared.feature.development

import com.yeonsik.fitness.shared.feature.body.model.BodyReadEntry
import com.yeonsik.fitness.shared.feature.body.model.BodyWeightWindow
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import kotlin.test.*

class TrainingEvidenceRulesTest {
    private val rules = TrainingEvidenceRules
    private val day = "2026-12-15"
    private val target = TrainingTarget("fat_loss", 3, "chest", "2026-12-01")
    private fun weight(index: Int, kg: Double) =
        BodyReadEntry("id-$index", "2026-12-" + index.toString().padStart(2, '0'), kg, "")

    @Test fun emptyDatesAndAnUnsetGoalAreDifferentWithoutInventedEvidence() {
        val empty = rules.report(day, listOf("2026-12-01", "2026-12-16"), emptyList(),
            weight(1, 70.0), target, emptyMap(), MassUnit.KG)
        assertEquals(0, empty.recentDataDays)
        assertEquals("DATA_COVERAGE_001", empty.cards.single().adviceId)
        assertTrue(empty.cards.single().evidenceRefs.isEmpty())
        val missingGoal = rules.report(day, listOf(day), emptyList(), null, null, emptyMap(), MassUnit.KG)
        assertEquals("GOAL_CONTEXT_001", missingGoal.cards.single().adviceId)
        assertTrue(missingGoal.cards.single().evidenceRefs.isEmpty())
    }

    @Test fun recentDatesAreDistinctAndAbsentReadinessIsNotALowScore() {
        val checks = mapOf(
            "2026-12-08" to TrainingCheckIn(0, 1),
            "2026-12-09" to TrainingCheckIn(0, null),
            day to TrainingCheckIn(500, 2)
        )
        val report = rules.report(day, listOf(day, day, "2026-12-02"), listOf(weight(15, 70.0)),
            weight(15, 70.0), target, checks, MassUnit.LB)
        assertEquals(4, report.recentDataDays)
        assertEquals(2, report.workoutDays)
        assertEquals(3, report.conditionDays)
        assertEquals(1, report.lowReadinessDays)
        assertTrue(report.cards.isEmpty())
        assertEquals("154.3lb", report.latestWeight)
    }

    @Test fun referencesAndOrderMatchAndroidForRecordedReadinessAndTwoCompleteWindows() {
        val weights = (2..5).map { weight(it, 80.0) } + (9..12).map { weight(it, 78.0) }
        val checks = mapOf("2026-12-09" to TrainingCheckIn(0, 1), day to TrainingCheckIn(100, 2))
        val report = rules.report(day, emptyList(), weights, weights.last(), target, checks, MassUnit.KG)
        assertEquals(listOf("REC_SLEEP_001", "FAT_RATE_003"), report.cards.map { it.adviceId })
        assertEquals(listOf("09#1", "09#2", "09#3"), report.cards.first().evidenceRefs)
        assertFalse(report.cards.first().observationKo.contains("수면 기록"))
        assertEquals(listOf("03#6", "03#7"), report.cards.last().evidenceRefs)
        assertEquals(4, report.previousWindow.recordedDays)
        assertEquals(4, report.currentWindow.recordedDays)
        assertEquals(-2.5, rules.weeklyWeightChangePct(report.currentWindow, report.previousWindow))
        assertFalse(report.cards.last().recommendationKo.contains("식단"))
        assertTrue(requireNotNull(rules.weightRate("fat_loss", -2.5, true)).recommendationKo.contains("식단"))
    }

    @Test fun sparseOrThresholdInputsDoNotTriggerACandidate() {
        assertNull(rules.recovery(null, 0, 1))
        assertNull(rules.recovery(5.0, 2, 0))
        assertNull(rules.recovery(7.0, 3, 0))
        assertEquals("REC_SLEEP_001", rules.recovery(6.5, 3, 0)?.adviceId)
        assertNull(rules.weightRate("fat_loss", -1.0, false))
        assertNull(rules.weightRate("strength", -2.0, false))
        assertNull(rules.weeklyWeightChangePct(BodyWeightWindow(70.0, 3), BodyWeightWindow(80.0, 4)))
        assertNull(rules.weeklyWeightChangePct(BodyWeightWindow(70.0, 4), BodyWeightWindow(80.0, 3)))
        assertNull(rules.weeklyWeightChangePct(BodyWeightWindow(70.0, 4), BodyWeightWindow(null, 4)))
    }
}
