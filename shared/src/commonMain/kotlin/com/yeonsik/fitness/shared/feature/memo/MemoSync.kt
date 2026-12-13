package com.yeonsik.fitness.shared.feature.memo

import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import kotlin.time.Instant

/** The existing Memo RPC is shared with Android's Room adapter. */
object MemoProtocol {
    const val VERSION = 1
    const val FUNCTION = "sync_fitness_data_v1"
    val tables = listOf("devices", "workout_records", "workout_exercises", "workout_sets", "meal_records", "weight_records")

    fun additionalRecords(local: List<MemoRecord>, remote: List<MemoRecord>): List<MemoRecord> {
        val present = local.mapTo(mutableSetOf()) { it.key }
        return remote.filter { present.add(it.key) }
    }

    fun request(changes: String, cursors: String, limit: Int): String {
        require(limit in 1..500)
        return buildJsonObject {
            put("p_changes", Json.parseToJsonElement(changes).jsonObject)
            put("p_cursors", Json.parseToJsonElement(cursors).jsonObject)
            put("p_limit", limit)
        }.toString()
    }
}

@Serializable
data class MemoRecord(
    val id: String, val day: String, val kind: String, val title: String,
    val seconds: Int = 0, val sets: Int = 0, val volumeKg: Double = 0.0, val kg: Double = 0.0,
    val calories: Double? = null, val protein: Double? = null, val carbs: Double? = null,
    val fat: Double? = null, val bpm: Double? = null, val meal: MemoMeal? = null
) {
    internal val table get() = when (kind) {
        "weight" -> "weight_records"
        "meal" -> "meal_records"
        else -> "workout_records"
    }
    internal val key get() = "$table:${id.lowercase()}"
}

@Serializable
data class MemoMeal(val label: String, val time: String, val estimated: Boolean)

@Serializable
private data class Snapshot(val account: String, val records: List<MemoRecord>)

private fun JsonObject.text(key: String) = get(key)?.jsonPrimitive?.contentOrNull
private fun JsonObject.number(key: String) = get(key)?.jsonPrimitive?.doubleOrNull
private val visibleTables = setOf("workout_records", "meal_records", "weight_records")

private fun JsonObject.meal(id: String, day: String, index: Int): MemoRecord {
    val meta = when (val value = get("metadata")) {
        is JsonObject -> value
        is JsonPrimitive -> runCatching { Json.parseToJsonElement(value.content) as? JsonObject }.getOrNull()
        else -> null
    }
    fun field(key: String) = meta?.text(key)?.trim()?.ifBlank { null } ?: text(key).orEmpty().trim()
    val dining = field("meal_kind").equals("dining_out", ignoreCase = true)
    val menu = field("menu")
    val title = if (dining) listOf(
        field("store_name").ifBlank { "가게 미기록" }, field("branch_name"),
        field("menu_name").ifBlank { menu.ifBlank { "메뉴 미기록" } }
    ).filter(String::isNotBlank).joinToString(" · ") else menu.ifBlank { "메뉴 미기록" }
    val status = field("nutrition_status").ifBlank { if (dining) "unknown" else "recorded" }
    fun amount(key: String) = number(key)?.takeIf { status != "unknown" && it.isFinite() && it >= 0 }
    val time = Regex("""^([01]?[0-9]|2[0-3]):[0-5][0-9](?=$|[:Z+-])""")
        .find(field("eaten_at").substringAfter('T'))?.value?.padStart(5, '0') ?: "시간 미기록"
    return MemoRecord(id, day, "meal", title, calories = amount("calories"), protein = amount("protein_grams"),
        carbs = amount("carbs_grams"), fat = amount("fat_grams"),
        meal = MemoMeal("${index + 1}끼", time, status == "estimated"))
}

private fun JsonObject.record(table: String, mealIndex: Int = 0): MemoRecord? {
    if (text("deleted_at") != null) return null
    if (text("scope") !in setOf(null, "fitness", "both")) return null
    val id = getValue("id").jsonPrimitive.content.lowercase()
    val day = LocalDate.parse(getValue("date").jsonPrimitive.content).toString()
    return when (table) {
        "meal_records" -> meal(id, day, mealIndex)
        "weight_records" -> MemoRecord(id, day, "weight", "체중", kg = requireNotNull(number("weight_kg")))
        else -> {
            val meta = get("metadata") as? JsonObject
            MemoRecord(id, day, text("workout_type") ?: "other", text("exercise_name").orEmpty(),
                seconds = number("duration_seconds")?.toInt() ?: 0,
                sets = meta?.number("completed_sets")?.toInt() ?: 0,
                volumeKg = meta?.number("volume_kg") ?: number("total_volume_kg") ?: 0.0,
                bpm = number("average_heart_rate"))
        }
    }
}

/**
 * One exchange per manual refresh. Pull a complete owner snapshot before planning writes.
 * Only publish finished summaries and weights supplied by the host. A missing local row is
 * never a deletion request. A failed exchange leaves the previous cache intact.
 */
class MemoExchange(private val account: String, private val owner: String, private val device: String,
                   private val local: List<MemoRecord>) {
    private val rows = mutableMapOf<String, JsonObject>()
    // Keep only the relationships and explicit volume needed for Android summaries.
    // Legacy sets can lack load multipliers, so never guess volume from reps alone.
    private val exerciseParents = mutableMapOf<String, String>()
    private val completedSets = mutableMapOf<String, Pair<String, Double>>()
    private var cursors = JsonObject(emptyMap())
    private var reading = true
    private var batches = emptyList<List<MemoRecord>>()
    private var clock = ""
    private var calls = 0
    var written = 0
        private set
    var conflicts = 0
        private set

    fun functionName() = MemoProtocol.FUNCTION

    @Throws(Exception::class)
    fun cached(raw: String): List<MemoRecord> {
        val snapshot = Json.decodeFromString<Snapshot>(raw)
        require(snapshot.account == account)
        return snapshot.records
    }

    @Throws(Exception::class)
    fun snapshot(): String {
        check(!reading && batches.isEmpty())
        val counts = mutableMapOf<String, Int>()
        val setsByWorkout = completedSets.values.groupBy { exerciseParents[it.first] }
        val records = rows.entries.sortedWith(compareBy({ it.value.text("created_at") }, { it.key }))
            .mapNotNull { (key, row) ->
                val index = counts[row.text("date")] ?: 0
                val item = row.record(key.substringBefore(':'), index)
                if (item?.meal != null) counts[item.day] = index + 1
                val sets = item?.let { setsByWorkout[it.id] }
                if (item?.kind == "strength" && !sets.isNullOrEmpty()) item.copy(
                    sets = sets.size,
                    volumeKg = item.volumeKg.takeIf { it > 0 } ?: sets.sumOf { it.second }
                ) else item
            }
        return Json.encodeToString(Snapshot.serializer(), Snapshot(account, records.sortedByDescending { it.day }))
    }

    @Throws(Exception::class)
    fun request(): String {
        check(++calls <= 1000 && owner.isNotBlank() && device.isNotBlank())
        val changes = buildJsonObject {
            if (!reading && batches.first().isNotEmpty()) {
                put("devices", buildJsonArray { add(buildJsonObject {
                    put("id", device); put("user_id", owner); put("name", "Fitness iPhone")
                    put("last_seen_at", clock); put("app_version", "ios")
                }) })
                batches.first().groupBy { it.table }.forEach { (table, records) ->
                    put(table, JsonArray(records.map { it.upload() }))
                }
            }
        }
        return MemoProtocol.request(changes.toString(), cursors.toString(), 250)
    }

    private fun MemoRecord.upload() = buildJsonObject {
        val old = rows[key]
        put("id", id); put("user_id", owner); put("date", day); put("device_id", device)
        put("created_at", old?.text("created_at") ?: clock); put("updated_at", clock)
        put("source_app", "fitness"); put("scope", "both"); put("is_backfilled", false)
        put("metadata", buildJsonObject {
            (old?.get("metadata") as? JsonObject)?.forEach { (k, v) -> put(k, v) }
            put("fitness_device", device)
            put("fitness_written_at", clock)
            if (kind != "weight") { put("completed_sets", sets); put("volume_kg", volumeKg) }
        })
        if (kind == "weight") put("weight_kg", kg) else {
            put("workout_type", kind); put("category", if (kind == "cardio") "유산소" else "무산소")
            put("exercise_name", title); put("duration_seconds", seconds); put("total_volume_kg", volumeKg)
            bpm?.let { put("average_heart_rate", it) }
        }
    }

    private fun ingest(group: JsonObject) {
        for ((table, items) in group) {
            require(table in MemoProtocol.tables)
            for (item in items.jsonArray) {
                val row = item.jsonObject
                require(row.text("user_id") == owner)
                val id = row.getValue("id").jsonPrimitive.content.lowercase()
                val deleted = row.text("deleted_at") != null
                when (table) {
                    in visibleTables -> rows["$table:$id"] = row
                    "workout_exercises" -> if (deleted) exerciseParents.remove(id)
                        else exerciseParents[id] = requireNotNull(row.text("record_id")).lowercase()
                    "workout_sets" -> if (deleted || row.text("is_completed") != "true") completedSets.remove(id)
                        else completedSets[id] = requireNotNull(row.text("workout_exercise_id")).lowercase() to
                            (row.number("volume_kg") ?: 0.0)
                }
            }
        }
    }

    private fun plan() {
        require(local.distinctBy { it.key }.size == local.size)
        batches = local.filter { item ->
            require(item.kind in setOf("strength", "cardio", "weight"))
            LocalDate.parse(item.day)
            require(item.id.isNotBlank() && item.seconds >= 0 && item.sets >= 0 &&
                item.volumeKg.isFinite() && item.volumeKg >= 0 &&
                (item.kind != "weight" || item.kg.isFinite() && item.kg > 0))
            val old = rows[item.key] ?: return@filter true
            val previous = old.record(item.table)
            if (previous == item) return@filter false
            val metadata = old["metadata"] as? JsonObject
            val mine = old.text("device_id") == device && metadata?.text("fitness_device") == device &&
                metadata.text("fitness_written_at")?.let(Instant::parse) == old.text("updated_at")?.let(Instant::parse)
            if (!mine || previous == null) { conflicts++; false } else true
        }.chunked(200)
    }

    /** True when another request is needed. Only acknowledge writes echoed by Memo. */
    @Throws(Exception::class)
    fun accept(response: String): Boolean {
        val page = Json.parseToJsonElement(response).jsonObject
        require(page["contract_version"]?.jsonPrimitive?.int == MemoProtocol.VERSION)
        val incoming = page.getValue("rows").jsonObject
        val more = page.getValue("has_more").jsonObject
        val next = page.getValue("next_cursors").jsonObject
        require(MemoProtocol.tables.all { it in incoming && it in more && it in next })
        ingest(incoming)
        val pending = more.filterValues { it.jsonPrimitive.boolean }.keys
        require(pending.all { next[it] != null && next[it] != cursors[it] })
        cursors = next
        if (!reading) {
            val echo = page.getValue("echo_rows").jsonObject
            ingest(echo)
            for (sent in batches.first()) {
                val saved = echo.getValue(sent.table).jsonArray.single { it.jsonObject.text("id")?.lowercase() == sent.id }
                if (saved.jsonObject.record(sent.table) == sent) written++ else conflicts++
            }
            batches = batches.drop(1)
        }
        if (reading && pending.isEmpty()) {
            clock = Instant.parse(page.getValue("server_time").jsonPrimitive.content).toString()
            reading = false
            plan()
        }
        if (!reading && batches.isEmpty() && pending.isNotEmpty()) {
            // Drain concurrent changes without planning a second upload.
            batches = listOf(emptyList())
        }
        return reading || batches.isNotEmpty()
    }
}
