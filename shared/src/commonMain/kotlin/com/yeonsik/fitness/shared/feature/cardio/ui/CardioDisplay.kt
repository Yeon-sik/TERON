package com.yeonsik.fitness.shared.feature.cardio.ui

import kotlin.math.roundToInt
import kotlin.math.roundToLong

object CardioDisplay {
    private fun fixed(value: Double, scale: Int): String {
        val factor = if (scale == 2) 100 else 10
        val units = (value * factor).roundToLong()
        return "${units / factor}.${(units % factor).toString().padStart(scale, '0')}"
    }

    fun formatDistanceKilometers(meters: Double) = fixed(meters.coerceAtLeast(0.0) / 1000, 2)

    fun formatElapsed(seconds: Int): String {
        val value = seconds.coerceAtLeast(0)
        return listOf(value / 3600, value / 60 % 60, value % 60).joinToString(":") { it.toString().padStart(2, '0') }
    }

    fun hasAverageHeartRate(bpm: Double?) = bpm != null && bpm.isFinite() && bpm > 0

    fun formatAverageHeartRate(bpm: Double?): String = when {
        bpm == null || !hasAverageHeartRate(bpm) -> "—"
        bpm % 1.0 == 0.0 -> bpm.toLong().toString()
        else -> fixed(bpm, 1)
    }

    fun paceLabel(seconds: Int, meters: Double): String {
        if (seconds <= 0 || !meters.isFinite() || meters < 20) return "미측정"
        val pace = (seconds / (meters / 1000)).roundToInt()
        return "${pace / 60}:${(pace % 60).toString().padStart(2, '0')} /km"
    }

    fun speedLabel(seconds: Int, meters: Double): String {
        if (seconds <= 0 || !meters.isFinite() || meters < 20) return "미측정"
        return fixed(meters * 3.6 / seconds, 1) + " km/h"
    }
}
