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
    private var routeError by mutableStateOf<String?>(null)
    private var displayPoints by mutableStateOf<Int?>(null)

    fun updateRoute(view: UIView?, loading: Boolean, displayPointCount: Int, error: String?) {
        map = view
        displayPoints = displayPointCount.takeUnless { loading }
        routeError = error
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
        return ComposeUIViewController {
            IosCardioMetricsTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(FitnessSpacing.page),
                        verticalArrangement = Arrangement.spacedBy(FitnessSpacing.gap)
                    ) {
                        CardioSummaryContent(title, snapshot, seconds, bpm, meters, transferred, reportedDistance)
                        if (dates.isNotEmpty()) FitnessCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(FitnessSpacing.card),
                                verticalArrangement = Arrangement.spacedBy(FitnessSpacing.small)) {
                                dates.forEach { Text(it) }
                            }
                        }
                        val route = map
                        if (snapshot?.usesGps == true || route != null || displayPoints != null || routeError != null) {
                            CardioRouteContent(displayPoints, route != null, routeError) {
                                if (route != null) UIKitView(
                                    factory = { route },
                                    modifier = Modifier.fillMaxWidth().height(240.dp),
                                    properties = UIKitInteropProperties(isNativeAccessibilityEnabled = true)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
