package com.yeonsik.fitnessapp.feature.workout.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

@Composable
internal actual fun WorkoutNoteInput(value: String, edit: (String) -> Unit, title: String, placeholder: String,
                                     enabled: Boolean, error: Boolean, support: String, tag: String) {
    OutlinedTextField(value, edit, label = { Text(title) }, placeholder = { Text(placeholder) }, enabled = enabled,
        isError = error, minLines = 3, maxLines = 6, supportingText = { Text(support) },
        modifier = Modifier.fillMaxWidth().testTag(tag))
}
