package com.yeonsik.fitness.shared.feature.workout.model

data class ExerciseHistoryViewData(
    val exerciseId: String,
    val name: String,
    val recordType: String,
    val recentHistories: List<WorkoutExerciseHistory>,
    val personalBests: WorkoutExercisePersonalBests?
)

fun WorkoutExerciseDetail.historyViewData() = ExerciseHistoryViewData(
    activeExercise.id, activeExercise.name, activeExercise.recordType, recentHistories, personalBests
)

data class ActiveExerciseHistory(val recentVolumes: List<WorkoutVolumePoint>, val bests: List<WorkoutExerciseBests>)

data class ExerciseNeighbors(val previous: String?, val next: String?)

object WorkoutExerciseHistoryRules {
    fun neighbors(exerciseIds: List<String>, activeId: String): ExerciseNeighbors {
        val index = exerciseIds.indexOf(activeId)
        if (index < 0) return ExerciseNeighbors(null, null)
        return ExerciseNeighbors(exerciseIds.getOrNull(index - 1), exerciseIds.getOrNull(index + 1))
    }

    const val ACTIVE_VOLUME_LIMIT = 8

    fun entry(recordId: String, date: String, exercise: WorkoutSessionExercise): WorkoutExerciseHistory? {
        val sets = exercise.completedSets.filter { it.isCompleted }
        if (sets.isEmpty()) return null
        val estimate = sets.maxOf { set ->
            WorkoutPerformanceCalculator.epleyE1rm(
                WorkoutPerformanceCalculator.performanceLoad(
                    set.loadState, set.weightKg, set.addedWeightKg, set.assistedWeightKg
                ), set.actualReps
            )
        }.takeIf { it.isFinite() && it > 0 }
        return WorkoutExerciseHistory(date, exercise.totalVolumeKg, sets, recordId, estimate)
    }

    /** Match the Room query. Trend stops at the selected occurrence, bests span all dates. */
    fun overview(
        exerciseId: String, name: String, recordType: String,
        newestFirst: List<WorkoutExerciseHistory>, selectedRecordId: String?
    ): ExerciseHistoryViewData {
        val entries = newestFirst.sortedByDescending { it.date }.distinctBy { it.recordId }
        val current = if (selectedRecordId == null) entries.firstOrNull()
            else entries.firstOrNull { it.recordId == selectedRecordId }
        val recent = if (current == null) emptyList() else entries.dropWhile { it !== current }
            .take(EXERCISE_HISTORY_LIMIT).asReversed()
        val bestEstimate = entries.filter { it.estimatedOneRepMaxKg.isPositive() }.maxByOrNull { it.estimatedOneRepMaxKg!! }
        val bestVolume = entries.filter { it.totalVolumeKg.isPositive() }.maxByOrNull { it.totalVolumeKg }
        val bests = includeSelected(current, WorkoutExercisePersonalBests(
            bestEstimate?.estimatedOneRepMaxKg, bestEstimate?.date, bestVolume?.totalVolumeKg, bestVolume?.date
        ))
        return ExerciseHistoryViewData(exerciseId, name, recordType, recent, bests)
    }

    fun active(
        entries: List<WorkoutExerciseHistory>, titles: Map<String, String>, throughDay: String
    ): ActiveExerciseHistory {
        val recent = entries.filter { it.date <= throughDay }.sortedByDescending { it.date }
            .take(ACTIVE_VOLUME_LIMIT).asReversed().map {
                WorkoutVolumePoint(it.date, titles[it.recordId].orEmpty(), it.totalVolumeKg)
            }
        val bests = entries.flatMap { entry ->
            entry.sets.filter { it.isCompleted && it.loadState != null }.map { entry to it }
        }.groupBy { it.second.loadState!! }.toList().sortedBy { it.first.ordinal }.map { (state, rows) ->
            fun load(set: WorkoutSet) = WorkoutPerformanceCalculator.performanceLoad(
                state, set.weightKg, set.addedWeightKg, set.assistedWeightKg
            )
            val heaviest = rows.maxWith(compareBy({ load(it.second) }, { it.second.actualReps }))
            val strongest = rows.maxBy { WorkoutPerformanceCalculator.epleyE1rm(load(it.second), it.second.actualReps) }
            val volumes = rows.groupBy { it.first.recordId }.values.map { session ->
                session.first().first.date to session.sumOf { it.second.comparisonVolumeKg ?: 0.0 }
            }
            val biggest = volumes.maxBy { it.second }
            WorkoutExerciseBests(
                state.id, state, load(heaviest.second), heaviest.second.actualReps, heaviest.first.date,
                WorkoutPerformanceCalculator.epleyE1rm(load(strongest.second), strongest.second.actualReps),
                strongest.first.date, biggest.second, biggest.first, volumes.size
            )
        }
        return ActiveExerciseHistory(recent, bests)
    }

    private fun Double?.isPositive() = this != null && isFinite() && this > 0.0

    /** The selected session wins ties so history details show its own date. */
    fun includeSelected(
        selected: WorkoutExerciseHistory?, bests: WorkoutExercisePersonalBests
    ): WorkoutExercisePersonalBests {
        selected ?: return bests
        val estimate = selected.estimatedOneRepMaxKg?.takeIf {
            it.isPositive() && it >= (bests.estimatedOneRepMaxKg ?: 0.0)
        }
        val volume = selected.totalVolumeKg.takeIf { it.isPositive() && it >= (bests.totalVolumeKg ?: 0.0) }
        return WorkoutExercisePersonalBests(
            estimate ?: bests.estimatedOneRepMaxKg,
            if (estimate != null) selected.date else bests.estimatedOneRepMaxDate,
            volume ?: bests.totalVolumeKg,
            if (volume != null) selected.date else bests.totalVolumeDate
        )
    }
}
