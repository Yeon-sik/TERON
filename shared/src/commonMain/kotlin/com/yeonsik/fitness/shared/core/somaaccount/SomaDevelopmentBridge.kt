package com.yeonsik.fitness.shared.core.somaaccount

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** No user-defined URL, filesystem fallback or product data enters this development-only port. */
interface SomaDevelopmentPlatform {
    /** Empty if missing, null on a vault error. */
    fun readSession(): String?
    /** Null requests deletion of the one app-local session. */
    fun writeSession(value: String?): Boolean
    fun request(base: String, method: String, path: String, bearer: String?, body: String?, reply: SomaDevelopmentReply)
}

interface SomaDevelopmentReply {
    fun complete(response: SomaHttpResponse?)
}

internal class SomaDevelopmentBridge(
    private val environment: SomaEnvironment?,
    private val platform: SomaDevelopmentPlatform
) : SomaHttpTransport, SomaSessionVault {
    val vaultBlocked = MutableStateFlow(false)

    private val allowed: Boolean
        get() = environment?.isDevelopment == true && environment.syntheticEmailOnly &&
            environment.id == SomaEnvironment.LOCAL_DEVELOPMENT_ID && environment.baseUrl == SomaEnvironment.LOCAL_BASE_URL

    fun controller(nowEpochSeconds: () -> Long) = SomaAccountController(
        environment, SomaProduct.TERON, if (allowed) SomaIdentityApi(this, SomaProduct.TERON) else null,
        this, nowEpochSeconds
    )

    override suspend fun load(): SomaStoredSession? = withContext(Dispatchers.Default) {
        check(allowed)
        val raw = platform.readSession()
        val saved = raw?.takeIf { it.isNotEmpty() }?.let { SomaStoredSession.decode(it) }
            ?.takeIf { SomaAccountInput.emailError(it.email, checkNotNull(environment)) == null }
        vaultBlocked.value = raw == null || (raw.isNotEmpty() && saved == null)
        saved
    }

    override suspend fun save(session: SomaStoredSession) = withContext(Dispatchers.Default) {
        check(allowed && !vaultBlocked.value)
        check(session.environmentId == environment?.id && session.app == SomaProduct.TERON.app)
        check(platform.writeSession(session.encode()))
    }

    override suspend fun clear() = withContext(Dispatchers.Default) {
        check(allowed)
        val erased = platform.writeSession(null)
        vaultBlocked.value = !erased
        check(erased)
    }

    override suspend fun send(method: String, path: String, bearer: String?, jsonBody: String?): SomaHttpResponse {
        val env = environment ?: throw SomaNetworkException()
        val permitted = when ("$method $path") {
            "POST /v1/accounts", "POST /v1/sessions", "POST /v1/sessions/refresh", "POST /v1/sessions/end",
            "GET /v1/me", "DELETE /v1/sessions/current", "DELETE /v1/me/products/teron" -> true
            "POST /dev/teron/proofs", "PUT /v1/me/products/teron" -> env.devProductProofEnabled
            else -> false
        }
        if (!allowed || !permitted || bearer?.any { it.isISOControl() } == true) throw SomaNetworkException()
        if (path == "/v1/accounts" || path == "/v1/sessions" || path == "/dev/teron/proofs") {
            val email = runCatching {
                Json.parseToJsonElement(jsonBody.orEmpty()).jsonObject.getValue("email").jsonPrimitive.content
            }.getOrNull()
            if (email == null || SomaAccountInput.emailError(email, env) != null) throw SomaException(SomaFailure.INVALID_INPUT)
        }
        return suspendCancellableCoroutine { continuation ->
            platform.request(env.baseUrl, method, path, bearer, jsonBody, object : SomaDevelopmentReply {
                override fun complete(response: SomaHttpResponse?) {
                    if (!continuation.isActive) return
                    if (response == null || response.body.encodeToByteArray().size > 65_536) {
                        continuation.resumeWithException(SomaNetworkException())
                    } else continuation.resume(response)
                }
            })
        }
    }
}
