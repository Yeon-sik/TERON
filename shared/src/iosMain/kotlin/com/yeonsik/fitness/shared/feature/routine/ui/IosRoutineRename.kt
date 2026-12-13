package com.yeonsik.fitness.shared.feature.routine.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.ComposeUIViewController
import com.yeonsik.fitness.shared.core.ui.IosLabeledTextField
import com.yeonsik.fitness.shared.feature.settings.IosFitnessTheme
import platform.UIKit.UIViewController

interface IosRoutineRenameReply {
    fun finish(error: String?)
}

@OptIn(ExperimentalComposeUiApi::class)
fun makeRoutineRenameViewController(
    routineId: String,
    name: String,
    onDismiss: () -> Unit,
    onSave: (String, IosRoutineRenameReply) -> Unit
): UIViewController = ComposeUIViewController(configure = { opaque = false }) {
    IosFitnessTheme {
        var saving by remember { mutableStateOf(false) }
        var saveError by remember { mutableStateOf<String?>(null) }
        RoutineRenameDialog(routineId, name, onDismiss, onSave = { updated ->
            if (!saving) {
                saving = true
                saveError = null
                onSave(updated, object : IosRoutineRenameReply {
                    override fun finish(error: String?) {
                        saving = false
                        if (error == null) onDismiss() else saveError = error
                    }
                })
            }
        }, saving = saving, error = saveError, nameInput = { value, change, label ->
            IosLabeledTextField(value, change, label, Modifier.fillMaxWidth(), enabled = !saving)
        })
    }
}
