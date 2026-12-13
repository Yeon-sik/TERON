package com.yeonsik.fitness.shared.core.ui

import androidx.compose.ui.graphics.Color
import platform.UIKit.*

// UIKit interop views occupy a cutout in the Compose layer. Paint it with the
// surrounding app color, including when the app and system themes differ.
internal fun Color.toNativeColor() = UIColor(
    red = red.toDouble(), green = green.toDouble(), blue = blue.toDouble(), alpha = alpha.toDouble()
)
