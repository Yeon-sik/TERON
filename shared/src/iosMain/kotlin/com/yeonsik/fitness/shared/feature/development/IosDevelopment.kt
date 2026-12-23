package com.yeonsik.fitness.shared.feature.development

import com.yeonsik.fitness.shared.core.account.AccountScope
import com.yeonsik.fitness.shared.feature.body.data.IosBodyMetricsRepository
import com.yeonsik.fitness.shared.feature.body.model.BodyReadEntry
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitnessapp.feature.development.model.DevelopmentCheckInSummary
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import platform.Foundation.*

@Serializable
private data class DevelopmentLedger(
    val schemaVersion: Int,
    val targets: Map<String, TrainingTarget> = emptyMap(),
    val daily: Map<String, Map<String, TrainingCheckIn>> = emptyMap()
)

@Serializable
private data class DevelopmentBackup(val target: TrainingTarget?, val daily: Map<String, TrainingCheckIn>)

@OptIn(BetaInteropApi::class, ExperimentalForeignApi::class)
internal class IosDevelopmentRepository(private val file: NSURL) {
    constructor() : this(checkNotNull(
        (NSFileManager.defaultManager.URLsForDirectory(NSApplicationSupportDirectory, NSUserDomainMask)
            .firstOrNull() as? NSURL)?.URLByAppendingPathComponent("FitnessDevelopment", isDirectory = true)
            ?.URLByAppendingPathComponent("development.json")
    ))

    fun read(scope: AccountScope, day: String) = locked {
        val data = load()
        data.targets[scope.ownerId] to data.daily[scope.ownerId]?.get(day)
    }

    fun readWindow(scope: AccountScope, start: String, end: String) = locked {
        val data = load()
        data.targets[scope.ownerId] to data.daily[scope.ownerId].orEmpty().filterKeys { it in start..end }
    }

    fun saveTarget(scope: AccountScope, target: TrainingTarget) = locked {
        val data = load()
        write(data.copy(targets = data.targets + (scope.ownerId to target)))
    }

    fun saveCheckIn(scope: AccountScope, day: String, entry: TrainingCheckIn) = locked {
        LocalDate.parse(day)
        val data = load()
        val days = data.daily[scope.ownerId].orEmpty() + (day to entry)
        write(data.copy(daily = data.daily + (scope.ownerId to days)))
    }

    fun backupOwner(scope: AccountScope): String = locked {
        val data = load()
        val records = DevelopmentBackup(data.targets[scope.ownerId], data.daily[scope.ownerId].orEmpty())
        Json.encodeToString(DevelopmentBackup.serializer(), records)
    }

    fun restoreOwner(scope: AccountScope, payload: String, commit: Boolean): String = locked {
        val incoming = Json.decodeFromString(DevelopmentBackup.serializer(), payload)
        incoming.daily.keys.forEach { require(LocalDate.parse(it).toString() == it) }
        val data = load()
        val id = scope.ownerId
        val target = incoming.target.takeIf { id !in data.targets }
        val current = data.daily[id].orEmpty()
        val added = incoming.daily.filterKeys { it !in current }
        if (commit && (target != null || added.isNotEmpty())) {
            write(data.copy(
                targets = if (target != null) data.targets + (id to target) else data.targets,
                daily = data.daily + (id to current + added)
            ))
        }
        "목표 ${if (target != null) 1 else 0}건 · 수분·준비도 ${added.size}일"
    }

    private fun load(): DevelopmentLedger {
        if (!NSFileManager.defaultManager.fileExistsAtPath(checkNotNull(file.path))) return DevelopmentLedger(1)
        val raw = checkNotNull(NSString.create(contentsOfURL = file, encoding = NSUTF8StringEncoding, error = null))
        val data = Json.decodeFromString(DevelopmentLedger.serializer(), raw.toString())
        check(data.schemaVersion == 1) { "지원하지 않는 발전 기록 버전입니다." }
        return data
    }

    private fun write(data: DevelopmentLedger) {
        check(NSFileManager.defaultManager.createDirectoryAtURL(
            checkNotNull(file.URLByDeletingLastPathComponent), true, null, null
        )) { "발전 기록 폴더를 열지 못했습니다." }
        val text = NSString.create(string = Json.encodeToString(DevelopmentLedger.serializer(), data))
        check(text.writeToURL(file, atomically = true, encoding = NSUTF8StringEncoding, error = null)) {
            "발전 기록을 저장하지 못했습니다."
        }
    }

    private inline fun <T> locked(block: () -> T): T {
        lock.lock()
        return try { block() } finally { lock.unlock() }
    }

    private companion object { val lock = NSLock() }
}

private val local = AccountScope("ios-local")

class TrainingSettings internal constructor(
    val day: String, val unit: MassUnit, val target: TrainingTarget?, val checkIn: TrainingCheckIn?,
    val height: String, private val entry: BodyReadEntry?
) {
    val weight = DevelopmentEdits.inputWeight(entry?.weightKg, unit)
    val symbol = unit.symbol()

    @Throws(Exception::class)
    suspend fun saveProfile(height: String, weight: String) = withContext(Dispatchers.Default) {
        val change = DevelopmentEdits.profile(height, weight, unit, entry?.weightKg)
        IosBodyMetricsRepository().saveProfileAndWeight(local, day, entry, change.profile?.heightCm, change.weightKg)
    }

    @Throws(Exception::class)
    suspend fun saveTarget(objective: String, weekly: String, focus: String) = withContext(Dispatchers.Default) {
        IosDevelopmentRepository().saveTarget(local, DevelopmentEdits.target(target, day, objective, weekly, focus))
    }

    @Throws(Exception::class)
    suspend fun saveCheckIn(water: String, readiness: String) = withContext(Dispatchers.Default) {
        IosDevelopmentRepository().saveCheckIn(local, day, DevelopmentEdits.checkIn(water, readiness))
    }
}

@Throws(Exception::class)
suspend fun loadTrainingSettings(day: String, unit: MassUnit): TrainingSettings = withContext(Dispatchers.Default) {
    LocalDate.parse(day)
    val (target, checkIn) = IosDevelopmentRepository().read(local, day)
    val body = IosBodyMetricsRepository()
    TrainingSettings(day, unit, target, checkIn, body.bodyProfile(local).heightCm?.toString().orEmpty(),
        body.bodyMetricForDate(local, day))
}

@Throws(Exception::class)
suspend fun loadTrainingEvidence(day: String, workoutDates: List<String>, unit: MassUnit): TrainingEvidenceReport =
    withContext(Dispatchers.Default) {
        val first = TrainingEvidenceRules.recentStart(day)
        val (goal, checks) = IosDevelopmentRepository().readWindow(local, first, day)
        val body = IosBodyMetricsRepository()
        TrainingEvidenceRules.report(day, workoutDates, body.weightEntries(local, first, day),
            body.latestBodyMetricOnOrBefore(local, day), goal, checks, unit)
    }

@Throws(Exception::class)
suspend fun loadTrainingReadiness(day: String): DevelopmentCheckInSummary = withContext(Dispatchers.Default) {
    val (_, entries) = IosDevelopmentRepository().readWindow(local, TrainingSetAdvisor.recoveryStart(day), day)
    TrainingSetAdvisor.readiness(day, entries)
}
