package com.yeonsik.fitness.shared.feature.body.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.yeonsik.fitness.shared.core.ui.IosLabeledTextField
import platform.UIKit.UIKeyboardTypeDecimalPad

@Composable
internal actual fun BodyWeightInput(
    value: String, onValueChange: (String) -> Unit, label: String, error: String?, enabled: Boolean, modifier: Modifier
) {
    if (enabled) {
        IosLabeledTextField(value, onValueChange, label, modifier, keyboard = UIKeyboardTypeDecimalPad, error = error)
    }
}
