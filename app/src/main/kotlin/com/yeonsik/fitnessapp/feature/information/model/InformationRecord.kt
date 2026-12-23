package com.yeonsik.fitnessapp.feature.information.model

import com.yeonsik.fitness.shared.feature.information.InformationPayload
import kotlinx.serialization.json.*
import java.net.URI
import java.security.MessageDigest
import java.time.OffsetDateTime

typealias InformationOwner = com.yeonsik.fitness.shared.feature.information.InformationOwner

/** Validated immutable source payload. Receiver review state deliberately lives elsewhere. */
class InformationRecord internal constructor(val payload: JsonObject) {
    val id: String get() = payload.getValue("record_id").jsonPrimitive.content
    val owner: InformationOwner get() = InformationOwner.entries.single { it.wire == payload.getValue("owner_app").jsonPrimitive.content }
    val title: String get() = payload.getValue("title").jsonPrimitive.content
    val canonical: String get() = InformationRecordCodec.canonical(payload)
    val fingerprint: String get() = MessageDigest.getInstance("SHA-256").digest(canonical.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}

object InformationRecordCodec {
    const val MAX_BYTES = InformationPayload.MAX_BYTES
    fun parseValue(text: String, maxBytes: Int = MAX_BYTES) = InformationPayload.parseValue(text, maxBytes)
    fun parseObject(text: String) = InformationPayload.parseObject(text)

    fun decode(text: String, expectedOwner: InformationOwner? = null): InformationRecord =
        InformationRecord(InformationPayload.decode(text, expectedOwner, ::httpUri) { OffsetDateTime.parse(it) })

    fun pretty(record: InformationRecord): String = pretty(record.payload).let {
        if (it.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) it else record.canonical
    }
    fun pretty(value: JsonElement, depth: Int = 0) = InformationPayload.pretty(value, depth)
    fun canonical(value: JsonElement) = InformationPayload.canonical(value)

    private fun httpUri(value: String) {
        val uri = URI(value)
        require(uri.scheme in setOf("http", "https") && !uri.host.isNullOrBlank() && uri.userInfo == null) { "출처 주소는 인증정보 없는 http/https URL이어야 합니다." }
    }
}
