package com.yeonsik.fitness.shared.feature.dailyworkout

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone

@Composable
internal fun RecordWatchScreen(
    source: DailyWorkoutSource,
    date: String,
    repository: DailyWorkoutRepository,
    device: DailyWorkoutDeviceAccess,
    onClose: () -> Unit
) {
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp).testTag("record-watch-screen"),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("워치 기록", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                TextButton(onClose) { Text("닫기") }
            }
            Text("$date · ${source.title}", style = MaterialTheme.typography.titleMedium)
            Text("건강 앱에 동기화된 운동과 심박을 조회합니다. 연결해도 중량·횟수·세트는 유지됩니다.")
            RecordWatchPanel(repository, source.id) { day ->
                requireNotNull(day) { "이 운동을 찾지 못했습니다. 운동 기록을 다시 열어 주세요." }
                device.readWearables(day) ?: DailyWearableRecords()
            }
        }
    }
}

/** A native importer may persist its own selection and signal a refresh on resume instead of returning rows. */
@Composable
fun RecordWatchPanel(
    repository: DailyWorkoutRepository,
    recordId: String,
    refreshKey: Int = 0,
    importWatch: suspend (WorkoutDay?) -> DailyWearableRecords?
) {
    key(repository, recordId) {
        val scope = rememberCoroutineScope()
        var review by remember { mutableStateOf<DailyWorkoutRecordReview?>(null) }
        var busy by remember { mutableStateOf(true) }
        var message by remember { mutableStateOf<String?>(null) }
        var showOtherWatches by remember { mutableStateOf(false) }
        LaunchedEffect(refreshKey) {
            busy = true
            try {
                review = repository.loadForRecord(recordId, TimeZone.currentSystemDefault())
                message = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                review = null
                message = "이 운동의 워치 기록을 읽지 못했습니다."
            } finally {
                busy = false
            }
        }

        val current = review
        fun change(failure: String, operation: suspend () -> DailyWorkoutReport?) {
            if (busy) return
            busy = true
            message = null
            scope.launch {
                try {
                    operation()?.let { review = current?.copy(report = it) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: IllegalArgumentException) {
                    message = error.message ?: failure
                } catch (_: Exception) {
                    message = failure
                } finally {
                    busy = false
                }
            }
        }
        fun open() = change("워치 기록을 읽지 못했습니다. 건강 앱 권한과 기록을 확인해 주세요.") {
            val day = current?.report?.day
            val rows = importWatch(day) ?: return@change null
            val result = repository.refreshWearables(checkNotNull(day), rows)
            showOtherWatches = rows.workouts.isNotEmpty()
            message = result.message
            result.report
        }

        val entry = current?.entry
        val linked = entry?.sessions?.firstOrNull()?.hasLinkedWatch == true
        if (current != null) {
            val day = current.report.day
            fun undo(decision: DailyWorkoutDecision) = change("운동 연결 결정을 취소하지 못했습니다.") {
                repository.undo(day, decision)
            }
            if (entry != null) {
                DailyWorkoutRecordWatchCard(entry, day.zone, busy, { match, same ->
                    change("운동 연결 결정을 저장하지 못했습니다.") { repository.decide(day, match, same) }
                }, Modifier.fillMaxWidth()) {
                    var expanded by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { expanded = true }, enabled = !busy,
                            modifier = Modifier.semantics { contentDescription = "워치 기록 옵션" }) {
                            val tint = LocalContentColor.current
                            Canvas(Modifier.size(20.dp)) {
                                for (position in 1..3) drawCircle(tint, 1.6.dp.toPx(), Offset(center.x, size.height * position / 4))
                            }
                        }
                        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                            for (decision in current.decisions) {
                                DropdownMenuItem(text = { Text(current.undoLabel(decision)) }, onClick = {
                                    expanded = false
                                    undo(decision)
                                })
                            }
                            DropdownMenuItem(text = { Text("다른 워치 기록 가져오기") }, onClick = { expanded = false; open() })
                        }
                    }
                }
            }
            if (!linked) for (decision in current.decisions) {
                TextButton({ undo(decision) }, enabled = !busy) { Text(current.undoLabel(decision)) }
            }
            if (showOtherWatches) {
                val options = remember(current) { current.otherWatches() }
                if (options.isNotEmpty()) ChooseOtherWatch(options, day, busy) { selected ->
                    change("워치 기록을 연결하지 못했습니다.") {
                        val updated = repository.linkSelectedWatch(day, current.sourceKey, selected.key)
                        showOtherWatches = false
                        message = "선택한 워치 기록을 연결했습니다."
                        updated
                    }
                }
            }
        }
        if (busy) Text("처리 중…") else message?.let { Text(it) }
        if (entry == null) {
            OutlinedButton(::open, Modifier.fillMaxWidth(), enabled = !busy) {
                Text("이 운동의 밴드 기록 가져오기·확인")
            }
        } else if (!linked) {
            TextButton(::open, enabled = !busy) { Text("다른 워치 기록 가져오기") }
        }
    }
}

@Composable
private fun ChooseOtherWatch(
    options: List<DailyWorkoutSource>, day: WorkoutDay, busy: Boolean, onLink: (DailyWorkoutSource) -> Unit
) {
    var selected by remember(options) { mutableStateOf<DailyWorkoutSource?>(null) }
    Text("같은 날짜의 다른 워치 기록", style = MaterialTheme.typography.titleSmall)
    fun label(item: DailyWorkoutSource) = "${item.title} · ${item.writerLabel()} · ${item.timeLabel(day.zone)}"
    for (watch in options) {
        TextButton({ selected = watch }, enabled = !busy) { Text(label(watch)) }
    }
    selected?.let { watch ->
        AlertDialog(onDismissRequest = { selected = null },
            title = { Text("이 운동에 연결") },
            text = { Text("${label(watch)}\n운동 종류와 시간을 확인한 뒤 연결해 주세요.") },
            confirmButton = { TextButton({ selected = null; onLink(watch) }, enabled = !busy) { Text("연결") } },
            dismissButton = { TextButton({ selected = null }) { Text("취소") } })
    }
}

private fun DailyWorkoutRecordReview.undoLabel(decision: DailyWorkoutDecision): String {
    val otherKey = if (decision.first == sourceKey) decision.second else decision.first
    val action = if (decision.sameWorkout) "연결 취소" else "별개 운동 결정 취소"
    return "$action · ${report.sources.getValue(otherKey).title}"
}
