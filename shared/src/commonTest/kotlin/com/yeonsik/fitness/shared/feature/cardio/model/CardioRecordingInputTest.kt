package com.yeonsik.fitness.shared.feature.cardio.model

import com.yeonsik.fitness.shared.feature.cardio.ui.CardioDisplay
import com.yeonsik.fitness.shared.feature.cardio.ui.CardioManualDistanceInput
import kotlin.test.*

class CardioRecordingInputTest {
    @Test fun explicitPauseDoesNotDrawTravelBetweenTwoSegments() {
        val route = CardioRouteProjection.builder(4, 4)
        route.add(1000, 37.0, 127.0).add(2000, 37.0, 127.0001)
        route.startSegment()
        route.add(3000, 38.0, 128.0).add(4000, 38.0, 128.0001)
        assertEquals(listOf(2, 2), route.build().segments.map { it.size })
    }

    @Test fun optionalMeasurementsUseTheSameUnitsAtEntryAndInHistory() {
        val meters = CardioManualDistanceInput.parseKilometers("3,25")!!
        assertEquals(3250.0, meters)
        assertEquals("3.25", CardioDisplay.formatDistanceKilometers(meters))
        assertEquals("00:20:00", CardioDisplay.formatElapsed(1200))
        assertEquals("6:09 /km", CardioDisplay.paceLabel(1200, meters))
        assertEquals("9.8 km/h", CardioDisplay.speedLabel(1200, meters))
        assertEquals(145, CardioManualDistanceInput.parseHeartRate(" 145 "))
        assertNull(CardioManualDistanceInput.parseHeartRate(" "))
        for (invalid in listOf("0", "-10", "144.7", "2147483648")) {
            assertFailsWith<IllegalArgumentException> { CardioManualDistanceInput.parseHeartRate(invalid) }
        }
        assertEquals("미측정", CardioDisplay.paceLabel(1200, 0.0))
    }
}
