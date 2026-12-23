package com.yeonsik.fitness.shared.feature.workout.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.ComposeUIViewController
import com.yeonsik.fitness.shared.feature.settings.IosDisplaySettings
import com.yeonsik.fitness.shared.feature.settings.IosFitnessTheme
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutSessionSnapshot
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing
import com.yeonsik.fitnessapp.feature.workout.ui.WorkoutActiveSessionVolume
import com.yeonsik.fitnessapp.feature.workout.ui.WorkoutRoutineComparisonCard
import com.yeonsik.fitnessapp.feature.workout.ui.WorkoutSessionVolumeHistory
import platform.UIKit.UIViewController

enum class IosSessionSection { ROUTINE, VOLUME }

/** SwiftUI owns the surrounding scroll view. Measure actual text and chart height, including Dynamic Type. */
class IosSessionSectionHost(private val section: IosSessionSection, initial: WorkoutSessionSnapshot) {
    private var session by mutableStateOf(initial)

    fun update(snapshot: WorkoutSessionSnapshot) { session = snapshot }

    fun controller(onHeight: (Double) -> Unit): UIViewController = ComposeUIViewController {
        IosFitnessTheme {
            val density = LocalDensity.current.density
            Surface(color = MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true)
                    .onSizeChanged { onHeight(it.height.toDouble() / density) },
                    verticalArrangement = Arrangement.spacedBy(FitnessSpacing.gap)) {
                    when (section) {
                        IosSessionSection.ROUTINE -> WorkoutRoutineComparisonCard(session, IosDisplaySettings.unit)
                        IosSessionSection.VOLUME -> if (session.status == "in_progress") {
                            WorkoutActiveSessionVolume(session, IosDisplaySettings.unit)
                        } else {
                            WorkoutSessionVolumeHistory(session, IosDisplaySettings.unit)
                        }
                    }
                }
            }
        }
    }
}
