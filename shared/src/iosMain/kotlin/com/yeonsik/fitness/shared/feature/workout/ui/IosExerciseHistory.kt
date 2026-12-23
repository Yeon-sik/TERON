package com.yeonsik.fitness.shared.feature.workout.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.window.ComposeUIViewController
import com.yeonsik.fitness.shared.feature.settings.IosDisplaySettings
import com.yeonsik.fitness.shared.feature.settings.IosFitnessTheme
import com.yeonsik.fitness.shared.feature.workout.model.ExerciseHistoryViewData
import com.yeonsik.fitnessapp.core.ui.FitnessSpacing
import com.yeonsik.fitnessapp.feature.workout.ui.*
import platform.UIKit.UIViewController

fun makeExerciseHistoryViewController(
    history: ExerciseHistoryViewData, onRecord: ((String) -> Unit)?
): UIViewController = ComposeUIViewController {
    IosFitnessTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(FitnessSpacing.page),
                verticalArrangement = Arrangement.spacedBy(FitnessSpacing.gap)) {
                if (history.recentHistories.isEmpty()) {
                    Text("이 종목의 완료된 운동 기록이 없습니다.")
                } else {
                    var tab by rememberSaveable(history.exerciseId) { mutableStateOf(0) }
                    TabRow(tab, modifier = Modifier.testTag("exercise-record-tabs")) {
                        exerciseHistoryTabs.forEachIndexed { index, label ->
                            Tab(selected = index == tab, onClick = { tab = index }, text = { Text(label) })
                        }
                    }
                    if (tab == 0) WorkoutExerciseRecordsTab(history, IosDisplaySettings.unit, onRecord)
                    else WorkoutExerciseTrendsTab(history, IosDisplaySettings.unit)
                }
            }
        }
    }
}
