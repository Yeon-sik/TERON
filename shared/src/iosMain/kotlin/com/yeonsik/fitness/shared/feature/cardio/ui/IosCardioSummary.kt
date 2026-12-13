package com.yeonsik.fitness.shared.feature.cardio.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import androidx.compose.ui.window.ComposeUIViewController
import com.yeonsik.fitness.shared.feature.cardio.model.CardioSessionSnapshot
import com.yeonsik.fitnessapp.core.ui.*
import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIView
import platform.UIKit.UIViewController

@OptIn(ExperimentalForeignApi::class)
class IosCardioSummaryHost {
    private var map by mutableStateOf<UIView?>(null)
    private var routeMessage by mutableStateOf<String?>(null)

    fun updateRoute(view: UIView?, message: String?) {
        map = view
        routeMessage = message
    }

    fun controller(
        title: String,
        snapshot: CardioSessionSnapshot?,
        seconds: Int?,
        bpm: Double?,
        meters: Double?,
        transferred: Boolean,
        reportedDistance: Boolean,
        dates: List<String>
    ): UIViewController {
        // A transfer can contain a distance without any route or activity metadata.
        val source = when {
            reportedDistance -> "저장된 거리"
            snapshot?.usesGps == true -> "GPS 기준"
            snapshot?.canInputManualDistance == true -> "기구 표시값 · 직접 입력"
            meters != null -> "저장된 거리"
            else -> null
        }
        val facts = CardioFacts(seconds, bpm, source, meters,
            heartRateDetail = if (transferred) "저장된 기록" else "직접 입력 · 선택")
        val location = snapshot?.let {
            if (it.usesGps) cardioGpsStatusPresentation(it.gpsStatus).label else it.environment.labelKo
        }
        val status = FitnessStatusPresentation(FitnessSemanticStatus.SUCCESS,
            location?.let { "완료 · $it" } ?: "완료")
        val explanation = when {
            reportedDistance -> "저장된 거리를 기준으로 평균 페이스와 속도를 계산합니다."
            snapshot == null || seconds == null -> null
            else -> cardioMeasurementExplanation(snapshot, seconds)
        }
        val heartRateLabel = if (CardioDisplay.hasAverageHeartRate(bpm)) CardioDisplay.formatAverageHeartRate(bpm) else null
        return ComposeUIViewController {
            IosCardioMetricsTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(FitnessSpacing.page),
                        verticalArrangement = Arrangement.spacedBy(FitnessSpacing.gap)
                    ) {
                        CardioSummaryContent(title, status, facts, heartRateLabel, explanation,
                            hasRoutePoints = (snapshot?.acceptedPointCount ?: 0) > 0)
                        if (dates.isNotEmpty()) FitnessCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(FitnessSpacing.card),
                                verticalArrangement = Arrangement.spacedBy(FitnessSpacing.small)) {
                                dates.forEach { Text(it) }
                            }
                        }
                        val route = map
                        val message = routeMessage
                        if (route != null || message != null) FitnessSection("GPS 경로") {
                            if (route != null) UIKitView(
                                factory = { route },
                                modifier = Modifier.fillMaxWidth().height(240.dp),
                                properties = UIKitInteropProperties(isNativeAccessibilityEnabled = true)
                            )
                            if (message != null) Text(message)
                        }
                    }
                }
            }
        }
    }
}
