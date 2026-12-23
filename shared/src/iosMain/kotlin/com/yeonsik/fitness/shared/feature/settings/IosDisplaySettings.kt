@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.yeonsik.fitness.shared.feature.settings

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeUIViewController
import com.yeonsik.fitness.shared.core.ui.fitnessColorScheme
import com.yeonsik.fitness.shared.core.ui.fitnessShapes
import com.yeonsik.fitness.shared.core.ui.fitnessTypography
import com.yeonsik.fitnessapp.core.ui.LocalFitnessColors
import com.yeonsik.fitnessapp.core.ui.fitnessSemanticColors
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIViewController

object IosDisplaySettings {
    private val defaults = NSUserDefaults.standardUserDefaults
    val themeKey: String get() = DisplayPreferences.THEME_KEY
    var unit by mutableStateOf(DisplayPreferences.massUnit(defaults.stringForKey(DisplayPreferences.MASS_UNIT_KEY)))
        private set
    var theme by mutableStateOf(DisplayPreferences.theme(defaults.stringForKey(themeKey)))
        private set

    internal fun selectUnit(value: MassUnit) {
        defaults.setObject(value.id, forKey = DisplayPreferences.MASS_UNIT_KEY)
        unit = value
    }

    internal fun selectTheme(id: String) {
        val value = DisplayPreferences.theme(id)
        defaults.setObject(value.id, forKey = themeKey)
        theme = value
    }
}

@Composable
internal fun IosFitnessTheme(content: @Composable () -> Unit) {
    val dark = IosDisplaySettings.theme.isDark(isSystemInDarkTheme())
    MaterialTheme(
        colorScheme = remember(dark) { fitnessColorScheme(dark) },
        typography = remember { fitnessTypography() },
        shapes = remember { fitnessShapes() },
        content = {
            CompositionLocalProvider(LocalFitnessColors provides fitnessSemanticColors(dark), content = content)
        }
    )
}

fun makeDisplaySettingsViewController(
    account: () -> Unit, version: String, onFileAction: (SettingsFileAction) -> Unit,
    openInformation: () -> Unit, openSoma: (() -> Unit)?
): UIViewController = ComposeUIViewController {
    IosFitnessTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("계정과 기록 관리", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Surface(shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("계정", style = MaterialTheme.typography.titleMedium)
                        Text("기록은 기기에 먼저 저장됩니다.", style = MaterialTheme.typography.bodyMedium)
                        OutlinedButton(account, Modifier.fillMaxWidth()) { Text("동기화 계정") }
                    }
                }
                DisplaySettings(IosDisplaySettings.unit, IosDisplaySettings.theme.id,
                    IosDisplaySettings::selectUnit, IosDisplaySettings::selectTheme)
                Text("데이터 관리", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(openInformation, Modifier.fillMaxWidth()) { Text("활동 정보 검토함") }
                SettingsFileGroups(
                    backupDetail = "iPhone 백업에는 운동·루틴·유산소 경로, 체중·키, 목표와 수분·준비도가 포함됩니다. Android 로컬 백업은 운동 전송 가져오기에서 열 수 있습니다.",
                    onAction = onFileAction
                )
                Text("계정 및 앱 정보", style = MaterialTheme.typography.titleMedium)
                if (openSoma != null) {
                    OutlinedButton(openSoma, Modifier.fillMaxWidth()) { Text("SOMA 계정 (개발 환경)") }
                }
                SettingsAppInformation("TERON", version, includeMeals = false)
            }
        }
    }
}
