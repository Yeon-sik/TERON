package com.yeonsik.fitness.shared.feature.memo

import kotlinx.serialization.json.*
import kotlin.test.*

class MemoExchangeTest {
    private val weight = MemoRecord("w", "2026-12-01", "weight", "체중", kg = 72.5)
    private val strength = MemoRecord("s", weight.day, "strength", "가슴", 600, 3, 300.0)
    private val cardio = MemoRecord("c", weight.day, "cardio", "걷기", 900, bpm = 130.0)
    private val meal = Json.parseToJsonElement("""{"id":"m","user_id":"a","date":"2026-12-01","menu":"밥","calories":420,"protein_grams":21.5}""").jsonObject
    private fun exchange(vararg local: MemoRecord) = MemoExchange("host/a", "a", "phone", local.toList())
    private fun group(vararg entries: Pair<String,JsonArray>) = JsonObject(
        MemoProtocol.tables.associateWith { JsonArray(emptyList()) } + entries.toMap())
    private fun page(rows: JsonObject = group(), echo: JsonObject = group(), more: Boolean = false) =
        buildJsonObject {
            put("contract_version", 1)
            put("server_time", "2026-12-04T12:00:00+00:00")
            put("rows", JsonObject(group() + rows))
            put("echo_rows", JsonObject(group() + echo))
            put("has_more", JsonObject(MemoProtocol.tables.associateWith { JsonPrimitive(more && it == "meal_records") }))
            put("next_cursors", JsonObject(MemoProtocol.tables.associateWith { buildJsonObject {
                put("version", "2026-12-04T11:00:00Z"); put("id", "m")
            } }))
        }.toString()

    private fun changes(sync: MemoExchange) =
        Json.parseToJsonElement(sync.request()).jsonObject.getValue("p_changes").jsonObject

    @Test fun readsMealsAcrossPagesAndHonorsTombstones() {
        val sync = exchange()
        assertTrue(changes(sync).isEmpty())
        assertTrue(sync.accept(page(group("meal_records" to JsonArray(listOf(meal))), more = true)))
        assertFails { sync.snapshot() }
        assertTrue(changes(sync).isEmpty())
        assertFalse(sync.accept(page()))
        val read = sync.cached(sync.snapshot()).single()
        assertEquals("밥", read.title)
        assertEquals(21.5, read.protein)
        assertNull(read.carbs)
        val gone = exchange()
        val deleted = JsonObject(meal + ("deleted_at" to JsonPrimitive("2026-12-04")))
        assertFalse(gone.accept(page(group("meal_records" to JsonArray(listOf(deleted))))))
        assertTrue(gone.cached(gone.snapshot()).isEmpty())
    }

    @Test fun mealsUseAndroidOrderTimeAndUnknownNutritionRules() {
        fun row(id: String, created: String, meta: JsonElement, scope: String = "both") =
            JsonObject(meal + mapOf("id" to JsonPrimitive(id), "created_at" to JsonPrimitive(created),
                "metadata" to meta, "scope" to JsonPrimitive(scope)))
        val dining = Json.parseToJsonElement("""{"meal_kind":"dining_out","store_name":"식당","menu_name":"국수"}""")
        val estimated = JsonPrimitive("""{"nutrition_status":"estimated","eaten_at":"2026-12-01T08:15:00+09:00"}""")
        val sync = exchange()
        sync.accept(page(group("meal_records" to JsonArray(listOf(
            row("a", "12", dining), row("b", "08", estimated), row("c", "06", dining, "memo")
        )))))
        val rows = sync.cached(sync.snapshot())
        assertEquals(2, rows.size)
        assertEquals(MemoMeal("1끼", "08:15", true), rows.first().meal)
        assertEquals(MemoMeal("2끼", "시간 미기록", false), rows.last().meal)
        assertEquals("식당 · 국수", rows.last().title)
        assertNull(rows.last().calories)
        assertEquals(1, RecordInsights.period(rows, weight.day, 7, false).totals.calorieCount)
    }

    @Test fun sendsOnlySummariesAndWeightsAndRetriesWithoutDuplicates() {
        val sync = exchange(weight, strength, cardio)
        assertTrue(sync.accept(page()))
        val outgoing = changes(sync)
        assertEquals(setOf("devices", "workout_records", "weight_records"), outgoing.keys)
        assertEquals(2, outgoing.getValue("workout_records").jsonArray.size)
        assertFalse(sync.accept(page(echo = outgoing)))
        assertEquals(3, sync.written)
        assertEquals(setOf(weight, strength, cardio), sync.cached(sync.snapshot()).toSet())
        val retry = exchange(weight, strength, cardio)
        assertFalse(retry.accept(page(outgoing)))
        assertEquals(0, retry.written)
        val edit = exchange(weight.copy(kg = 73.0))
        assertTrue(edit.accept(page(outgoing)))
        val changes = changes(edit)
        assertFalse(edit.accept(page(echo = changes)))
        assertEquals(73.0, edit.cached(edit.snapshot()).single { it.kind == "weight" }.kg)
    }

    @Test fun blocksForeignOwnersUnacknowledgedWritesAndStalledPagination() {
        val foreign = JsonObject(meal + ("user_id" to JsonPrimitive("b")))
        assertFails { exchange().accept(page(group("meal_records" to JsonArray(listOf(foreign))))) }
        val first = exchange()
        first.accept(page())
        assertFails { MemoExchange("host/b", "b", "phone", emptyList()).cached(first.snapshot()) }
        val write = exchange(weight)
        write.accept(page())
        assertFails { write.accept(page()) }
        assertFails { write.snapshot() }
        val stuck = exchange()
        stuck.accept(page(more = true))
        assertFails { stuck.accept(page(more = true)) }
        assertFails { exchange(weight.copy(kind = "meal")).accept(page()) }
    }

    @Test fun preservesRemoteEditsAndHandlesMultipleBatches() {
        val original = exchange(weight)
        original.accept(page())
        val other = MemoExchange("host/a", "a", "other", listOf(weight.copy(kg = 90.0)))
        assertFalse(other.accept(page(changes(original))))
        assertEquals(1, other.conflicts)
        val many = MemoExchange("host/a", "a", "phone", (1..201).map { weight.copy(id = it.toString()) })
        assertTrue(many.accept(page()))
        assertTrue(many.accept(page(echo = changes(many))))
        assertFalse(many.accept(page(echo = changes(many))))
        assertEquals(201, many.written)
    }

    @Test fun joinsCompletedSetsAcrossPagesAndDeduplicatesAndroidImports() {
        fun rows(json: String) = Json.parseToJsonElement(json).jsonArray
        val sync = exchange()
        sync.accept(page(group(
            "workout_sets" to rows("""[
              {"user_id":"a","id":"one","workout_exercise_id":"e","is_completed":true,"volume_kg":45},
              {"user_id":"a","id":"two","workout_exercise_id":"e","is_completed":false},
              {"user_id":"a","id":"three","workout_exercise_id":"e","is_completed":true}
            ]""")
        ), more = true))
        sync.accept(page(group(
            "workout_records" to rows("""[{"user_id":"a","id":"S","date":"2026-12-01","workout_type":"strength"}]"""),
            "workout_exercises" to rows("""[{"user_id":"a","id":"e","record_id":"S"}]"""),
            "workout_sets" to rows("""[{"user_id":"a","id":"three","deleted_at":"2026-12-01"}]""")
        )))
        val read = sync.cached(sync.snapshot()).single()
        assertEquals(1, read.sets)
        assertEquals(45.0, read.volumeKg)
        assertEquals(listOf(weight), MemoProtocol.additionalRecords(listOf(strength), listOf(read, weight)))
    }

    @Test fun periodsCountDistinctDaysAndKeepUnknownWeightsMissing() {
        val rows = listOf(strength, cardio, weight, weight.copy(id = "next", day = "2026-12-03", kg = 72.0),
            MemoRecord("m", weight.day, "meal", "밥", calories = 420.0, protein = 21.5))
        val result = RecordInsights.period(rows, "2026-12-04", 7, false)
        assertEquals(7, result.days.size)
        assertEquals(listOf(0, 2), result.weeks.map { it.sessions })
        assertEquals(300.0, result.weeks.last().volumeKg)
        assertEquals(1, result.totals.activeDays)
        assertEquals(1500L, result.totals.seconds)
        assertEquals(-0.5, result.totals.weightChangeKg)
        assertEquals(420.0, result.totals.calories)
        assertNull(result.days.last().kg)
        assertEquals(0, RecordInsights.period(rows, "2026-12-04", 7, true).totals.sessions)
    }
}
