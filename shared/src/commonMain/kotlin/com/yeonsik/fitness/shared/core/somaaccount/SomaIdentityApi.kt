package com.yeonsik.fitness.shared.core.somaaccount

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

class SomaHttpResponse(val status: Int, val body: String) {
    override fun toString() = "SomaHttpResponse($status)"
}

/**
 * Platform HTTP. Implementations must send only to the environment base URL, disable proxies
 * and redirects, and throw [SomaNetworkException] for connection failures. Never log bodies or
 * the Authorization header.
 */
interface SomaHttpTransport {
    suspend fun send(method: String, path: String, bearer: String?, jsonBody: String?): SomaHttpResponse
}

class SomaTokenPair(
    val somaUserId: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresInSeconds: Long,
) {
    override fun toString() = "SomaTokenPair(redacted)"
}

data class SomaProfile(
    val somaUserId: String,
    val displayName: String,
    val role: String,
    val products: List<String>,
)

data class SomaLinked(val somaUserId: String, val productUid: String)

class SomaProof(val proof: String, val productUid: String) {
    override fun toString() = "SomaProof(redacted)"
}

/** Foundation `openapi.json` 1.0.0 client. Request and response shapes are not extended. */
class SomaIdentityApi(private val transport: SomaHttpTransport, private val product: SomaProduct) {
    private enum class Context { SIGNUP, LOGIN, SESSION, PROOF, LINK }

    suspend fun signUp(email: String, password: String, displayName: String): String {
        val body = buildJsonObject {
            put("email", email)
            put("password", password)
            put("display_name", displayName)
        }
        val json = call("POST", "/v1/accounts", null, body, Context.SIGNUP, expected = 201)
        return uuid(json, "soma_user_id")
    }

    suspend fun login(email: String, password: String, previousRefreshToken: String?): SomaTokenPair {
        val body = buildJsonObject {
            put("email", email)
            put("password", password)
            put("app", product.app)
            if (previousRefreshToken != null) put("previous_refresh_token", previousRefreshToken)
        }
        return pair(call("POST", "/v1/sessions", null, body, Context.LOGIN))
    }

    suspend fun refresh(refreshToken: String): SomaTokenPair =
        pair(call("POST", "/v1/sessions/refresh", null, buildJsonObject { put("refresh_token", refreshToken) }, Context.SESSION))

    suspend fun me(access: String): SomaProfile {
        val json = call("GET", "/v1/me", access, null, Context.SESSION)
        val products = (json["products"] as? JsonArray)?.map {
            (it as? JsonPrimitive)?.contentOrNull ?: throw SomaException(SomaFailure.UNEXPECTED_RESPONSE)
        } ?: throw SomaException(SomaFailure.UNEXPECTED_RESPONSE)
        return SomaProfile(uuid(json, "soma_user_id"), text(json, "display_name"), text(json, "role"), products)
    }

    suspend fun logout(access: String) {
        call("DELETE", "/v1/sessions/current", access, null, Context.SESSION, expected = 204)
    }

    suspend fun endByRefresh(refreshToken: String) {
        call("POST", "/v1/sessions/end", null, buildJsonObject { put("refresh_token", refreshToken) }, Context.SESSION, expected = 204)
    }

    /** LATO links with an empty body: no guest, device, sleep or file identifier is sent. */
    suspend fun linkLato(access: String): SomaLinked =
        linked(call("PUT", "/v1/me/products/lato", access, JsonObject(emptyMap()), Context.LINK))

    /** Local development only. Foundation checks a synthetic TERON issuer, not the real product. */
    suspend fun teronDevelopmentProof(access: String, email: String, password: String): SomaProof {
        val body = buildJsonObject {
            put("email", email)
            put("password", password)
        }
        val json = call("POST", "/dev/teron/proofs", access, body, Context.PROOF)
        return SomaProof(text(json, "proof"), uuid(json, "product_uid"))
    }

    suspend fun linkTeron(access: String, proof: String): SomaLinked =
        linked(call("PUT", "/v1/me/products/teron", access, buildJsonObject { put("proof", proof) }, Context.LINK))

    suspend fun unlink(access: String) {
        call("DELETE", "/v1/me/products/${product.app}", access, null, Context.LINK, expected = 204)
    }

    private suspend fun call(
        method: String,
        path: String,
        bearer: String?,
        body: JsonObject?,
        context: Context,
        expected: Int = 200,
    ): JsonObject {
        val response = try {
            transport.send(method, path, bearer, body?.toString())
        } catch (exception: SomaNetworkException) {
            throw SomaException(SomaFailure.NETWORK)
        }
        if (response.status != expected) throw SomaException(failureFor(response.status, context), response.status)
        if (expected == 204) return JsonObject(emptyMap())
        return runCatching { Json.parseToJsonElement(response.body).jsonObject }
            .getOrElse { throw SomaException(SomaFailure.UNEXPECTED_RESPONSE, response.status) }
    }

    private fun failureFor(status: Int, context: Context): SomaFailure = when {
        status == 401 && context == Context.LOGIN -> SomaFailure.AUTH_FAILED
        status == 401 -> SomaFailure.SESSION_EXPIRED
        status == 403 && context == Context.PROOF -> SomaFailure.PRODUCT_PROOF_FAILED
        status == 403 -> SomaFailure.NOT_PERMITTED
        status == 409 && context == Context.SIGNUP -> SomaFailure.DUPLICATE_ACCOUNT
        status == 409 -> SomaFailure.LINK_CONFLICT
        status == 422 -> SomaFailure.INVALID_INPUT
        status == 429 -> SomaFailure.RATE_LIMITED
        status >= 500 -> SomaFailure.SERVER_UNAVAILABLE
        else -> SomaFailure.UNEXPECTED_RESPONSE
    }

    private fun pair(json: JsonObject): SomaTokenPair {
        if (text(json, "token_type") != "Bearer") throw SomaException(SomaFailure.UNEXPECTED_RESPONSE)
        val expires = (json["expires_in"] as? JsonPrimitive)?.intOrNull
            ?: throw SomaException(SomaFailure.UNEXPECTED_RESPONSE)
        if (expires <= 0) throw SomaException(SomaFailure.UNEXPECTED_RESPONSE)
        return SomaTokenPair(uuid(json, "soma_user_id"), text(json, "access_token"), text(json, "refresh_token"), expires.toLong())
    }

    private fun linked(json: JsonObject) = SomaLinked(uuid(json, "soma_user_id"), uuid(json, "product_uid"))

    private fun text(json: JsonObject, key: String): String =
        (json[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotEmpty() }
            ?: throw SomaException(SomaFailure.UNEXPECTED_RESPONSE)

    private fun uuid(json: JsonObject, key: String): String = text(json, key).lowercase().also {
        if (!uuidPattern.matches(it)) throw SomaException(SomaFailure.UNEXPECTED_RESPONSE)
    }

    private companion object {
        val uuidPattern = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
    }
}
