package com.yeonsik.fitness.shared.feature.body.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeUIViewController
import com.yeonsik.fitness.shared.core.account.AccountScope
import com.yeonsik.fitness.shared.feature.body.application.BodyMetricsApplicationService
import com.yeonsik.fitness.shared.feature.body.data.IosBodyMetricsRepository
import com.yeonsik.fitness.shared.feature.body.model.BodyReadEntry
import com.yeonsik.fitness.shared.feature.memo.MemoRecord
import com.yeonsik.fitness.shared.feature.settings.IosDisplaySettings
import com.yeonsik.fitness.shared.feature.settings.IosFitnessTheme
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import kotlin.time.Clock
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import platform.UIKit.UIViewController

private val localAccount = AccountScope("ios-local")

// Memo compares normalized IDs. Local edits must retain the storage ID, including its case.
class LocalWeightSnapshot internal constructor(private val entries: List<BodyReadEntry>) {
    val records = entries.map { MemoRecord(it.id.lowercase(), it.date, "weight", "체중", kg = it.weightKg) }

    fun rows(date: String, unit: MassUnit): List<BodyWeightRow> =
        entries.filter { it.date == date }.map { BodyWeightRow(it, unit) }
}

@Throws(Exception::class)
suspend fun localWeightSnapshot(): LocalWeightSnapshot = withContext(Dispatchers.Default) {
    LocalWeightSnapshot(IosBodyMetricsRepository().weightEntries(localAccount, "0001-01-01", "9999-12-31"))
}

@Throws(Exception::class)
suspend fun allRecordedWeights(): List<MemoRecord> = localWeightSnapshot().records

@Throws(Exception::class)
suspend fun loadWeightDays(startDate: String, endDate: String): List<String> =
    withContext(Dispatchers.Default) {
        IosBodyMetricsRepository().dates(localAccount, startDate, endDate)
    }

@OptIn(ExperimentalForeignApi::class)
fun makeBodyMetricsViewController(
    openToday: Boolean,
    initialDate: String?,
    recordID: String?,
    onWritingChanged: (Boolean) -> Unit,
    onClose: () -> Unit
): UIViewController = ComposeUIViewController {
    IosFitnessTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            BodyMetricsHistory(IosDisplaySettings.unit, openToday, initialDate, recordID, onWritingChanged, onClose)
        }
    }
}

@Composable
private fun BodyMetricsHistory(
    unit: MassUnit,
    openToday: Boolean,
    initialDate: String?,
    recordID: String?,
    onWritingChanged: (Boolean) -> Unit,
    onClose: () -> Unit
) {
    val account = localAccount
    val service = remember { BodyMetricsApplicationService(IosBodyMetricsRepository(), account.ownerId) }
    val scope = rememberCoroutineScope()
    val editor = remember { BodyMetricsEditorController(service, scope) }
    val editorState by editor.state.collectAsState()
    var notice by remember { mutableStateOf<String?>(null) }
    var records by remember { mutableStateOf<List<BodyReadEntry>?>(null) }
    var readError by remember { mutableStateOf<String?>(null) }
    var revision by remember { mutableStateOf(0) }

    fun openDateEditor() {
        val today = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
        notice = null
        editor.open(account, initialDate ?: today.toString(), recordID)
    }
    val directEntry = openToday || initialDate != null
    val writing = (editorState as? BodyMetricsEditorState.Ready)?.writing == true
    LaunchedEffect(writing) { onWritingChanged(writing) }
    LaunchedEffect(revision) {
        if (directEntry) {
            openDateEditor()
            return@LaunchedEffect
        }
        try {
            records = withContext(Dispatchers.Default) { service.recentEntries(account) }
            readError = null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            readError = error.message ?: "체중 기록을 불러오지 못했습니다."
        }
    }

    if (directEntry && editorState !is BodyMetricsEditorState.Ready) {
        Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(notice ?: "체중 기록 불러오는 중")
            if (notice != null) {
                OutlinedButton(onClick = ::openDateEditor) { Text("다시 불러오기") }
            }
            TextButton(onClick = onClose) { Text("취소") }
        }
    } else if (!directEntry && editorState !is BodyMetricsEditorState.Ready) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("체중 기록", Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge)
                    TextButton(onClick = onClose, modifier = Modifier.testTag("weight-close")) { Text("닫기") }
                }
            }
            notice?.let { message -> item { Text(message) } }
            item {
                OutlinedButton(
                    onClick = ::openDateEditor,
                    modifier = Modifier.fillMaxWidth().testTag("weight-add")
                ) { Text("체중 기록 추가") }
            }
            if (readError != null) {
                item {
                    Text(checkNotNull(readError))
                    OutlinedButton(onClick = { revision++ }) { Text("다시 불러오기") }
                }
            } else if (records.isNullOrEmpty()) {
                item { Text(if (records == null) "체중 기록 불러오는 중" else "체중 기록이 없습니다.") }
            }
            items(records.orEmpty(), key = { it.id }) { entry ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(entry.date, style = MaterialTheme.typography.labelLarge)
                    val row = BodyWeightRow(entry, unit)
                    BodyWeightRecordCard(
                        row = row,
                        onEdit = { editor.open(account, row.date, row.id) },
                        modifier = Modifier.fillMaxWidth().testTag("weight-record")
                    )
                }
            }
        }
    }

    BodyMetricsEditorDialog(
        controller = editor,
        account = account,
        unit = unit,
        onRecordsChanged = {
            if (directEntry) onClose() else revision++
        },
        notify = { message -> notice = message },
        onCancel = { if (directEntry) onClose() }
    )
}
