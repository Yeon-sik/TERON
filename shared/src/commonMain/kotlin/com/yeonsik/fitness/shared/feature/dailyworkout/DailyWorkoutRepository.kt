package com.yeonsik.fitness.shared.feature.dailyworkout

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

interface DailyWorkoutStorage {
    fun read(name: String): String?
    fun write(name: String, text: String)
}

data class LocalDailyWorkouts(
    val workouts: List<DailyWorkoutSource>,
    val samplesByWorkout: Map<String, List<DailyHeartRateSample>> = emptyMap(),
    val linkedWorkoutKeys: Map<String, String> = emptyMap()
)

fun interface DailyWorkoutLocalReader {
    fun read(day: WorkoutDay): LocalDailyWorkouts
    fun findRecord(recordId: String): LocalWorkoutReference? = null
    fun completedStrength(day: WorkoutDay): List<DailyWorkoutSource> = read(day).workouts
    fun deletedCompletedWorkouts(ids: Set<String>): Set<String> = emptySet()
}

data class LocalWorkoutReference(val date: String, val origin: WorkoutOrigin, val id: String)

/** Immutable host snapshot. A record lookup must not guess between two dates or writers. */
internal class DailyWorkoutSnapshotReader(
    private val workoutsByDay: Map<String, List<DailyWorkoutSource>>
) : DailyWorkoutLocalReader {
    override fun read(day: WorkoutDay) = LocalDailyWorkouts(workoutsByDay[day.date.toString()].orEmpty())

    override fun findRecord(recordId: String): LocalWorkoutReference? =
        workoutsByDay.asSequence().flatMap { (date, entries) ->
            entries.asSequence().filter { it.origin == WorkoutOrigin.FITNESS && it.id == recordId }
                .map { LocalWorkoutReference(date, it.origin, it.id) }
        }.singleOrNull()
}

internal data class WearableRefresh(val report: DailyWorkoutReport, val message: String)

data class DailyWorkoutRecordReview(val sourceKey: String, val report: DailyWorkoutReport) {
    val entry: DailyWorkoutEntry? get() = report.entries.firstNotNullOfOrNull { it.forSource(sourceKey) }
    val decisions: List<DailyWorkoutDecision> get() = report.decisions.filter {
        (it.first == sourceKey && report.sources[it.second]?.origin?.isHealth == true) ||
            (it.second == sourceKey && report.sources[it.first]?.origin?.isHealth == true)
    }

    /** The record importer also allows an explicit same-day selection outside the suggested time interval. */
    internal fun otherWatches(): List<DailyWorkoutSource> {
        if (report.sources[sourceKey]?.origin != WorkoutOrigin.FITNESS) return emptyList()
        val excluded = entry?.sessions.orEmpty().flatMap { it.sources }.mapTo(mutableSetOf()) { it.key }
        decisions.forEach { excluded.add(it.first); excluded.add(it.second) }
        val day = report.day.start.toEpochMilliseconds() until report.day.end.toEpochMilliseconds()
        return report.entries.flatMap { it.sessions }.mapNotNull { it.sources.singleOrNull() }
            .filter { it.origin.isHealth && it.key !in excluded && it.startMillis?.let(day::contains) == true }
            .sortedByDescending { it.startMillis }
    }
}

class DailyWorkoutRepository(
    private val storage: DailyWorkoutStorage,
    private val localRecords: DailyWorkoutLocalReader
) {
    internal fun syncFor(access: WorkoutCloudAccess, account: WorkoutCloudAccount) =
        CompletedWorkoutSync(storage, localRecords, access, account)

    internal fun withSyncedWorkouts(sync: CompletedWorkoutSync) = DailyWorkoutRepository(storage,
        object : DailyWorkoutLocalReader by localRecords {
            override fun read(day: WorkoutDay): LocalDailyWorkouts {
                val local = localRecords.read(day)
                return local.copy(workouts = local.workouts + sync.supplement(day, local.workouts))
            }
        })
    constructor(storage: DailyWorkoutStorage, localWorkouts: (WorkoutDay) -> List<DailyWorkoutSource>) :
        this(storage, DailyWorkoutLocalReader { day -> LocalDailyWorkouts(localWorkouts(day)) })

    suspend fun load(day: WorkoutDay): DailyWorkoutReport = access { report(day, readDay(day)) }

    suspend fun loadForRecord(recordId: String, zone: TimeZone): DailyWorkoutRecordReview? = access {
        val ref = localRecords.findRecord(recordId) ?: return@access null
        val day = WorkoutDay(LocalDate.parse(ref.date), zone)
        DailyWorkoutRecordReview(ref.origin.sourceKey(ref.origin.label, ref.id), report(day, readDay(day)))
    }

    suspend fun importFleek(day: WorkoutDay, csv: String): DailyWorkoutReport = access {
        val incoming = parseFleekDailyWorkouts(csv)
        val old = readFleek()
        val next = (old + incoming).associateBy { it.workout.key }.values.toList()
        val result = report(day, readDay(day), next)
        storage.write(FLEEK_FILE, json.encodeToString(next))
        result
    }

    private fun DailyWearableRecords.forDay(day: WorkoutDay): DailyWearableRecords {
        val start = day.start.toEpochMilliseconds()
        val end = day.end.toEpochMilliseconds()
        val sessions = workouts.filter { it.origin.isHealth && it.startMillis?.let { time -> time in start until end } == true }
            .associateBy { it.key }.values.toList()
        val sampleEnd = maxOf(end, sessions.mapNotNull { it.endMillis }.maxOrNull() ?: end)
        return DailyWearableRecords(sessions, heartRateSamples.filter {
            it.timeMillis in start until sampleEnd && it.bpm.isFinite() && it.bpm > 0
        }.distinct())
    }

    suspend fun saveWearables(day: WorkoutDay, records: DailyWearableRecords): DailyWorkoutReport = access {
        saveDay(day, readDay(day).copy(wearables = records.forDay(day), zone = day.zone.id))
    }

    // A provider may hide a data type without disclosing whether authorization was denied.
    // An empty read is not a deletion instruction for previously imported measurements.
    internal suspend fun refreshWearables(day: WorkoutDay, records: DailyWearableRecords?): WearableRefresh = access {
        val current = readDay(day)
        val incoming = records?.forDay(day)
        if (incoming == null || incoming.workouts.isEmpty() && incoming.heartRateSamples.isEmpty()) {
            return@access WearableRefresh(report(day, current),
                "읽을 수 있는 워치 기록이 없습니다. 날짜와 건강 앱 권한을 확인해 주세요.")
        }
        val previous = current.wearables.takeIf { current.zone == day.zone.id } ?: DailyWearableRecords()
        val snapshot = DailyWearableRecords(
            workouts = incoming.workouts.ifEmpty { previous.workouts },
            heartRateSamples = incoming.heartRateSamples.ifEmpty { previous.heartRateSamples }
        ).forDay(day)
        val message = when {
            incoming.workouts.isEmpty() -> "심박만 불러왔습니다. 기존 운동 기록은 유지됩니다."
            incoming.heartRateSamples.isEmpty() -> "운동만 불러왔습니다. 기존 심박 기록은 유지됩니다."
            else -> "워치 기록을 불러왔습니다."
        }
        WearableRefresh(saveDay(day, current.copy(wearables = snapshot, zone = day.zone.id)), message)
    }

    suspend fun decide(day: WorkoutDay, candidate: DailyWorkoutCandidate, same: Boolean): DailyWorkoutReport = access {
        val current = readDay(day)
        val first = candidate.first.key
        val second = candidate.second.key
        val pending = report(day, current).candidates
        require(pending.any { it.first.key == first && it.second.key == second }) {
            "운동 기록이 변경되었습니다. 다시 불러온 뒤 확인해 주세요."
        }
        saveDay(day, current.copy(decisions = current.decisions + DailyWorkoutDecision(first, second, same)))
    }

    internal suspend fun linkSelectedWatch(day: WorkoutDay, sourceKey: String, watchKey: String): DailyWorkoutReport = access {
        val current = readDay(day)
        val review = DailyWorkoutRecordReview(sourceKey, report(day, current))
        require(review.otherWatches().any { it.key == watchKey }) {
            "다른 운동에 연결되었거나 변경된 워치 기록입니다. 다시 조회해 주세요."
        }
        val link = DailyWorkoutDecision(sourceKey, watchKey, true)
        saveDay(day, current.copy(decisions = current.decisions + link))
    }

    suspend fun undo(day: WorkoutDay, decision: DailyWorkoutDecision): DailyWorkoutReport = access {
        val current = readDay(day)
        saveDay(day, current.copy(decisions = current.decisions - decision))
    }

    private fun saveDay(day: WorkoutDay, saved: SavedDay): DailyWorkoutReport {
        val result = report(day, saved)
        storage.write(day.date.toString(), json.encodeToString(saved))
        return result
    }

    private fun report(day: WorkoutDay, saved: SavedDay, fleek: List<FleekDailyWorkout> = readFleek()): DailyWorkoutReport {
        val local = localRecords.read(day)
        val inputs = local.workouts.associateBy { it.key }.toMutableMap()
        for (fileWorkout in fleek.asSequence().filter { it.date == day.date.toString() }.map { it.workout }) {
            val storedWorkout = inputs[fileWorkout.key]
            inputs[fileWorkout.key] = storedWorkout?.copy(
                kind = fileWorkout.kind,
                startMillis = fileWorkout.startMillis ?: storedWorkout.startMillis,
                durationSeconds = storedWorkout.durationSeconds ?: fileWorkout.durationSeconds,
                distanceMeters = storedWorkout.distanceMeters ?: fileWorkout.distanceMeters
            ) ?: fileWorkout
        }
        val wearable = saved.wearables.takeIf { saved.zone == day.zone.id } ?: DailyWearableRecords()
        return projectDailyWorkouts(
            day, inputs.values + wearable.workouts, wearable.heartRateSamples, saved.decisions,
            local.linkedWorkoutKeys, local.samplesByWorkout
        )
    }

    private fun readDay(day: WorkoutDay): SavedDay = storage.read(day.date.toString())?.let {
        json.decodeFromString<SavedDay>(it).also { saved -> check(saved.version == 1) { "지원하지 않는 운동 기록 버전입니다." } }
    } ?: SavedDay()

    private fun readFleek(): List<FleekDailyWorkout> = storage.read(FLEEK_FILE)
        ?.let { json.decodeFromString<List<FleekDailyWorkout>>(it) }.orEmpty()

    private suspend fun <T> access(operation: () -> T): T = withContext(Dispatchers.Default) { lock.withLock { operation() } }

    private companion object {
        const val FLEEK_FILE = "fleek-v1"
        val json = Json { encodeDefaults = true }
        val lock = Mutex()
    }
}

@Serializable
private data class SavedDay(
    val version: Int = 1,
    val zone: String? = null,
    val wearables: DailyWearableRecords = DailyWearableRecords(),
    val decisions: List<DailyWorkoutDecision> = emptyList()
)
