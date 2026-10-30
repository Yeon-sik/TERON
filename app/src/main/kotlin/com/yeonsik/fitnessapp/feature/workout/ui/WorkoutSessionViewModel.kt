package com.yeonsik.fitnessapp.feature.workout.ui

import android.os.Handler
import android.os.Looper
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.yeonsik.fitness.shared.core.account.AccountScope
import com.yeonsik.fitness.shared.feature.workout.api.WorkoutCompletion
import com.yeonsik.fitness.shared.feature.workout.application.CompleteWorkout
import com.yeonsik.fitnessapp.feature.workout.api.RestTimerAlarmScheduler
import com.yeonsik.fitnessapp.feature.workout.application.WorkoutSessionApplicationService
import com.yeonsik.fitness.shared.feature.workout.api.WorkoutRepositoryApi
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutSessionSnapshot
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutStructureEdits
import com.yeonsik.fitness.shared.feature.workout.model.WorkoutSetCountProposal
import com.yeonsik.fitness.shared.feature.routine.model.RoutineExerciseInstance
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.function.Consumer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

sealed interface WorkoutSessionUiState {
    data object Idle : WorkoutSessionUiState
    data object Loading : WorkoutSessionUiState
    data class Ready(val ownerId: String, val session: WorkoutSessionSnapshot) : WorkoutSessionUiState
    data class Missing(val ownerId: String, val recordId: String) : WorkoutSessionUiState
    data class Completing(val ownerId: String, val recordId: String) : WorkoutSessionUiState
    data class Cancelling(val ownerId: String, val recordId: String) : WorkoutSessionUiState
    data class Completed(val ownerId: String, val recordId: String) : WorkoutSessionUiState
    data class Cancelled(val ownerId: String, val recordId: String) : WorkoutSessionUiState
    data class DiscardedEmptySession(val ownerId: String, val recordId: String) : WorkoutSessionUiState
    data class Error(val ownerId: String, val message: String) : WorkoutSessionUiState
}

sealed interface ManualPastWorkoutUiState {
    data object Idle : ManualPastWorkoutUiState
    data class Ready(val ownerId: String) : ManualPastWorkoutUiState
    data class Error(val ownerId: String, val message: String) : ManualPastWorkoutUiState
}

sealed interface WorkoutDeleteConfirmationUiState {
    data object Idle : WorkoutDeleteConfirmationUiState
    data class Ready(
        val ownerId: String,
        val recordId: String,
        val cancelWorkout: Boolean = false
    ) :
        WorkoutDeleteConfirmationUiState
}

sealed interface WorkoutRestTimerState {
    data object Inactive : WorkoutRestTimerState
    data class Active(
        val ownerId: String,
        val endsAtMillis: Long,
        val totalSeconds: Int
    ) : WorkoutRestTimerState
}

enum class WorkoutSessionAction {
    OPEN_RECORD,
    CONTINUE,
    START_EMPTY,
    START_ROUTINE,
    START_MANUAL_PAST,
    DELETE
}

enum class WorkoutSessionActionOutcome {
    OPEN_EXISTING,
    CREATED,
    DELETED,
    NONE,
    FAILURE
}

enum class WorkoutSessionTerminalOutcome {
    MISSING,
    COMPLETED,
    CANCELLED,
    DISCARDED_EMPTY,
    FAILURE
}

class WorkoutSessionTerminalEvent(
    val requestId: Long,
    val ownerId: String,
    val outcome: WorkoutSessionTerminalOutcome,
    val recordId: String?,
    val message: String?
) {
    private val consumed = AtomicBoolean(false)

    fun consume(): Boolean = consumed.compareAndSet(false, true)
}

/**
 * One-shot result for session actions initiated by the route or Activity chrome.
 * The owner and request id are retained so a late result cannot affect another account
 * or a newer action. Consumption is intentionally attached to the event instance because
 * LiveData replays its latest value after recreation.
 */
class WorkoutSessionActionEvent @JvmOverloads constructor(
    val requestId: Long,
    val ownerId: String,
    val action: WorkoutSessionAction,
    val outcome: WorkoutSessionActionOutcome,
    val recordId: String?,
    val cardioSession: Boolean,
    val message: String?,
    val createdSession: WorkoutSessionSnapshot? = null,
    val completedEvidence: WorkoutCompletedExerciseEvidence? = null
) {
    private val consumed = AtomicBoolean(false)

    fun consume(): Boolean = consumed.compareAndSet(false, true)
}

data class WorkoutCompletedExerciseEvidence(val session: WorkoutSessionSnapshot, val exerciseId: String)

/** Stores only the recoverable session id; completion state remains transient. */
class WorkoutSessionViewModel @JvmOverloads constructor(
    private val savedStateHandle: SavedStateHandle,
    private val repository: WorkoutRepositoryApi,
    private val completeWorkout: CompleteWorkout,
    private val sessionApplicationService: WorkoutSessionApplicationService? = null,
    private val executor: ExecutorService = Executors.newSingleThreadExecutor(),
    private val shutdownExecutorOnCleared: Boolean = true,
    private val restTimerAlarms: RestTimerAlarmScheduler = RestTimerAlarmScheduler.NONE
) : ViewModel() {
    private val mutableState = MutableLiveData<WorkoutSessionUiState>(WorkoutSessionUiState.Idle)
    val uiState: LiveData<WorkoutSessionUiState> = mutableState
    private val mutableActionState = MutableLiveData<WorkoutSessionActionEvent>()
    val actionState: LiveData<WorkoutSessionActionEvent> = mutableActionState
    private val routineStartInFlight = AtomicBoolean(false)
    private val mutableRoutineStarting = MutableLiveData(false)
    val routineStarting: LiveData<Boolean> = mutableRoutineStarting
    private val mutableTerminalEvents = MutableLiveData<WorkoutSessionTerminalEvent>()
    val terminalEvents: LiveData<WorkoutSessionTerminalEvent> = mutableTerminalEvents
    private val mutableManualPastState =
        MutableLiveData<ManualPastWorkoutUiState>(restoreManualPastState())
    val manualPastState: LiveData<ManualPastWorkoutUiState> = mutableManualPastState
    private val mutableDeleteConfirmationState = MutableLiveData<WorkoutDeleteConfirmationUiState>(
        restoreDeleteConfirmationState()
    )
    val deleteConfirmationState: LiveData<WorkoutDeleteConfirmationUiState> =
        mutableDeleteConfirmationState
    private val mutableRestTimerState = MutableLiveData<WorkoutRestTimerState>(restoreRestTimerState())
    val restTimerState: LiveData<WorkoutRestTimerState> = mutableRestTimerState
    private var requestVersion = 0L
    private var actionVersion = 0L
    @Volatile private var activeReadRequest: SessionReadRequest? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private data class SessionReadRequest(
        val token: Long,
        val ownerId: String,
        val recordId: String
    )

    fun enter(scope: AccountScope, recordId: String?) {
        savedStateHandle[KEY_RECORD_ID] = recordId
        val request = ++requestVersion
        activeReadRequest = null
        if (recordId == null) {
            mutableState.value = WorkoutSessionUiState.Idle
            return
        }
        activeReadRequest = SessionReadRequest(request, scope.ownerId, recordId)
        // Refresh the same session in place. A Loading detour disposes the real
        // content and composes a second preview tree during the back transition.
        val current = mutableState.value as? WorkoutSessionUiState.Ready
        if (current?.ownerId != scope.ownerId || current.session.recordId != recordId) {
            mutableState.value = WorkoutSessionUiState.Loading
        }
        executor.execute {
            try {
                val session = repository.loadSession(scope, recordId)
                if (session == null) {
                    publishIfCurrent(
                        request,
                        WorkoutSessionUiState.Missing(scope.ownerId, recordId)
                    )
                    publishTerminalIfCurrent(
                        request,
                        WorkoutSessionTerminalEvent(
                            request,
                            scope.ownerId,
                            WorkoutSessionTerminalOutcome.MISSING,
                            recordId,
                            "운동 기록을 찾지 못했습니다."
                        )
                    )
                } else {
                    publishIfCurrent(request, WorkoutSessionUiState.Ready(scope.ownerId, session))
                }
            } catch (error: Exception) {
                publishIfCurrent(
                    request,
                    WorkoutSessionUiState.Error(
                        scope.ownerId,
                        error.message ?: "운동 기록을 불러오지 못했습니다."
                    )
                )
                publishTerminalIfCurrent(
                    request,
                    WorkoutSessionTerminalEvent(
                        request,
                        scope.ownerId,
                        WorkoutSessionTerminalOutcome.FAILURE,
                        recordId,
                        error.message ?: "운동 기록을 불러오지 못했습니다."
                    )
                )
            }
        }
    }

    fun updateConditionNote(scope: AccountScope, recordId: String, note: String, callback: Consumer<Boolean>) {
        val request = activeReadRequest
        val ready = mutableState.value as? WorkoutSessionUiState.Ready
        if (request == null || request.ownerId != scope.ownerId || request.recordId != recordId ||
            ready == null || ready.ownerId != scope.ownerId || ready.session.status != "in_progress") {
            callback.accept(false)
            return
        }
        executor.execute {
            val session = runCatching {
                if (repository.updateConditionNote(scope, recordId, note)) repository.loadSession(scope, recordId) else null
            }.getOrNull()
            mainHandler.post {
                val stillReady = mutableState.value as? WorkoutSessionUiState.Ready
                val current = activeReadRequest == request && stillReady != null && stillReady.session.recordId == recordId &&
                    stillReady.ownerId == scope.ownerId
                if (session != null && current) mutableState.value = WorkoutSessionUiState.Ready(scope.ownerId, session)
                callback.accept(session != null && current)
            }
        }
    }

    fun finish(scope: AccountScope, recordId: String) {
        if (mutableState.value is WorkoutSessionUiState.Completing ||
            mutableState.value is WorkoutSessionUiState.Cancelling) return
        val request = ++requestVersion
        activeReadRequest = SessionReadRequest(request, scope.ownerId, recordId)
        mutableState.value = WorkoutSessionUiState.Completing(scope.ownerId, recordId)
        executor.execute {
            try {
                val result = completeWorkout.execute(scope, recordId)
                if (result == WorkoutCompletion.COMPLETED) {
                    publishIfCurrent(request, WorkoutSessionUiState.Completed(scope.ownerId, recordId))
                    publishTerminalIfCurrent(
                        request,
                        WorkoutSessionTerminalEvent(
                            request,
                            scope.ownerId,
                            WorkoutSessionTerminalOutcome.COMPLETED,
                            recordId,
                            null
                        )
                    )
                } else {
                    completeWorkout.discardEmptySession(scope, recordId)
                    publishIfCurrent(
                        request,
                        WorkoutSessionUiState.DiscardedEmptySession(scope.ownerId, recordId)
                    )
                    publishTerminalIfCurrent(
                        request,
                        WorkoutSessionTerminalEvent(
                            request,
                            scope.ownerId,
                            WorkoutSessionTerminalOutcome.DISCARDED_EMPTY,
                            recordId,
                            "수행한 세트가 없어 운동을 저장하지 않았습니다."
                        )
                    )
                }
            } catch (error: Exception) {
                publishIfCurrent(
                    request,
                    WorkoutSessionUiState.Error(
                        scope.ownerId,
                        error.message ?: "운동을 완료하지 못했습니다."
                    )
                )
                publishTerminalIfCurrent(
                    request,
                    WorkoutSessionTerminalEvent(
                        request,
                        scope.ownerId,
                        WorkoutSessionTerminalOutcome.FAILURE,
                        recordId,
                        error.message ?: "운동을 완료하지 못했습니다."
                    )
                )
            }
        }
    }

    /** Cancelling removes the draft and its sets without running workout completion. */
    fun cancel(scope: AccountScope, recordId: String) {
        if (mutableState.value is WorkoutSessionUiState.Completing ||
            mutableState.value is WorkoutSessionUiState.Cancelling) return
        val previous = (mutableState.value as? WorkoutSessionUiState.Ready)?.takeIf {
            it.ownerId == scope.ownerId && it.session.recordId == recordId
        }
        val request = ++requestVersion
        activeReadRequest = SessionReadRequest(request, scope.ownerId, recordId)
        mutableState.value = WorkoutSessionUiState.Cancelling(scope.ownerId, recordId)
        executor.execute {
            try {
                val session = repository.loadSession(scope, recordId)
                    ?: error("취소할 운동 기록을 찾지 못했습니다.")
                check(session.status == "in_progress") { "진행 중인 운동만 취소할 수 있습니다." }
                check(repository.deleteSession(scope, recordId)) { "운동을 취소하지 못했습니다." }
                publishIfCurrent(request, WorkoutSessionUiState.Cancelled(scope.ownerId, recordId))
                publishTerminalIfCurrent(
                    request,
                    WorkoutSessionTerminalEvent(
                        request, scope.ownerId, WorkoutSessionTerminalOutcome.CANCELLED,
                        recordId, "운동을 취소했습니다."
                    )
                )
            } catch (error: Exception) {
                val message = error.message ?: "운동을 취소하지 못했습니다."
                publishIfCurrent(request, previous ?: WorkoutSessionUiState.Error(scope.ownerId, message))
                publishTerminalIfCurrent(
                    request,
                    WorkoutSessionTerminalEvent(
                        request, scope.ownerId, WorkoutSessionTerminalOutcome.FAILURE,
                        recordId, message
                    )
                )
            }
        }
    }

    /** Keeps the record selected by a one-shot action available after recreation. */
    fun rememberActiveRecord(recordId: String) {
        savedStateHandle[KEY_RECORD_ID] = recordId
    }

    fun activeRecordId(): String? = savedStateHandle[KEY_RECORD_ID]

    fun clearActiveRecordIfMatches(recordId: String) {
        if (activeRecordId() == recordId) {
            savedStateHandle.remove<String>(KEY_RECORD_ID)
        }
    }

    fun openRecord(scope: AccountScope, recordId: String) {
        executeAction(scope, WorkoutSessionAction.OPEN_RECORD) {
            val cardio = requireSessionApplicationService().isCardioSession(scope, recordId)
            ActionResult(WorkoutSessionActionOutcome.OPEN_EXISTING, recordId, cardio, null)
        }
    }

    /** Loads completed evidence before navigation so a prior active session cannot enable editing. */
    fun openCompletedExercise(scope: AccountScope, recordId: String, exerciseId: String) {
        executeAction(scope, WorkoutSessionAction.OPEN_RECORD) {
            val session = repository.loadSession(scope, recordId)
                ?: error("운동 기록을 찾지 못했습니다.")
            check(session.status == "completed") { "완료된 운동 기록만 비교할 수 있습니다." }
            check(session.exercises.any { it.id == exerciseId }) { "비교할 운동 종목을 찾지 못했습니다." }
            ActionResult(WorkoutSessionActionOutcome.OPEN_EXISTING, recordId, false, null,
                completedEvidence = WorkoutCompletedExerciseEvidence(session, exerciseId))
        }
    }

    fun prepareCompletedEvidenceSession(scope: AccountScope, event: WorkoutSessionActionEvent) {
        val evidence = event.completedEvidence ?: return
        if (event.ownerId != scope.ownerId || event.requestId != actionVersion ||
            event.outcome != WorkoutSessionActionOutcome.OPEN_EXISTING ||
            evidence.session.status != "completed" || evidence.session.recordId != event.recordId) return
        savedStateHandle[KEY_RECORD_ID] = evidence.session.recordId
        activeReadRequest = SessionReadRequest(++requestVersion, scope.ownerId, evidence.session.recordId)
        mutableState.value = WorkoutSessionUiState.Ready(scope.ownerId, evidence.session)
    }

    fun continueIfAvailable(scope: AccountScope) {
        executeAction(scope, WorkoutSessionAction.CONTINUE) {
            val service = requireSessionApplicationService()
            val recordId = service.latestInProgress(scope)
            if (recordId == null) {
                return@executeAction ActionResult(
                    WorkoutSessionActionOutcome.NONE,
                    null,
                    false,
                    "진행 중인 운동이 없습니다."
                )
            }
            val cardio = service.isCardioSession(scope, recordId)
            ActionResult(WorkoutSessionActionOutcome.OPEN_EXISTING, recordId, cardio, null)
        }
    }

    /** Reads only the matching active session; it does not emit a navigation action. */
    suspend fun readInProgressIsCardio(scope: AccountScope, recordId: String): Boolean? =
        suspendCancellableCoroutine { continuation ->
            executor.execute {
                if (!continuation.isActive) return@execute
                val result = runCatching {
                    val service = requireSessionApplicationService()
                    if (service.latestInProgress(scope) == recordId) {
                        service.isCardioSession(scope, recordId)
                    } else null
                }.getOrNull()
                continuation.resume(result)
            }
        }

    fun startEmpty(scope: AccountScope, date: String) {
        executeAction(scope, WorkoutSessionAction.START_EMPTY) {
            val service = requireSessionApplicationService()
            val activeRecordId = service.latestInProgress(scope)
            if (activeRecordId != null) {
                val cardio = service.isCardioSession(scope, activeRecordId)
                return@executeAction ActionResult(
                    WorkoutSessionActionOutcome.OPEN_EXISTING,
                    activeRecordId,
                    cardio,
                    "진행 중인 운동을 먼저 이어갑니다."
                )
            }
            val recordId = service.createEmptySession(scope, date)
            ActionResult(WorkoutSessionActionOutcome.CREATED, recordId, false, null)
        }
    }

    fun startRoutine(
        scope: AccountScope,
        date: String,
        title: String,
        routineId: String?,
        exercises: List<RoutineExerciseInstance>
    ) = startRoutineInternal(scope, date, title, routineId, exercises, null)

    fun startRoutineWithSetProposal(
        scope: AccountScope,
        date: String,
        title: String,
        routineId: String,
        exercises: List<RoutineExerciseInstance>,
        proposal: WorkoutSetCountProposal
    ) = startRoutineInternal(scope, date, title, routineId, exercises, proposal)

    private fun startRoutineInternal(
        scope: AccountScope,
        date: String,
        title: String,
        routineId: String?,
        exercises: List<RoutineExerciseInstance>,
        proposal: WorkoutSetCountProposal?
    ) {
        if (!routineStartInFlight.compareAndSet(false, true)) return
        mutableRoutineStarting.value = true
        executeAction(scope, WorkoutSessionAction.START_ROUTINE) {
            val service = requireSessionApplicationService()
            val activeRecordId = service.latestInProgress(scope)
            if (activeRecordId != null) {
                val cardio = service.isCardioSession(scope, activeRecordId)
                return@executeAction ActionResult(
                    WorkoutSessionActionOutcome.OPEN_EXISTING,
                    activeRecordId,
                    cardio,
                    if (proposal == null) "진행 중인 운동을 먼저 이어갑니다."
                    else "진행 중인 운동을 먼저 이어갑니다. 세트 제안은 새 운동을 시작할 때 반영할 수 있어요."
                )
            }
            val recordId = if (proposal == null) service.createSessionFromRoutine(
                scope, date, title, routineId, exercises
            ) else repository.createSessionWithSetCountProposal(
                scope, date, title, requireNotNull(routineId), exercises, proposal)
            // This read follows the committed local create. A read failure must not
            // make the UI report that creation failed and invite another creation.
            val session = runCatching { repository.loadSession(scope, recordId) }.getOrNull()
            ActionResult(WorkoutSessionActionOutcome.CREATED, recordId, false, null, session)
        }
    }

    /** Called by navigation only after it has accepted the result for the current account. */
    fun prepareCreatedRoutineSession(scope: AccountScope, event: WorkoutSessionActionEvent) {
        if (event.ownerId != scope.ownerId || event.requestId != actionVersion ||
            event.action != WorkoutSessionAction.START_ROUTINE || event.outcome != WorkoutSessionActionOutcome.CREATED) return
        val recordId = event.recordId ?: return
        val session = event.createdSession?.takeIf { it.recordId == recordId }
        savedStateHandle[KEY_RECORD_ID] = recordId
        activeReadRequest = SessionReadRequest(++requestVersion, scope.ownerId, recordId)
        mutableState.value = if (session == null) WorkoutSessionUiState.Loading
            else WorkoutSessionUiState.Ready(scope.ownerId, session)
    }

    fun startManualPast(
        scope: AccountScope,
        date: String,
        title: String,
        routineId: String?,
        exercises: List<RoutineExerciseInstance>,
        startedAt: String,
        endedAt: String
    ) {
        executeAction(scope, WorkoutSessionAction.START_MANUAL_PAST) {
            val recordId = requireSessionApplicationService().createManualPastSessionFromRoutine(
                scope, date, title, routineId, exercises, startedAt, endedAt
            )
            ActionResult(WorkoutSessionActionOutcome.CREATED, recordId, false, null)
        }
    }

    fun openManualPastEditor(scope: AccountScope) {
        val request = ++actionVersion
        executor.execute {
            try {
                val service = requireSessionApplicationService()
                val activeRecordId = service.latestInProgress(scope)
                if (activeRecordId != null) {
                    val cardio = service.isCardioSession(scope, activeRecordId)
                    if (request == actionVersion) {
                        mutableActionState.postValue(
                            WorkoutSessionActionEvent(
                                request,
                                scope.ownerId,
                                WorkoutSessionAction.CONTINUE,
                                WorkoutSessionActionOutcome.OPEN_EXISTING,
                                activeRecordId,
                                cardio,
                                "진행 중인 운동을 먼저 이어갑니다."
                            )
                        )
                    }
                } else if (request == actionVersion) {
                    savedStateHandle[KEY_MANUAL_PAST_OWNER_ID] = scope.ownerId
                    mutableManualPastState.postValue(ManualPastWorkoutUiState.Ready(scope.ownerId))
                }
            } catch (error: Exception) {
                if (request == actionVersion) {
                    mutableManualPastState.postValue(
                        ManualPastWorkoutUiState.Error(
                            scope.ownerId,
                            error.message ?: "진행 중인 운동을 확인하지 못했습니다."
                        )
                    )
                }
            }
        }
    }

    fun dismissManualPastEditor() {
        savedStateHandle.remove<String>(KEY_MANUAL_PAST_OWNER_ID)
        mutableManualPastState.value = ManualPastWorkoutUiState.Idle
    }

    fun openDeleteConfirmation(scope: AccountScope, recordId: String) {
        openRemovalConfirmation(scope, recordId, cancelWorkout = false)
    }

    fun openCancelConfirmation(scope: AccountScope, recordId: String) {
        openRemovalConfirmation(scope, recordId, cancelWorkout = true)
    }

    private fun openRemovalConfirmation(
        scope: AccountScope,
        recordId: String,
        cancelWorkout: Boolean
    ) {
        if (recordId.isBlank()) return
        savedStateHandle[KEY_DELETE_OWNER_ID] = scope.ownerId
        savedStateHandle[KEY_DELETE_RECORD_ID] = recordId
        savedStateHandle[KEY_DELETE_CANCEL_WORKOUT] = cancelWorkout
        mutableDeleteConfirmationState.value = WorkoutDeleteConfirmationUiState.Ready(
            scope.ownerId,
            recordId,
            cancelWorkout
        )
    }

    fun confirmDelete(scope: AccountScope) {
        val current = mutableDeleteConfirmationState.value
            as? WorkoutDeleteConfirmationUiState.Ready ?: return
        if (current.ownerId != scope.ownerId) return
        dismissDeleteConfirmation()
        if (current.cancelWorkout) cancel(scope, current.recordId)
        else delete(scope, current.recordId)
    }

    fun dismissDeleteConfirmation() {
        savedStateHandle.remove<String>(KEY_DELETE_OWNER_ID)
        savedStateHandle.remove<String>(KEY_DELETE_RECORD_ID)
        savedStateHandle.remove<Boolean>(KEY_DELETE_CANCEL_WORKOUT)
        mutableDeleteConfirmationState.value = WorkoutDeleteConfirmationUiState.Idle
    }

    fun delete(scope: AccountScope, recordId: String) {
        executeAction(scope, WorkoutSessionAction.DELETE) {
            val result = requireSessionApplicationService().delete(scope, recordId)
            ActionResult(
                WorkoutSessionActionOutcome.DELETED,
                recordId,
                result.cardioSession,
                null
            )
        }
    }

    fun startRestTimer(ownerId: String, restSeconds: Int?) {
        if (restSeconds == 0) { stopRestTimer(); return }
        val seconds = WorkoutStructureEdits.restDuration(restSeconds)
        val endsAtMillis = System.currentTimeMillis() + seconds * 1000L
        savedStateHandle[KEY_REST_OWNER_ID] = ownerId
        savedStateHandle[KEY_REST_ENDS_AT] = endsAtMillis
        savedStateHandle[KEY_REST_TOTAL_SECONDS] = seconds
        mutableRestTimerState.value = WorkoutRestTimerState.Active(
            ownerId,
            endsAtMillis,
            seconds
        )
        restTimerAlarms.schedule(endsAtMillis)
    }

    /** Skipping, a 0s rest and the end of the session all stop the timer and its alarm. */
    fun stopRestTimer() {
        savedStateHandle.remove<String>(KEY_REST_OWNER_ID)
        savedStateHandle.remove<Long>(KEY_REST_ENDS_AT)
        savedStateHandle.remove<Int>(KEY_REST_TOTAL_SECONDS)
        mutableRestTimerState.value = WorkoutRestTimerState.Inactive
        restTimerAlarms.cancel()
    }

    private fun restoreRestTimerState(): WorkoutRestTimerState {
        val ownerId: String? = savedStateHandle[KEY_REST_OWNER_ID]
        val endsAtMillis: Long? = savedStateHandle[KEY_REST_ENDS_AT]
        val totalSeconds: Int? = savedStateHandle[KEY_REST_TOTAL_SECONDS]
        return if (!ownerId.isNullOrBlank()
            && endsAtMillis != null
            && totalSeconds != null
            && endsAtMillis > System.currentTimeMillis()
            && totalSeconds > 0
        ) {
            WorkoutRestTimerState.Active(ownerId, endsAtMillis, totalSeconds)
        } else {
            WorkoutRestTimerState.Inactive
        }
    }

    private fun restoreDeleteConfirmationState(): WorkoutDeleteConfirmationUiState {
        val ownerId: String? = savedStateHandle[KEY_DELETE_OWNER_ID]
        val recordId: String? = savedStateHandle[KEY_DELETE_RECORD_ID]
        return if (!ownerId.isNullOrBlank() && !recordId.isNullOrBlank()) {
            WorkoutDeleteConfirmationUiState.Ready(
                ownerId, recordId, savedStateHandle[KEY_DELETE_CANCEL_WORKOUT] ?: false
            )
        } else {
            WorkoutDeleteConfirmationUiState.Idle
        }
    }

    private fun executeAction(
        scope: AccountScope,
        action: WorkoutSessionAction,
        operation: () -> ActionResult
    ) {
        val request = ++actionVersion
        executor.execute {
            val result = try {
                operation()
            } catch (error: Exception) {
                ActionResult(WorkoutSessionActionOutcome.FAILURE, null, false,
                    error.message ?: "운동 작업을 완료하지 못했습니다.")
            }
            mainHandler.post {
                if (action == WorkoutSessionAction.START_ROUTINE) {
                    routineStartInFlight.set(false)
                    mutableRoutineStarting.value = false
                }
                // Deleting the open session ends it, even when a newer action superseded this one.
                if (result.outcome == WorkoutSessionActionOutcome.DELETED &&
                    result.recordId != null && result.recordId == activeRecordId()) {
                    stopRestTimer()
                }
                if (request != actionVersion) return@post
                mutableActionState.value =
                    WorkoutSessionActionEvent(
                        request,
                        scope.ownerId,
                        action,
                        result.outcome,
                        result.recordId,
                        result.cardioSession,
                        result.message,
                        result.session,
                        result.completedEvidence
                    )
            }
        }
    }

    private fun requireSessionApplicationService(): WorkoutSessionApplicationService =
        sessionApplicationService
            ?: error("운동 세션 작업 Service가 연결되지 않았습니다.")

    private data class ActionResult(
        val outcome: WorkoutSessionActionOutcome,
        val recordId: String?,
        val cardioSession: Boolean,
        val message: String?,
        val session: WorkoutSessionSnapshot? = null,
        val completedEvidence: WorkoutCompletedExerciseEvidence? = null
    )

    private fun publishIfCurrent(request: Long, state: WorkoutSessionUiState) {
        if (!isCurrent(request, state)) return
        mainHandler.post {
            if (isCurrent(request, state)) mutableState.value = state
        }
    }

    private fun publishTerminalIfCurrent(request: Long, event: WorkoutSessionTerminalEvent) {
        if (!isCurrent(request, event)) return
        mainHandler.post {
            if (!isCurrent(request, event)) return@post
            if (event.outcome in SESSION_ENDING_OUTCOMES) stopRestTimer()
            mutableTerminalEvents.value = event
        }
    }

    private fun isCurrent(request: Long, state: WorkoutSessionUiState): Boolean {
        val active = activeReadRequest
        val identityMatches = when (state) {
            is WorkoutSessionUiState.Ready ->
                active?.ownerId == state.ownerId && active.recordId == state.session.recordId
            is WorkoutSessionUiState.Missing ->
                active?.ownerId == state.ownerId && active.recordId == state.recordId
            is WorkoutSessionUiState.Completing ->
                active?.ownerId == state.ownerId && active.recordId == state.recordId
            is WorkoutSessionUiState.Cancelling ->
                active?.ownerId == state.ownerId && active.recordId == state.recordId
            is WorkoutSessionUiState.Completed ->
                active?.ownerId == state.ownerId && active.recordId == state.recordId
            is WorkoutSessionUiState.Cancelled ->
                active?.ownerId == state.ownerId && active.recordId == state.recordId
            is WorkoutSessionUiState.DiscardedEmptySession ->
                active?.ownerId == state.ownerId && active.recordId == state.recordId
            is WorkoutSessionUiState.Error -> active?.ownerId == state.ownerId
            else -> false
        }
        return request == requestVersion && active?.token == request && identityMatches
    }

    private fun isCurrent(request: Long, event: WorkoutSessionTerminalEvent): Boolean {
        val active = activeReadRequest
        return request == requestVersion && active?.token == request &&
            active.ownerId == event.ownerId && active.recordId == event.recordId
    }

    private fun restoreManualPastState(): ManualPastWorkoutUiState {
        val ownerId: String? = savedStateHandle[KEY_MANUAL_PAST_OWNER_ID]
        return if (ownerId.isNullOrBlank()) {
            ManualPastWorkoutUiState.Idle
        } else {
            ManualPastWorkoutUiState.Ready(ownerId)
        }
    }

    override fun onCleared() {
        if (shutdownExecutorOnCleared) executor.shutdownNow()
    }

    private companion object {
        const val KEY_RECORD_ID = "workout_session.record_id"
        const val KEY_REST_OWNER_ID = "workout_rest.owner_id"
        const val KEY_REST_ENDS_AT = "workout_rest.ends_at"
        const val KEY_REST_TOTAL_SECONDS = "workout_rest.total_seconds"
        val SESSION_ENDING_OUTCOMES = setOf(
            WorkoutSessionTerminalOutcome.COMPLETED,
            WorkoutSessionTerminalOutcome.CANCELLED,
            WorkoutSessionTerminalOutcome.DISCARDED_EMPTY
        )
        const val KEY_DELETE_OWNER_ID = "workout_delete.owner_id"
        const val KEY_DELETE_RECORD_ID = "workout_delete.record_id"
        const val KEY_DELETE_CANCEL_WORKOUT = "workout_delete.cancel_workout"
        const val KEY_MANUAL_PAST_OWNER_ID = "workout_manual_past.owner_id"
        const val DEFAULT_REST_SECONDS = WorkoutStructureEdits.DEFAULT_REST_SECONDS
    }
}
