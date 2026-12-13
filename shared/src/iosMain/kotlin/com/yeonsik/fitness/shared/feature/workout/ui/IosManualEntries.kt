package com.yeonsik.fitness.shared.feature.workout.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.ComposeUIViewController
import com.yeonsik.fitness.shared.core.ui.IosLabeledTextField
import com.yeonsik.fitness.shared.feature.routine.model.RoutineSummary
import com.yeonsik.fitness.shared.feature.settings.IosFitnessTheme
import com.yeonsik.fitness.shared.feature.workout.model.ManualPastPeriod
import com.yeonsik.fitnessapp.feature.exercise.ui.ManualWorkoutExerciseDialog
import com.yeonsik.fitnessapp.feature.workout.ui.ManualPastWorkoutForm
import platform.UIKit.UIViewController
import platform.UIKit.UIKeyboardTypeDefault
import platform.UIKit.UIKeyboardTypeNumbersAndPunctuation

@OptIn(ExperimentalComposeUiApi::class)
fun makeManualExerciseEntryViewController(onDismiss: () -> Unit,
    onSave: (name: String, bodyPartId: String, equipmentId: String, recordType: String, reply: IosSetWriteReply) -> Unit
): UIViewController = ComposeUIViewController(configure = { opaque = false }) {
    IosFitnessTheme {
        var saving by remember { mutableStateOf(false) }
        var failure by remember { mutableStateOf<String?>(null) }
        ManualWorkoutExerciseDialog("", onDismiss, onConfirm = { entry ->
            if (!saving) {
                saving = true
                failure = null
                onSave(entry.name.trim(), entry.bodyPart.id, entry.equipment.id, entry.recordType, object : IosSetWriteReply {
                    override fun finish(error: String?) { saving = false; failure = error; if (error == null) onDismiss() }
                })
            }
        }, saving = saving, error = failure, nameInput = { value, edit ->
            IosLabeledTextField(value, edit, "운동명", Modifier.fillMaxWidth(), enabled = !saving)
        })
    }
}

@OptIn(ExperimentalComposeUiApi::class)
fun makePastWorkoutEntryViewController(routines: List<RoutineSummary>, onDismiss: () -> Unit, onStarted: () -> Unit,
    onStart: (ManualPastPeriod, String?, IosSetWriteReply) -> Unit): UIViewController = ComposeUIViewController(configure = { opaque = false }) {
    IosFitnessTheme {
        var saving by remember { mutableStateOf(false) }
        var failure by remember { mutableStateOf<String?>(null) }
        ManualPastWorkoutForm("ios-local", routines, null, onDismiss, onError = { failure = it }, onStart = { period, routine ->
            if (!saving) {
                saving = true
                failure = null
                onStart(period, routine?.id, object : IosSetWriteReply {
                    override fun finish(error: String?) { saving = false; failure = error; if (error == null) onStarted() }
                })
            }
        }, saving = saving, error = failure, input = { value, edit, label, number ->
            IosLabeledTextField(value, edit, label, Modifier.fillMaxWidth(), enabled = !saving,
                keyboard = if (number) UIKeyboardTypeNumbersAndPunctuation else UIKeyboardTypeDefault)
        })
    }
}
