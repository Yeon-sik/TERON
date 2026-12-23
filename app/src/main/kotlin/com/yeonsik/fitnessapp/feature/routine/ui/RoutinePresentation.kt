package com.yeonsik.fitnessapp.feature.routine.ui

import com.yeonsik.fitness.shared.feature.routine.model.RoutineExerciseInstance
import com.yeonsik.fitness.shared.feature.routine.model.RoutineMuscle
import com.yeonsik.fitness.shared.feature.routine.model.RoutinePreview

internal fun routineDominantMuscleLabel(exercises: List<RoutineExerciseInstance>): String =
    RoutinePreview.dominantMuscle(stableRoutineExercises(exercises).map { exercise ->
        RoutineMuscle(exercise.uiPart, exercise.primarySubPart, exercise.familyIdentity?.defaultUiPart)
    })
