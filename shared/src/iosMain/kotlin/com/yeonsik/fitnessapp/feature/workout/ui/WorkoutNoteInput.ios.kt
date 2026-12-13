@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.yeonsik.fitnessapp.feature.workout.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import com.yeonsik.fitness.shared.core.ui.toNativeColor
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitInteropInteractionMode
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import kotlinx.cinterop.ObjCAction
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSSelectorFromString
import platform.UIKit.*
import platform.darwin.NSObject

@Composable
internal actual fun WorkoutNoteInput(value: String, edit: (String) -> Unit, title: String, placeholder: String,
                                     enabled: Boolean, error: Boolean, support: String, tag: String) {
    val publish by rememberUpdatedState(edit)
    val bringIntoView = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    var viewportHeight by remember { mutableIntStateOf(0) }
    val listener = remember { object : NSObject(), UITextViewDelegateProtocol {
        override fun textViewDidBeginEditing(textView: UITextView) { focused = true }
        override fun textViewDidEndEditing(textView: UITextView) { focused = false }
        override fun textViewDidChange(textView: UITextView) { publish(textView.text()) }
    } }
    // SwiftUI resizes the sheet above the keyboard. Its scrollable Compose column owns this field's position.
    LaunchedEffect(focused, viewportHeight) {
        if (focused) bringIntoView.bringIntoView()
    }
    val border = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(placeholder, style = MaterialTheme.typography.bodySmall)
        UIKitView(factory = {
            val field = object : UITextView(CGRectMake(0.0, 0.0, 0.0, 0.0), null) {
                @ObjCAction fun finishEditing() { resignFirstResponder() }
            }
            field.apply {
                accessibilityLabel = title
                setDelegate(listener)
                adjustsFontForContentSizeCategory = true
                setFont(UIFont.preferredFontForTextStyle(UIFontTextStyleBody))
                setInputAccessoryView(UIButton(frame = CGRectMake(0.0, 0.0, 320.0, 44.0)).also { button ->
                    button.setTitle("입력 완료", forState = UIControlStateNormal)
                    button.setTitleColor(UIColor.systemBlueColor, forState = UIControlStateNormal)
                    button.backgroundColor = UIColor.secondarySystemBackgroundColor
                    button.addTarget(this, NSSelectorFromString(field::finishEditing.name), UIControlEventTouchUpInside)
                })
            }
        }, modifier = Modifier.fillMaxWidth().height(112.dp).border(1.dp, border, RoundedCornerShape(6.dp)).testTag(tag)
            .bringIntoViewRequester(bringIntoView)
            .onGloballyPositioned { viewportHeight = it.findRootCoordinates().size.height },
            properties = UIKitInteropProperties(interactionMode = UIKitInteropInteractionMode.NonCooperative,
                isNativeAccessibilityEnabled = true), update = { field ->
                field.backgroundColor = colors.surface.toNativeColor()
                field.setTextColor(colors.onSurface.toNativeColor())
                if (field.isEditable() != enabled) field.setEditable(enabled)
                if (field.text() != value) field.setText(value)
            })
        Text(support, style = MaterialTheme.typography.bodySmall,
            color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
