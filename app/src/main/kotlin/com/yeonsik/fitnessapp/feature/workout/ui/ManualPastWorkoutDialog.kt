package com.yeonsik.fitnessapp.feature.workout.ui

import androidx.compose.runtime.Composable
import com.yeonsik.fitness.shared.feature.routine.model.RoutineExerciseInstance
import com.yeonsik.fitness.shared.feature.routine.model.RoutineSummary

interface ManualPastWorkoutActions {
    fun start(
        date: String,
        title: String,
        routineId: String?,
        exercises: List<RoutineExerciseInstance>,
        startedAt: String,
        endedAt: String
    )

    fun dismiss()
    fun notify(message: String)
}

@Composable
fun ManualPastWorkoutDialog(
    state: ManualPastWorkoutUiState,
    ownerId: String,
    routines: List<RoutineSummary>,
    routineExercises: Map<String, List<RoutineExerciseInstance>>,
    initialRoutineId: String?,
    actions: ManualPastWorkoutActions
) {
    val ready = state as? ManualPastWorkoutUiState.Ready ?: return
    if (ready.ownerId != ownerId) return
    ManualPastWorkoutForm(ownerId, routines, initialRoutineId, actions::dismiss, actions::notify, onStart = { period, routine ->
        actions.start(period.day, routine?.name ?: "루틴 없이 운동", routine?.id,
            routine?.let { routineExercises[it.id] }.orEmpty(), period.start, period.end)
    })
}
