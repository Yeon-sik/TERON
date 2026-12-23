package com.yeonsik.fitness.shared.feature.development

import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class DevelopmentEditsTest {
    @Test fun goalStartChangesOnlyWhenTheTargetChanges() {
        val before = DevelopmentEdits.target(null, "2026-12-01", "strength", "3", "legs")
        assertEquals("근력 · 주 3회 · 하체", before.summary)
        assertEquals(before, DevelopmentEdits.target(before, "2026-12-03", "strength", " 3 ", "legs"))
        assertEquals("2026-12-03", DevelopmentEdits.target(before, "2026-12-03", "strength", "4", "legs").effectiveFrom)
        for (value in listOf("0", "8", "3.5")) {
            assertFailsWith<IllegalArgumentException> {
                DevelopmentEdits.target(before, "2026-12-03", "strength", value, "legs")
            }
        }
    }

    @Test fun checkInDoesNotTreatMissingReadinessAsZero() {
        assertNull(DevelopmentEdits.checkIn("0", "  ").readiness)
        assertEquals(5, DevelopmentEdits.checkIn("100000", "5").readiness)
        for (water in listOf("-1", "", "100001")) {
            assertFailsWith<IllegalArgumentException> { DevelopmentEdits.checkIn(water, "") }
        }
        for (readiness in listOf("0", "6", "a")) {
            assertFailsWith<IllegalArgumentException> { DevelopmentEdits.checkIn("1200", readiness) }
        }
    }

    @Test fun bodyEditPreservesOriginalPrecisionAndRejectsInvalidNumbers() {
        val original = 102.05828325
        assertEquals(original, DevelopmentEdits.profile("178", "102.06", MassUnit.KG, original).weightKg)
        assertEquals(original, DevelopmentEdits.profile("", "225", MassUnit.LB, null).weightKg!!, 1e-9)
        assertNull(DevelopmentEdits.profile("178", "", MassUnit.KG, original).weightKg)
        for (value in listOf("", "NaN", "19.9", "401", "Infinity")) {
            assertFailsWith<IllegalArgumentException> { DevelopmentEdits.profile("", value, MassUnit.KG, null) }
        }
        assertFailsWith<IllegalArgumentException> { DevelopmentEdits.profile("301", "75", MassUnit.KG, null) }
    }
}
