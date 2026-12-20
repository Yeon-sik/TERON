package com.yeonsik.fitness.shared.core.somaaccount

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Per-app SOMA session for one product. It never touches the product's local database,
 * legacy login, sync queue or ownership records: signing in, linking and signing out only
 * change this controller's encrypted vault entry.
 *
 * Call from one thread (the UI thread). Account transitions run one at a time; every
 * transition advances [generation] so a response that belongs to a previous account is
 * discarded instead of being shown or stored.
 */
class SomaAccountController(
    private val environment: SomaEnvironment?,
    private val product: SomaProduct,
    private val api: SomaIdentityApi?,
    private val vault: SomaSessionVault,
    private val nowEpochSeconds: () -> Long,
) {
    private val mutableState = MutableStateFlow(
        SomaAccountUiState(
            environment = environment,
            product = product,
            session = if (environment == null || api == null) SomaSessionState.NotConfigured else SomaSessionState.Restoring,
        )
    )
    val state: StateFlow<SomaAccountUiState> = mutableState.asStateFlow()

    private val mutex = Mutex()
    private var generation = 0L
    private var session: SomaStoredSession? = null

    /** The account generation an in-progress transition is allowed to write to. */
    private class Txn(var gen: Long)

    val isConfigured: Boolean get() = environment != null && api != null

    fun dismissMessages() {
        mutableState.value = mutableState.value.copy(failure = null, notice = null)
    }

    /** Restores the encrypted session on app start, then re-confirms it with the server. */
    suspend fun restore() = exclusive(SomaOperation.RESTORING) { gen, identity ->
        val stored = try {
            vault.load()
        } catch (exception: Throwable) {
            null
        }
        if (stored == null || stored.environmentId != environment!!.id || stored.app != product.app) {
            if (stored != null) runCatching { vault.clear() }
            session = null
            publishSignedOut()
            return@exclusive
        }
        session = stored
        publishAccount(stored, verified = false)
        verify(gen, identity)
    }

    /** Re-reads profile and link state. Offline keeps the unverified device copy visible. */
    suspend fun refreshStatus() = exclusive(SomaOperation.REFRESHING) { gen, identity ->
        if (session == null) {
            publishSignedOut()
            return@exclusive
        }
        verify(gen, identity)
        if (mutableState.value.failure == null && session != null) notice(SomaNotice.VERIFIED)
    }

    suspend fun signUp(email: String, password: String, displayName: String) =
        exclusive(SomaOperation.SIGNING_UP) { gen, identity ->
            if (session != null) throw SomaException(SomaFailure.NOT_PERMITTED)
            val address = SomaAccountInput.normalizeEmail(email)
            val owner = identity.signUp(address, password, displayName.trim())
            val pair = identity.login(address, password, null)
            if (pair.somaUserId != owner) throw SomaException(SomaFailure.UNEXPECTED_RESPONSE)
            begin(gen, identity, address, pair, SomaNotice.SIGNED_UP)
        }

    /**
     * Signs in, or switches when a session already exists. A switch sends the current
     * refresh token so Foundation revokes the previous account's session in the same step.
     */
    suspend fun signIn(email: String, password: String) {
        val switching = session != null
        exclusive(if (switching) SomaOperation.SWITCHING else SomaOperation.SIGNING_IN) { gen, identity ->
            val address = SomaAccountInput.normalizeEmail(email)
            val previous = session
            val pair = try {
                identity.login(address, password, previous?.refreshToken)
            } catch (exception: SomaException) {
                if (previous == null || exception.failure != SomaFailure.AUTH_FAILED) throw exception
                // 401 means wrong credentials or a previous session that already ended.
                val previousAlive = try {
                    rotate(gen, identity, previous)
                    true
                } catch (refreshFailure: SomaException) {
                    if (refreshFailure.failure != SomaFailure.SESSION_EXPIRED) throw exception
                    false
                }
                if (previousAlive) throw exception
                // The previous session already ended elsewhere: drop it, then sign in on its own.
                gen.gen = ++generation
                forget()
                publishSignedOut()
                identity.login(address, password, null)
            }
            if (session != null) {
                // Foundation revoked the previous session; hide its account before showing the new one.
                gen.gen = ++generation
                forget()
                publishSignedOut()
            }
            begin(gen, identity, address, pair, if (previous != null) SomaNotice.SWITCHED else SomaNotice.SIGNED_IN)
        }
    }

    /**
     * Ends this app's session only. Local tokens are erased before the network call, and
     * any in-flight request for the old account is invalidated at once.
     */
    suspend fun signOut() {
        if (!isConfigured) return
        generation++
        val ended = session
        session = null
        mutableState.value = mutableState.value.copy(
            session = SomaSessionState.SignedOut,
            operation = SomaOperation.SIGNING_OUT,
            failure = null,
            notice = null,
        )
        val erased = runCatching { vault.clear() }.isSuccess
        mutex.withLock {
            val revoked = ended == null || revoke(api!!, ended)
            mutableState.value = mutableState.value.copy(
                session = if (session == null) SomaSessionState.SignedOut else mutableState.value.session,
                operation = null,
                failure = if (erased) null else SomaFailure.STORAGE,
                notice = if (revoked) SomaNotice.SIGNED_OUT else SomaNotice.SIGNED_OUT_LOCAL_ONLY,
            )
        }
    }

    suspend fun linkLato() = exclusive(SomaOperation.LINKING) { gen, identity ->
        if (product != SomaProduct.LATO) throw SomaException(SomaFailure.NOT_PERMITTED)
        val result = authorized(gen, identity) { identity.linkLato(it) }
        applyLink(gen, result)
    }

    /**
     * Development-only TERON link. The proof comes from the Foundation's synthetic TERON
     * issuer; it is not evidence that the user owns a real TERON account.
     */
    suspend fun linkTeronForDevelopment(productEmail: String, productPassword: String) =
        exclusive(SomaOperation.LINKING) { gen, identity ->
            if (product != SomaProduct.TERON || environment?.devProductProofEnabled != true) {
                throw SomaException(SomaFailure.NOT_CONFIGURED)
            }
            val address = SomaAccountInput.normalizeEmail(productEmail)
            val proof = authorized(gen, identity) { identity.teronDevelopmentProof(it, address, productPassword) }
            val result = authorized(gen, identity) { identity.linkTeron(it, proof.proof) }
            if (result.productUid != proof.productUid) throw SomaException(SomaFailure.UNEXPECTED_RESPONSE)
            applyLink(gen, result)
        }

    suspend fun unlink() = exclusive(SomaOperation.UNLINKING) { gen, identity ->
        authorized(gen, identity) { identity.unlink(it) }
        val current = current(gen)
        val next = current.copy(linkedProducts = current.linkedProducts - product.app)
        store(gen, next)
        publishAccount(next, verified = true)
        notice(SomaNotice.UNLINKED)
    }

    private suspend fun exclusive(
        operation: SomaOperation,
        block: suspend (Txn, SomaIdentityApi) -> Unit,
    ) {
        val identity = api
        if (environment == null || identity == null) {
            mutableState.value = mutableState.value.copy(session = SomaSessionState.NotConfigured)
            return
        }
        if (!mutex.tryLock()) return // A second tap while busy never starts a parallel transition.
        try {
            mutableState.value = mutableState.value.copy(operation = operation, failure = null, notice = null)
            val txn = Txn(generation)
            try {
                block(txn, identity)
            } catch (exception: SomaException) {
                when {
                    // Signed out or switched meanwhile: the old account's result is dropped silently.
                    exception.failure == SomaFailure.ACCOUNT_CHANGED && txn.gen != generation -> Unit
                    exception.failure == SomaFailure.SESSION_EXPIRED && operation !in setOf(
                        SomaOperation.SIGNING_IN, SomaOperation.SIGNING_UP
                    ) -> expire()
                    else -> fail(exception.failure)
                }
            }
        } finally {
            mutableState.value = mutableState.value.copy(operation = null)
            mutex.unlock()
        }
    }

    private suspend fun begin(gen: Txn, identity: SomaIdentityApi, email: String, pair: SomaTokenPair, notice: SomaNotice) {
        ensureCurrent(gen)
        val fresh = SomaStoredSession(
            environmentId = environment!!.id,
            app = product.app,
            somaUserId = pair.somaUserId,
            email = email,
            accessToken = pair.accessToken,
            refreshToken = pair.refreshToken,
            accessExpiresAtEpochSeconds = nowEpochSeconds() + pair.expiresInSeconds,
        )
        try {
            vault.save(fresh)
        } catch (exception: Throwable) {
            // Do not keep a session that could not be secured; end it on the server.
            revoke(identity, fresh)
            throw SomaException(SomaFailure.STORAGE)
        }
        if (gen.gen != generation) {
            // Signed out while saving: undo the write and end the new session.
            runCatching { vault.clear() }
            revoke(identity, fresh)
            throw SomaException(SomaFailure.ACCOUNT_CHANGED)
        }
        session = fresh
        publishAccount(fresh, verified = false)
        verify(gen, identity)
        if (session?.somaUserId == fresh.somaUserId) {
            mutableState.value = mutableState.value.copy(notice = notice)
        }
    }

    private suspend fun verify(gen: Txn, identity: SomaIdentityApi) {
        try {
            val profile = authorized(gen, identity) { identity.me(it) }
            val current = current(gen)
            if (profile.somaUserId != current.somaUserId) throw SomaException(SomaFailure.UNEXPECTED_RESPONSE)
            val next = current.copy(
                displayName = profile.displayName,
                role = profile.role,
                linkedProducts = profile.products,
            )
            store(gen, next)
            publishAccount(next, verified = true)
        } catch (exception: SomaException) {
            if (exception.failure in setOf(SomaFailure.NETWORK, SomaFailure.SERVER_UNAVAILABLE, SomaFailure.RATE_LIMITED)) {
                session?.let { publishAccount(it, verified = false) }
                fail(exception.failure)
            } else {
                throw exception
            }
        }
    }

    /** Uses the access token, renewing once on expiry. Each renewal stores the whole new pair. */
    private suspend fun <T> authorized(gen: Txn, identity: SomaIdentityApi, block: suspend (String) -> T): T {
        var current = current(gen)
        if (current.accessExpiresAtEpochSeconds - ACCESS_MARGIN_SECONDS <= nowEpochSeconds()) {
            current = rotate(gen, identity, current)
        }
        val result = try {
            block(current.accessToken)
        } catch (exception: SomaException) {
            if (exception.failure != SomaFailure.SESSION_EXPIRED) throw exception
            block(rotate(gen, identity, current(gen)).accessToken)
        }
        ensureCurrent(gen)
        return result
    }

    private suspend fun rotate(gen: Txn, identity: SomaIdentityApi, current: SomaStoredSession): SomaStoredSession {
        val pair = identity.refresh(current.refreshToken)
        if (gen.gen != generation || session?.somaUserId != current.somaUserId) {
            // The account changed while renewing: end the orphaned session instead of storing it.
            runCatching { identity.endByRefresh(pair.refreshToken) }
            throw SomaException(SomaFailure.ACCOUNT_CHANGED)
        }
        if (pair.somaUserId != current.somaUserId) throw SomaException(SomaFailure.UNEXPECTED_RESPONSE)
        val next = current.copy(
            accessToken = pair.accessToken,
            refreshToken = pair.refreshToken,
            accessExpiresAtEpochSeconds = nowEpochSeconds() + pair.expiresInSeconds,
        )
        store(gen, next)
        return next
    }

    private suspend fun applyLink(gen: Txn, result: SomaLinked) {
        val current = current(gen)
        if (result.somaUserId != current.somaUserId) throw SomaException(SomaFailure.UNEXPECTED_RESPONSE)
        val next = current.copy(
            linkedProducts = (current.linkedProducts + product.app).distinct().sorted(),
            productUid = result.productUid,
        )
        store(gen, next)
        publishAccount(next, verified = true)
        notice(SomaNotice.LINKED)
    }

    /** Returns true when Foundation confirmed that the session is no longer usable. */
    private suspend fun revoke(identity: SomaIdentityApi, ended: SomaStoredSession): Boolean {
        return try {
            identity.logout(ended.accessToken)
            true
        } catch (exception: SomaException) {
            when (exception.failure) {
                SomaFailure.SESSION_EXPIRED -> try {
                    identity.endByRefresh(ended.refreshToken)
                    true
                } catch (refreshFailure: SomaException) {
                    refreshFailure.failure == SomaFailure.SESSION_EXPIRED
                }
                else -> false
            }
        }
    }

    private suspend fun expire() {
        if (session == null) return
        generation++
        forget()
        mutableState.value = mutableState.value.copy(
            session = SomaSessionState.SignedOut,
            failure = null,
            notice = SomaNotice.SESSION_EXPIRED,
        )
    }

    private suspend fun forget() {
        session = null
        runCatching { vault.clear() }
    }

    private suspend fun store(gen: Txn, next: SomaStoredSession) {
        ensureCurrent(gen)
        try {
            vault.save(next)
        } catch (exception: Throwable) {
            throw SomaException(SomaFailure.STORAGE)
        }
        if (gen.gen != generation) {
            // A sign-out interleaved with the write; never leave the old account on disk.
            runCatching { vault.clear() }
            throw SomaException(SomaFailure.ACCOUNT_CHANGED)
        }
        session = next
    }

    private fun current(gen: Txn): SomaStoredSession {
        ensureCurrent(gen)
        return session ?: throw SomaException(SomaFailure.SESSION_EXPIRED)
    }

    private fun ensureCurrent(gen: Txn) {
        if (gen.gen != generation) throw SomaException(SomaFailure.ACCOUNT_CHANGED)
    }

    private fun publishSignedOut() {
        mutableState.value = mutableState.value.copy(session = SomaSessionState.SignedOut)
    }

    private fun publishAccount(stored: SomaStoredSession, verified: Boolean) {
        val linked = product.app in stored.linkedProducts
        mutableState.value = mutableState.value.copy(
            session = SomaSessionState.SignedIn(
                SomaAccountView(
                    somaUserId = stored.somaUserId,
                    email = stored.email,
                    displayName = stored.displayName,
                    linkState = when {
                        stored.displayName == null && !verified -> SomaLinkState.UNKNOWN
                        linked -> SomaLinkState.LINKED
                        else -> SomaLinkState.NOT_LINKED
                    },
                    productUid = if (linked) stored.productUid else null,
                    verified = verified,
                )
            )
        )
    }

    private fun fail(failure: SomaFailure) {
        mutableState.value = mutableState.value.copy(failure = failure, notice = null)
    }

    private fun notice(notice: SomaNotice) {
        mutableState.value = mutableState.value.copy(notice = notice, failure = null)
    }

    private companion object {
        const val ACCESS_MARGIN_SECONDS = 15
    }
}
