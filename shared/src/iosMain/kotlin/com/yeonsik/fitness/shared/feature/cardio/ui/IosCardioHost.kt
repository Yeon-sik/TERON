package com.yeonsik.fitness.shared.feature.cardio.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitInteropProperties
import androidx.compose.ui.viewinterop.UIKitView
import androidx.compose.ui.window.ComposeUIViewController
import com.yeonsik.fitness.shared.feature.cardio.model.*
import com.yeonsik.fitness.shared.core.ui.toNativeColor
import com.yeonsik.fitness.shared.feature.dailyworkout.*
import com.yeonsik.fitness.shared.feature.settings.IosFitnessTheme
import com.yeonsik.fitnessapp.core.ui.*
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.delay
import kotlin.time.Clock
import platform.UIKit.UIView
import platform.UIKit.UIViewController

fun cardioActivity(id: String): CardioActivityType? = CardioActivityType.entries.find { id == it.id }
fun cardioEnvironment(id: String): CardioEnvironment? = CardioEnvironment.entries.find { id == it.id }

fun iosDailyCardio(id: String, title: String, typeId: String, startMillis: Long, endMillis: Long,
                   durationSeconds: Int, distance: Double, bpm: Double): DailyWorkoutSource = DailyWorkoutSource(
    WorkoutOrigin.FITNESS, WorkoutOrigin.FITNESS.label, id, title, when (typeId) {
        "running" -> DailyWorkoutKind.RUNNING
        "walking" -> DailyWorkoutKind.WALKING
        "cycling" -> DailyWorkoutKind.CYCLING
        else -> DailyWorkoutKind.CARDIO
    },
    startMillis.takeIf { it > 0 }, endMillis.takeIf { it > 0 }, durationSeconds.takeIf { it >= 0 },
    distance.takeIf { it.isFinite() && it >= 0 }, manualHeartRateBpm = bpm.takeIf { it.isFinite() && it > 0 },
    nativeSessionId = id
)

@OptIn(ExperimentalForeignApi::class)
fun makeCardioStartViewController(
    recent: List<String>,
    icon: (String) -> UIView,
    onStart: (CardioActivityType, CardioEnvironment) -> Unit
): UIViewController = ComposeUIViewController {
    IosFitnessTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            var draft by remember { mutableStateOf(CardioStartUiState(loading = false,
                lastStartedAt = recent.distinct().mapIndexed { i, id -> id to -i.toLong() }.toMap())) }
            CardioStartForm(
                draft, { draft = draft.copy(query = it) }, { draft = draft.select(it) },
                { draft = draft.copy(environment = it) }, onStart,
                Modifier.padding(horizontal = FitnessSpacing.page, vertical = FitnessSpacing.gap),
                activityIcon = { type ->
                    val colors = MaterialTheme.colorScheme
                    val background = if (type == draft.selectedActivity) colors.primaryContainer else colors.surface
                    UIKitView(
                        factory = { icon(type.id) },
                        update = { it.backgroundColor = background.toNativeColor() },
                        modifier = Modifier.size(24.dp),
                        properties = UIKitInteropProperties(interactionMode = null)
                    )
                }
            )
        }
    }
}

class IosCardioReply(private val done: (Boolean) -> Unit) { fun finish(success: Boolean) = done(success) }

interface IosCardioActions {
    fun change(action: String, bpm: Int, meters: Double, reply: IosCardioReply)
}

// Fit the full clock in the iOS system font. FitnessFactRow stacks at larger text sizes.
@Composable
internal fun IosCardioMetricsTheme(content: @Composable () -> Unit) {
    IosFitnessTheme {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val typography = MaterialTheme.typography
            val value = typography.headlineMedium
            val measurer = rememberTextMeasurer()
            val size = remember(maxWidth, density, value, measurer) {
                val row = maxWidth - FitnessSpacing.page * 2
                val card = if (density.fontScale >= 1.3f) row else (row - FitnessSpacing.gap) / 2
                val available = with(density) { (card - FitnessSpacing.card * 2).toPx() }
                val clock = measurer.measure("00:00:00", style = value.copy(fontFeatureSettings = "tnum"))
                value.fontSize * ((available - 2f) / clock.size.width).coerceIn(0.65f, 1f)
            }
            MaterialTheme(typography = typography.copy(headlineMedium = value.copy(fontSize = size)),
                content = content)
        }
    }
}

@OptIn(ExperimentalForeignApi::class)
class IosCardioSessionHost(initial: CardioSessionSnapshot) {
    private var session by mutableStateOf(initial)
    fun update(next: CardioSessionSnapshot) { session = next }

    fun controller(actions: IosCardioActions): UIViewController = ComposeUIViewController {
        IosCardioMetricsTheme {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                val current = session
                var now by remember { mutableLongStateOf(Clock.System.now().toEpochMilliseconds()) }
                LaunchedEffect(current.recordId, current.status) {
                    while (current.status == CardioSessionSnapshot.STATUS_TRACKING) {
                        now = Clock.System.now().toEpochMilliseconds()
                        delay(1000)
                    }
                }
                val elapsed = current.elapsedSeconds(now)
                var editor by rememberSaveable(current.recordId) { mutableStateOf<String?>(null) }
                var discard by rememberSaveable(current.recordId) { mutableStateOf(false) }
                var saving by remember(current.recordId) { mutableStateOf(false) }
                fun send(action: String, bpm: Int = -1, meters: Double = Double.NaN) {
                    if (saving) return
                    saving = true
                    actions.change(action, bpm, meters, IosCardioReply { success ->
                        saving = false
                        if (success) { editor = null; discard = false }
                    })
                }
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(FitnessSpacing.page),
                    verticalArrangement = Arrangement.spacedBy(FitnessSpacing.gap)) {
                    val permissionHint = if (current.gpsStatus == "permission_missing") {
                        "위치 권한 필요 · 설정에서 허용할 수 있습니다."
                    } else null
                    CardioLiveContent(current, elapsed, permissionHint)
                    CardioRecordingActions(current.status, { send("pause") }, { send("resume") },
                        { editor = "bpm" }, { editor = "finish" }, !saving)
                    TextButton(onClick = { discard = true }, enabled = !saving) { Text("기록 취소") }
                }
                editor?.let { mode ->
                    var distance by rememberSaveable(mode) {
                        mutableStateOf(current.manualDistanceMeters?.let(CardioDisplay::formatDistanceKilometers).orEmpty())
                    }
                    var bpm by rememberSaveable(mode) {
                        mutableStateOf(current.averageHeartRateBpm?.let(CardioDisplay::formatAverageHeartRate).orEmpty())
                    }
                    var dError by remember { mutableStateOf<String?>(null) }
                    var bError by remember { mutableStateOf<String?>(null) }
                    val finish = mode == "finish"
                    CardioMeasurementDialog(if (finish) current.activityLabel + " 완료" else "평균 심박수 수정",
                        CardioDisplay.formatElapsed(elapsed), finish, current.canInputManualDistance, distance, dError,
                        bpm, bError, { distance = it; dError = null }, { bpm = it; bError = null }, onSave = {
                            val rate = runCatching { CardioManualDistanceInput.parseHeartRate(bpm) }
                            val meters = runCatching { if (finish && current.canInputManualDistance)
                                CardioManualDistanceInput.parseKilometers(distance) else null }
                            bError = rate.exceptionOrNull()?.message
                            dError = meters.exceptionOrNull()?.message
                            if (rate.isSuccess && meters.isSuccess) send(mode, rate.getOrNull() ?: -1, meters.getOrNull() ?: Double.NaN)
                        }, onDismiss = { if (!saving) editor = null }, saving = saving)
                }
                if (discard) AlertDialog(onDismissRequest = { if (!saving) discard = false },
                    title = { Text("유산소 기록 취소") }, text = { Text("이 운동의 시간과 GPS 경로가 삭제됩니다.") },
                    confirmButton = { TextButton(onClick = { send("discard") }, enabled = !saving) { Text("기록 취소") } },
                    dismissButton = { TextButton(onClick = { discard = false }, enabled = !saving) { Text("돌아가기") } })
            }
        }
    }
}

@Throws(IllegalArgumentException::class)
fun validateCardioPast(durationMinutes: String, distanceKm: String, heartRate: String): CardioPastValues {
    val minutes = durationMinutes.trim().toIntOrNull()
    require(minutes != null && minutes in 1..1440) { "운동 시간은 1~1440분으로 입력하세요." }
    return CardioPastValues(minutes, CardioManualDistanceInput.parseKilometers(distanceKm),
        CardioManualDistanceInput.parseHeartRate(heartRate))
}

data class CardioPastValues(val minutes: Int, val meters: Double?, val bpm: Int?)
