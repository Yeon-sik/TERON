package com.yeonsik.fitness.shared.feature.body.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.unit.dp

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
    showDatePicker: Boolean,
    writing: Boolean,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
    deleteButton: (@Composable () -> Unit)?
) {
    // Disabling the first responder inside UIKitView.update can dismiss the keyboard
    // during a Metal draw. Detach the input as a unit before showing the next scene.
    // The caller retains the date and exact text if the write fails.
    if (writing) {
        BodyDialogBackGesture {}
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("체중 기록 반영 중…")
        }
        return
    }
    val colors = MaterialTheme.colorScheme
    // The keyboard can still be animating as the editor leaves composition.
    // Keep the sheet's root layer in the host, outside this conditional subtree.
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(
            Modifier.fillMaxWidth().background(colors.surface).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            dismissButton()
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                ProvideTextStyle(MaterialTheme.typography.titleMedium, title)
            }
            confirmButton()
        }
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(shape = MaterialTheme.shapes.extraLarge, color = colors.surface) {
                Box(Modifier.fillMaxWidth().padding(18.dp)) { text() }
            }
            deleteButton?.invoke()
        }
    }
}
