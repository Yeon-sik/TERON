package com.yeonsik.fitness.shared.core.somaaccount

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SomaDevelopmentBridgeTest {
    private class LocalFake(val scope: CoroutineScope) : SomaDevelopmentPlatform {
        var session: String? = ""
        var reads = 0
        var writes = 0
        val foundation = FakeFoundation()

        override fun readSession(): String? {
            reads++
            return session
        }

        override fun writeSession(value: String?): Boolean {
            session = value.orEmpty()
            writes++
            return true
        }

        override fun request(base: String, method: String, path: String, bearer: String?, body: String?, reply: SomaDevelopmentReply) {
            assertEquals(SomaEnvironment.LOCAL_BASE_URL, base)
            scope.launch {
                val response = try {
                    foundation.transport().send(method, path, bearer, body)
                } catch (_: SomaNetworkException) {
                    null
                }
                reply.complete(response)
            }
        }
    }

    @Test fun missingEnvironmentAndUnapprovedPathsPerformNoRequests() = runTest {
        val fake = LocalFake(this)
        val disabled = SomaDevelopmentBridge(null, fake).controller { 0 }
        disabled.restore()
        disabled.refreshStatus()
        assertFalse(disabled.isConfigured)
        assertEquals(0, fake.reads)
        val bridge = SomaDevelopmentBridge(SomaEnvironment.fromBuild("local-dev", false), fake)
        for (path in listOf("/dev/teron/proofs", "/v1/me/products/lato", "/v1/me?next=x", "//host")) {
            assertFailsWith<SomaNetworkException> { bridge.send("POST", path, null, null) }
        }
        assertFailsWith<SomaNetworkException> { bridge.send("GET", "/v1/me", "invalid\nheader", null) }
        assertFailsWith<SomaException> {
            bridge.send("POST", "/v1/sessions", null, """{"email":"fixture@example.invalid"}""")
        }
        assertTrue(fake.foundation.requests.isEmpty())
    }

    @Test fun aLockedOrUnreadableVaultIsNotReplacedByAnEmptySession() = runTest {
        val fake = LocalFake(this)
        val bridge = SomaDevelopmentBridge(SomaEnvironment.fromBuild("local-dev", false), fake)
        for (raw in listOf(null, "not-json")) {
            fake.session = raw
            assertNull(bridge.load())
            assertTrue(bridge.vaultBlocked.value)
            assertEquals(0, fake.writes)
        }
        fake.session = ""
        assertNull(bridge.load())
        assertFalse(bridge.vaultBlocked.value)
    }

    @Test fun fakeSessionSurvivesReopenAndOfflineLogoutClearsOnlyItsOwnVaultEntry() = runTest {
        val fake = LocalFake(this)
        val environment = SomaEnvironment.fromBuild("local-dev", false)
        val first = SomaDevelopmentBridge(environment, fake).controller { fake.foundation.now }
        first.restore()
        first.signUp("fixture@example.test", "synthetic-only-000", "Fixture")
        val id = assertIs<SomaSessionState.SignedIn>(first.state.value.session).account.somaUserId
        val restored = SomaDevelopmentBridge(environment, fake).controller { fake.foundation.now }
        restored.restore()
        assertEquals(id, assertIs<SomaSessionState.SignedIn>(restored.state.value.session).account.somaUserId)
        fake.foundation.offline = true
        restored.signOut()
        assertEquals(SomaNotice.SIGNED_OUT_LOCAL_ONLY, restored.state.value.notice)
        assertEquals("", fake.session)
    }
}
