package com.yeonsik.fitness.shared.feature.information

import kotlinx.datetime.TimeZone
import kotlin.test.*
import kotlin.time.Instant

class ActivityInformationTest {
    private val id = "12345678-1234-4234-8234-1234567890ab"
    private val other = "12345678-1234-4234-8234-1234567890ac"
    private val raw = """{"schema_version":"information-record.v1","record_id":"$id","owner_app":"fitness",
        "record_type":"fitness.observation","title":"활동","captured_at":"2026-11-05T23:00:00Z",
        "sources":[{"source_id":"manual","kind":"manual"}],"references":[],
        "fields":[{"key":"weight_kg","value_type":"decimal","unit":"kg","value":"65.1200"},
                  {"key":"evidence","value_type":"json","value":{"raw":12345678901234567890.0100}}]}"""
    private val zone = TimeZone.of("Asia/Seoul")
    private val now = Instant.parse("2026-11-06T12:00:00Z")

    @Test fun immutableEnvelopeRejectsAmbiguousKeysAndForeignOwnership() {
        val source = ActivityInformation.read(raw)
        assertTrue(source.canonical.contains("12345678901234567890.0100"))
        assertEquals(source, ActivityInformation.read(source.canonical))
        val amendment = ActivityInformation.read(ActivityInformation.draft(other, raw))
        assertEquals(id, amendment.parentId)
        assertEquals(other, amendment.recordId)
        assertTrue(amendment.canonical.contains("12345678901234567890.0100"))
        for (invalid in listOf(
            raw.replace("\"raw\":", "\"raw\":0,\"\\u0072aw\":"),
            raw.replace("fitness", "healthtrace"),
            raw.replace("weight_kg", "healthtrace.weight"),
            raw.replace("fitness.observation", "fitness.remote_meal_review"),
            raw.replace("2026-11-05", "2026-02-30"),
            raw.replace("\"manual\"}", "\"url\",\"uri\":\"https://user@example.com\"}")
        )) assertFails { ActivityInformation.read(invalid) }
    }

    @Test fun captureTimeDoesNotFillObservationDayAndOnlyExactUnitsPrefill() {
        assertEquals(mapOf("weight_kg" to "65.1200"), ActivityInformation.suggest(raw, "weight"))
        assertTrue(ActivityInformation.suggest(raw.replace("\"kg\"", "\"lb\""), "weight").isEmpty())
        val mapped = mapOf("date" to "2026-11-06", "weight_kg" to "65.1200")
        val reviewed = ActivityInformation.review("weight", mapped, zone, now)
        assertEquals("65.1200", reviewed.values["weight_kg"])
        assertTrue(reviewed.mappingJson.contains("fitness-native-projection.v1"))
        for (bad in listOf("", "-1", "0", "NaN", "0.1000000000000000001")) {
            assertFails { ActivityInformation.review("weight", mapped + ("weight_kg" to bad), zone, now) }
        }
    }

    @Test fun onlyApprovedMappingFieldsSurviveAndFutureOrInvalidSetsFail() {
        val form = mapOf("date" to "2026-11-06", "start_time" to "09:30", "duration_seconds" to "600",
            "activity_name" to "테스트", "mode" to "resistance", "sets" to "3", "reps" to "10", "load_kg" to "20")
        val checked = ActivityInformation.review("workout", form, zone, now)
        assertEquals("2026-11-06T09:40+09:00", checked.values["ended_at"])
        assertEquals(600_000L, checked.endMillis - checked.startMillis)
        val timed = ActivityInformation.review("workout", form + ("mode" to "timed"), zone, now)
        assertNull(timed.values["load_kg"])
        assertNull(timed.values["reps"])
        for (invalid in listOf("sets" to "101", "reps" to "0", "load_kg" to "0", "start_time" to "21:00")) {
            assertFails { ActivityInformation.review("workout", form + invalid, zone, now) }
        }
    }
}
