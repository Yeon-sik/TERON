package com.yeonsik.fitnessapp.feature.workout.data

import android.content.Context
import com.yeonsik.fitness.shared.core.account.AccountScope
import com.yeonsik.fitnessapp.core.database.FitnessRoomDatabase
import com.yeonsik.fitnessapp.core.database.RoomTransactionRunner
import com.yeonsik.fitnessapp.core.database.WorkoutExercisesRoomEntity
import com.yeonsik.fitnessapp.core.database.WorkoutManualExerciseLinkRoomEntity
import com.yeonsik.fitnessapp.core.database.WorkoutRecordsRoomEntity
import com.yeonsik.fitnessapp.core.database.WorkoutRoomDao
import com.yeonsik.fitnessapp.core.database.WorkoutSetsRoomEntity
import com.yeonsik.fitnessapp.core.database.WorkoutSetupNoteRoomEntity
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutInputBasis
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutNotes
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutStructureEdits
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutStructureMember
import com.yeonsik.fitnessapp.data.FitnessRecordContract
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitnessapp.exercise.ExerciseFamilyCatalog
import com.yeonsik.fitness.shared.feature.exercise.model.ExerciseFamilyIdentity
import com.yeonsik.fitnessapp.exercise.ExerciseVolumeCalculator
import com.yeonsik.fitnessapp.exercise.ExercisePrimaryMuscleLabel
import com.yeonsik.fitness.shared.feature.exercise.model.LoadState
import com.yeonsik.fitness.shared.feature.exercise.model.ExercisePerformanceKey
import com.yeonsik.fitnessapp.exercise.RoutineExercise
import com.yeonsik.fitnessapp.feature.workout.model.WorkoutExerciseSelectionIdentity
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutExerciseReplacement
import com.yeonsik.fitness.shared.feature.workout.model.ManualWorkoutExercise
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutSetInput
import com.yeonsik.fitness.shared.feature.routine.model.RoutineExerciseInstance
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutBodyPartSets
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutPerformanceCalculator
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutRoutineComparison
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutWeekProgress
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutExercisePerformancePoint
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutReadSessionSummary
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutSetType
import com.yeonsik.fitness.shared.feature.workout.model.OrdinarySetRules
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutExerciseGroupType
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutProgressSession
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutProgressSet
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutSetCountProposal
import com.yeonsik.fitness.shared.feature.workout.model.proposalSignature
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * Workout-owned storage boundary.
 *
 * The Room database remains the only connection owner.  This class intentionally exposes
 * storage-neutral workout rows to [WorkoutRepositoryImplementation] and does not depend on the
 * legacy Java repository DTOs.
 */
class WorkoutRoomStorage(
    private val roomDatabase: FitnessRoomDatabase,
    context: Context,
    private val transactionRunner: RoomTransactionRunner = RoomTransactionRunner(roomDatabase)
) {
    private val appContext = context.applicationContext
    private val familyCatalog by lazy { ExerciseFamilyCatalog.load(appContext) }

    data class SessionInfo(
        val title: String,
        val date: String,
        val startedAt: String,
        val completedAt: String,
        val status: String,
        val durationSeconds: Int,
        val workoutType: String,
        val routineId: String? = null,
        val recordedStartAt: String = startedAt
    )

    data class ExerciseRow(
        val id: String,
        val exerciseId: String,
        val orderIndex: Int,
        val name: String,
        val uiPart: String,
        val equipment: String,
        val recordType: String,
        val familyIdentity: ExerciseFamilyIdentity?,
        val primarySubPart: String? = null,
        val supersetGroupId: String? = null,
        val groupType: WorkoutExerciseGroupType = WorkoutExerciseGroupType.SUPERSET
    )

    data class SetRow(
        val id: String,
        val setIndex: Int,
        val weightKg: Double,
        val actualReps: Int,
        val rir: Int?,
        val restSeconds: Int?,
        val isCompleted: Boolean,
        val durationSeconds: Int,
        val distanceMeters: Double,
        val assistedWeightKg: Double,
        val addedWeightKg: Double,
        val storedVolumeKg: Double,
        val loadState: LoadState?,
        val inputLoadValue: Double?,
        val inputLoadUnit: MassUnit?,
        val setType: WorkoutSetType = WorkoutSetType.NORMAL,
        val dropParentSetId: String? = null,
        /** Nullable source value for read-only progress; legacy missing load must not become 0kg. */
        val recordedLoadKg: Double? = null
    )

    data class Metrics(val totalVolumeKg: Double, val setCount: Int, val totalDistanceMeters: Double)
    data class VolumePoint(val date: String, val label: String, val volumeKg: Double)
    data class History(
        val date: String,
        val totalVolumeKg: Double,
        val sets: List<SetRow>,
        val recordId: String = "",
        val estimatedOneRepMaxKg: Double? = null
    )
    /** One exact family + canonical variant + LoadState performance bucket. */
    data class Bests(
        val performanceKey: String,
        val loadState: LoadState,
        val maxWeightKg: Double,
        val repsAtMaxWeight: Int,
        val maxWeightDate: String,
        val bestE1rmKg: Double,
        val bestE1rmDate: String,
        val bestSessionVolumeKg: Double,
        val bestVolumeDate: String,
        val sessionCount: Int
    )

    data class PerformanceMetric(val valueKg: Double, val date: String)

    data class BestsSummary(
        val byLoadState: List<Bests>,
        val estimatedOneRepMax: PerformanceMetric?,
        val highestTotalVolume: PerformanceMetric?
    )

    private class BestAccumulator(val loadState: LoadState) {
        var maxWeightKg = 0.0
        var repsAtMaxWeight = 0
        var maxWeightDate = ""
        var bestE1rmKg = 0.0
        var bestE1rmDate = ""
        val sessionVolumes = linkedMapOf<String, Double>()
        val sessionDates = linkedMapOf<String, String>()
    }

    data class DayMetrics(
        val sessionCount: Int,
        val totalSetCount: Int,
        val totalVolumeKg: Double,
        val totalDurationSeconds: Int
    )

    private val workoutDao: WorkoutRoomDao = roomDatabase.workoutRoomDao()

    fun nowValue(): String = now()

    /** Reviewed single-exercise history. No catalog identity, previous sets or GPS data are inferred. */
    fun createReviewedCompletedSession(
        scope: AccountScope, date: String, title: String, memo: String, startedAt: String, endedAt: String,
        durationSeconds: Int, setCount: Int, reps: Int?, loadKg: Double?
    ): String = transactionRunner.call {
        require(setCount in 1..100 && durationSeconds in 1..86400)
        require((reps == null) == (loadKg == null))
        require(reps == null || reps in 1..10000)
        require(loadKg == null || loadKg.isFinite() && loadKg > 0)
        val start = OffsetDateTime.parse(startedAt)
        val end = OffsetDateTime.parse(endedAt)
        require(start.toLocalDate().toString() == date && Duration.between(start, end).seconds == durationSeconds.toLong())
        require(reps != null || setCount == 1)
        val id = createSession(scope, date, title, if (reps == null) "other" else "strength", memo, startedAt, "")
        val timestamp = now()
        val exerciseId = UUID.randomUUID().toString()
        workoutDao.insertExercise(WorkoutExercisesRoomEntity(
            exerciseId, scope.ownerId, id, 1, "manual", title, "", null, null,
            if (reps == null) FitnessRecordContract.TIME else FitnessRecordContract.WEIGHT_REPS,
            null, null, null, null, null, timestamp, timestamp, null, "android-local", FitnessRecordContract.VERSION.toLong()
        ))
        repeat(setCount) { index ->
            check(addSet(scope, id, exerciseId, index + 1, WorkoutSetInput(
                loadKg, reps, if (reps == null) durationSeconds else null, null, null, null, null, null,
                true, null, loadKg, if (loadKg != null) MassUnit.KG else null
            )))
        }
        val current = checkNotNull(workoutDao.visibleRecord(id, scope.ownerId))
        check(workoutDao.updateRecord(current.copy(durationSeconds = durationSeconds.toLong(), isBackfilled = 1,
            backfilledAt = timestamp, backfillReason = "reviewed information record")) == 1)
        check(complete(scope, id)) { "완료 운동 기록을 저장하지 못했습니다." }
        val completed = checkNotNull(workoutDao.visibleRecord(id, scope.ownerId))
        val metadata = JSONObject(completed.metadata).put("started_at", startedAt).put("ended_at", endedAt).toString()
        check(workoutDao.updateRecord(completed.copy(metadata = metadata, durationSeconds = durationSeconds.toLong())) == 1)
        id
    }

    fun createSession(
        scope: AccountScope,
        date: String,
        title: String,
        sessionType: String,
        memo: String,
        startedAt: String,
        endedAt: String
    ): String {
        require(scope.ownerId.isNotBlank()) { "Workout owner is required." }
        val id = UUID.randomUUID().toString()
        val createdAt = now()
        workoutDao.insertRecord(WorkoutRecordsRoomEntity(
            id,
            scope.ownerId,
            date.ifBlank { java.time.LocalDate.now().toString() },
            sessionType.ifBlank { "other" },
            sessionType.ifBlank { "other" },
            title.ifBlank { "Workout" },
            null,
            0.0,
            null,
            createdAt,
            0L,
            null,
            null,
            createdAt,
            null,
            "android-local",
            "fitness",
            "fitness",
            JSONObject().apply {
                put("contract_version", FitnessRecordContract.VERSION)
                put("status", if (endedAt.isBlank()) "in_progress" else "completed")
                put("started_at", startedAt)
                if (endedAt.isBlank()) put("ended_at", JSONObject.NULL) else put("ended_at", endedAt)
                put("memo", memo)
            }.toString(),
            FitnessRecordContract.VERSION.toLong()
        ))
        return id
    }

    /**
     * Creates the common workout rows for a GPS cardio session.
     * Cardio owns the GPS session row; Workout owns these shared record rows.
     */
    fun createCardioSession(
        scope: AccountScope,
        date: String,
        activityId: String,
        activityLabel: String
    ): String {
        var recordId = ""
        transactionRunner.run {
            recordId = createCardioSessionInTransaction(scope, date, activityId, activityLabel)
        }
        return recordId
    }

    private fun createCardioSessionInTransaction(
        scope: AccountScope,
        date: String,
        activityId: String,
        activityLabel: String
    ): String {
        require(scope.ownerId.isNotBlank()) { "Workout owner is required." }
        val normalizedActivityId = activityId.trim().ifBlank { "walking" }
        val normalizedLabel = activityLabel.trim().ifBlank { normalizedActivityId }
        val id = UUID.randomUUID().toString()
        val timestamp = now()
        val recordDate = date.ifBlank { java.time.LocalDate.now().toString() }
        workoutDao.insertRecord(WorkoutRecordsRoomEntity(
            id,
            scope.ownerId,
            recordDate,
            "cardio",
            normalizedLabel,
            normalizedLabel,
            null,
            0.0,
            null,
            timestamp,
            0L,
            null,
            null,
            timestamp,
            null,
            "android-local",
            "fitness",
            "fitness",
            cardioMetadata("in_progress", normalizedActivityId, "", 0, 0.0, null),
            FitnessRecordContract.VERSION.toLong()
        ))
        workoutDao.insertExercise(WorkoutExercisesRoomEntity(
            UUID.randomUUID().toString(),
            scope.ownerId,
            id,
            1L,
            "cardio_$normalizedActivityId",
            normalizedLabel,
            "cardio",
            normalizedLabel,
            null,
            FitnessRecordContract.TIME,
            null,
            null,
            null,
            null,
            null,
            timestamp,
            timestamp,
            null,
            "android-local",
            FitnessRecordContract.VERSION.toLong()
        ))
        return id
    }

    /** Writes only the Workout-owned half of cardio completion. */
    fun completeCardioSession(
        scope: AccountScope,
        recordId: String,
        activityId: String,
        activityLabel: String,
        durationSeconds: Int,
        distanceMeters: Double?,
        averageHeartRateBpm: Int?
    ): Boolean {
        require(averageHeartRateBpm == null || averageHeartRateBpm > 0) {
            "Average heart rate must be greater than zero."
        }
        var completed = false
        transactionRunner.run {
            val exercises = workoutDao.visibleExercises(recordId, scope.ownerId)
            require(exercises.isNotEmpty()) { "Cardio exercise detail was not found." }
            val exercise = exercises.first()
            val sets = workoutDao.visibleSets(exercise.id, scope.ownerId)
            val timestamp = now()
            if (sets.isEmpty()) {
                workoutDao.insertSet(WorkoutSetsRoomEntity(
                    UUID.randomUUID().toString(),
                    scope.ownerId,
                    exercise.id,
                    1L,
                    null,
                    null,
                    null,
                    0.0,
                    durationSeconds.toLong(),
                    distanceMeters,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    1L,
                    null,
                    null,
                    null,
                    timestamp,
                    timestamp,
                    null,
                    "android-local",
                    FitnessRecordContract.VERSION.toLong()
                ))
            } else {
                workoutDao.updateCardioSet(
                    sets.first().id,
                    scope.ownerId,
                    durationSeconds,
                    distanceMeters,
                    timestamp
                )
            }
            val record = workoutDao.visibleRecord(recordId, scope.ownerId)
            val metadata = cardioMetadata(
                "completed",
                activityId,
                timestamp,
                durationSeconds,
                distanceMeters,
                averageHeartRateBpm,
                record?.metadata.orEmpty().ifBlank { "{}" }
            )
            completed = workoutDao.completeCardioRecord(
                recordId,
                scope.ownerId,
                metadata,
                durationSeconds,
                averageHeartRateBpm?.toDouble(),
                activityLabel,
                activityLabel,
                timestamp
            ) > 0
        }
        return completed
    }

    fun updateCardioAverageHeartRate(
        scope: AccountScope,
        recordId: String,
        averageHeartRateBpm: Int?
    ): Boolean {
        require(averageHeartRateBpm == null || averageHeartRateBpm > 0) {
            "Average heart rate must be greater than zero."
        }
        val record = workoutDao.visibleRecord(recordId, scope.ownerId) ?: return false
        if (record.workoutType != "cardio") return false
        val metadata = metadataWithAverageHeartRate(record.metadata, averageHeartRateBpm)
        return workoutDao.updateCardioHeartRate(
            recordId,
            scope.ownerId,
            averageHeartRateBpm?.toDouble(),
            metadata,
            now()
        ) == 1
    }

    fun createSessionFromRoutine(
        scope: AccountScope,
        date: String,
        title: String,
        routineId: String?,
        routineExercises: List<RoutineExerciseInstance>
    ): String = transactionRunner.call {
        val recordId = createSession(scope, date, title, "strength", "", now(), "")
        populateSessionFromRoutine(scope, recordId, routineId, routineExercises)
        recordId
    }

    /** Validate evidence and create input rows atomically; no past record or routine is edited. */
    fun createSessionWithSetCountProposal(
        scope: AccountScope,
        date: String,
        title: String,
        routineId: String,
        routineExercises: List<RoutineExerciseInstance>,
        proposal: WorkoutSetCountProposal
    ): String = transactionRunner.call {
        require(scope.ownerId.isNotBlank())
        require(proposal.ruleVersion == "local-sets-v1" && proposal.routineId == routineId &&
            proposal.referenceDate == date) { "운동 제안을 다시 불러와 주세요." }
        val reference = LocalDate.parse(date)
        val sourceDate = LocalDate.parse(proposal.sourceDate)
        require(sourceDate >= reference.minusDays(13) && sourceDate <= reference) {
            "최근 기록을 기준으로 운동 제안을 다시 확인해 주세요."
        }
        check(latestInProgress(scope) == null) { "진행 중인 운동을 먼저 이어가 주세요." }
        val sourceInfo = sessionInfo(scope, proposal.sourceRecordId)
            ?: error("제안에 사용한 운동 기록을 찾지 못했습니다.")
        check(sourceInfo.status == "completed" && sourceInfo.routineId == routineId &&
            sourceInfo.date == proposal.sourceDate) { "제안에 사용한 기록이 바뀌었습니다. 다시 확인해 주세요." }
        val matching = progressSessions(scope, proposal.sourceDate, date).filter {
            it.routineId == routineId && it.performanceKey == proposal.performanceKey
        }
        val latest = matching.maxWithOrNull(compareBy<WorkoutProgressSession> { it.date }
            .thenBy { it.performedAt }.thenBy { it.recordId })
        check(latest != null && latest.recordId == proposal.sourceRecordId &&
            latest.exerciseOccurrenceId == proposal.sourceExerciseId) {
            "더 최근 운동 기록이 있어요. 제안을 다시 불러와 주세요."
        }
        val source = matching.singleOrNull {
            it.recordId == proposal.sourceRecordId && it.exerciseOccurrenceId == proposal.sourceExerciseId
        } ?: error("비교할 운동 구성을 확인해 주세요.")
        check(source.proposalSignature() == proposal.sourceSignature && source.groupType == null &&
            source.recordType == FitnessRecordContract.WEIGHT_REPS) { "운동 기록이 바뀌었어요. 제안을 다시 확인해 주세요." }
        check(matching.count { it.recordId == source.recordId } == 1) { "같은 운동이 여러 번 포함된 기록은 구성을 직접 확인해 주세요." }
        val sourceRows = sets(scope, source.exerciseOccurrenceId).filter { it.isCompleted }
        check(sourceRows.all { it.loadState == source.loadState && it.setType != WorkoutSetType.DROP }) {
            "부하 방식이나 드롭세트 구성을 직접 확인해 주세요."
        }
        val normal = sourceRows.filter { it.setType == WorkoutSetType.NORMAL && it.dropParentSetId == null }
            .sortedBy { it.setIndex }
        require(normal.isNotEmpty() && normal.all { it.actualReps > 0 && it.recordedLoadKg != null } &&
            proposal.normalSetCount in 1..12 && kotlin.math.abs(proposal.normalSetCount - normal.size) <= 1) {
            "제안한 본세트 구성을 다시 확인해 주세요."
        }
        fun key(identity: ExerciseFamilyIdentity?, type: String): String? =
            ExercisePerformanceKey.of(identity, source.loadState)?.stableValue()?.let {
                "$it|${FitnessRecordContract.normalizeRecordType(type)}|single"
            }
        val target = routineExercises.singleOrNull { exercise ->
            val identity = exercise.familyIdentity ?: familyCatalog.identityForStorageExerciseId(exercise.exerciseId)
            key(identity, exercise.recordType) == proposal.performanceKey
        } ?: error("현재 루틴에서 제안한 운동을 찾지 못했어요. 루틴 구성을 확인해 주세요.")
        val recordId = createSession(scope, date, title, "strength", "", now(), "")
        // The accepted proposal owns the target's set count; prepare other exercises afterward.
        populateSessionFromRoutine(scope, recordId, routineId, routineExercises, initializeSets = false)
        val occurrence = exercises(scope, recordId).single { exercise ->
            exercise.orderIndex == target.order && key(exercise.familyIdentity, exercise.recordType) == proposal.performanceKey
        }
        repeat(proposal.normalSetCount) { index ->
            val previous = normal.getOrElse(index) { normal.last() }
            val hasInputUnit = previous.inputLoadValue != null && previous.inputLoadUnit != null
            check(addSet(scope, recordId, occurrence.id, index + 1, WorkoutSetInput(
                previous.weightKg, previous.actualReps, null, null, previous.assistedWeightKg,
                previous.addedWeightKg, null, null, false, previous.loadState,
                if (hasInputUnit) previous.inputLoadValue else previous.recordedLoadKg,
                if (hasInputUnit) previous.inputLoadUnit else MassUnit.KG
            ))) { "제안한 세트 입력을 준비하지 못했습니다." }
        }
        exercises(scope, recordId).filter { it.id != occurrence.id }.forEach { exercise ->
            copyPreviousSets(scope, checkNotNull(workoutDao.visibleRecord(recordId, scope.ownerId)), exercise)
        }
        recordId
    }

    fun createManualPastSessionFromRoutine(
        scope: AccountScope,
        date: String,
        title: String,
        routineId: String?,
        routineExercises: List<RoutineExerciseInstance>,
        startedAt: String,
        endedAt: String
    ): String {
        val recordId = createSession(scope, date, title, "strength", "", startedAt, "")
        val duration = try {
            Duration.between(OffsetDateTime.parse(startedAt), OffsetDateTime.parse(endedAt))
                .seconds.toInt().takeIf { it > 0 }
        } catch (_: Exception) { null }
        require(duration != null) { "운동 시작 시각과 운동 시간을 확인하세요." }
        workoutDao.updateManualPastSession(
            recordId,
            scope.ownerId,
            duration,
            now(),
            JSONObject(sessionInfoMetadata(scope, recordId).ifBlank { "{}" }).apply {
                put("status", "in_progress")
                put("started_at", startedAt)
                put("ended_at", endedAt)
                put("duration_seconds", duration)
                put("total_volume_kg", 0.0)
                put("contract_version", FitnessRecordContract.VERSION)
            }.toString()
        )
        populateSessionFromRoutine(scope, recordId, routineId, routineExercises, initializeSets = false)
        return recordId
    }

    private fun populateSessionFromRoutine(
        scope: AccountScope,
        recordId: String,
        routineId: String?,
        routineExercises: List<RoutineExerciseInstance>,
        initializeSets: Boolean = true
    ) {
        if (!routineId.isNullOrBlank()) {
            val metadata = sessionInfoMetadata(scope, recordId)
            workoutDao.updateRecordMetadata(
                recordId,
                scope.ownerId,
                JSONObject(metadata.ifBlank { "{}" }).put("routine_id", routineId).toString()
            )
        }
        routineExercises.forEach { exercise ->
            val identity = exercise.familyIdentity ?: familyCatalog.identityForStorageExerciseId(exercise.exerciseId)
            val id = UUID.randomUUID().toString()
            val createdAt = now()
            workoutDao.insertExercise(WorkoutExercisesRoomEntity(
                id,
                scope.ownerId,
                recordId,
                exercise.order.toLong(),
                exercise.exerciseId.ifBlank { "manual" },
                canonicalName(exercise.nameKo, identity),
                exercise.uiPart.ifBlank { "other" },
                exercise.primarySubPart,
                exercise.equipment.takeIf { it.isNotBlank() },
                FitnessRecordContract.normalizeRecordType(exercise.recordType),
                identity?.familyId,
                identity?.presetId,
                identity?.canonicalVariantKey,
                identity?.visualVariantKey,
                null,
                createdAt,
                createdAt,
                null,
                "android-local",
                FitnessRecordContract.VERSION.toLong()
            ))
            if (initializeSets) {
                copyPreviousSets(scope, checkNotNull(workoutDao.visibleRecord(recordId, scope.ownerId)),
                    checkNotNull(exerciseById(scope, id)))
            }
        }
    }

    private fun sessionInfoMetadata(scope: AccountScope, recordId: String): String =
        workoutDao.visibleRecord(recordId, scope.ownerId)?.metadata.orEmpty().ifBlank { "{}" }

    fun deleteSession(scope: AccountScope, recordId: String): Boolean {
        val timestamp = now()
        var updated = 0
        transactionRunner.run {
            workoutDao.visibleExercises(recordId, scope.ownerId).forEach { exercise ->
                workoutDao.tombstoneSetsForExercise(exercise.id, scope.ownerId, timestamp, timestamp)
            }
            workoutDao.tombstoneExercisesForRecord(recordId, scope.ownerId, timestamp, timestamp)
            updated = workoutDao.tombstoneRecord(recordId, scope.ownerId, timestamp, timestamp)
        }
        return updated > 0
    }

    fun sessionInfo(scope: AccountScope, recordId: String): SessionInfo? {
        val record = workoutDao.visibleRecord(recordId, scope.ownerId) ?: return null
        val metadata = record.metadata
        val startedAt = metadataValue(metadata, "started_at").trim()
        return SessionInfo(
                record.exerciseName,
                record.date,
                startedAt,
                metadataValue(metadata, "ended_at"),
                metadataValue(metadata, "status"),
                resolvedDurationSeconds(
                    record.date,
                    record.durationSeconds?.toInt(),
                    metadata
                ),
                record.workoutType,
                metadataValue(metadata, "routine_id").trim().takeIf { it.isNotEmpty() },
                recordedStartAt = WorkoutReadSemantics.recordedStartAt(
                    date = record.date,
                    startedAt = startedAt,
                    fleek = metadataValue(metadata, "fleek_source_key").isNotBlank(),
                    reportedTime = metadataValue(metadata, "fleek_has_reported_start_time").toBooleanStrictOrNull()
                )
            )
    }

    fun exercises(scope: AccountScope, recordId: String): List<ExerciseRow> {
        val result = mutableListOf<ExerciseRow>()
        val structure = WorkoutStructureMetadata(sessionInfoMetadata(scope, recordId))
        val visibleRows = workoutDao.visibleExercises(recordId, scope.ownerId)
        val visibleIds = visibleRows.map { it.id }.toSet()
        val groupSizes = visibleIds.mapNotNull { structure.supersets.optString(it).takeIf(String::isNotBlank) }
            .groupingBy { it }.eachCount()
        val links = workoutDao.manualExerciseLinks(recordId, scope.ownerId).associateBy { it.id }
        for (row in visibleRows) {
                val exerciseId = row.exerciseId
                val linkedIdentity = links[row.id]?.let { link ->
                    familyCatalog.identityForStorageExerciseId(link.canonicalPresetId)?.takeIf {
                        it.familyId == link.familyId && it.canonicalVariantKey == link.canonicalVariantKey
                    }
                }
                val identity = linkedIdentity ?: identityForRow(
                    exerciseId,
                    row.exerciseNameSnapshot,
                    row.familyId,
                    row.presetId,
                    row.canonicalVariantKey,
                    row.visualVariantKey
                )
                val groupId = structure.supersets.optString(row.id)
                    .takeIf { it.isNotBlank() && (groupSizes[it] ?: 0) >= 2 }
                result += ExerciseRow(
                    row.id,
                    exerciseId,
                    row.orderIndex.toInt(),
                    if (exerciseId == "manual") row.exerciseNameSnapshot else canonicalName(row.exerciseNameSnapshot, identity),
                    row.uiPart,
                    row.equipmentSnapshot.orEmpty(),
                    FitnessRecordContract.normalizeRecordType(row.recordType),
                    identity,
                    row.primarySubPartSnapshot,
                    groupId,
                    structure.groupType(groupId)
                )
        }
        return result
    }

    fun sets(scope: AccountScope, exerciseId: String): List<SetRow> {
        val exercise = exerciseById(scope, exerciseId)
        val occurrence = workoutDao.visibleExercise(exerciseId, scope.ownerId) ?: return emptyList()
        val annotations = WorkoutStructureMetadata(sessionInfoMetadata(scope, occurrence.recordId)).sets
        val rows = workoutDao.visibleSets(exerciseId, scope.ownerId)
        val result = mutableListOf<SetRow>()
        for (row in rows) {
                val annotation = annotations.optJSONObject(row.id)
                val type = WorkoutSetType.fromId(annotation?.optString("type"))
                val storedParentId = annotation?.optString("parent_set_id")?.takeIf { it.isNotBlank() }
                val parentId = storedParentId?.takeIf { parent ->
                    rows.any { it.id == parent && it.setIndex < row.setIndex &&
                        WorkoutSetType.fromId(annotations.optJSONObject(it.id)?.optString("type")) != WorkoutSetType.WARMUP &&
                        annotations.optJSONObject(it.id)?.optString("parent_set_id").isNullOrBlank() }
                }
                val rawInput = row.inputLoadValue
                val rawUnit = row.inputLoadUnit?.let(MassUnit::parse)
                val validInput = rawInput?.takeIf { it.isFinite() && it >= 0.0 }?.let { value ->
                    if (rawUnit == null) null else value to rawUnit
                }
                val loadState = loadStateForRead(exercise?.recordType, exercise?.familyIdentity,
                    row.loadState, row.addedWeightKg ?: 0.0)
                val recordedLoad = when (loadState) {
                    LoadState.EXTERNAL_LOAD -> row.weightKg
                    LoadState.ADDED_WEIGHT -> row.addedWeightKg
                    LoadState.ASSISTED -> row.assistedWeightKg
                    else -> null
                }?.takeIf { it.isFinite() && it >= 0.0 }
                result += SetRow(
                    row.id, row.setIndex.toInt(), row.weightKg ?: 0.0, row.actualReps?.toInt() ?: 0,
                    row.rir?.toInt(), row.restSeconds?.toInt(), row.isCompleted == 1L,
                    row.durationSeconds?.toInt() ?: 0, row.distanceMeters ?: 0.0,
                    row.assistedWeightKg ?: 0.0, row.addedWeightKg ?: 0.0, row.volumeKg ?: 0.0,
                    loadState,
                    validInput?.first, validInput?.second,
                    if (type == WorkoutSetType.DROP && storedParentId != null && parentId == null) WorkoutSetType.NORMAL else type,
                    parentId.takeIf { type == WorkoutSetType.DROP },
                    recordedLoad
                )
        }
        return result
    }

    fun metrics(scope: AccountScope, recordId: String): Metrics {
        val exerciseById = exercises(scope, recordId).associateBy { it.id }
        var volume = 0.0
        var count = 0
        var distance = 0.0
        for (exercise in exerciseById.values) {
            for (set in sets(scope, exercise.id)) {
                if (!set.isCompleted) continue
                count++
                distance += set.distanceMeters
                volume += volumeForSet(exercise, set)
            }
        }
        return Metrics(volume, count, distance)
    }

    fun dayMetrics(scope: AccountScope, date: String): DayMetrics {
        var sessions = 0
        var sets = 0
        var volume = 0.0
        var duration = 0
        for (record in workoutDao.visibleRecordsForDate(scope.ownerId, date)
            .filter { WorkoutReadSemantics.isCompleted(it.sourceApp, it.metadata) }) {
                sessions++
                val metrics = metrics(scope, record.id)
                sets += metrics.setCount
                volume += metrics.totalVolumeKg
                duration += resolvedDurationSeconds(
                    record.date,
                    record.durationSeconds?.toInt(),
                    record.metadata
                )
        }
        return DayMetrics(sessions, sets, volume, duration)
    }

    fun sessionsForDate(scope: AccountScope, date: String): List<String> {
        return workoutDao.visibleRecordsForDate(scope.ownerId, date)
            .filter { WorkoutReadSemantics.isCompleted(it.sourceApp, it.metadata) }
            .sortedByDescending { it.updatedAt }
            .map { it.id }
    }

    fun latestInProgress(scope: AccountScope): String? {
        return workoutDao.recentVisibleRecords(scope.ownerId, 20)
            .firstOrNull { metadataValue(it.metadata, "status") == "in_progress" }?.id
    }

    /**
     * Derives picker recency from the Workout owner's completed records. The canonical preset key
     * deliberately matches RuntimeExercisePreset.identityId(); legacy exercise rows are resolved
     * through the existing family catalog without copying master data into Workout storage.
     */
    fun lastPerformedAtByCanonicalPreset(scope: AccountScope): Map<String, String> {
        val result = linkedMapOf<String, String>()
        for (record in workoutDao.strengthRecords(scope.ownerId)) {
            if (!WorkoutReadSemantics.isCompleted(record.sourceApp, record.metadata)) continue
            for (exercise in exercises(scope, record.id)) {
                val identity = exercise.familyIdentity ?: continue
                val canonicalPresetId = identity.canonicalPresetId
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: identity.presetId?.trim()?.takeIf { it.isNotEmpty() }
                if (canonicalPresetId != null && !result.containsKey(canonicalPresetId)) {
                    result[canonicalPresetId] = record.date
                }
            }
        }
        return result.toMap()
    }

    fun latestCompletedForRoutine(scope: AccountScope, routineId: String, routineName: String): String? {
        return workoutDao.strengthRecords(scope.ownerId).firstOrNull { record ->
            val metadata = record.metadata
            metadataValue(metadata, "status") == "completed" &&
                (metadataValue(metadata, "routine_id") == routineId ||
                    metadataValue(metadata, "routine_name") == routineName)
        }?.date
    }

    /**
     * Returns the previous completed workout for the exact persisted routine identity.
     * Display names are deliberately not used as a fallback because they are mutable.
     */
    fun previousCompletedRoutine(
        scope: AccountScope,
        currentRecordId: String,
        routineId: String?
    ): WorkoutRoutineComparison? {
        val stableRoutineId = routineId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val current = workoutDao.visibleRecord(currentRecordId, scope.ownerId) ?: return null
        val previous = workoutDao.strengthRecords(scope.ownerId).filter { record ->
            record.id != currentRecordId &&
                (record.date < current.date || (record.date == current.date && record.createdAt < current.createdAt)) &&
                WorkoutReadSemantics.isCompleted(record.sourceApp, record.metadata) &&
                metadataValue(record.metadata, "routine_id") == stableRoutineId
        }.maxWithOrNull(compareBy<WorkoutRecordsRoomEntity> { it.date }.thenBy { it.createdAt }) ?: return null
        val metrics = metrics(scope, previous.id)
        return WorkoutRoutineComparison(
            date = previous.date,
            totalVolumeKg = metrics.totalVolumeKg,
            completedSetCount = metrics.setCount,
            recordId = previous.id
        )
    }

    fun weekProgress(scope: AccountScope, startDate: String, endDate: String): WorkoutWeekProgress {
        val progress = workoutDao.completedWeekProgress(scope.ownerId, startDate, endDate)
        return WorkoutWeekProgress(progress.completedSessions, progress.completedDays)
    }

    fun strengthSetsByBodyPart(
        scope: AccountScope,
        startDate: String,
        endDate: String
    ): List<WorkoutBodyPartSets> = workoutDao.recentStrengthSetsByBodyPart(
        scope.ownerId, startDate, endDate
    ).map { row -> WorkoutBodyPartSets(row.uiPart, row.setCount) }

    fun latestDetailedTrainingDate(
        scope: AccountScope,
        referenceDate: String,
        bodyPartAliases: List<String>
    ): String? = workoutDao.latestDetailedTrainingDateForBodyPart(
        scope.ownerId, referenceDate, bodyPartAliases
    )

    fun completedRecordedDays(scope: AccountScope, startDate: String, endDate: String): Int =
        workoutDao.completedWorkoutRecordedDays(scope.ownerId, startDate, endDate)

    fun completedDates(scope: AccountScope, startDate: String, endDate: String): List<String> =
        workoutDao.completedWorkoutDates(scope.ownerId, startDate, endDate)

    fun earliestCompletedDate(scope: AccountScope): String? = workoutDao.earliestCompletedWorkoutDate(scope.ownerId)


    /**
     * Completed session facts for a calendar/detail read model. The DAO query and
     * WorkoutReadSemantics keep active and deleted rows out of the projection.
     */
    fun completedSessionSummaries(
        scope: AccountScope,
        startDate: String,
        endDate: String
    ): List<WorkoutReadSessionSummary> =
        workoutDao.visibleCompletedRecordsBetween(scope.ownerId, startDate, endDate)
            .mapNotNull { record ->
                val info = sessionInfo(scope, record.id) ?: return@mapNotNull null
                val exerciseRows = exercises(scope, record.id)
                val summary = metrics(scope, record.id)
                val projectionMuscleLabels = workoutDao.summarySetCounts(record.id, scope.ownerId)
                    .toFitnessSummaryProjectionMuscleLabels()
                val muscleLabels = exerciseRows.asSequence()
                    .map { exercise ->
                        ExercisePrimaryMuscleLabel.forPrimarySubPart(
                            exercise.primarySubPart, exercise.uiPart
                        )
                    }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .toList()
                WorkoutReadSessionSummary(
                    id = record.id,
                    date = record.date,
                    title = info.title,
                    workoutType = record.workoutType,
                    durationSeconds = info.durationSeconds,
                    totalVolumeKg = summary.totalVolumeKg,
                    completedSetCount = summary.setCount,
                    muscleLabels = muscleLabels,
                    projectionMuscleLabels = projectionMuscleLabels,
                    completedAt = info.completedAt.takeIf { it.isNotBlank() }
                )
            }

    /**
     * Returns completed-set performance facts without changing Workout ownership. Each point is
     * grouped by the existing exercise/load-state identity so unlike-name or unlike-load rows are
     * not silently compared. Missing comparable load remains null rather than becoming zero.
     */
    fun exercisePerformance(
        scope: AccountScope,
        startDate: String,
        endDate: String
    ): List<WorkoutExercisePerformancePoint> {
        val result = mutableListOf<WorkoutExercisePerformancePoint>()
        for (record in workoutDao.visibleCompletedRecordsBetween(scope.ownerId, startDate, endDate)) {
            for (exercise in exercises(scope, record.id)) {
                val completedSets = sets(scope, exercise.id).filter { it.isCompleted }
                if (completedSets.isEmpty()) continue
                val grouped = completedSets.groupBy { set ->
                    set.loadState?.id() ?: "unknown"
                }
                for ((loadStateId, sets) in grouped) {
                    val e1rm = sets.map { set ->
                        WorkoutPerformanceCalculator.epleyE1rm(
                            performanceLoad(set), set.actualReps
                        )
                    }.filter { it.isFinite() && it > 0.0 }.maxOrNull()
                    val volumes = sets.map { set -> volumeForSet(exercise, set) }
                        .filter { it.isFinite() }
                    val key = exercise.familyIdentity?.let { identity ->
                        identity.familyId.orEmpty() + "|" +
                            identity.canonicalVariantKey.orEmpty() + "|" + loadStateId
                    } ?: exercise.exerciseId + "|" +
                        FitnessRecordContract.normalizeRecordType(exercise.recordType) + "|" +
                        loadStateId + "|" + exercise.name
                    result += WorkoutExercisePerformancePoint(
                        performanceKey = key,
                        exerciseName = exercise.name.ifBlank { "운동" },
                        date = record.date,
                        estimatedOneRepMaxKg = e1rm,
                        volumeKg = volumes.takeIf { it.isNotEmpty() }?.sum()
                            ?.takeIf { it.isFinite() },
                    )
                }
            }
        }
        return result
    }

    fun completedResistanceSessions(scope: AccountScope, startDate: String, endDate: String): Int =
        workoutDao.completedResistanceSessions(scope.ownerId, startDate, endDate)

    /** Keeps account/completion policy in Workout and exposes no DAO rows to Development. */
    fun progressSessions(scope: AccountScope, startDate: String, endDate: String): List<WorkoutProgressSession> {
        val result = mutableListOf<WorkoutProgressSession>()
        for (record in workoutDao.visibleCompletedRecordsBetween(scope.ownerId, startDate, endDate)) {
            val info = sessionInfo(scope, record.id) ?: continue
            for (exercise in exercises(scope, record.id)) {
                val type = FitnessRecordContract.normalizeRecordType(exercise.recordType)
                if (type !in setOf(FitnessRecordContract.WEIGHT_REPS, FitnessRecordContract.REPS_ONLY,
                        FitnessRecordContract.TIME, FitnessRecordContract.WEIGHT_TIME,
                        FitnessRecordContract.ASSISTED_WEIGHT_REPS,
                        FitnessRecordContract.BODYWEIGHT_ADDED_WEIGHT_REPS)) continue
                val completed = sets(scope, exercise.id).filter { it.isCompleted }
                for ((loadState, rows) in completed.groupBy { it.loadState }) {
                    val identity = exercise.familyIdentity
                    val unloaded = type == FitnessRecordContract.REPS_ONLY || type == FitnessRecordContract.TIME
                    val identityKey = ExercisePerformanceKey.of(identity, loadState)?.stableValue()
                        ?: identity?.takeIf { unloaded && it.hasVariantIdentity() }?.let {
                            "${it.familyId}|${it.canonicalVariantKey}|unloaded"
                        }
                    val groupType = exercise.groupType.takeIf { exercise.supersetGroupId != null }
                    result += WorkoutProgressSession(
                        recordId = record.id,
                        exerciseOccurrenceId = exercise.id,
                        date = record.date,
                        performedAt = progressOrderTime(info.startedAt, record.date, record.createdAt),
                        routineId = info.routineId,
                        exerciseName = exercise.name.ifBlank { "운동" },
                        bodyPart = exercise.uiPart,
                        recordType = type,
                        performanceKey = identityKey?.let { "$it|$type|${groupType?.id ?: "single"}" },
                        loadState = loadState,
                        groupType = groupType,
                        sets = rows.map { set ->
                            WorkoutProgressSet(set.id, set.setIndex, set.setType, set.dropParentSetId,
                                if (unloaded || loadState == LoadState.BODYWEIGHT ||
                                    loadState?.isBandSemantics() == true) null
                                else set.recordedLoadKg,
                                set.actualReps, set.durationSeconds, set.rir, set.restSeconds)
                        }
                    )
                }
            }
        }
        return result
    }

    private fun progressOrderTime(startedAt: String, date: String, createdAt: String): String =
        runCatching { OffsetDateTime.parse(startedAt).toInstant().toString() }.getOrNull()
            ?: runCatching { LocalDateTime.parse(startedAt).toString() }.getOrNull()
            ?: WorkoutReadSemantics.legacyLocalStart(date, startedAt)?.toString()
            ?: createdAt

    fun recentSessionVolumes(scope: AccountScope, currentRecordId: String, limit: Int): List<VolumePoint> {
        if (limit <= 0) return emptyList()
        return workoutDao.previousCompletedRecords(scope.ownerId, currentRecordId, limit).asReversed().map { record ->
            VolumePoint(record.date, record.exerciseName, metrics(scope, record.id).totalVolumeKg)
        }
    }

    fun recentExerciseVolumes(
        scope: AccountScope,
        exercise: ExerciseRow,
        currentRecordId: String,
        limit: Int
    ): List<VolumePoint> {
        if (limit <= 0) return emptyList()
        val points = linkedMapOf<String, VolumePoint>()
        for (candidate in workoutDao.exerciseHistoryCandidates(
            scope.ownerId,
            currentRecordId,
            exercise.exerciseId,
            exercise.name,
            exercise.familyIdentity?.familyId,
            exercise.familyIdentity?.canonicalVariantKey,
            legacyExerciseIds(exercise)
        )) {
            if (points.size >= limit) break
            val recordId = candidate.recordId
            val matchingExercise = exercises(scope, recordId).firstOrNull {
                sameExerciseIdentity(it, exercise)
            } ?: continue
            val completedSets = sets(scope, matchingExercise.id).filter { it.isCompleted }
            if (completedSets.isEmpty()) continue
            val volume = completedSets.sumOf { volumeForSet(matchingExercise, it) }
            points[recordId] = VolumePoint(candidate.date, candidate.exerciseName, volume)
        }
        return points.values.toList().asReversed()
    }

    fun lastExerciseHistory(scope: AccountScope, exercise: ExerciseRow, currentRecordId: String): History? =
        recentExerciseHistories(scope, exercise, currentRecordId, limit = 1).lastOrNull()

    /** Finds the latest completed occurrence using the same identity rules as workout detail. */
    fun latestRoutineExerciseOccurrence(scope: AccountScope, exercise: RoutineExerciseInstance): Pair<String, String>? {
        val target = ExerciseRow(exercise.id, exercise.exerciseId, exercise.order, exercise.nameKo,
            exercise.uiPart, exercise.equipment, exercise.recordType,
            exercise.familyIdentity ?: familyCatalog.identityForStorageExerciseId(exercise.exerciseId),
            exercise.primarySubPart)
        val history = recentExerciseHistories(scope, target, currentRecordId = "", limit = 1).lastOrNull()
            ?: return null
        val occurrence = exercises(scope, history.recordId).firstOrNull { sameExerciseIdentity(it, target) }
            ?: return null
        return history.recordId to occurrence.id
    }

    /** Returns distinct completed exercise sessions in chronological order, bounded by limit. */
    fun recentExerciseHistories(
        scope: AccountScope,
        exercise: ExerciseRow,
        currentRecordId: String,
        limit: Int
    ): List<History> {
        if (limit <= 0) return emptyList()
        val histories = linkedMapOf<String, History>()
        val candidates = workoutDao.exerciseHistoryCandidates(
            scope.ownerId,
            currentRecordId,
            exercise.exerciseId,
            exercise.name,
            exercise.familyIdentity?.familyId,
            exercise.familyIdentity?.canonicalVariantKey,
            legacyExerciseIds(exercise)
        )
        for (candidate in candidates) {
            if (histories.size >= limit) break
            if (candidate.recordId in histories) continue
            val matchingExercise = exercises(scope, candidate.recordId).firstOrNull {
                sameExerciseIdentity(it, exercise)
            } ?: continue
            val completedSets = sets(scope, matchingExercise.id).filter { it.isCompleted }
            if (completedSets.isEmpty()) continue
            histories[candidate.recordId] = History(
                date = candidate.date,
                totalVolumeKg = completedSets.sumOf { volumeForSet(matchingExercise, it) },
                sets = completedSets,
                recordId = candidate.recordId,
                estimatedOneRepMaxKg = completedSets.mapNotNull {
                    estimatedOneRepMaxKg(matchingExercise, it)
                }.maxOrNull()
            )
        }
        return histories.values.toList().asReversed()
    }

    fun bests(scope: AccountScope, exercise: ExerciseRow, currentRecordId: String): BestsSummary {
        val accumulators = linkedMapOf<LoadState, BestAccumulator>()
        val totalVolumeBySession = linkedMapOf<String, Double>()
        val dateBySession = linkedMapOf<String, String>()
        var bestEstimatedOneRepMaxKg = 0.0
        var bestEstimatedOneRepMaxDate = ""
        val sourceExercises = mutableMapOf<String, ExerciseRow?>()
        for (row in workoutDao.bestSetRows(
            scope.ownerId,
            currentRecordId,
            exercise.exerciseId,
            exercise.name,
            exercise.familyIdentity?.familyId,
            exercise.familyIdentity?.canonicalVariantKey,
            legacyExerciseIds(exercise)
        )) {
            val recordId = row.recordId
            val date = row.date
            val weight = row.weightKg ?: 0.0
            val reps = row.actualReps?.toInt() ?: 0
            val sourceExercise = sourceExercises.getOrPut(row.workoutExerciseId) {
                exerciseById(scope, row.workoutExerciseId)
            } ?: continue
            if (!sameExerciseIdentity(sourceExercise, exercise)) continue
            val set = SetRow("", 0, weight, reps, null, null, true, 0, 0.0,
                row.assistedWeightKg ?: 0.0, row.addedWeightKg ?: 0.0, row.storedVolumeKg,
                loadStateForRead(exercise.recordType, exercise.familyIdentity,
                    row.loadState, row.addedWeightKg ?: 0.0),
                null, null)
            val loadState = set.loadState ?: continue
            val accumulator = accumulators.getOrPut(loadState) { BestAccumulator(loadState) }
            val setVolume = volumeForSet(sourceExercise, set)
            accumulator.sessionVolumes[recordId] =
                (accumulator.sessionVolumes[recordId] ?: 0.0) + setVolume
            accumulator.sessionDates[recordId] = date
            totalVolumeBySession[recordId] =
                (totalVolumeBySession[recordId] ?: 0.0) + setVolume
            dateBySession[recordId] = date
            val comparableLoad = performanceLoad(set)
            if (comparableLoad > accumulator.maxWeightKg ||
                (comparableLoad == accumulator.maxWeightKg &&
                    reps > accumulator.repsAtMaxWeight)
            ) {
                accumulator.maxWeightKg = comparableLoad
                accumulator.repsAtMaxWeight = reps
                accumulator.maxWeightDate = date
            }
            val e1rm = WorkoutPerformanceCalculator.epleyE1rm(comparableLoad, reps)
            if (e1rm > accumulator.bestE1rmKg) {
                accumulator.bestE1rmKg = e1rm
                accumulator.bestE1rmDate = date
            }
            if (e1rm.isFinite() && e1rm > bestEstimatedOneRepMaxKg) {
                bestEstimatedOneRepMaxKg = e1rm
                bestEstimatedOneRepMaxDate = date
            }
        }
        val byLoadState = accumulators.values
            .sortedBy { it.loadState.ordinal }
            .map { accumulator ->
                var bestVolume = 0.0
                var bestVolumeDate = ""
                accumulator.sessionVolumes.forEach { (recordId, value) ->
                    if (value > bestVolume) {
                        bestVolume = value
                        bestVolumeDate = accumulator.sessionDates[recordId].orEmpty()
                    }
                }
                val performanceKey = exercise.familyIdentity?.performanceKey(accumulator.loadState)
                    ?.stableValue()
                    ?: exercise.exerciseId + ":" +
                        FitnessRecordContract.normalizeRecordType(exercise.recordType) + ":" +
                        accumulator.loadState.id()
                Bests(
                    performanceKey,
                    accumulator.loadState,
                    accumulator.maxWeightKg,
                    accumulator.repsAtMaxWeight,
                    accumulator.maxWeightDate,
                    accumulator.bestE1rmKg,
                    accumulator.bestE1rmDate,
                    bestVolume,
                    bestVolumeDate,
                    accumulator.sessionVolumes.size
                )
            }
        val highestTotalVolume = totalVolumeBySession.entries
            .filter { it.value.isFinite() && it.value > 0.0 }
            .maxByOrNull { it.value }
            ?.let { entry -> PerformanceMetric(entry.value, dateBySession[entry.key].orEmpty()) }
        val estimatedOneRepMax = bestEstimatedOneRepMaxKg
            .takeIf { it.isFinite() && it > 0.0 }
            ?.let { PerformanceMetric(it, bestEstimatedOneRepMaxDate) }
        return BestsSummary(byLoadState, estimatedOneRepMax, highestTotalVolume)
    }

    fun allowedLoadStates(exercise: ExerciseRow): List<LoadState> {
        val preset = familyCatalog.runtimeCatalog().presetForStorageExerciseId(
            exercise.familyIdentity?.presetId ?: exercise.exerciseId
        )
        val allowed = preset?.allowedLoadStates.orEmpty()
        if (allowed.isNotEmpty()) return allowed
        return exercise.familyIdentity?.defaultLoadStateValue()?.let(::listOf).orEmpty()
    }

    fun volumeForSet(exercise: ExerciseRow, set: SetRow): Double {
        val identity = exercise.familyIdentity
        // A later catalog link must never retroactively apply its multiplier/laterality.
        if (exercise.exerciseId == "manual" || identity == null) return set.storedVolumeKg
        return ExerciseVolumeCalculator.calculate(
            exercise.recordType,
            set.loadState,
            set.weightKg,
            set.addedWeightKg,
            set.actualReps,
            laterality(identity),
            implementMultiplier(identity)
        )
    }

    fun estimatedOneRepMaxKg(exercise: ExerciseRow, set: SetRow): Double? =
        WorkoutPerformanceCalculator.epleyE1rm(performanceLoad(set), set.actualReps)
            .takeIf { it.isFinite() && it > 0.0 }

    fun volumeFormula(exercise: ExerciseRow): String = if (exercise.exerciseId == "manual")
        "당시 저장된 세트 볼륨" else ExerciseVolumeCalculator.formulaLabel(
        exercise.familyIdentity?.let(::laterality),
        exercise.familyIdentity?.let(::implementMultiplier) ?: 1
    )

    fun inputBasis(exercise: ExerciseRow): WorkoutInputBasis {
        // Linking an old manual record must not retrospectively change its accounting basis.
        if (exercise.exerciseId == "manual") return WorkoutInputBasis()
        val identity = exercise.familyIdentity ?: return WorkoutInputBasis()
        val preset = familyCatalog.runtimeCatalog().presetForStorageExerciseId(identity.legacyExerciseId)
            ?: return WorkoutInputBasis()
        return WorkoutInputBasis(preset.laterality(), preset.implementMultiplier)
    }

    private fun setupKey(exercise: ExerciseRow): String? {
        if (exercise.exerciseId == "manual") return null
        val identity = exercise.familyIdentity
        return if (identity?.hasVariantIdentity() == true) {
            JSONArray().put("variant").put(identity.familyId).put(identity.canonicalVariantKey)
                .put(exercise.recordType).toString()
        } else {
            JSONArray().put("legacy").put(exercise.exerciseId).put(exercise.recordType).toString()
        }
    }

    fun conditionNote(scope: AccountScope, recordId: String): String =
        WorkoutStructureMetadata(sessionInfoMetadata(scope, recordId)).conditionNote

    fun notes(scope: AccountScope, recordId: String, exercise: ExerciseRow): WorkoutNotes {
        val record = workoutDao.visibleRecord(recordId, scope.ownerId) ?: return WorkoutNotes()
        val structure = WorkoutStructureMetadata(record.metadata)
        val key = setupKey(exercise)
        val setup = if (metadataValue(record.metadata, "status") == "in_progress" && key != null) {
            workoutDao.setupNote(scope.ownerId, key)?.note.orEmpty()
        } else structure.setupNotes.optString(exercise.id)
        return WorkoutNotes(setup, structure.conditionNote, key != null)
    }

    fun updateSetupNote(scope: AccountScope, recordId: String, exerciseId: String, note: String): Boolean {
        val value = WorkoutStructureEdits.validNote(note) ?: return false
        return transactionRunner.call {
            val record = editableStructureRecord(scope, recordId) ?: return@call false
            val exercise = exercises(scope, recordId).firstOrNull { it.id == exerciseId } ?: return@call false
            setupKey(exercise)?.let { key ->
                workoutDao.saveSetupNote(WorkoutSetupNoteRoomEntity(scope.ownerId, key, value, now()))
            }
            val structure = WorkoutStructureMetadata(record.metadata)
            structure.setupNotes.put(exerciseId, value)
            check(workoutDao.updateRecord(record.copy(metadata = structure.encoded(), updatedAt = now())) > 0)
            true
        }
    }

    fun updateConditionNote(scope: AccountScope, recordId: String, note: String): Boolean {
        val value = WorkoutStructureEdits.validNote(note) ?: return false
        return transactionRunner.call {
            val record = editableStructureRecord(scope, recordId) ?: return@call false
            val structure = WorkoutStructureMetadata(record.metadata)
            structure.conditionNote = value
            workoutDao.updateRecord(record.copy(metadata = structure.encoded(), updatedAt = now())) > 0
        }
    }

    /** Initialize once inside the write transaction, preserving historical nulls and raw units. */
    fun ensureInitialSet(scope: AccountScope, recordId: String, exerciseId: String): Boolean = transactionRunner.call {
        val record = editableStructureRecord(scope, recordId) ?: return@call false
        if (workoutDao.ownsExercise(exerciseId, recordId, scope.ownerId) == null ||
            workoutDao.visibleSets(exerciseId, scope.ownerId).isNotEmpty()) return@call false
        val exercise = exerciseById(scope, exerciseId) ?: return@call false
        if (!copyPreviousSets(scope, record, exercise)) {
            check(addSet(scope, recordId, exerciseId, 1, WorkoutSetInput(
                null, null, null, null, null, null, null, null, false, null, null, null
            )))
        }
        true
    }

    /** Caller owns the transaction; only a new, empty occurrence may inherit completed history. */
    private fun copyPreviousSets(scope: AccountScope, record: WorkoutRecordsRoomEntity, exercise: ExerciseRow): Boolean {
        if (record.userId != scope.ownerId || metadataValue(record.metadata, "status") != "in_progress" ||
            workoutDao.ownsExercise(exercise.id, record.id, scope.ownerId) == null ||
            workoutDao.visibleSets(exercise.id, scope.ownerId).isNotEmpty()) return false
        val previous = lastExerciseHistory(scope, exercise, record.id)?.sets.orEmpty().sortedBy { it.setIndex }
        if (previous.isEmpty()) return false
        val timestamp = now()
        val newIds = previous.associate { it.id to UUID.randomUUID().toString() }
        val dropRoots = previous.filter { it.setType == WorkoutSetType.DROP }
            .groupBy { it.dropParentSetId ?: it.id }.mapValues { (rootId, children) ->
                newIds[rootId] ?: newIds.getValue(children.first().id)
            }
        val structure = WorkoutStructureMetadata(record.metadata)
        previous.forEachIndexed { index, set ->
            val source = checkNotNull(workoutDao.visibleSet(set.id, scope.ownerId))
            val id = newIds.getValue(set.id)
            workoutDao.insertSet(source.copy(
                id = id, userId = scope.ownerId, workoutExerciseId = exercise.id,
                setIndex = (index + 1).toLong(), isCompleted = 0L,
                createdAt = timestamp, updatedAt = timestamp, deletedAt = null,
                deviceId = "android-local", contractVersion = FitnessRecordContract.VERSION.toLong()
            ))
            val annotation = JSONObject().put("type", set.setType.id)
            if (set.setType == WorkoutSetType.DROP) {
                dropRoots[set.dropParentSetId ?: set.id]?.takeIf { it != id }?.let {
                    annotation.put("parent_set_id", it)
                }
            }
            structure.sets.put(id, annotation)
        }
        check(workoutDao.updateRecord(record.copy(metadata = structure.encoded(), updatedAt = timestamp)) == 1)
        refreshRecordTotal(scope, record.id)
        return true
    }

    fun exerciseRestSeconds(scope: AccountScope, recordId: String, exerciseId: String): Int? = try {
        val record = workoutDao.visibleRecord(recordId, scope.ownerId)
        JSONObject(record?.metadata.orEmpty()).optJSONObject("exercise_rest_seconds")
            ?.opt(exerciseId)?.toString()?.toIntOrNull()?.takeIf { it >= 0 }
    } catch (_: Exception) { null }

    /** Configuration belongs to an owned in-progress occurrence, never to historical set facts. */
    fun updateExerciseRestSeconds(scope: AccountScope, recordId: String, exerciseId: String, seconds: Int): Boolean {
        if (seconds < 0) return false
        return transactionRunner.call {
            val record = workoutDao.visibleRecord(recordId, scope.ownerId) ?: return@call false
            if (metadataValue(record.metadata, "status") != "in_progress" ||
                workoutDao.ownsExercise(exerciseId, recordId, scope.ownerId) == null) return@call false
            val metadata = JSONObject(record.metadata)
            val settings = metadata.optJSONObject("exercise_rest_seconds") ?: JSONObject()
            settings.put(exerciseId, seconds)
            metadata.put("exercise_rest_seconds", settings)
            workoutDao.updateRecord(record.copy(metadata = metadata.toString(), updatedAt = now())) > 0
        }
    }

    fun updateSetType(scope: AccountScope, recordId: String, setId: String, type: WorkoutSetType): Boolean = transactionRunner.call {
        val record = editableStructureRecord(scope, recordId) ?: return@call false
        val row = workoutDao.visibleSet(setId, scope.ownerId) ?: return@call false
        if (workoutDao.ownsExercise(row.workoutExerciseId, recordId, scope.ownerId) == null) return@call false
        val structure = WorkoutStructureMetadata(record.metadata)
        val annotation = JSONObject().put("type", type.id)
        structure.sets.put(setId, annotation)
        // Leaving D dissolves the visual group, retaining every input as a normal set.
        if (type != WorkoutSetType.DROP) structure.sets.keys().asSequence().toList().forEach { id ->
            if (structure.sets.optJSONObject(id)?.optString("parent_set_id") == setId) structure.sets.remove(id)
        }
        workoutDao.updateRecord(record.copy(metadata = structure.encoded(), updatedAt = now())) > 0
    }

    fun addDropSet(scope: AccountScope, recordId: String, exerciseId: String, parentSetId: String): Boolean = transactionRunner.call {
        val record = editableStructureRecord(scope, recordId) ?: return@call false
        if (workoutDao.ownsExercise(exerciseId, recordId, scope.ownerId) == null) return@call false
        val rows = workoutDao.visibleSets(exerciseId, scope.ownerId)
        val parent = rows.firstOrNull { it.id == parentSetId } ?: return@call false
        val source = sets(scope, exerciseId).firstOrNull { it.id == parentSetId } ?: return@call false
        if (source.setType == WorkoutSetType.WARMUP) return@call false
        val root = source.dropParentSetId ?: source.id
        val chainIds = sets(scope, exerciseId).filter { it.id == root || it.dropParentSetId == root }.map { it.id }.toSet()
        val insertAfter = rows.filter { it.id in chainIds }.maxOf { it.setIndex }
        val timestamp = now()
        rows.filter { it.setIndex > insertAfter }.forEach {
            check(workoutDao.updateSet(it.copy(setIndex = it.setIndex + 1, updatedAt = timestamp)) == 1)
        }
        val id = UUID.randomUUID().toString()
        workoutDao.insertSet(parent.copy(id = id, setIndex = insertAfter + 1, isCompleted = 0,
            createdAt = timestamp, updatedAt = timestamp, deletedAt = null))
        val structure = WorkoutStructureMetadata(record.metadata)
        structure.sets.put(root, JSONObject().put("type", WorkoutSetType.DROP.id))
        structure.sets.put(id, JSONObject().put("type", WorkoutSetType.DROP.id).put("parent_set_id", root))
        check(workoutDao.updateRecord(record.copy(metadata = structure.encoded(), updatedAt = timestamp)) == 1)
        true
    }

    fun linkSuperset(scope: AccountScope, recordId: String, exerciseId: String, partnerExerciseId: String?): Boolean =
        linkExerciseGroup(scope, recordId, exerciseId, partnerExerciseId, WorkoutExerciseGroupType.SUPERSET)

    fun linkExerciseGroup(scope: AccountScope, recordId: String, exerciseId: String, partnerExerciseId: String?,
                          type: WorkoutExerciseGroupType): Boolean = transactionRunner.call {
        val record = editableStructureRecord(scope, recordId) ?: return@call false
        val exercises = workoutDao.visibleExercises(recordId, scope.ownerId)
        val structure = WorkoutStructureMetadata(record.metadata)
        val before = exercises.map { row ->
            val group = structure.supersets.optString(row.id).takeIf { it.isNotBlank() }
            WorkoutStructureMember(row.id, "", group, group?.let { structure.groupType(it).id }, emptyList())
        }
        val after = WorkoutStructureEdits.link(before, exerciseId, partnerExerciseId, type, UUID.randomUUID().toString())
            ?: return@call false
        before.zip(after).filter { (old, new) -> old != new }.forEach { (_, member) ->
            if (member.groupId == null) structure.supersets.remove(member.id) else {
                structure.supersets.put(member.id, member.groupId)
                structure.groupTypes.put(member.groupId, member.groupTypeId)
            }
        }
        val removedGroups = before.mapNotNull { it.groupId }.toSet() - after.mapNotNull { it.groupId }.toSet()
        removedGroups.forEach(structure.groupTypes::remove)
        check(workoutDao.updateRecord(record.copy(metadata = structure.encoded(), updatedAt = now())) == 1)
        // Initializing from history also updates metadata. Read the committed group mapping in that path.
        if (partnerExerciseId != null) listOf(exerciseId, partnerExerciseId).forEach { ensureInitialSet(scope, recordId, it) }
        true
    }

    private fun editableStructureRecord(scope: AccountScope, recordId: String): WorkoutRecordsRoomEntity? =
        workoutDao.visibleRecord(recordId, scope.ownerId)?.takeIf {
            metadataValue(it.metadata, "status") == "in_progress"
        }

    fun addSet(scope: AccountScope, recordId: String, exerciseId: String, setIndex: Int, input: WorkoutSetInput): Boolean = transactionRunner.call {
        requireOwnedExercise(scope, recordId, exerciseId)
        val exercise = exerciseById(scope, exerciseId) ?: return@call false
        val state = input.loadState ?: defaultLoadState(exercise.recordType, input)
        val now = now()
        workoutDao.insertSet(inputEntity(
            UUID.randomUUID().toString(), scope.ownerId, exerciseId, maxOf(1, setIndex), exercise, input, state, now
        ))
        refreshRecordTotal(scope, recordId)
        true
    }

    fun updateSet(scope: AccountScope, recordId: String, setId: String, input: WorkoutSetInput): Boolean = transactionRunner.call {
        val exercise = exerciseForSet(scope, setId) ?: return@call false
        val state = input.loadState ?: defaultLoadState(exercise.recordType, input)
        val updated = workoutDao.updateSet(
            setId, scope.ownerId, recordId, input.reps, input.reps,
            weightKg(input, state), input.durationSeconds, input.distanceMeters, input.restSeconds,
            assistedWeightKg(input, state), addedWeightKg(input, state), state?.id(),
            input.inputLoadValue, input.inputLoadUnit?.id(), if (input.completed) 1 else 0,
            volumeForInput(exercise, input, state), input.rir, now()
        )
        if (updated > 0) refreshRecordTotal(scope, recordId)
        updated > 0
    }

    fun deleteSet(scope: AccountScope, recordId: String, setId: String): Boolean = transactionRunner.call {
        val record = workoutDao.visibleRecord(recordId, scope.ownerId) ?: return@call false
        val row = workoutDao.visibleSet(setId, scope.ownerId) ?: return@call false
        if (workoutDao.ownsExercise(row.workoutExerciseId, recordId, scope.ownerId) == null) return@call false
        val visibleSets = workoutDao.visibleSets(row.workoutExerciseId, scope.ownerId)
        // Keep the first set as the stable entry point, including sparse imported records.
        if (!OrdinarySetRules.canRemove(visibleSets.size, row.setIndex, visibleSets.minByOrNull { it.setIndex }?.id == setId)) return@call false
        val structure = WorkoutStructureMetadata(record.metadata)
        val children = visibleSets.filter {
            structure.sets.optJSONObject(it.id)?.optString("parent_set_id") == setId
        }.sortedBy { it.setIndex }
        children.firstOrNull()?.let { first ->
            structure.sets.put(first.id, JSONObject().put("type", WorkoutSetType.DROP.id))
            children.drop(1).forEach { child ->
                structure.sets.put(child.id, JSONObject().put("type", WorkoutSetType.DROP.id).put("parent_set_id", first.id))
            }
        }
        structure.sets.remove(setId)
        val timestamp = now()
        val updated = workoutDao.tombstoneSet(setId, scope.ownerId, recordId, timestamp, timestamp)
        if (updated > 0) {
            check(workoutDao.updateRecord(record.copy(metadata = structure.encoded(), updatedAt = timestamp)) == 1)
            refreshRecordTotal(scope, recordId)
        }
        updated > 0
    }

    fun deleteExercise(scope: AccountScope, recordId: String, exerciseId: String): Boolean = transactionRunner.call {
        val timestamp = now()
        if (workoutDao.tombstoneExercise(exerciseId, recordId, scope.ownerId, timestamp, timestamp) == 0) {
            return@call false
        }
        workoutDao.tombstoneSetsForExercise(exerciseId, scope.ownerId, timestamp, timestamp)
        refreshRecordTotal(scope, recordId)
        true
    }

    fun addExercise(scope: AccountScope, recordId: String,
                    exercise: WorkoutExerciseReplacement): Boolean = transactionRunner.call {
        if (sessionInfo(scope, recordId)?.status != "in_progress") return@call false
        val identity = exercise.familyIdentity
            ?: familyCatalog.identityForStorageExerciseId(exercise.masterExerciseId)
        if (containsExercise(scope, recordId, exercise, identity)) return@call false
        val timestamp = now()
        val order = workoutDao.nextExerciseOrder(recordId, scope.ownerId)
        val exerciseId = UUID.randomUUID().toString()
        workoutDao.insertExercise(WorkoutExercisesRoomEntity(
            exerciseId, scope.ownerId, recordId, order.toLong(),
            exercise.masterExerciseId.ifBlank { "manual" }, canonicalName(exercise.nameKo, identity),
            exercise.bodyPart?.labelKo() ?: identity?.defaultUiPart.orEmpty(),
            exercise.primarySubPart.orEmpty(), exercise.equipmentType?.labelKo(),
            FitnessRecordContract.normalizeRecordType(exercise.recordType), identity?.familyId,
            identity?.presetId, identity?.canonicalVariantKey, identity?.visualVariantKey, null,
            timestamp, timestamp, null, "android-local", FitnessRecordContract.VERSION.toLong()
        ))
        copyPreviousSets(scope, checkNotNull(workoutDao.visibleRecord(recordId, scope.ownerId)),
            checkNotNull(exerciseById(scope, exerciseId)))
        true
    }
    fun replaceExercise(scope: AccountScope, recordId: String, exerciseId: String,
                        replacement: WorkoutExerciseReplacement): Boolean = transactionRunner.call {
        if (sessionInfo(scope, recordId)?.status != "in_progress") return@call false
        val identity = replacement.familyIdentity
            ?: familyCatalog.identityForStorageExerciseId(replacement.masterExerciseId)
        if (containsExercise(scope, recordId, replacement, identity, exerciseId)) return@call false
        val updated = workoutDao.replaceExercise(
            exerciseId, recordId, scope.ownerId,
            replacement.masterExerciseId.ifBlank { "manual" }, replacement.nameKo,
            replacement.bodyPart?.labelKo() ?: "other", replacement.primarySubPart.orEmpty(),
            replacement.equipmentType?.labelKo(), FitnessRecordContract.normalizeRecordType(replacement.recordType),
            identity?.familyId, identity?.presetId,
            identity?.canonicalVariantKey, identity?.visualVariantKey, now()
        )
        if (updated > 0) refreshRecordTotal(scope, recordId)
        updated > 0
    }

    private fun containsExercise(
        scope: AccountScope,
        recordId: String,
        candidate: WorkoutExerciseReplacement,
        identity: ExerciseFamilyIdentity?,
        excludedExerciseId: String? = null
    ): Boolean {
        val candidateIdentity = WorkoutExerciseSelectionIdentity.from(
            candidate.masterExerciseId.ifBlank { "manual" }, candidate.nameKo,
            candidate.recordType, identity
        )
        return exercises(scope, recordId).any { row ->
            row.id != excludedExerciseId && candidateIdentity == WorkoutExerciseSelectionIdentity.from(
                row.exerciseId, row.name, row.recordType, row.familyIdentity
            )
        }
    }

    fun addManualExercise(scope: AccountScope, recordId: String, exercise: ManualWorkoutExercise): Boolean =
        addExercise(scope, recordId, exercise.toReplacement())

    fun linkManualExerciseToCanonical(scope: AccountScope, recordId: String,
                                     exerciseId: String, canonicalPresetId: String): Boolean {
        var linked = false
        transactionRunner.run {
            val info = sessionInfo(scope, recordId) ?: return@run
            val row = workoutDao.visibleExercise(exerciseId, scope.ownerId) ?: return@run
            if (info.status != "completed" || row.recordId != recordId || row.exerciseId != "manual") return@run
            val preset = familyCatalog.runtimeCatalog().preset(canonicalPresetId) ?: return@run
            val identity = familyCatalog.identityForPreset(preset) ?: return@run
            if (!identity.hasVariantIdentity() ||
                FitnessRecordContract.normalizeRecordType(row.recordType) !=
                FitnessRecordContract.normalizeRecordType(preset.recordType)) return@run
            val oldLink = workoutDao.manualExerciseLinks(recordId, scope.ownerId).firstOrNull { it.id == exerciseId }
            val timestamp = now()
            workoutDao.saveManualExerciseLink(WorkoutManualExerciseLinkRoomEntity(
                exerciseId, scope.ownerId, preset.canonicalPresetId, requireNotNull(identity.familyId),
                requireNotNull(identity.canonicalVariantKey), oldLink?.createdAt ?: timestamp, timestamp
            ))
            linked = true
        }
        return linked
    }

    fun complete(scope: AccountScope, recordId: String): Boolean = transactionRunner.call {
        val info = sessionInfo(scope, recordId) ?: return@call false
        val metrics = metrics(scope, recordId)
        if (metrics.setCount == 0) return@call false
        if (info.status == "completed") return@call true
        if (info.status != "in_progress") return@call false
        val endedAt = now()
        val record = workoutDao.visibleRecord(recordId, scope.ownerId) ?: return@call false
        val structure = WorkoutStructureMetadata(record.metadata)
        exercises(scope, recordId).forEach { exercise ->
            val key = setupKey(exercise)
            if (key != null) structure.setupNotes.put(exercise.id, workoutDao.setupNote(scope.ownerId, key)?.note.orEmpty())
        }
        val metadata = structure.encoded()
        val category = categoryFor(scope, recordId)
        val merged = try {
            JSONObject(metadata ?: "{}")
                .put("status", "completed")
                .put("ended_at", endedAt)
                .put("contract_version", FitnessRecordContract.VERSION)
                .put("os_categories", JSONArray().put(category))
                .put("category_codes", FitnessRecordContract.categoryCodes(listOf(category)))
                .toString()
        } catch (_: Exception) { metadata }
        val storedDuration = record.durationSeconds?.toInt() ?: 0
        val duration = if (record.isBackfilled == 1L && storedDuration > 0) storedDuration
                else maxOf(info.durationSeconds, elapsedSeconds(info.startedAt))
        val sourceApp = record.sourceApp
        val nextScope = if (sourceApp == "fitness") "both" else record.scope
        val nextCategory = if (sourceApp == "fitness") category else record.category
        workoutDao.completeRecord(
            recordId, scope.ownerId, merged, duration, metrics.totalVolumeKg,
            endedAt, nextCategory, nextScope
        ) > 0
    }

    fun discard(scope: AccountScope, recordId: String): Boolean {
        val timestamp = now()
        return workoutDao.tombstoneRecord(recordId, scope.ownerId, timestamp, timestamp) > 0
    }

    private fun exerciseById(scope: AccountScope, id: String): ExerciseRow? =
        workoutDao.visibleExercise(id, scope.ownerId)?.let { row ->
            exercises(scope, row.recordId).firstOrNull { it.id == id }
        }

    private fun exerciseForSet(scope: AccountScope, setId: String): ExerciseRow? =
        workoutDao.visibleSet(setId, scope.ownerId)?.let { exerciseById(scope, it.workoutExerciseId) }

    private fun requireOwnedExercise(scope: AccountScope, recordId: String, exerciseId: String) {
        check(workoutDao.ownsExercise(exerciseId, recordId, scope.ownerId) != null) {
            "Workout exercise is not owned by the requested account."
        }
    }

    private fun refreshRecordTotal(scope: AccountScope, recordId: String) {
        check(workoutDao.updateRecordTotal(recordId, scope.ownerId, metrics(scope, recordId).totalVolumeKg, now()) == 1) {
            "Workout total could not be saved."
        }
    }

    private fun categoryFor(scope: AccountScope, recordId: String): String {
        val values = mutableListOf<String>()
        for (uiPart in workoutDao.visibleUiParts(recordId, scope.ownerId)) {
                val value = when (uiPart.lowercase()) {
                    "chest", "가슴", "가슴운동" -> "가슴"
                    "back", "등", "등운동" -> "등"
                    "legs", "하체", "하체운동" -> "하체"
                    "shoulders", "어깨", "어깨운동" -> "어깨"
                    "abs", "복부", "복근", "복부운동" -> "복부"
                    "triceps", "삼두", "삼두운동" -> "삼두"
                    "biceps", "이두", "이두운동" -> "이두"
                    else -> ""
                }
                if (value.isNotEmpty() && value !in values) values += value
        }
        return values.firstOrNull() ?: "기타"
    }

    private fun volumeForInput(exercise: ExerciseRow, input: WorkoutSetInput, state: LoadState?): Double {
        return ExerciseVolumeCalculator.calculate(
            exercise.recordType,
            state,
            input.weightKg ?: 0.0,
            input.addedWeightKg ?: 0.0,
            input.reps ?: 0,
            exercise.familyIdentity?.let(::laterality),
            exercise.familyIdentity?.let(::implementMultiplier) ?: 1
        )
    }

    private fun inputEntity(
        id: String,
        userId: String,
        exerciseId: String,
        setIndex: Int,
        exercise: ExerciseRow,
        input: WorkoutSetInput,
        state: LoadState?,
        timestamp: String
    ): WorkoutSetsRoomEntity {
        return WorkoutSetsRoomEntity(
            id,
            userId,
            exerciseId,
            setIndex.toLong(),
            input.reps?.toLong(),
            input.reps?.toLong(),
            weightKg(input, state),
            volumeForInput(exercise, input, state),
            input.durationSeconds?.toLong(),
            input.distanceMeters,
            input.restSeconds?.toLong(),
            assistedWeightKg(input, state),
            addedWeightKg(input, state),
            input.inputLoadValue,
            input.inputLoadUnit?.id(),
            state?.id(),
            if (input.completed) 1L else 0L,
            null,
            input.rir?.toLong(),
            null,
            timestamp,
            timestamp,
            null,
            "android-local",
            FitnessRecordContract.VERSION.toLong()
        )
    }

    private fun weightKg(input: WorkoutSetInput, state: LoadState?): Double? = when (state) {
        LoadState.EXTERNAL_LOAD, LoadState.BAND_RESISTED -> input.weightKg
        LoadState.ADDED_WEIGHT, LoadState.ASSISTED, LoadState.BAND_ASSISTED -> null
        else -> input.weightKg
    }

    private fun assistedWeightKg(input: WorkoutSetInput, state: LoadState?): Double? = when (state) {
        LoadState.ASSISTED, LoadState.BAND_ASSISTED -> input.assistedWeightKg
        LoadState.EXTERNAL_LOAD, LoadState.ADDED_WEIGHT, LoadState.BAND_RESISTED -> null
        else -> input.assistedWeightKg
    }

    private fun addedWeightKg(input: WorkoutSetInput, state: LoadState?): Double? = when (state) {
        LoadState.ADDED_WEIGHT -> input.addedWeightKg
        LoadState.EXTERNAL_LOAD, LoadState.ASSISTED, LoadState.BAND_ASSISTED, LoadState.BAND_RESISTED -> null
        else -> input.addedWeightKg
    }

    private fun laterality(identity: ExerciseFamilyIdentity): String? {
        val preset = familyCatalog.runtimeCatalog().presetForStorageExerciseId(identity.legacyExerciseId)
        if (preset != null) return preset.laterality()
        return try { JSONObject(identity.variantJson ?: "{}").optString("laterality", "").takeIf { it.isNotBlank() } } catch (_: Exception) { null }
    }

    private fun implementMultiplier(identity: ExerciseFamilyIdentity): Int =
        familyCatalog.runtimeCatalog().presetForStorageExerciseId(identity.legacyExerciseId)?.implementMultiplier ?: 1

    private fun defaultLoadState(recordType: String, input: WorkoutSetInput): LoadState? = when (FitnessRecordContract.normalizeRecordType(recordType)) {
        FitnessRecordContract.BODYWEIGHT_ADDED_WEIGHT_REPS -> if ((input.addedWeightKg ?: 0.0) > 0) LoadState.ADDED_WEIGHT else LoadState.BODYWEIGHT
        FitnessRecordContract.WEIGHT_REPS -> LoadState.EXTERNAL_LOAD
        else -> null
    }

    private fun identityForRow(exerciseId: String, name: String?, familyId: String?, presetId: String?, canonical: String?, visual: String?): ExerciseFamilyIdentity? {
        val resolved = familyCatalog.identityForStorageExerciseId(exerciseId)
            ?: if (!familyId.isNullOrBlank()) familyCatalog.identityForStorageExerciseId(presetId.orEmpty()) else null
        val resolvedIdentity = resolved ?: return null
        if (familyId.isNullOrBlank() && canonical.isNullOrBlank()) return resolvedIdentity
        return resolvedIdentity.takeIf {
            it.familyId == familyId &&
                (canonical.isNullOrBlank() || it.canonicalVariantKey == canonical)
        }
    }

    private fun legacyExerciseIds(exercise: ExerciseRow): List<String> =
        familyCatalog.legacyIdsForVariant(exercise.familyIdentity)

    private fun sameExerciseIdentity(left: ExerciseRow, right: ExerciseRow): Boolean {
        val rightIdentity = right.familyIdentity
        val leftIdentity = left.familyIdentity
        if (rightIdentity?.hasVariantIdentity() == true) {
            return leftIdentity?.familyId == rightIdentity.familyId &&
                leftIdentity?.canonicalVariantKey == rightIdentity.canonicalVariantKey &&
                FitnessRecordContract.normalizeRecordType(left.recordType) ==
                FitnessRecordContract.normalizeRecordType(right.recordType)
        }
        return left.exerciseId == right.exerciseId &&
            (left.exerciseId != "manual" || left.name == right.name) &&
            FitnessRecordContract.normalizeRecordType(left.recordType) ==
            FitnessRecordContract.normalizeRecordType(right.recordType)
    }

    private fun loadStateForRead(recordType: String?, identity: ExerciseFamilyIdentity?, raw: String?, addedWeight: Double): LoadState? =
        LoadState.fromId(raw) ?: identity?.defaultLoadStateValue() ?: when (FitnessRecordContract.normalizeRecordType(recordType)) {
            FitnessRecordContract.BODYWEIGHT_ADDED_WEIGHT_REPS -> if (addedWeight > 0) LoadState.ADDED_WEIGHT else LoadState.BODYWEIGHT
            FitnessRecordContract.WEIGHT_REPS -> LoadState.EXTERNAL_LOAD
            else -> null
        }

    private fun performanceLoad(set: SetRow): Double = when (set.loadState) {
        LoadState.ADDED_WEIGHT -> set.addedWeightKg
        LoadState.ASSISTED, LoadState.BAND_ASSISTED -> set.assistedWeightKg
        LoadState.EXTERNAL_LOAD, LoadState.BAND_RESISTED -> set.weightKg
        LoadState.BODYWEIGHT, null -> 0.0
    }

    private fun canonicalName(name: String?, identity: ExerciseFamilyIdentity?): String = identity?.displayName()?.takeIf { it.isNotBlank() } ?: name.orEmpty()

    private fun metadataValue(metadata: String?, key: String): String = try { JSONObject(metadata ?: "{}").optString(key, "") } catch (_: Exception) { "" }

    private fun resolvedDurationSeconds(date: String?, duration: Int?, metadata: String): Int {
        if (duration != null && duration > 0) return duration
        val fields = runCatching { JSONObject(metadata) }.getOrNull() ?: return 0
        val storedSeconds = fields.optLong("duration_seconds", 0L).takeIf { it > 0L }
            ?: fields.optLong("active_duration_seconds", 0L).takeIf { it > 0L }
        if (storedSeconds != null) return storedSeconds.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

        val startedAt = fields.optString("started_at", "").trim()
        val endedAt = fields.optString("ended_at", "").trim().takeUnless { it == "null" }.orEmpty()
        if (endedAt.isNotBlank()) return recordedIntervalSeconds(date, startedAt, endedAt)

        // A missing duration in a historical record must never turn into its age.
        // Only an explicitly active session can use the current clock.
        return if (fields.optString("status", "") == "in_progress") elapsedSeconds(startedAt) else 0
    }

    private fun recordedIntervalSeconds(date: String?, startedAt: String, endedAt: String): Int {
        val seconds = runCatching {
            Duration.between(OffsetDateTime.parse(startedAt), OffsetDateTime.parse(endedAt)).seconds
        }.getOrNull() ?: runCatching {
            Duration.between(LocalDateTime.parse(startedAt), LocalDateTime.parse(endedAt)).seconds
        }.getOrNull() ?: runCatching {
            // Older records can contain time-only values such as 9:30 or 09:30:00.
            val recordDate = LocalDate.parse(date.orEmpty())
            val clockFormat = DateTimeFormatter.ofPattern("H:mm[:ss]")
            Duration.between(
                recordDate.atTime(LocalTime.parse(startedAt, clockFormat)),
                recordDate.atTime(LocalTime.parse(endedAt, clockFormat))
            ).seconds
        }.getOrNull()
        return seconds?.takeIf { it >= 0L }?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt() ?: 0
    }

    private fun elapsedSeconds(startedAt: String): Int = try {
        val value = Duration.between(OffsetDateTime.parse(startedAt), OffsetDateTime.now()).seconds
        value.coerceAtLeast(0).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    } catch (_: Exception) { 0 }

    private fun cardioMetadata(
        status: String,
        activityId: String,
        endedAt: String,
        durationSeconds: Int,
        distanceMeters: Double?,
        averageHeartRateBpm: Int?,
        existing: String = "{}"
    ): String = try {
        JSONObject(existing.ifBlank { "{}" }).apply {
            put("status", status)
            put("activity_type", activityId)
            put("ended_at", endedAt)
            put("duration_seconds", durationSeconds)
            put("active_duration_seconds", durationSeconds)
            put("distance_meters", distanceMeters ?: JSONObject.NULL)
            put("average_heart_rate", averageHeartRateBpm ?: JSONObject.NULL)
            put(
                "average_pace_seconds_per_km",
                if (distanceMeters == null || distanceMeters <= 0) JSONObject.NULL
                else kotlin.math.round(durationSeconds / (distanceMeters / 1000.0)).toLong()
            )
            put("contract_version", FitnessRecordContract.VERSION)
        }.toString()
    } catch (_: Exception) { "{}" }

    private fun metadataWithAverageHeartRate(metadata: String?, averageHeartRateBpm: Int?): String = try {
        JSONObject(metadata ?: "{}").apply {
            put("average_heart_rate", averageHeartRateBpm ?: JSONObject.NULL)
        }.toString()
    } catch (_: Exception) { metadata ?: "{}" }

    private fun now(): String = OffsetDateTime.now().toString()
}

internal fun List<WorkoutRoomDao.SummarySetCount>.toFitnessSummaryProjectionMuscleLabels(): List<String> {
    val parts = asSequence()
        .filter { it.setCount > 0 }
        .mapNotNull { row ->
            val uiPart = summaryProjectionPartKey(row.uiPart) ?: return@mapNotNull null
            if (uiPart == "arms") summaryProjectionPartKey(row.primarySubPart) else uiPart
        }
        .toSet()
    return FITNESS_SUMMARY_PROJECTION_PART_LABELS
        .filter { (part, _) -> part in parts }
        .map { (_, label) -> label }
}

private fun summaryProjectionPartKey(value: String?): String? = when (value?.trim()?.lowercase()) {
    "가슴", "chest" -> "chest"
    "등", "back" -> "back"
    "하체", "legs" -> "legs"
    "어깨", "shoulders" -> "shoulders"
    "복부", "복근", "abs" -> "abs"
    "삼두", "triceps" -> "triceps"
    "이두", "biceps" -> "biceps"
    "팔", "arms" -> "arms"
    else -> null
}

private val FITNESS_SUMMARY_PROJECTION_PART_LABELS = listOf(
    "chest" to "가슴",
    "back" to "등",
    "legs" to "하체",
    "shoulders" to "어깨",
    "abs" to "복근",
    "triceps" to "삼두",
    "biceps" to "이두"
)
