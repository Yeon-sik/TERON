package com.yeonsik.fitness.shared.feature.body.ui

import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.backhandler.BackHandler

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal actual fun BodyDialogBackGesture(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
}

// SwiftUI already presents the weight controller in a sheet. Keep its native
// text field in that scene while the keyboard closes, without a second dialog
// layer that can be disposed during a Skia draw on iOS 26.
@Composable
internal actual fun BodyEditorSurface(
    onDismissRequest: () -> Unit,
    dismissible: Boolean,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit
) {
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        ProvideTextStyle(MaterialTheme.typography.headlineLarge, title)
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                text()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.Bottom) {
                    dismissButton()
                    confirmButton()
                }
            }
        }
    }
}
