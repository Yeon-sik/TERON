package com.yeonsik.fitness.shared.feature.cardio.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import com.yeonsik.fitness.shared.feature.cardio.model.CardioSessionSnapshot
import com.yeonsik.fitnessapp.core.ui.*

/** A transferred session may have totals but no source, location samples or duration. */
data class CardioFacts(
    val seconds: Int?,
    val bpm: Double?,
    val distanceSource: String?,
    val meters: Double?,
    val showDistance: Boolean = meters != null,
    val heartRateDetail: String = "직접 입력 · 선택"
)

fun CardioSessionSnapshot.facts(seconds: Int) = CardioFacts(
    seconds, averageHeartRateBpm,
    when {
        usesGps -> "GPS 기준"
        canInputManualDistance -> "기구 표시값 · 직접 입력"
        else -> null
    },
    recordedDistanceMeters,
    showDistance = recordedDistanceMeters != null && (!usesGps || acceptedPointCount > 0)
)

@Composable
private fun CardioSessionFacts(facts: CardioFacts) {
    val bpm = if (CardioDisplay.hasAverageHeartRate(facts.bpm)) {
        "${CardioDisplay.formatAverageHeartRate(facts.bpm)} bpm"
    } else "미측정"
    FitnessFactRow(
        first = { FitnessFactCard("시간", facts.seconds?.let(CardioDisplay::formatElapsed) ?: "미측정", "운동 시간") },
        second = { FitnessFactCard("평균 심박수", bpm, facts.heartRateDetail) }
    )
    val source = facts.distanceSource ?: return
    val distance = if (facts.showDistance && facts.meters != null) {
        "${CardioDisplay.formatDistanceKilometers(facts.meters)} km"
    } else "미측정"
    val seconds = facts.seconds ?: 0
    val meters = facts.meters?.takeIf { facts.showDistance } ?: 0.0
    FitnessFactRow(
        first = { FitnessFactCard("거리", distance, source) },
        second = { FitnessFactCard("평균 페이스", CardioDisplay.paceLabel(seconds, meters), source) }
    )
    FitnessFactCard("평균 속도", CardioDisplay.speedLabel(seconds, meters), source)
}

@Composable
fun CardioLiveContent(session: CardioSessionSnapshot, elapsedSeconds: Int, permissionHint: String? = null) {
    val status = cardioSessionStatusPresentation(session.status)
    FitnessStatusBadge(status.status, status.label, Modifier.fillMaxWidth())
    CardioSessionFacts(session.facts(elapsedSeconds))
    if (session.usesGps) {
        val gps = cardioGpsStatusPresentation(session.gpsStatus)
        FitnessStatusBadge(gps.status, permissionHint ?: gps.label, Modifier.fillMaxWidth())
    }
    FitnessStatusMessage(
        status = FitnessSemanticStatus.INFO, title = "측정 안내",
        message = cardioMeasurementExplanation(session, elapsedSeconds)
    )
}

private fun usesReportedDistance(session: CardioSessionSnapshot?, reportedDistance: Boolean): Boolean =
    reportedDistance && (session == null || session.manualDistanceMeters == null || session.usesGps)

internal fun cardioSummaryFacts(
    session: CardioSessionSnapshot?, seconds: Int?, bpm: Double?, meters: Double?,
    transferred: Boolean, reportedDistance: Boolean
): CardioFacts {
    val source = when {
        usesReportedDistance(session, reportedDistance) -> "저장된 거리"
        session?.usesGps == true -> "GPS 기준"
        session?.canInputManualDistance == true -> "기구 표시값 · 직접 입력"
        meters != null -> "저장된 거리"
        else -> null
    }
    val measured = meters?.takeIf { reportedDistance || session == null || !session.usesGps || session.acceptedPointCount > 0 }
    return CardioFacts(seconds, bpm, source, measured,
        heartRateDetail = if (transferred) "저장된 기록" else "직접 입력 · 선택")
}

@Composable
fun CardioSummaryContent(
    title: String,
    session: CardioSessionSnapshot?,
    seconds: Int?,
    bpm: Double?,
    meters: Double?,
    transferred: Boolean = false,
    reportedDistance: Boolean = false
) {
    val facts = cardioSummaryFacts(session, seconds, bpm, meters, transferred, reportedDistance)
    val status = cardioSessionStatusPresentation(session?.status ?: CardioSessionSnapshot.STATUS_COMPLETED)
    val location = session?.let {
        if (it.usesGps && it.gpsStatus != "not_used") cardioGpsStatusPresentation(it.gpsStatus).label
        else it.environment.labelKo
    }
    val explanation = when {
        usesReportedDistance(session, reportedDistance) -> "저장된 거리를 기준으로 평균 페이스와 속도를 계산합니다."
        session == null || seconds == null -> null
        else -> cardioMeasurementExplanation(session, seconds)
    }
    val heartRateLabel = if (CardioDisplay.hasAverageHeartRate(bpm)) CardioDisplay.formatAverageHeartRate(bpm) else null
    Text(title, fontWeight = FontWeight.Bold)
    FitnessStatusBadge(status.status, location?.let { "${status.label} · $it" } ?: status.label, Modifier.fillMaxWidth())
    CardioSessionFacts(facts)
    if (heartRateLabel != null) {
        FitnessStatusMessage(
            status = FitnessSemanticStatus.SUCCESS,
            title = "평균 심박수 $heartRateLabel bpm",
            message = "기록에 저장된 평균 심박수입니다."
        )
    } else {
        FitnessStatusMessage(
            status = FitnessSemanticStatus.UNKNOWN,
            title = "평균 심박수 미기록",
            message = "심박수 원본이 없어 평균값을 표시하지 않습니다."
        )
    }
    if (explanation != null) {
        FitnessStatusMessage(
            status = if ((session?.acceptedPointCount ?: 0) > 0 || reportedDistance) FitnessSemanticStatus.INFO else FitnessSemanticStatus.UNKNOWN,
            title = "측정 안내",
            message = explanation
        )
    }
}

@Composable
fun CardioRouteContent(
    displayPointCount: Int?, hasPath: Boolean, error: String?, mapConfigured: Boolean = true, map: @Composable () -> Unit
) {
    FitnessSection("GPS 경로") {
        when {
            error != null -> FitnessStatusMessage(
                status = FitnessSemanticStatus.ERROR,
                title = "경로를 불러오지 못했습니다",
                message = error
            )
            displayPointCount == null -> FitnessStatusMessage(
                status = FitnessSemanticStatus.INFO,
                title = "경로 불러오는 중",
                message = "완료된 기록의 수락된 GPS 지점을 읽고 있습니다."
            )
            !hasPath -> FitnessStatusMessage(
                status = FitnessSemanticStatus.UNKNOWN,
                title = "표시할 GPS 경로가 없습니다",
                message = "저장된 수락 GPS 지점이 부족합니다."
            )
            !mapConfigured -> FitnessStatusMessage(
                status = FitnessSemanticStatus.INFO,
                title = "지도 키 미설정",
                message = "수락된 GPS 지점 ${displayPointCount}개는 저장되어 있지만 지도 키가 없어 지도를 표시할 수 없습니다."
            )
            else -> {
                Text("수락된 GPS 지점 ${displayPointCount}개")
                map()
            }
        }
    }
}

@Composable
fun CardioRecordingActions(status: String, onPause: () -> Unit, onResume: () -> Unit,
                          onHeartRate: () -> Unit, onFinish: () -> Unit, enabled: Boolean = true) {
    if (status == CardioSessionSnapshot.STATUS_TRACKING) {
        FitnessButton(onClick = onPause, Modifier.fillMaxWidth(), enabled = enabled) { Text("일시정지") }
    } else if (status == CardioSessionSnapshot.STATUS_PAUSED) {
        FitnessButton(onClick = onResume, Modifier.fillMaxWidth(), enabled = enabled) { Text("계속") }
    }
    if (status != CardioSessionSnapshot.STATUS_COMPLETED) {
        FitnessOutlinedButton(onClick = onHeartRate, Modifier.fillMaxWidth(), enabled = enabled) {
            Text("평균 심박수")
        }
        FitnessButton(onClick = onFinish, Modifier.fillMaxWidth(), enabled = enabled) { Text("완료") }
    }
}
