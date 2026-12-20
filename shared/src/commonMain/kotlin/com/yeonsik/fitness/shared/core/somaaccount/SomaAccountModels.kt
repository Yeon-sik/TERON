package com.yeonsik.fitness.shared.core.somaaccount

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Where SOMA identity requests go. Only the loopback development Foundation exists today;
 * no production issuer, TLS endpoint or email verification has been approved, so builds
 * without a development environment get no account feature at all.
 */
class SomaEnvironment private constructor(
    val id: String,
    val baseUrl: String,
    val isDevelopment: Boolean,
    /** Foundation accepts only `@example.test` addresses and confirms them without mail. */
    val syntheticEmailOnly: Boolean,
    /** `POST /dev/teron/proofs` is a local test credential check, never a real ownership proof. */
    val devProductProofEnabled: Boolean,
) {
    override fun toString() = "SomaEnvironment($id)"

    companion object {
        const val LOCAL_DEVELOPMENT_ID = "local-dev"
        const val LOCAL_BASE_URL = "http://127.0.0.1:58421"

        /** Returns null when this build has no approved SOMA identity server. */
        fun fromBuild(id: String, devProductProof: Boolean): SomaEnvironment? = when (id.trim()) {
            LOCAL_DEVELOPMENT_ID -> SomaEnvironment(
                id = LOCAL_DEVELOPMENT_ID,
                baseUrl = LOCAL_BASE_URL,
                isDevelopment = true,
                syntheticEmailOnly = true,
                devProductProofEnabled = devProductProof,
            )
            else -> null
        }
    }
}

enum class SomaProduct(val app: String, val label: String) {
    TERON("teron", "TERON"),
    LATO("lato", "LATO"),
}

enum class SomaFailure {
    AUTH_FAILED,
    DUPLICATE_ACCOUNT,
    INVALID_INPUT,
    SESSION_EXPIRED,
    NOT_PERMITTED,
    PRODUCT_PROOF_FAILED,
    LINK_CONFLICT,
    RATE_LIMITED,
    SERVER_UNAVAILABLE,
    NETWORK,
    UNEXPECTED_RESPONSE,
    ACCOUNT_CHANGED,
    STORAGE,
    NOT_CONFIGURED,
}

class SomaException(val failure: SomaFailure, val status: Int? = null) :
    Exception("SOMA account failure: ${failure.name}" + (status?.let { " (HTTP $it)" } ?: ""))

/** Connection refused, DNS, TLS or timeout. Never carries request or response bodies. */
class SomaNetworkException(cause: Throwable? = null) : Exception("SOMA server unreachable", cause)

/**
 * The only durable account record. Platform vaults encrypt the whole value with an OS key
 * (Android Keystore / Keychain); it is never written to logs or ordinary preferences.
 */
@Serializable
data class SomaStoredSession(
    val environmentId: String,
    val app: String,
    val somaUserId: String,
    val email: String,
    val accessToken: String,
    val refreshToken: String,
    val accessExpiresAtEpochSeconds: Long,
    val displayName: String? = null,
    val role: String? = null,
    val linkedProducts: List<String> = emptyList(),
    val productUid: String? = null,
) {
    override fun toString() = "SomaStoredSession(app=$app, redacted)"

    fun encode(): String = codec.encodeToString(serializer(), this)

    companion object {
        private val codec = Json { ignoreUnknownKeys = true }
        fun decode(value: String): SomaStoredSession? =
            runCatching { codec.decodeFromString(serializer(), value) }.getOrNull()
    }
}

interface SomaSessionVault {
    suspend fun load(): SomaStoredSession?
    suspend fun save(session: SomaStoredSession)
    suspend fun clear()
}

enum class SomaLinkState { UNKNOWN, NOT_LINKED, LINKED }

/** Account link and record synchronization are separate; no record sync exists yet. */
enum class SomaSyncState { NOT_ENABLED }

data class SomaAccountView(
    val somaUserId: String,
    val email: String,
    val displayName: String?,
    val linkState: SomaLinkState,
    val productUid: String?,
    /** False while showing the encrypted on-device copy that the server has not re-confirmed. */
    val verified: Boolean,
    val syncState: SomaSyncState = SomaSyncState.NOT_ENABLED,
)

sealed interface SomaSessionState {
    data object NotConfigured : SomaSessionState
    data object Restoring : SomaSessionState
    data object SignedOut : SomaSessionState
    data class SignedIn(val account: SomaAccountView) : SomaSessionState
}

enum class SomaOperation { RESTORING, SIGNING_UP, SIGNING_IN, SWITCHING, SIGNING_OUT, REFRESHING, LINKING, UNLINKING }

enum class SomaNotice {
    SIGNED_UP,
    SIGNED_IN,
    SWITCHED,
    SIGNED_OUT,
    SIGNED_OUT_LOCAL_ONLY,
    SESSION_EXPIRED,
    VERIFIED,
    LINKED,
    UNLINKED,
}

data class SomaAccountUiState(
    val environment: SomaEnvironment?,
    val product: SomaProduct,
    val session: SomaSessionState,
    val operation: SomaOperation? = null,
    val failure: SomaFailure? = null,
    val notice: SomaNotice? = null,
) {
    val busy: Boolean get() = operation != null
}
