@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.yeonsik.fitness.shared.core.somaaccount

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.ComposeUIViewController
import com.yeonsik.fitness.shared.feature.settings.IosFitnessTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import platform.UIKit.UIViewController
import kotlin.time.Clock

/** One session per app process so a pop/reopen cannot race token rotation or logout. */
class IosSomaAccount(platform: SomaDevelopmentPlatform, environmentId: String, proofEnabled: Boolean) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val bridge = SomaDevelopmentBridge(SomaEnvironment.fromBuild(environmentId, proofEnabled), platform)
    private val controller = bridge.controller { Clock.System.now().epochSeconds }

    fun makeViewController(): UIViewController = ComposeUIViewController {
        IosFitnessTheme {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                SomaDevelopmentScreen(controller, bridge, scope)
            }
        }
    }
}
