package com.yeonsik.fitness.shared.feature.workout.model

import com.yeonsik.fitness.shared.feature.exercise.model.LoadState

/** No label-based identity guesses. A recorded occurrence can contain several load states. */
object TrainingProgressSource {
    fun key(
        family: String?, variant: String?, load: LoadState?, type: String, group: WorkoutExerciseGroupType?
    ): String? {
        if (family.isNullOrBlank() || variant.isNullOrBlank()) return null
        val state = load?.id ?: if (unloaded(type)) "unloaded" else return null
        return "$family|$variant|$state|$type|${group?.id ?: "single"}"
    }

    private fun unloaded(type: String) = type == StrengthRecordType.REPS_ONLY.id || type == StrengthRecordType.TIME.id

    fun project(
        recordId: String, date: String, performedAt: String, routineId: String?,
        exercise: WorkoutSessionExercise, family: String?, variant: String?, missingLoadIds: Set<String>
    ): List<WorkoutProgressSession> {
        val type = exercise.recordType
        if (StrengthRecordType.entries.none { it.id == type }) return emptyList()
        val group = exercise.groupType.takeIf { exercise.supersetGroupId != null }
        return exercise.completedSets.filter { it.isCompleted }.groupBy { it.loadState }.map { (load, sets) ->
            WorkoutProgressSession(
                recordId, exercise.id, date, performedAt, routineId, exercise.name.ifBlank { "운동" },
                exercise.uiPart, type, key(family, variant, load, type, group), load, group,
                sets.map { set ->
                    val kg = if (set.id in missingLoadIds || unloaded(type) || load == LoadState.BODYWEIGHT ||
                        load?.isBandSemantics() == true) null else WorkoutPerformanceCalculator.performanceLoad(
                        load, set.weightKg, set.addedWeightKg, set.assistedWeightKg
                    )
                    WorkoutProgressSet(set.id, set.setIndex, set.setType, set.dropParentSetId,
                        kg, set.actualReps, set.durationSeconds, set.rir, set.restSeconds)
                }
            )
        }
    }
}
