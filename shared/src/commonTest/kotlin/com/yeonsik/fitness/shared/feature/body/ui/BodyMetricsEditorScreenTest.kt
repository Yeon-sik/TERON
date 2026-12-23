package com.yeonsik.fitness.shared.feature.body.ui

import com.yeonsik.fitness.shared.feature.body.model.BodyReadEntry
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class BodyMetricsEditorScreenTest {
    @Test
    fun poundsAreConvertedOnceAndRoundedDisplayKeepsTheOriginalKilograms() {
        val kg = checkNotNull(bodyWeightKilograms("225", MassUnit.LB, "", null))
        assertEquals(102.05828325, kg, 1e-10)
        assertEquals(kg, bodyWeightKilograms("102.06", MassUnit.KG, "102.06", kg))
        assertEquals(103.0, bodyWeightKilograms("103", MassUnit.KG, "102.06", kg))
        assertNull(bodyWeightKilograms("NaN", MassUnit.LB, "", null))
    }

    @Test
    fun zeroAndNegativeWeightHaveInlineErrorsBeforeAnyWrite() {
        for (value in listOf("0", "0.0", "-2")) {
            assertEquals("체중은 0보다 큰 숫자여야 합니다.", bodyMetricsWeightErrorMessage(value, true))
            assertNull(bodyWeightKilograms(value, MassUnit.KG, "", null))
        }
    }

    @Test
    fun rowsUseTheOriginalIdAndTheDisplayUnitEvenForTwoRecordsOnOneDay() {
        val first = BodyReadEntry("ABC-123", "2026-09-20", 102.05828325, "")
        val second = first.copy(id = "DEF-456", weightKg = 73.0)
        val rows = listOf(first, second).map { BodyWeightRow(it, MassUnit.KG) }
        assertEquals(listOf(first.id, second.id), rows.map { it.id })
        assertEquals(listOf("102.1kg", "73kg"), rows.map { it.weightLabel })
        assertEquals("225lb", BodyWeightRow(first, MassUnit.LB).weightLabel)
    }

    @Test
    fun commaDecimalShowsInlineCorrection() {
        assertEquals(
            "소수점은 쉼표(,) 대신 마침표(.)를 사용해 주세요. 예: 90.9",
            bodyMetricsWeightErrorMessage("90,9", saveAttempted = false)
        )
    }

    @Test
    fun dotDecimalHasNoValidationError() {
        assertNull(bodyMetricsWeightErrorMessage("90.9", saveAttempted = false))
    }

    @Test
    fun emptyWeightIsOnlyMarkedAfterSaveAttempt() {
        assertNull(bodyMetricsWeightErrorMessage("", saveAttempted = false))
        assertEquals(
            "체중을 입력하세요.",
            bodyMetricsWeightErrorMessage("", saveAttempted = true)
        )
    }

    @Test
    fun calendarDateRoundTripsThroughUtcWithoutChangingLocalDate() {
        val selectedDate = "2026-09-30"
        val selectedDateMillis = checkNotNull(dateToUtcMillis(selectedDate))

        assertEquals(selectedDate, dateFromUtcMillis(selectedDateMillis))
    }
}
