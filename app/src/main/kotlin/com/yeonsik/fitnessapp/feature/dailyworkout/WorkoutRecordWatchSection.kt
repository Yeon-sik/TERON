package com.yeonsik.fitnessapp.feature.dailyworkout

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.yeonsik.fitness.shared.feature.dailyworkout.DailyWorkoutRepository
import com.yeonsik.fitness.shared.feature.dailyworkout.RecordWatchPanel
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutSessionSnapshot
import com.yeonsik.fitnessapp.integration.wearable.WearableImportEntry
import com.yeonsik.fitnessapp.integration.wearable.wearableImportLauncher

@Composable
internal fun WorkoutRecordWatchSection(repository: DailyWorkoutRepository?, ownerId: String, session: WorkoutSessionSnapshot) {
    val fallbackDate = session.startedAt.take(10)
    if (repository == null || session.status != "completed") {
        WearableImportEntry(ownerId, session.recordId, fallbackDate)
        return
    }
    key(repository, ownerId, session.recordId) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        val open = wearableImportLauncher(ownerId, session.recordId)
        var resumeCount by remember { mutableIntStateOf(0) }
        LaunchedEffect(lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { resumeCount++ }
        }
        if (resumeCount > 0) RecordWatchPanel(repository, session.recordId, resumeCount) { day ->
            open(day?.date?.toString() ?: fallbackDate)
            // WearableImportActivity persists the selected row in Room. Reload on resume.
            null
        }
    }
}
