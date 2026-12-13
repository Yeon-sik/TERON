package com.yeonsik.fitness.shared.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSSelectorFromString
import platform.UIKit.*

@Composable
@OptIn(ExperimentalForeignApi::class)
internal fun IosLabeledTextField(
    value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier,
    keyboard: UIKeyboardType = UIKeyboardTypeDefault, error: String? = null, enabled: Boolean = true
) {
    val publish by rememberUpdatedState(onValueChange)
    val colors = MaterialTheme.colorScheme
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        UIKitView(
            factory = {
                val field = object : UITextField(CGRectMake(0.0, 0.0, 0.0, 0.0)) {
                    @ObjCAction fun editingChanged() { publish(text.orEmpty()) }
                    @ObjCAction fun finishEditing() { resignFirstResponder() }
                }
                field.apply {
                    keyboardType = keyboard
                    borderStyle = UITextBorderStyle.UITextBorderStyleRoundedRect
                    adjustsFontForContentSizeCategory = true
                    font = UIFont.preferredFontForTextStyle(UIFontTextStyleBody)
                    addTarget(this, NSSelectorFromString(field::editingChanged.name), UIControlEventEditingChanged)
                    if (keyboard == UIKeyboardTypeDefault || keyboard == UIKeyboardTypeNumbersAndPunctuation) {
                        returnKeyType = UIReturnKeyType.UIReturnKeyDone
                        addTarget(this, NSSelectorFromString(field::finishEditing.name), UIControlEventEditingDidEndOnExit)
                    }
                }
            },
            modifier = Modifier.fillMaxWidth().height(48.dp),
            properties = UIKitInteropProperties(isNativeAccessibilityEnabled = true),
            update = { field ->
                field.backgroundColor = colors.surface.toNativeColor()
                field.textColor = colors.onSurface.toNativeColor()
                field.enabled = enabled
                field.accessibilityLabel = label
                field.accessibilityHint = error
                if (field.text.orEmpty() != value) field.text = value
            }
        )
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}
