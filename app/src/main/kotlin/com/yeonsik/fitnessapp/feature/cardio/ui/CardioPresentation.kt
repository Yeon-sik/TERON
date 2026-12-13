package com.yeonsik.fitnessapp.feature.cardio.ui

import com.yeonsik.fitnessapp.cardio.CardioMetrics

internal fun cardioPaceDisplay(elapsedSeconds: Int, distanceMeters: Double): String {
    val safeDistanceMeters = distanceMeters.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
    val formatted = CardioMetrics.formatAveragePace(elapsedSeconds.coerceAtLeast(0), safeDistanceMeters)
    return if (formatted == "--:--") "미측정" else "$formatted /km"
}

internal fun cardioSpeedDisplay(elapsedSeconds: Int, distanceMeters: Double): String {
    val safeDistanceMeters = distanceMeters.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
    val formatted = CardioMetrics.formatAverageSpeed(elapsedSeconds.coerceAtLeast(0), safeDistanceMeters)
    return if (formatted == "--") "미측정" else "$formatted km/h"
}
