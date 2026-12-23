package com.yeonsik.fitness.shared.feature.information

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.offsetAt
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.*
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

data class ActivitySource(val recordId: String, val title: String, val parentId: String?, val canonical: String)
data class ActivityField(val key: String, val label: String, val optional: Boolean = false)
data class ActivityPreview(
    val kind: String, val values: Map<String, String>, val summary: String, val mappingJson: String,
    val startMillis: Long, val endMillis: Long
)

/** The platform supplies the user-selected document, local store, and fresh UUIDs. */
object ActivityInformation {
    private fun payload(text: String): JsonObject {
        val root = InformationPayload.decode(text, InformationOwner.FITNESS, ::validateUrl) {
            require(it.substring(11, 13).toInt() < 24 && it.substring(17, 19).toInt() < 60)
            Instant.parse(it)
        }
        val type = root.getValue("record_type").jsonPrimitive.content
        require(!type.contains("meal") && !type.startsWith("fitness.nutrition") && !type.startsWith("fitness.food")) {
            "이 검토함은 활동·운동·체중 기록만 지원합니다."
        }
        return root
    }

    private fun validateUrl(url: String) {
        // Only source metadata is retained. Never resolve hosts or open a received URL.
        val match = Regex("""https?://([^/?#]+)(?:[/?#][^\s]*)?""").matchEntire(url)
        val host = match?.groupValues?.get(1).orEmpty()
        require(Regex("""(?:[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?\.)*[a-zA-Z0-9](?:[a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(?::[0-9]{1,5})?""").matches(host)
            && !Regex("""%(?![0-9a-fA-F]{2})""").containsMatchIn(url) && '\\' !in url) {
            "출처 주소는 인증정보 없는 http/https URL이어야 합니다."
        }
    }

    @Throws(Exception::class)
    fun read(text: String): ActivitySource {
        val root = payload(text)
        val canonical = InformationPayload.canonical(root)
        require(canonical.encodeToByteArray().size <= InformationPayload.MAX_BYTES) { "기록은 1 MiB 이하여야 합니다." }
        return ActivitySource(root.getValue("record_id").jsonPrimitive.content, root.getValue("title").jsonPrimitive.content,
            root["supersedes_record_id"]?.jsonPrimitive?.content, canonical)
    }

    @Throws(Exception::class)
    fun draft(newId: String, original: String?): String {
        val source = original?.let(::payload)
        val root = buildJsonObject {
            if (source != null) {
                source.forEach { (key, value) -> put(key, value) }
                put("supersedes_record_id", source.getValue("record_id"))
            } else {
                put("schema_version", "information-record.v1")
                put("owner_app", "fitness")
                put("record_type", "fitness.activity_observation")
                put("title", "새 활동 기록")
                putJsonArray("sources") { add(buildJsonObject { put("source_id", "manual-1"); put("kind", "manual") }) }
                putJsonArray("fields") { add(buildJsonObject {
                    put("key", "note"); put("label", "관찰 내용"); put("value_type", "text"); put("value", "")
                    putJsonArray("source_ids") { add("manual-1") }
                }) }
                putJsonArray("references") {}
            }
            put("record_id", newId)
            put("captured_at", Clock.System.now().toString())
        }
        val result = read(InformationPayload.canonical(root))
        return InformationPayload.pretty(root).takeIf { it.encodeToByteArray().size <= InformationPayload.MAX_BYTES }
            ?: result.canonical
    }

    fun fields(kind: String, mode: String) = buildList {
        add(ActivityField("date", "기록 날짜 · YYYY-MM-DD"))
        if (kind == "weight") add(ActivityField("weight_kg", "체중 · kg"))
        if (kind == "workout") {
            add(ActivityField("activity_name", "운동 이름"))
            add(ActivityField("start_time", "시작 시각 · HH:mm"))
            add(ActivityField("duration_seconds", "총 운동 시간 · 초"))
            if (mode == "resistance") {
                add(ActivityField("sets", "같은 구성의 완료 세트 수"))
                add(ActivityField("reps", "세트당 횟수"))
                add(ActivityField("load_kg", "세트당 총 중량 · kg"))
            }
        }
        add(ActivityField("memo", "메모", true))
    }

    fun sourceValues(payload: JsonObject): Map<String, String> {
        val fields = payload.getValue("fields").jsonArray.map { it.jsonObject }
            .groupBy { it.getValue("key").jsonPrimitive.content.removePrefix("fitness.") }
        val units = mapOf("weight_kg" to "kg", "calories_kcal" to "kcal", "protein_grams" to "g", "carbs_grams" to "g",
            "fat_grams" to "g", "sodium_mg" to "mg", "sugars_grams" to "g", "saturated_fat_grams" to "g",
            "load_kg" to "kg", "duration_seconds" to "s")
        return buildMap {
            for ((key, entries) in fields) {
                val field = entries.singleOrNull() ?: continue
                val raw = (field["value"] as? JsonPrimitive)?.contentOrNull ?: continue
                if (units[key] == field["unit"]?.jsonPrimitive?.content) put(key, raw)
            }
        }
    }

    @Throws(Exception::class)
    fun suggest(text: String, kind: String): Map<String, String> {
        val root = payload(text)
        val values = sourceValues(root).toMutableMap()
        root["occurred_at"]?.jsonPrimitive?.content?.let {
            val time = Instant.parse(it).toLocalDateTime(TimeZone.currentSystemDefault())
            val date = time.date.toString()
            if ("date" !in values) values["date"] = date
            if (values["date"] == date && "start_time" !in values) values["start_time"] = time.time.toString().take(5)
        }
        val allowed = fields(kind, "resistance").map { it.key }
        return values.filterKeys { it in allowed } + if (kind == "workout") mapOf("mode" to "timed") else emptyMap()
    }

    @Throws(Exception::class)
    fun preview(kind: String, values: Map<String, String>) =
        review(kind, values, TimeZone.currentSystemDefault(), Clock.System.now())

    fun review(kind: String, input: Map<String, String>, zone: TimeZone, now: Instant): ActivityPreview {
        require(kind == "weight" || kind == "workout")
        val form = fields(kind, input["mode"].orEmpty())
        val values = input.filterKeys { key -> form.any { it.key == key } }.mapValues { it.value.trim() }.toMutableMap()
        fun required(key: String) = values[key].orEmpty().also {
            require(it.isNotBlank()) { "${form.single { f -> f.key == key }.label} 값을 입력하세요." }
        }
        val date = runCatching { LocalDate.parse(required("date")) }.getOrElse { error("날짜는 YYYY-MM-DD 형식이어야 합니다.") }
        require(date <= now.toLocalDateTime(zone).date) { "미래 기록은 완료된 사실로 반영할 수 없습니다." }
        require(values["memo"].orEmpty().length <= 1000) { "메모는 1000자 이하여야 합니다." }
        fun positive(key: String): Double {
            val raw = required(key)
            require(raw.length <= 128 && Regex("""(?:0|[1-9][0-9]*)(?:\.[0-9]+)?""").matches(raw)) {
                "$key 값은 양수로 입력하세요."
            }
            val number = raw.toDouble()
            require(number > 0 && number.isFinite() && digits(raw) == digits(number.toString())) {
                "$key 값은 실제 기록의 숫자 범위에서 정확하게 표현할 수 없습니다."
            }
            return number
        }
        fun integer(key: String, maximum: Int): Int {
            val number = positive(key)
            require(number <= maximum && number.toInt().toDouble() == number) { "$key 값은 1~$maximum 정수로 입력하세요." }
            values[key] = number.toInt().toString()
            return number.toInt()
        }
        var startMillis = 0L
        var endMillis = 0L
        val summary = if (kind == "weight") {
            positive("weight_kg")
            "$date 체중 " + values.getValue("weight_kg") + " kg · 기존 날짜 기록이 있으면 추가하지 않습니다."
        } else {
            val activity = required("activity_name")
            require(activity.length <= 120) { "운동 이름은 120자 이하여야 합니다." }
            val time = required("start_time")
            require(Regex("""[0-2][0-9]:[0-5][0-9]""").matches(time)) { "시각은 HH:mm 형식이어야 합니다." }
            val duration = integer("duration_seconds", 86400)
            val start = LocalDateTime(date, LocalTime.parse(time)).toInstant(zone)
            val end = start + duration.seconds
            require(end <= now) { "운동 종료 시각이 미래입니다." }
            startMillis = start.toEpochMilliseconds()
            endMillis = end.toEpochMilliseconds()
            values["started_at"] = start.toLocalDateTime(zone).toString() + zone.offsetAt(start)
            values["ended_at"] = end.toLocalDateTime(zone).toString() + zone.offsetAt(end)
            val mode = input["mode"]
            require(mode == "timed" || mode == "resistance") { "운동 기록 방식을 선택하세요." }
            values["mode"] = mode
            "$date $time · $activity · $duration 초 완료\n" + if (mode == "resistance") {
                val count = integer("sets", 100)
                val reps = integer("reps", 10000)
                val load = positive("load_kg")
                require(load * reps * count < Double.MAX_VALUE)
                "$count 세트 × $reps 회 × " + values.getValue("load_kg") + " kg (모든 세트가 같은 구성)"
            } else "시간 기록 1세트 · 중량/횟수/심박/GPS를 만들어 넣지 않습니다."
        }
        val mapping = buildJsonObject {
            put("schema_version", "fitness-native-projection.v1"); put("kind", kind)
            put("time_zone", zone.id); put("values", JsonObject(values.mapValues { JsonPrimitive(it.value) }))
        }
        return ActivityPreview(kind, values, summary, InformationPayload.canonical(mapping), startMillis, endMillis)
    }

    // Compare decimal significand and scale, including when the platform prints a Double in scientific notation.
    private fun digits(raw: String): Pair<String, Int> {
        val parts = raw.lowercase().split('e')
        val token = parts.first()
        val full = token.replace(".", "")
        val significant = full.trimEnd('0')
        val scale = token.substringAfter('.', "").length - (full.length - significant.length) - (parts.getOrNull(1)?.toInt() ?: 0)
        return significant.trimStart('0') to scale
    }
}
