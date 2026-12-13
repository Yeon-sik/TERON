package com.yeonsik.fitnessapp.feature.cardio.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import com.yeonsik.fitness.shared.feature.cardio.ui.*
import com.yeonsik.fitnessapp.BuildConfig
import com.yeonsik.fitnessapp.cardio.CardioMetrics
import com.yeonsik.fitnessapp.core.ui.*
import com.yeonsik.fitness.shared.feature.cardio.model.CardioSessionSnapshot
import kotlinx.coroutines.delay

@Composable
internal fun CardioSessionScreen(
    state: CardioSessionUiState,
    ownerId: String,
    actions: CardioScreenActions
) {
    val ready = state as? CardioSessionUiState.Ready
    LaunchedEffect(ownerId, ready?.session?.recordId, ready?.session?.status) {
        while (ready?.session?.status == CardioSessionSnapshot.STATUS_TRACKING
            || ready?.session?.status == CardioSessionSnapshot.STATUS_PAUSED) {
            delay(1_000)
            actions.refresh()
        }
    }
    if (ready == null || ready.ownerId != ownerId) {
        Text("운동 기록을 불러오는 중입니다.")
        return
    }
    val session = ready.session
    val elapsedSeconds = session.elapsedSeconds(System.currentTimeMillis())
    CardioLiveContent(session, elapsedSeconds)
    CardioRecordingActions(session.status, onPause = actions::pause, onResume = actions::resume,
        onHeartRate = actions::editAverageHeartRate, onFinish = actions::finish)
}

@Composable
internal fun CardioSummaryScreen(
    state: CardioSessionUiState,
    routeState: CardioRouteUiState,
    ownerId: String,
    actions: CardioScreenActions
) {
    val ready = state as? CardioSessionUiState.Ready
    AppHeader("유산소 요약", back = actions::back)
    if (ready == null || ready.ownerId != ownerId) {
        Text("요약을 불러오는 중입니다.")
        return
    }
    val session = ready.session
    LaunchedEffect(session.recordId, session.usesGps) {
        if (session.usesGps) actions.loadRoute(session.recordId)
    }
    val elapsedSeconds = session.elapsedSeconds(System.currentTimeMillis())
    val sessionStatus = cardioSessionStatusPresentation(session.status)
    val gpsStatus = cardioGpsStatusPresentation(session.gpsStatus)
    val location = if (session.usesGps) gpsStatus.label else session.environment.labelKo
    CardioSummaryContent(
        title = session.activityLabel,
        status = sessionStatus.copy(label = "${sessionStatus.label} · $location"),
        facts = session.facts(elapsedSeconds),
        heartRateLabel = session.averageHeartRateBpm?.takeIf { CardioMetrics.hasAverageHeartRate(it) }
            ?.let { CardioMetrics.formatAverageHeartRate(it) },
        explanation = cardioMeasurementExplanation(session, elapsedSeconds),
        hasRoutePoints = session.acceptedPointCount > 0
    )
    val route = (routeState as? CardioRouteUiState.Ready)
        ?.takeIf { it.ownerId == ownerId && it.recordId == session.recordId }
        ?.projection
    val routeError = (routeState as? CardioRouteUiState.Error)
        ?.takeIf { it.ownerId == ownerId && it.recordId == session.recordId }
        ?.message
    if (session.usesGps) FitnessSection("GPS 경로") {
        when {
            routeError != null -> FitnessStatusMessage(
                status = FitnessSemanticStatus.ERROR,
                title = "경로를 불러오지 못했습니다",
                message = routeError
            )
            route == null -> FitnessStatusMessage(
                status = FitnessSemanticStatus.INFO,
                title = "경로 불러오는 중",
                message = "완료된 기록의 수락된 GPS 지점을 읽고 있습니다."
            )
            !route.hasRenderablePath() -> FitnessStatusMessage(
                status = FitnessSemanticStatus.UNKNOWN,
                title = "표시할 GPS 경로가 없습니다",
                message = "저장된 수락 GPS 지점이 부족합니다."
            )
            !BuildConfig.MAPS_API_KEY_CONFIGURED -> FitnessStatusMessage(
                status = FitnessSemanticStatus.INFO,
                title = "지도 키 미설정",
                message = "수락된 GPS 지점 ${route.displayPointCount()}개는 저장되어 있지만 지도 키가 없어 지도를 표시할 수 없습니다."
            )
            else -> {
                Text("수락된 GPS 지점 ${route.displayPointCount()}개")
                CardioRouteMap(route)
            }
        }
    }
}
