package com.yeonsik.fitness.shared.core.somaaccount

import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * In-memory model of the Foundation 1.0.0 contract used only by unit tests: refresh rotation,
 * previous-session revocation, per-session TERON proofs and per-app sessions. It is not the
 * Foundation and proves nothing about the real PostgreSQL/GoTrue behavior.
 */
class FakeFoundation(var now: Long = 1_000_000L, private val accessSeconds: Long = 300) {
    private class Account(val password: String, val id: String, val displayName: String)
    private class Session(val id: String, val owner: String, val app: String, var refresh: String, var jti: Int, var accessExpires: Long, var revoked: Boolean = false)

    private val accounts = mutableMapOf<String, Account>()
    private val teronAccounts = mutableMapOf<String, Pair<String, String>>()
    private val sessions = mutableListOf<Session>()
    private val links = mutableMapOf<Pair<String, String>, Pair<String, Boolean>>()
    private val proofs = mutableMapOf<String, Pair<String, String>>()
    private var counter = 0
    var offline = false
    var failStatus: Int? = null
    var gate: CompletableDeferred<Unit>? = null
    val requests = mutableListOf<String>()

    fun addTeronAccount(email: String, password: String): String = uuid().also { teronAccounts[email] = password to it }

    fun transport(): SomaHttpTransport = object : SomaHttpTransport {
        override suspend fun send(method: String, path: String, bearer: String?, jsonBody: String?): SomaHttpResponse {
            requests += "$method $path"
            gate?.await()
            if (offline) throw SomaNetworkException()
            failStatus?.let { return SomaHttpResponse(it, "{\"detail\":\"provider_unavailable\"}") }
            val body = jsonBody?.let { Json.parseToJsonElement(it).jsonObject } ?: JsonObject(emptyMap())
            return handle(method, path, bearer, body)
        }
    }

    fun isAccessAccepted(access: String) = authorize(access) != null

    fun revokeAll(email: String) {
        val owner = accounts.getValue(email).id
        sessions.filter { it.owner == owner }.forEach { it.revoked = true }
    }

    fun activeSessions(email: String, app: String) =
        sessions.count { it.owner == accounts.getValue(email).id && it.app == app && !it.revoked }

    private fun handle(method: String, path: String, bearer: String?, body: JsonObject): SomaHttpResponse {
        val access = bearer?.let(::authorize)
        return when ("$method $path") {
            "POST /v1/accounts" -> {
                val email = body.s("email")
                if (!email.endsWith("@example.test") || body.s("password").length < 12) status(422)
                else if (email in accounts) status(409)
                else {
                    val account = Account(body.s("password"), uuid(), body.s("display_name"))
                    accounts[email] = account
                    json(201) { put("soma_user_id", account.id) }
                }
            }
            "POST /v1/sessions" -> {
                val account = accounts[body.s("email")]
                if (account == null || account.password != body.s("password")) return status(401)
                val app = body.s("app")
                body["previous_refresh_token"]?.jsonPrimitive?.content?.let { previous ->
                    val prior = sessions.firstOrNull { it.refresh == previous && it.app == app && !it.revoked }
                        ?: return status(401)
                    prior.revoked = true
                }
                val session = Session(uuid(), account.id, app, token(), 1, now + accessSeconds)
                sessions += session
                pair(session)
            }
            "POST /v1/sessions/refresh" -> {
                val session = sessions.firstOrNull { it.refresh == body.s("refresh_token") && !it.revoked } ?: return status(401)
                session.refresh = token()
                session.jti++
                session.accessExpires = now + accessSeconds
                pair(session)
            }
            "POST /v1/sessions/end" -> {
                val session = sessions.firstOrNull { it.refresh == body.s("refresh_token") && !it.revoked } ?: return status(401)
                session.revoked = true
                status(204)
            }
            "DELETE /v1/sessions/current" -> {
                access ?: return status(401)
                access.revoked = true
                status(204)
            }
            "GET /v1/me" -> {
                access ?: return status(401)
                val account = accounts.values.first { it.id == access.owner }
                json(200) {
                    put("soma_user_id", account.id)
                    put("display_name", account.displayName)
                    put("role", "customer")
                    put("permissions", buildJsonArray { add(JsonPrimitive("self.read")) })
                    put("products", buildJsonArray {
                        links.filter { it.key.first == account.id && it.value.second }.keys.map { it.second }.sorted()
                            .forEach { add(JsonPrimitive(it)) }
                    })
                }
            }
            "POST /dev/teron/proofs" -> {
                access ?: return status(401)
                if (access.app != "teron") return status(403)
                val product = teronAccounts[body.s("email")]
                if (product == null || product.first != body.s("password")) return status(403)
                val proof = token()
                proofs[proof] = access.id to product.second
                json(200) {
                    put("proof", proof)
                    put("product_uid", product.second)
                }
            }
            "PUT /v1/me/products/teron" -> {
                access ?: return status(401)
                if (access.app != "teron") return status(403)
                val (sid, productUid) = proofs.remove(body.s("proof")) ?: return status(403)
                if (sid != access.id) return status(403)
                if (links.any { it.key.second == "teron" && it.value.first == productUid && it.key.first != access.owner }) return status(409)
                link(access.owner, "teron", productUid)
            }
            "PUT /v1/me/products/lato" -> {
                access ?: return status(401)
                if (access.app != "lato") return status(403)
                if (body.isNotEmpty()) return status(422)
                link(access.owner, "lato", links[access.owner to "lato"]?.first ?: uuid())
            }
            "DELETE /v1/me/products/teron", "DELETE /v1/me/products/lato" -> {
                access ?: return status(401)
                val product = path.substringAfterLast('/')
                if (access.app != product) return status(403)
                links[access.owner to product]?.let { links[access.owner to product] = it.first to false }
                status(204)
            }
            else -> status(404)
        }
    }

    private fun link(owner: String, product: String, productUid: String): SomaHttpResponse {
        links[owner to product] = productUid to true
        return json(200) {
            put("soma_user_id", owner)
            put("product_uid", productUid)
        }
    }

    private fun authorize(access: String): Session? {
        val parts = access.split(':')
        if (parts.size != 3 || parts[0] != "access") return null
        return sessions.firstOrNull {
            it.id == parts[1] && it.jti.toString() == parts[2] && !it.revoked && it.accessExpires > now
        }
    }

    private fun pair(session: Session) = json(200) {
        put("soma_user_id", session.owner)
        put("access_token", "access:${session.id}:${session.jti}")
        put("refresh_token", session.refresh)
        put("token_type", "Bearer")
        put("expires_in", session.accessExpires - now)
    }

    private fun JsonObject.s(key: String) = this[key]?.jsonPrimitive?.content.orEmpty()
    private fun status(code: Int) = SomaHttpResponse(code, if (code == 204) "" else "{\"detail\":\"x\"}")
    private fun json(code: Int, build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) =
        SomaHttpResponse(code, buildJsonObject(build).toString())

    private fun uuid(): String {
        counter++
        return "00000000-0000-4000-8000-" + counter.toString().padStart(12, '0')
    }

    private fun token(): String {
        counter++
        return "refresh-" + counter.toString().padStart(35, 'x')
    }
}

class MemoryVault : SomaSessionVault {
    var stored: SomaStoredSession? = null
    var failSaves = false
    override suspend fun load() = stored
    override suspend fun save(session: SomaStoredSession) {
        if (failSaves) error("vault unavailable")
        stored = session
    }
    override suspend fun clear() {
        stored = null
    }
}
