package com.yeonsik.fitness.shared.feature.records

import com.yeonsik.fitness.shared.feature.records.model.RecordPresentation
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import kotlin.test.Test
import kotlin.test.assertEquals

class RecordPresentationTest {
    @Test fun leapFebruaryIncludesTheFullSixthWeek() {
        val days = RecordPresentation.calendarDays("2024-02-01")
        assertEquals("2024-01-29", days.first())
        assertEquals("2024-03-10", days.last())
        assertEquals(42, days.distinct().size)
    }

    @Test fun workoutSummaryUsesTheDisplayUnitAndDistinguishesMissingTime() {
        assertEquals("근력 · 2분 · 세트 3개 · 볼륨 100lb",
            RecordPresentation.workoutLine("strength", 130, 3, 45.359237, MassUnit.LB))
        assertEquals("유산소 · 시간 미기록 · 세트 0개 · 볼륨 0kg",
            RecordPresentation.workoutLine("cardio", 0, 0, 0.0, MassUnit.KG))
    }
}
