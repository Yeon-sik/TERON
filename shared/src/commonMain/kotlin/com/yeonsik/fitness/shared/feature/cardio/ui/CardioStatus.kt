package com.yeonsik.fitness.shared.feature.cardio.ui

import com.yeonsik.fitness.shared.feature.cardio.model.CardioSessionSnapshot
import com.yeonsik.fitnessapp.core.ui.FitnessSemanticStatus
import com.yeonsik.fitnessapp.core.ui.FitnessStatusPresentation

/** Presentation mapping for the persisted GPS quality value. */
fun cardioGpsStatusPresentation(gpsStatus: String): FitnessStatusPresentation {
    val normalized = gpsStatus.trim().lowercase()
    return when (normalized) {
        "ready" -> FitnessStatusPresentation(
            FitnessSemanticStatus.SUCCESS,
            "GPS 연결됨"
        )
        "weak",
        "permission_missing" -> FitnessStatusPresentation(
            FitnessSemanticStatus.WARNING,
            if (normalized == "weak") "GPS 신호 약함" else "정확한 위치 권한 필요"
        )
        "searching",
        "stopped" -> FitnessStatusPresentation(
            FitnessSemanticStatus.INFO,
            if (normalized == "searching") "GPS 찾는 중" else "GPS 일시정지"
        )
        "unavailable" -> FitnessStatusPresentation(
            FitnessSemanticStatus.UNKNOWN,
            "위치 신호 없음"
        )
        else -> FitnessStatusPresentation(
            FitnessSemanticStatus.UNKNOWN,
            if (normalized.isBlank()) "GPS 상태 미상" else "GPS 상태 알 수 없음"
        )
    }
}

/** Presentation mapping for the lifecycle state; domain transitions stay in the owner. */
fun cardioSessionStatusPresentation(status: String): FitnessStatusPresentation {
    return when (status.trim().lowercase()) {
        CardioSessionSnapshot.STATUS_TRACKING -> FitnessStatusPresentation(
            FitnessSemanticStatus.INFO,
            "기록 중"
        )
        CardioSessionSnapshot.STATUS_PAUSED -> FitnessStatusPresentation(
            FitnessSemanticStatus.WARNING,
            "일시정지"
        )
        CardioSessionSnapshot.STATUS_COMPLETED -> FitnessStatusPresentation(
            FitnessSemanticStatus.SUCCESS,
            "완료"
        )
        else -> FitnessStatusPresentation(
            FitnessSemanticStatus.UNKNOWN,
            "상태 미상"
        )
    }
}

/** Explains measurement limits without inferring unavailable metrics. */
fun cardioMeasurementExplanation(
    elapsedSeconds: Int,
    distanceMeters: Double,
    acceptedPointCount: Int
): String {
    val safeElapsedSeconds = elapsedSeconds.coerceAtLeast(0)
    val safeDistanceMeters = distanceMeters.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
    val safePointCount = acceptedPointCount.coerceAtLeast(0)
    if (safePointCount == 0) {
        return "수락된 GPS 지점이 없어 거리·페이스·속도를 계산할 수 없습니다."
    }
    if (safeElapsedSeconds == 0) {
        return "수락된 GPS 지점 ${safePointCount}개가 있지만 활성 기록 시간이 없어 평균 페이스와 속도를 계산할 수 없습니다."
    }
    if (safeDistanceMeters < 20.0) {
        return "수락된 GPS 지점 ${safePointCount}개를 기준으로 기록 중입니다. 20m 이상 이동하면 평균 페이스와 속도를 표시합니다."
    }
    return "평균 페이스와 속도는 수락된 GPS 지점 ${safePointCount}개와 활성 기록 시간만으로 계산합니다."
}

fun cardioMeasurementExplanation(
    session: CardioSessionSnapshot,
    elapsedSeconds: Int
): String = if (session.usesGps) {
    cardioMeasurementExplanation(elapsedSeconds, session.distanceMeters, session.acceptedPointCount)
} else if (session.manualDistanceMeters != null) {
    "위치를 사용하지 않는 운동입니다. 거리와 평균값은 직접 입력한 기구 거리를 기준으로 계산합니다."
} else if (session.canInputManualDistance) {
    "GPS 없이 운동 시간을 기록합니다. 완료할 때 기구 거리와 평균 심박수를 선택 입력할 수 있습니다."
} else {
    "GPS 없이 운동 시간을 기록합니다. 평균 심박수는 측정한 값이 있을 때 선택 입력할 수 있습니다."
}
