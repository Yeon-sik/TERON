package com.yeonsik.fitness.shared.feature.development

import com.yeonsik.fitness.shared.feature.exercise.model.LoadState
import com.yeonsik.fitness.shared.feature.workout.model.*
import com.yeonsik.fitnessapp.feature.development.model.DevelopmentComparisonMetric
import com.yeonsik.fitnessapp.feature.development.model.DevelopmentComparisonState
import com.yeonsik.fitnessapp.feature.development.ui.developmentComparisonValues
import com.yeonsik.fitnessapp.feature.development.ui.progressTrend
import kotlin.test.*

class TrainingProgressAnalyzerTest {
    private val analyzer = TrainingProgressAnalyzer
    private val row = WorkoutSet("set", 1, 20.0, 10, 2, 60, true, 0, 0.0, 0.0, 0.0,
        LoadState.EXTERNAL_LOAD, 20.0, MassUnit.KG)
    private fun record(
        date: String, sets: List<WorkoutSet> = listOf(row), variant: String? = "flat",
        missing: Set<String> = emptySet(), group: String? = null
    ): List<WorkoutProgressSession> {
        val exercise = WorkoutSessionExercise(
            "id-$date", "bench", 1, "벤치 프레스", "가슴", "바벨", "weight_reps", "중량", null,
            sets.size, sets.size, sets, supersetGroupId = group
        )
        return TrainingProgressSource.project("record-$date", date, date, null, exercise, "bench", variant, missing)
    }

    @Test fun comparesLastEightOccurrencesWithinEightWeeksAndOnlyMatchingConditions() {
        val sessions = (1..10).flatMap { n ->
            record("2026-12-" + n.toString().padStart(2, '0'), listOf(row.copy(actualReps = n)))
        } + record("2026-12-11") + record("2026-09-01")
        val report = analyzer.build("2026-12-10", sessions.reversed(), emptyList())
        assertEquals("2026-10-16", report.windowStart)
        val item = report.exercises.single()
        assertEquals(8, item.history.size)
        assertEquals("2026-12-03", item.history.first().session.date)
        assertEquals(DevelopmentComparisonMetric.REPETITIONS, item.comparison.metric)
        assertEquals("이전 9회 → 최근 10회", developmentComparisonValues(item.comparison, MassUnit.KG))
        assertEquals((3..10).map { it.toDouble() }, progressTrend(item, MassUnit.KG)?.points?.map { it.value })
    }

    @Test fun weeklyDistributionStopsAtSameWeekdayAndDeduplicatesDropParentsAcrossLoads() {
        val chain = listOf(row.copy(id = "warm", setType = WorkoutSetType.WARMUP),
            row.copy(setType = WorkoutSetType.DROP),
            row.copy(id = "child", setType = WorkoutSetType.DROP, dropParentSetId = "set", loadState = LoadState.ADDED_WEIGHT),
            row.copy(id = "incomplete", isCompleted = false))
        val rows = record("2026-12-14", chain) + record("2026-12-15", variant = null) +
            record("2026-12-08") + record("2026-12-10")
        val report = analyzer.build("2026-12-15", rows, rows.map { it.date })
        val chest = report.bodyParts.first { it.bodyPart == "chest" }
        assertEquals(2, chest.currentSets)
        assertEquals(1, chest.previousSets)
        assertEquals(2, chest.currentDays)
        assertEquals(1, report.unlinkedExerciseCount)
        assertEquals("이번 주 근력 운동 2일", analyzer.weeklySummary(report))
    }

    @Test fun zeroMissingAmbiguityBandsAndDifferentGroupsStayDistinct() {
        val day = "2026-12-15"
        val withZero = record(day, listOf(row.copy(weightKg = 0.0)))
        val missing = record(day, missing = setOf("set"))
        fun state(rows: List<WorkoutProgressSession>) =
            analyzer.build(day, rows, emptyList()).exercises.single().comparison.state
        assertEquals(DevelopmentComparisonState.FIRST_RECORD, state(withZero))
        assertEquals(DevelopmentComparisonState.UNAVAILABLE, state(missing))
        assertEquals(DevelopmentComparisonState.UNAVAILABLE, state(withZero + withZero))
        assertEquals(DevelopmentComparisonState.UNAVAILABLE, state(record(day, listOf(row.copy(loadState = LoadState.BAND_ASSISTED)))))
        assertEquals(2, analyzer.build(day, record(day) + record(day, group = "g"), emptyList()).exercises.size)
    }

    @Test fun explicitEmptyPreferenceSurvivesAndUnusableKeysFallBackToRecentThree() {
        val rows = (1..6).flatMap { record("2026-12-15", variant = it.toString()) }
        val exercises = analyzer.build("2026-12-15", rows, emptyList()).exercises
        val keys = exercises.map { it.key }
        assertEquals(keys.take(3), analyzer.followed(exercises, null))
        assertEquals(keys.take(3), analyzer.followed(exercises, listOf("removed")))
        assertEquals(emptyList(), analyzer.followed(exercises, emptyList()))
        assertEquals(keys.take(5), analyzer.toggle(keys.take(5), keys.last()))
        assertFalse(analyzer.canSave(exercises, keys))
        assertFalse(analyzer.canSave(exercises, listOf(keys.first(), keys.first())))
        assertTrue(analyzer.canSave(exercises, listOf(keys.last(), keys.first())))
    }
}
