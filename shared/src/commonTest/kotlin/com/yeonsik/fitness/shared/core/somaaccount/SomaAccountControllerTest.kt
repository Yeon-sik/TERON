package com.yeonsik.fitness.shared.core.somaaccount

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SomaAccountControllerTest {
    private val dev = SomaEnvironment.fromBuild("local-dev", devProductProof = true)!!
    private val aEmail = "alpha@example.test"
    private val bEmail = "bravo@example.test"
    private val aPass = "alpha-password-1"
    private val bPass = "bravo-password-1"

    private fun controller(
        server: FakeFoundation,
        product: SomaProduct = SomaProduct.TERON,
        vault: MemoryVault = MemoryVault(),
        environment: SomaEnvironment? = dev,
    ) = SomaAccountController(environment, product, SomaIdentityApi(server.transport(), product), vault) { server.now }

    private fun SomaAccountController.account(): SomaAccountView =
        assertIs<SomaSessionState.SignedIn>(state.value.session).account

    @Test
    fun buildWithoutEnvironmentHasNoAccountFeatureAndNoRequests() = runTest {
        val server = FakeFoundation()
        val subject = controller(server, environment = null)
        subject.restore()
        subject.signIn(aEmail, aPass)
        assertEquals(SomaSessionState.NotConfigured, subject.state.value.session)
        assertTrue(server.requests.isEmpty())
        assertNull(SomaEnvironment.fromBuild("", devProductProof = true))
        assertNull(SomaEnvironment.fromBuild("production", devProductProof = false))
    }

    @Test
    fun signUpOnTeronThenSameAccountOnLatoSharesUuidWithIndependentSessions() = runTest {
        val server = FakeFoundation()
        val teron = controller(server, SomaProduct.TERON)
        teron.restore()
        assertEquals(SomaSessionState.SignedOut, teron.state.value.session)
        teron.signUp(aEmail, aPass, "  알파  ")
        val onTeron = teron.account()
        assertEquals(SomaNotice.SIGNED_UP, teron.state.value.notice)
        assertTrue(onTeron.verified)
        assertEquals("알파", onTeron.displayName)
        assertEquals(SomaLinkState.NOT_LINKED, onTeron.linkState)
        assertEquals(SomaSyncState.NOT_ENABLED, onTeron.syncState)

        val lato = controller(server, SomaProduct.LATO)
        lato.restore()
        lato.signIn(aEmail.uppercase(), aPass)
        assertEquals(onTeron.somaUserId, lato.account().somaUserId)
        assertEquals(aEmail, lato.account().email)

        teron.signOut()
        assertEquals(SomaNotice.SIGNED_OUT, teron.state.value.notice)
        lato.refreshStatus()
        assertTrue(lato.account().verified, "LATO session survives TERON sign-out")
        assertEquals(1, server.activeSessions(aEmail, "lato"))
        assertEquals(0, server.activeSessions(aEmail, "teron"))
    }

    @Test
    fun switchingRevokesPreviousSessionAndLeavesNoTraceOfPreviousAccount() = runTest {
        val server = FakeFoundation()
        val vault = MemoryVault()
        val subject = controller(server, SomaProduct.LATO, vault)
        subject.restore()
        subject.signUp(bEmail, bPass, "브라보")
        subject.signOut()
        subject.signUp(aEmail, aPass, "알파")
        subject.linkLato()
        val aAccess = vault.stored!!.accessToken
        val aId = subject.account().somaUserId

        subject.signIn(bEmail, bPass)
        val b = subject.account()
        assertEquals(SomaNotice.SWITCHED, subject.state.value.notice)
        assertNotEquals(aId, b.somaUserId)
        assertEquals(bEmail, b.email)
        assertEquals("브라보", b.displayName)
        assertEquals(SomaLinkState.NOT_LINKED, b.linkState)
        assertNull(b.productUid)
        assertFalse(server.isAccessAccepted(aAccess), "A token rejected after switch")
        assertEquals(0, server.activeSessions(aEmail, "lato"))
        val stored = vault.stored!!
        assertEquals(b.somaUserId, stored.somaUserId)
        assertFalse(stored.encode().contains(aEmail))
        assertFalse(stored.encode().contains(aId))
    }

    @Test
    fun wrongPasswordWhileSwitchingKeepsCurrentAccount() = runTest {
        val server = FakeFoundation()
        val subject = controller(server)
        subject.restore()
        subject.signUp(bEmail, bPass, "브라보")
        subject.signOut()
        subject.signUp(aEmail, aPass, "알파")
        subject.signIn(bEmail, "not-the-password")
        assertEquals(SomaFailure.AUTH_FAILED, subject.state.value.failure)
        assertEquals(aEmail, subject.account().email)
        subject.refreshStatus()
        assertTrue(subject.account().verified)
    }

    @Test
    fun switchingAfterPreviousSessionEndedElsewhereSignsInIndependently() = runTest {
        val server = FakeFoundation()
        val subject = controller(server)
        subject.restore()
        subject.signUp(bEmail, bPass, "브라보")
        subject.signOut()
        subject.signUp(aEmail, aPass, "알파")
        server.revokeAll(aEmail)
        subject.signIn(bEmail, bPass)
        assertEquals(bEmail, subject.account().email)
        assertNull(subject.state.value.failure)
    }

    @Test
    fun signOutRevokesServerSessionAndErasesVault() = runTest {
        val server = FakeFoundation()
        val vault = MemoryVault()
        val subject = controller(server, vault = vault)
        subject.restore()
        subject.signUp(aEmail, aPass, "알파")
        val access = vault.stored!!.accessToken
        subject.signOut()
        assertNull(vault.stored)
        assertEquals(SomaSessionState.SignedOut, subject.state.value.session)
        assertFalse(server.isAccessAccepted(access))
    }

    @Test
    fun signOutWithExpiredAccessEndsSessionByRefreshToken() = runTest {
        val server = FakeFoundation()
        val vault = MemoryVault()
        val subject = controller(server, vault = vault)
        subject.restore()
        subject.signUp(aEmail, aPass, "알파")
        server.now += 600
        subject.signOut()
        assertEquals(SomaNotice.SIGNED_OUT, subject.state.value.notice)
        assertEquals(0, server.activeSessions(aEmail, "teron"))
        assertTrue("POST /v1/sessions/end" in server.requests)
    }

    @Test
    fun offlineSignOutIsLocalAndSaysSo() = runTest {
        val server = FakeFoundation()
        val vault = MemoryVault()
        val subject = controller(server, vault = vault)
        subject.restore()
        subject.signUp(aEmail, aPass, "알파")
        server.offline = true
        subject.signOut()
        assertNull(vault.stored)
        assertEquals(SomaNotice.SIGNED_OUT_LOCAL_ONLY, subject.state.value.notice)
        assertEquals(SomaSessionState.SignedOut, subject.state.value.session)
    }

    @Test
    fun restartRestoresAndRotatesExpiredAccessStoringTheWholePair() = runTest {
        val server = FakeFoundation()
        val vault = MemoryVault()
        controller(server, vault = vault).apply {
            restore()
            signUp(aEmail, aPass, "알파")
        }
        val before = vault.stored!!
        server.now += 301
        val restarted = controller(server, vault = vault)
        restarted.restore()
        assertTrue(restarted.account().verified)
        val after = vault.stored!!
        assertNotEquals(before.refreshToken, after.refreshToken)
        assertNotEquals(before.accessToken, after.accessToken)
        assertTrue(server.isAccessAccepted(after.accessToken))
        assertFalse(server.isAccessAccepted(before.accessToken))
    }

    @Test
    fun rejectedAccessIsRenewedOnceThenRequestRetried() = runTest {
        val server = FakeFoundation()
        val vault = MemoryVault()
        val subject = controller(server, vault = vault)
        subject.restore()
        subject.signUp(aEmail, aPass, "알파")
        // The device clock believes the token is fresh but the server has moved on.
        vault.stored = vault.stored!!.copy(accessExpiresAtEpochSeconds = server.now + 10_000)
        val restarted = controller(server, vault = vault)
        server.now += 301
        restarted.restore()
        assertTrue(restarted.account().verified)
        assertEquals(1, server.requests.count { it == "POST /v1/sessions/refresh" })
    }

    @Test
    fun revokedSessionOnRestartSignsOutAndClearsVault() = runTest {
        val server = FakeFoundation()
        val vault = MemoryVault()
        controller(server, vault = vault).apply {
            restore()
            signUp(aEmail, aPass, "알파")
        }
        server.revokeAll(aEmail)
        val restarted = controller(server, vault = vault)
        restarted.restore()
        assertEquals(SomaSessionState.SignedOut, restarted.state.value.session)
        assertEquals(SomaNotice.SESSION_EXPIRED, restarted.state.value.notice)
        assertNull(vault.stored)
    }

    @Test
    fun offlineRestoreShowsUnverifiedCopyThenRecovers() = runTest {
        val server = FakeFoundation()
        val vault = MemoryVault()
        controller(server, vault = vault).apply {
            restore()
            signUp(aEmail, aPass, "알파")
        }
        server.offline = true
        val restarted = controller(server, vault = vault)
        restarted.restore()
        assertFalse(restarted.account().verified)
        assertEquals("알파", restarted.account().displayName)
        assertEquals(SomaFailure.NETWORK, restarted.state.value.failure)
        assertTrue(vault.stored != null, "offline never discards the session")
        server.offline = false
        restarted.refreshStatus()
        assertTrue(restarted.account().verified)
        assertEquals(SomaNotice.VERIFIED, restarted.state.value.notice)
    }

    @Test
    fun serverFailuresMapToUserFacingFailures() = runTest {
        val server = FakeFoundation()
        val subject = controller(server)
        subject.restore()
        subject.signUp(aEmail, aPass, "알파")
        subject.signOut()
        subject.signUp(aEmail, aPass, "알파")
        assertEquals(SomaFailure.DUPLICATE_ACCOUNT, subject.state.value.failure)
        subject.signIn(aEmail, "wrong-password-1")
        assertEquals(SomaFailure.AUTH_FAILED, subject.state.value.failure)
        server.failStatus = 503
        subject.signIn(aEmail, aPass)
        assertEquals(SomaFailure.SERVER_UNAVAILABLE, subject.state.value.failure)
        server.failStatus = 429
        subject.signIn(aEmail, aPass)
        assertEquals(SomaFailure.RATE_LIMITED, subject.state.value.failure)
        server.failStatus = null
        server.offline = true
        subject.signIn(aEmail, aPass)
        assertEquals(SomaFailure.NETWORK, subject.state.value.failure)
        assertEquals(SomaSessionState.SignedOut, subject.state.value.session)
    }

    @Test
    fun vaultFailureNeverLeavesAnUnsecuredSession() = runTest {
        val server = FakeFoundation()
        val vault = MemoryVault().apply { failSaves = true }
        val subject = controller(server, vault = vault)
        subject.restore()
        subject.signUp(aEmail, aPass, "알파")
        assertEquals(SomaFailure.STORAGE, subject.state.value.failure)
        assertEquals(SomaSessionState.SignedOut, subject.state.value.session)
        assertEquals(0, server.activeSessions(aEmail, "teron"))
    }

    @Test
    fun signOutDuringRequestDiscardsTheLateResponse() = runTest {
        val server = FakeFoundation()
        val vault = MemoryVault()
        val subject = controller(server, vault = vault)
        subject.restore()
        subject.signUp(aEmail, aPass, "알파")
        val gate = CompletableDeferred<Unit>()
        server.gate = gate
        val pending = launch { subject.refreshStatus() }
        runCurrent()
        val signOut = launch { subject.signOut() }
        runCurrent()
        assertEquals(SomaSessionState.SignedOut, subject.state.value.session)
        assertNull(vault.stored)
        gate.complete(Unit)
        pending.join()
        signOut.join()
        assertEquals(SomaSessionState.SignedOut, subject.state.value.session)
        assertNull(vault.stored)
        assertEquals(SomaNotice.SIGNED_OUT, subject.state.value.notice)
    }

    @Test
    fun teronDevelopmentLinkNeedsProofAndRejectsAnotherOwner() = runTest {
        val server = FakeFoundation()
        val productUid = server.addTeronAccount("teron-a@example.test", "teron-password-1")
        val subject = controller(server)
        subject.restore()
        subject.signUp(bEmail, bPass, "브라보")
        subject.signOut()
        subject.signUp(aEmail, aPass, "알파")
        subject.linkTeronForDevelopment("teron-a@example.test", "wrong-password-1")
        assertEquals(SomaFailure.PRODUCT_PROOF_FAILED, subject.state.value.failure)
        assertEquals(SomaLinkState.NOT_LINKED, subject.account().linkState)

        subject.linkTeronForDevelopment("teron-a@example.test", "teron-password-1")
        assertEquals(SomaLinkState.LINKED, subject.account().linkState)
        assertEquals(productUid, subject.account().productUid)
        assertEquals(SomaNotice.LINKED, subject.state.value.notice)
        assertEquals(SomaSyncState.NOT_ENABLED, subject.account().syncState)

        subject.signIn(bEmail, bPass)
        subject.linkTeronForDevelopment("teron-a@example.test", "teron-password-1")
        assertEquals(SomaFailure.LINK_CONFLICT, subject.state.value.failure)

        subject.signIn(aEmail, aPass)
        assertEquals(SomaLinkState.LINKED, subject.account().linkState)
        subject.unlink()
        assertEquals(SomaLinkState.NOT_LINKED, subject.account().linkState)
        assertEquals(SomaNotice.UNLINKED, subject.state.value.notice)
    }

    @Test
    fun teronLinkIsUnavailableWithoutDevelopmentProof() = runTest {
        val server = FakeFoundation()
        server.addTeronAccount("teron-a@example.test", "teron-password-1")
        val noProof = SomaEnvironment.fromBuild("local-dev", devProductProof = false)
        val subject = controller(server, environment = noProof)
        subject.restore()
        subject.signUp(aEmail, aPass, "알파")
        subject.linkTeronForDevelopment("teron-a@example.test", "teron-password-1")
        assertEquals(SomaFailure.NOT_CONFIGURED, subject.state.value.failure)
        assertFalse(server.requests.any { it.contains("/dev/teron/proofs") })
    }

    @Test
    fun latoLinkSendsNoBodyAndIsIdempotent() = runTest {
        val server = FakeFoundation()
        val subject = controller(server, SomaProduct.LATO)
        subject.restore()
        subject.signUp(aEmail, aPass, "알파")
        subject.linkLato()
        val first = subject.account().productUid
        subject.linkLato()
        assertEquals(first, subject.account().productUid)
        assertEquals(SomaLinkState.LINKED, subject.account().linkState)
    }

    @Test
    fun storedSessionFromAnotherEnvironmentOrAppIsDiscarded() = runTest {
        val server = FakeFoundation()
        val vault = MemoryVault()
        controller(server, SomaProduct.LATO, vault).apply {
            restore()
            signUp(aEmail, aPass, "알파")
        }
        val teron = controller(server, SomaProduct.TERON, vault)
        teron.restore()
        assertEquals(SomaSessionState.SignedOut, teron.state.value.session)
        assertNull(vault.stored)
    }

    @Test
    fun storedSessionNeverPrintsSecrets() {
        val session = SomaStoredSession("local-dev", "teron", "id", "a@example.test", "secret-access", "secret-refresh", 1)
        assertFalse(session.toString().contains("secret"))
        assertEquals(session, SomaStoredSession.decode(session.encode()))
        assertNull(SomaStoredSession.decode("not json"))
    }
}
