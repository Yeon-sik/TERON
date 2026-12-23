package com.yeonsik.fitness.shared.feature.cardio.model

import com.yeonsik.fitness.shared.feature.cardio.ui.CardioDisplay
import com.yeonsik.fitness.shared.feature.cardio.ui.CardioManualDistanceInput
import com.yeonsik.fitness.shared.feature.cardio.ui.cardioSummaryFacts
import kotlin.test.*

class CardioRecordingInputTest {
    @Test fun outdoorSummaryDistinguishesEnteredDistanceFromUnmeasuredGpsAndImportedTotals() {
        val session = CardioSessionSnapshot("row", "walking", "실외 걷기", "completed", 1L, null,
            1_200_000, 0.0, 0, "not_used", 135.0, manualDistanceMeters = 1100.0)
        val entered = cardioSummaryFacts(session, 1200, 135.0, 1100.0, transferred = false, reportedDistance = true)
        assertEquals("저장된 거리", entered.distanceSource)
        assertEquals(1100.0, entered.meters)
        val unmeasured = cardioSummaryFacts(session, 1200, 135.0, 0.0, transferred = false, reportedDistance = false)
        assertFalse(unmeasured.showDistance)
        assertNull(unmeasured.meters)
        val indoor = cardioSummaryFacts(session.copy(environment = CardioEnvironment.INDOOR), 1200, 135.0,
            1100.0, transferred = false, reportedDistance = true)
        assertEquals("기구 표시값 · 직접 입력", indoor.distanceSource)
        val imported = cardioSummaryFacts(null, null, null, 3250.0, transferred = true, reportedDistance = true)
        assertEquals("저장된 거리", imported.distanceSource)
        assertEquals(3250.0, imported.meters)
        assertEquals("저장된 기록", imported.heartRateDetail)
        assertNull(imported.seconds)
    }

    @Test fun dialogsUseRecordedDistanceAndOnlyWarnAboutGpsForOutdoorSessions() {
        val row = CardioSessionSnapshot(
            "record", "running", "실외 달리기", "paused", 0L, null, 1200_000L,
            3250.0, 24, "stopped", 145.0
        )
        assertEquals("평균 심박수 수정", CardioDisplay.measurementTitle(row, false))
        assertEquals("실외 달리기 완료", CardioDisplay.measurementTitle(row, true))
        assertEquals("3.25km · 00:20:00", CardioDisplay.measurementDescription(row, 1200))
        assertEquals("00:20:00", CardioDisplay.measurementDescription(row.copy(acceptedPointCount = 0), 1200))
        assertTrue("GPS 좌표" in CardioDisplay.cancellationMessage(row))
        val indoor = row.copy(environment = CardioEnvironment.INDOOR, manualDistanceMeters = 700.0)
        assertEquals("0.70km · 00:20:00", CardioDisplay.measurementDescription(indoor, 1200))
        assertFalse("GPS" in CardioDisplay.cancellationMessage(indoor))
    }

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
