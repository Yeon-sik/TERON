package com.yeonsik.fitness.shared.feature.body.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.ui.window.DialogProperties

// Android Dialog sends system Back to onDismissRequest itself.
@Composable
internal actual fun BodyDialogBackGesture(onBack: () -> Unit) = Unit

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
    val dismissible = !showDatePicker && !writing
    AlertDialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(dismissOnBackPress = dismissible, dismissOnClickOutside = dismissible),
        title = title,
        text = text,
        confirmButton = confirmButton,
        dismissButton = {
            Column {
                deleteButton?.invoke()
                dismissButton()
            }
        }
    )
}
