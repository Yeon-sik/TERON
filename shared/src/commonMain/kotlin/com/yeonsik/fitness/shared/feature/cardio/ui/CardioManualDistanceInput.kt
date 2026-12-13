package com.yeonsik.fitness.shared.feature.cardio.ui

/** Parses an optional equipment reading without converting missing or invalid values to zero. */
object CardioManualDistanceInput {
    fun parseHeartRate(input: String): Int? {
        val text = input.trim()
        if (text.isEmpty()) return null
        return requireNotNull(text.toIntOrNull()?.takeIf { it > 0 }) {
            "평균 심박수는 0보다 큰 정수로 입력하세요."
        }
    }

    fun parseKilometers(input: String): Double? {
        val normalized = input.trim().replace(',', '.')
        if (normalized.isEmpty()) return null
        val meters = normalized.toDoubleOrNull()?.times(1000.0)
        require(meters != null && meters.isFinite() && meters > 0.0) {
            "기구 거리는 0보다 큰 숫자로 입력하세요."
        }
        return meters
    }
}
