package com.yeonsik.fitnessapp.feature.information.model

import com.yeonsik.fitness.shared.feature.information.ActivityInformation
import kotlinx.serialization.json.*
import java.math.BigDecimal
import java.time.*

enum class InformationProjectionKind(val label: String) { WEIGHT("체중"), MEAL("식사"), WORKOUT("완료 운동") }
data class ProjectionField(val key: String, val label: String, val optional: Boolean = false)
data class InformationProjectionDraft(val kind: InformationProjectionKind, val values: Map<String, String>)
data class InformationProjectionPreview(
    val kind: InformationProjectionKind, val values: Map<String, String>, val summary: String, val mappingJson: String
) {
    fun text(key: String) = values[key].orEmpty()
    fun number(key: String) = text(key).toDouble()
    fun optionalNumber(key: String) = text(key).takeIf { it.isNotBlank() }?.toDouble()
}

/** Explicit user mapping, independent of the source record_type. Unknown values remain empty. */
object InformationProjection {
    private val decimal = Regex("(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?")
    private val common = listOf(ProjectionField("date", "기록 날짜 · YYYY-MM-DD"))
    fun fields(kind: InformationProjectionKind, values: Map<String, String> = emptyMap()): List<ProjectionField> =
        if (kind != InformationProjectionKind.MEAL) {
            ActivityInformation.fields(kind.name.lowercase(), values["mode"].orEmpty()).map { ProjectionField(it.key, it.label, it.optional) }
        } else common + listOf(ProjectionField("time", "섭취 시각 · HH:mm"), ProjectionField("name", "식사 이름"),
            ProjectionField("calories_kcal", "총 열량 · kcal · 정수"), ProjectionField("protein_grams", "총 단백질 · g"),
            ProjectionField("carbs_grams", "총 탄수화물 · g"), ProjectionField("fat_grams", "총 지방 · g"),
            ProjectionField("sodium_mg", "총 나트륨 · mg", true), ProjectionField("sugars_grams", "총 당류 · g", true),
            ProjectionField("saturated_fat_grams", "총 포화지방 · g", true))

    fun draft(record: InformationRecord, kind: InformationProjectionKind, zone: ZoneId = ZoneId.systemDefault()): InformationProjectionDraft {
        require(record.owner == InformationOwner.FITNESS)
        // Alias collisions must not silently choose one source assertion over another.
        val fields = record.payload.getValue("fields").jsonArray.map { it.jsonObject }
            .groupBy { it.getValue("key").jsonPrimitive.content.removePrefix("fitness.") }
            .filterValues { it.size == 1 }.mapValues { it.value.single() }
        val values = ActivityInformation.sourceValues(record.payload).toMutableMap()
        fun sourceTime(text: String?): ZonedDateTime? = text?.let {
            runCatching { OffsetDateTime.parse(it).atZoneSameInstant(zone) }.getOrNull()
        }
        fun suggestTime(time: ZonedDateTime, vararg keys: String) {
            val date = time.toLocalDate().toString()
            // Never combine an explicit conflicting calendar date with a converted instant's time.
            values.putIfAbsent("date", date)
            if (values["date"] == date) keys.forEach {
                values.putIfAbsent(it, time.toLocalTime().toString().take(5))
            }
        }
        val remoteMeal = fields["meal_snapshot"]?.get("value") as? JsonObject
        if (kind == InformationProjectionKind.MEAL && remoteMeal != null) {
            mapOf("menu" to "name", "calories" to "calories_kcal", "protein_grams" to "protein_grams",
                "carbs_grams" to "carbs_grams", "fat_grams" to "fat_grams").forEach { (source, target) ->
                (remoteMeal[source] as? JsonPrimitive)?.takeIf { it != JsonNull }?.let { values.putIfAbsent(target, it.content) }
            }
            val eaten = sourceTime((remoteMeal["eaten_at"] as? JsonPrimitive)?.contentOrNull)
            if (eaten != null) suggestTime(eaten, "time")
            else (remoteMeal["date"] as? JsonPrimitive)?.contentOrNull?.let { values.putIfAbsent("date", it) }
        }
        sourceTime(record.payload["occurred_at"]?.jsonPrimitive?.content)?.let { suggestTime(it, "time", "start_time") }
        if (kind == InformationProjectionKind.WORKOUT) values["mode"] = "timed"
        return InformationProjectionDraft(kind, values)
    }

    fun preview(draft: InformationProjectionDraft, now: ZonedDateTime = ZonedDateTime.now()): InformationProjectionPreview {
        if (draft.kind != InformationProjectionKind.MEAL) {
            val checked = ActivityInformation.review(
                draft.kind.name.lowercase(), draft.values, kotlinx.datetime.TimeZone.of(now.zone.id),
                kotlin.time.Instant.fromEpochSeconds(now.toEpochSecond(), now.nano)
            )
            return InformationProjectionPreview(draft.kind, checked.values, checked.summary, checked.mappingJson)
        }
        val values = draft.values.mapValues { it.value.trim() }.toMutableMap()
        fun required(key: String): String = values[key].orEmpty().also { require(it.isNotBlank()) { "${fields(draft.kind, values).find { f -> f.key == key }?.label ?: key} 값을 입력하세요. 모르는 값은 0으로 채우지 마세요." } }
        fun quantity(key: String, positive: Boolean = false, optional: Boolean = false): BigDecimal? {
            val raw = values[key].orEmpty()
            if (optional && raw.isBlank()) return null
            required(key)
            require(raw.length <= 128 && decimal.matches(raw)) { "$key 값은 단위에 맞는 0 이상의 소수여야 합니다." }
            val number = BigDecimal(raw)
            require(!positive || number > BigDecimal.ZERO) { "$key 값은 0보다 커야 합니다." }
            val converted = number.toDouble()
            require(converted.isFinite() && BigDecimal.valueOf(converted).compareTo(number) == 0) { "$key 값은 실제 기록의 숫자 범위에서 정확하게 표현할 수 없습니다. 원문 검토함에 보관하세요." }
            return number
        }
        fun integer(key: String, maximum: Int, positive: Boolean = true): Int {
            val value = quantity(key, positive)!!
            val result = runCatching { value.intValueExact() }.getOrElse { error("$key 값은 정수여야 합니다.") }
            require(result <= maximum) { "$key 값이 지원 범위를 넘습니다 ($maximum)." }
            values[key] = result.toString()
            return result
        }
        val date = runCatching { LocalDate.parse(required("date")) }.getOrElse { error("날짜는 YYYY-MM-DD 형식이어야 합니다.") }
        require(!date.isAfter(now.toLocalDate())) { "미래 기록은 완료된 사실로 반영할 수 없습니다." }
        require(values["memo"].orEmpty().length <= 1000) { "메모는 1000자 이하여야 합니다." }
        fun time(key: String): LocalTime {
            val text = required(key)
            require(Regex("[0-2][0-9]:[0-5][0-9]").matches(text)) { "시각은 HH:mm 형식이어야 합니다." }
            return runCatching { LocalTime.parse(text) }.getOrElse { error("올바른 시각을 입력하세요.") }
        }
        val summary = run {
                require(required("name").length <= 200) { "식사 이름은 200자 이하여야 합니다." }
                val eaten = date.atTime(time("time")).atZone(now.zone)
                require(!eaten.isAfter(now)) { "미래 식사는 실제 섭취 기록으로 반영할 수 없습니다." }
                integer("calories_kcal", Int.MAX_VALUE, positive = false)
                listOf("protein_grams", "carbs_grams", "fat_grams").forEach { quantity(it) }
                listOf("sodium_mg", "sugars_grams", "saturated_fat_grams").forEach { quantity(it, optional = true) }
                "$date ${values["time"]} · ${values["name"]}\n한 끼 전체: ${values["calories_kcal"]} kcal / 단백질 ${values["protein_grams"]} g / 탄수화물 ${values["carbs_grams"]} g / 지방 ${values["fat_grams"]} g\n미입력 선택 영양값은 모름으로 유지합니다."
        }
        val allowed = fields(draft.kind, values).map { it.key }.toSet()
        val selected = values.filterKeys { it in allowed }
        val mapping = buildJsonObject {
            put("schema_version", "fitness-native-projection.v1"); put("kind", draft.kind.name.lowercase())
            put("time_zone", now.zone.id); put("values", JsonObject(selected.mapValues { JsonPrimitive(it.value) }))
        }
        return InformationProjectionPreview(draft.kind, selected, summary, InformationRecordCodec.canonical(mapping))
    }
}
