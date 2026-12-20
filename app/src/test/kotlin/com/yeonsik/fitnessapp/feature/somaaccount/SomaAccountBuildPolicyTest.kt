package com.yeonsik.fitnessapp.feature.somaaccount

import com.yeonsik.fitnessapp.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SomaAccountBuildPolicyTest {
    @Test
    fun plainHttpIsOnlyAllowedForTheLoopbackDevelopmentServer() {
        AndroidSomaTransport.requireAllowedBase("http://127.0.0.1:58421")
        AndroidSomaTransport.requireAllowedBase("http://localhost:58421")
        AndroidSomaTransport.requireAllowedBase("https://identity.example")
        listOf(
            "http://10.0.2.2:58421",
            "http://192.168.0.10:58421",
            "http://example.test",
            "http://127.0.0.1:58421/v1",
            "http://user@127.0.0.1:58421",
            "ftp://127.0.0.1",
        ).forEach { url ->
            assertThrows(url, IllegalArgumentException::class.java) { AndroidSomaTransport.requireAllowedBase(url) }
        }
    }

    @Test
    fun debugBuildUsesOnlyTheLocalDevelopmentEnvironment() {
        // testDebugUnitTest runs against the debug BuildConfig.
        assertEquals("local-dev", BuildConfig.SOMA_IDENTITY_ENV)
        val environment = TeronSomaAccount.environment!!
        assertEquals("http://127.0.0.1:58421", environment.baseUrl)
        assertTrue(environment.isDevelopment && environment.syntheticEmailOnly)
    }
}
