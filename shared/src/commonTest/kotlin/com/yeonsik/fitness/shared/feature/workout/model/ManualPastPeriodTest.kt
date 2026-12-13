package com.yeonsik.fitness.shared.feature.workout.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Instant

class ManualPastPeriodTest {
    private val now = Instant.parse("2026-01-02T00:00:00Z")

    @Test fun midnightCrossingKeepsTheSelectedKoreanRecordDayAndTheExactInstants() {
        val period = ManualPastWorkoutRules.read("2026-01-01", "23:30", "60", now)
        assertEquals("2026-01-01", period.day)
        assertEquals("2026-01-01T23:30+09:00", period.start)
        assertEquals("2026-01-02T00:30+09:00", period.end)
        assertEquals(Instant.parse("2026-01-01T14:30:00Z").toEpochMilliseconds(), period.startMillis)
        assertEquals(3_600_000L, period.endMillis - period.startMillis)
    }

    @Test fun acceptsExistingAndroidClockFormatsAndBothDurationBounds() {
        assertEquals("2025-12-31T08:02+09:00", ManualPastWorkoutRules.read("2025-12-31", "8:02", "1", now).start)
        assertEquals("2026-01-01T00:00+09:00", ManualPastWorkoutRules.read("2025-12-31", "24:00", "1440", now).end)
        assertEquals(now.toEpochMilliseconds(), ManualPastWorkoutRules.read("2026-01-02", "8:59", "1", now).endMillis)
    }

    @Test fun rejectsInvalidDaysTimesDurationsAndAnEndInTheFuture() {
        for (draft in listOf(Triple("2025-02-29", "8:00", "1"), Triple("2026-01-01", "24:01", "1"),
            Triple("2026-01-01", "18:00", "1.5"), Triple("2026-01-01", "18:00", "0"),
            Triple("2025-12-31", "18:00", "1441"), Triple("2026-01-02", "9:00", "1"))) {
            assertFailsWith<IllegalArgumentException> { ManualPastWorkoutRules.read(draft.first, draft.second, draft.third, now) }
        }
    }
}
