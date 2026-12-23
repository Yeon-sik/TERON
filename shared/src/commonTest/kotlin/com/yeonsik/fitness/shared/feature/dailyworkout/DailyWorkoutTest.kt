package com.yeonsik.fitness.shared.feature.dailyworkout

import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class DailyWorkoutTest {
    private val day = WorkoutDay(LocalDate.parse("2026-11-11"), TimeZone.of("Asia/Seoul"))
    private val appleWatch = "com.apple.workout"
    private val samsung = "com.sec.android.app.shealth"
    private val fleekCsv = "date,exercise,reps,weight(kg)\n2026-11-11,벤치프레스,8,60\n"

    @Test
    fun appleHealthAndHealthConnectUseTheSameRecordDecisionAndPartialRefreshRules() = runTest {
        val target = source(WorkoutOrigin.FITNESS, "Fitness App", "record", DailyWorkoutKind.STRENGTH, 10, 1800)
        for ((origin, writer) in listOf(WorkoutOrigin.HEALTH_KIT to appleWatch, WorkoutOrigin.HEALTH_CONNECT to samsung)) {
            val reader = DailyWorkoutSnapshotReader(mapOf(day.date.toString() to listOf(target)))
            val storage = MemoryStorage()
            val repo = DailyWorkoutRepository(storage, reader)
            val watch = source(origin, writer, "watch", DailyWorkoutKind.STRENGTH, 10, 1700)
            val sample = DailyHeartRateSample(writer, watch.startMillis!! + 1000, 128.0)
            val records = DailyWearableRecords(listOf(watch, watch), listOf(sample, sample))
            repo.refreshWearables(day, records)
            val pending = assertNotNull(repo.loadForRecord(target.id, day.zone))
            assertTrue(pending.otherWatches().isEmpty())
            val candidate = assertNotNull(pending.entry).candidates.single()
            val linked = repo.decide(day, candidate, true)
            assertEquals(1, linked.sessions.single().heartRate?.sampleCount)
            val raw = storage.read(day.date.toString())
            for (empty in listOf(null, DailyWearableRecords(), DailyWearableRecords(listOf(
                watch.copy(startMillis = day.end.toEpochMilliseconds())
            )))) {
                val refresh = repo.refreshWearables(day, empty)
                assertTrue(refresh.message.contains("읽을 수 있는 워치 기록이 없습니다"))
                assertEquals(linked, refresh.report)
                assertEquals(raw, storage.read(day.date.toString()))
            }
            val adjusted = watch.copy(durationSeconds = 1600)
            val exercisesOnly = repo.refreshWearables(day, DailyWearableRecords(listOf(adjusted)))
            assertTrue(exercisesOnly.message.contains("운동만"))
            assertEquals(128.0, exercisesOnly.report.sessions.single().heartRate?.averageBpm)
            val heartOnly = repo.refreshWearables(day, DailyWearableRecords(heartRateSamples = listOf(sample.copy(bpm = 140.0))))
            assertTrue(heartOnly.message.contains("심박만"))
            assertEquals(adjusted, heartOnly.report.sources[watch.key])
            val reopened = DailyWorkoutRepository(storage, reader)
            val review = assertNotNull(reopened.loadForRecord(target.id, day.zone))
            assertEquals(140.0, review.entry?.sessions?.single()?.heartRate?.averageBpm)
            val undone = reopened.undo(day, review.decisions.single())
            val separate = reopened.decide(day, undone.candidates.single(), false)
            assertEquals(2, separate.sessions.size)
            assertTrue(assertNotNull(reopened.loadForRecord(target.id, day.zone)).otherWatches().isEmpty())
        }
    }

    @Test
    fun explicitSameDayWatchSelectionRechecksAvailabilityAndDoesNotReassignAnotherWorkout() = runTest {
        val first = source(WorkoutOrigin.FITNESS, "Fitness App", "first", DailyWorkoutKind.STRENGTH, 9, 900)
        val second = first.copy(id = "second")
        val watch = source(WorkoutOrigin.HEALTH_KIT, appleWatch, "watch", DailyWorkoutKind.STRENGTH, 11, 900)
        val date = day.date.toString()
        val reader = DailyWorkoutSnapshotReader(mapOf(date to listOf(first, second)))
        val storage = MemoryStorage()
        val repo = DailyWorkoutRepository(storage, reader)
        assertNull(reader.findRecord("missing"))
        assertNull(DailyWorkoutSnapshotReader(mapOf(date to listOf(first, first))).findRecord(first.id))
        repo.refreshWearables(day, DailyWearableRecords(listOf(watch)))
        assertEquals(listOf(watch), assertNotNull(repo.loadForRecord(second.id, day.zone)).otherWatches())
        val linked = repo.linkSelectedWatch(day, first.key, watch.key)
        assertFailsWith<IllegalArgumentException> { repo.linkSelectedWatch(day, second.key, watch.key) }
        assertFailsWith<IllegalArgumentException> { repo.linkSelectedWatch(day, "missing", watch.key) }
        val reopened = DailyWorkoutRepository(storage, reader)
        assertEquals(linked, reopened.load(day))
        assertTrue(assertNotNull(reopened.loadForRecord(first.id, day.zone)).entry!!.sessions.single().hasLinkedWatch)
        assertTrue(assertNotNull(reopened.loadForRecord(second.id, day.zone)).otherWatches().isEmpty())
        reopened.undo(day, linked.decisions.single())
        assertEquals(listOf(watch), assertNotNull(reopened.loadForRecord(second.id, day.zone)).otherWatches())
    }

    @Test
    fun fleekAndTwoAppleHealthCopiesBecomeOneSessionInEitherImportOrder() = runTest {
        val minutes = 35 * 60
        val wearable = source(WorkoutOrigin.HEALTH_KIT, appleWatch, "watch", DailyWorkoutKind.STRENGTH, 10, minutes)
        val mirror = source(WorkoutOrigin.HEALTH_KIT, "com.primero.fleek", "mirror", DailyWorkoutKind.STRENGTH, 10, minutes)
        val sample = DailyHeartRateSample(appleWatch, wearable.startMillis!! + 60_000, 148.0)
        val input = DailyWearableRecords(listOf(wearable, mirror, wearable), listOf(sample, sample))
        val results = listOf(true, false).map { watchFirst ->
            val storage = MemoryStorage()
            val repo = DailyWorkoutRepository(storage) { emptyList() }
            var report = if (watchFirst) {
                repo.saveWearables(day, input)
                repo.importFleek(day, fleekCsv)
            } else {
                repo.importFleek(day, fleekCsv)
                repo.saveWearables(day, input)
            }
            assertEquals(1, report.sessions.size)
            assertEquals(2, report.pendingCount)
            assertNull(report.sessions.single().timing.startMillis)
            repeat(2) {
                report = repo.decide(day, report.candidates.first(), true)
            }
            assertEquals(3, report.sessions.single().sources.size)
            assertEquals(60.0, report.sessions.single().details!!.exercises.single().sets.single().weightKg)
            assertEquals(1, report.sessions.single().heartRate?.sampleCount)
            val fresh = DailyWorkoutRepository(storage) { emptyList() }
            fresh.importFleek(day, fleekCsv)
            val again = fresh.saveWearables(day, input)
            assertEquals(report.toJson(), again.toJson())
            Json.parseToJsonElement(again.toJson()).jsonObject.also { json ->
                assertEquals(1, json.getValue("session_count").jsonPrimitive.int)
                assertEquals(0, json.getValue("pending_review_count").jsonPrimitive.int)
                assertEquals(minutes, json.getValue("sessions").jsonArray.single().jsonObject.getValue("duration_seconds").jsonPrimitive.int)
                assertFalse(again.toJson().contains("\"watch\""))
            }
            again.toJson()
        }
        assertEquals(results.first(), results.last())
    }

    @Test
    fun watchOnlyRunPersistsAndOnlyTheSameLaterFitnessRunCollapses() = runTest {
        var local = emptyList<DailyWorkoutSource>()
        val storage = MemoryStorage()
        val repo = DailyWorkoutRepository(storage) { local }
        val first = source(WorkoutOrigin.HEALTH_CONNECT, samsung, "run-1", DailyWorkoutKind.RUNNING, 8, 1800)
        val later = source(WorkoutOrigin.HEALTH_CONNECT, samsung, "run-2", DailyWorkoutKind.RUNNING, 19, 2000)
        val records = DailyWearableRecords(listOf(later, first, later))
        assertEquals(2, repo.saveWearables(day, records).sessions.size)
        local = listOf(source(WorkoutOrigin.FITNESS, "Fitness App", "same-run", DailyWorkoutKind.RUNNING, 19, 2005))
        val before = repo.load(day)
        assertEquals(2, before.sessions.size)
        assertEquals(1, before.pendingCount)
        val merged = repo.decide(day, before.candidates.single(), true)
        assertEquals(listOf(1, 2), merged.sessions.map { it.sources.size })
        assertEquals(0, merged.pendingCount)
        assertEquals(2, DailyWorkoutRepository(storage) { local }.load(day).sessions.size)
        val unlinked = repo.undo(day, merged.decisions.single())
        val separate = repo.decide(day, unlinked.candidates.single(), false)
        assertEquals(3, separate.sessions.size)
        assertTrue(repo.saveWearables(day, records).candidates.isEmpty())
    }

    @Test
    fun locallyStoredWatchAndConfirmedLinkSurviveRefreshAndReopen() = runTest {
        val native = source(WorkoutOrigin.FITNESS, "Fitness App", "native", DailyWorkoutKind.RUNNING, 10, 700)
        val watch = source(WorkoutOrigin.HEALTH_CONNECT, samsung, "watch", DailyWorkoutKind.RUNNING, 10, 600)
        val pulse = DailyHeartRateSample(samsung, watch.endMillis!!, 110.0)
        var links = emptyMap<String, String>()
        val reader = DailyWorkoutLocalReader { LocalDailyWorkouts(listOf(native, watch), mapOf(watch.key to listOf(pulse)), links) }
        val storage = MemoryStorage()
        val repo = DailyWorkoutRepository(storage, reader)
        val pending = repo.load(day)
        assertEquals(1, pending.pendingCount)
        assertEquals(2, repo.decide(day, pending.candidates.single(), false).sessions.size)
        links = mapOf(watch.key to native.key)
        val linked = repo.load(day)
        assertEquals(0, linked.pendingCount)
        assertTrue(linked.decisions.isEmpty())
        assertEquals(2, linked.sessions.single().sources.size)
        assertEquals(1, linked.sessions.single().heartRate!!.sampleCount)
        val live = watch.copy(distanceMeters = 1800.0)
        val refreshed = repo.saveWearables(day, DailyWearableRecords(listOf(live), listOf(pulse.copy(bpm = 120.0))))
        assertEquals(1800.0, refreshed.sessions.single().timing.distanceMeters)
        assertEquals(1, refreshed.sessions.single().heartRate!!.sampleCount)
        assertEquals(120.0, refreshed.sessions.single().heartRate!!.averageBpm)
        assertEquals(refreshed.toJson(), DailyWorkoutRepository(storage, reader).load(day).toJson())
        assertEquals(linked.toJson(), repo.saveWearables(day, DailyWearableRecords()).toJson())
    }

    @Test
    fun heartRateWithoutWorkoutIsNotCountedAsExercise() = runTest {
        val repo = DailyWorkoutRepository(MemoryStorage()) { emptyList() }
        val sample = DailyHeartRateSample(samsung, day.start.toEpochMilliseconds() + 120_000, 100.0)
        val report = repo.saveWearables(day, DailyWearableRecords(heartRateSamples = listOf(sample)))
        assertTrue(report.sessions.isEmpty())
        assertEquals(1, report.unlinkedHeartRate.single().sampleCount)
    }

    @Test
    fun workoutCrossingMidnightKeepsItsSamplesOnItsStartDay() = runTest {
        val repo = DailyWorkoutRepository(MemoryStorage()) { emptyList() }
        val run = source(WorkoutOrigin.HEALTH_CONNECT, samsung, "overnight", DailyWorkoutKind.RUNNING, 23, 4000)
        val afterMidnight = DailyHeartRateSample(samsung, day.end.toEpochMilliseconds() + 60_000, 133.0)
        val outside = DailyHeartRateSample(samsung, run.endMillis!! + 60_000, 135.0)
        val report = repo.saveWearables(day, DailyWearableRecords(listOf(run), listOf(afterMidnight, outside)))
        assertEquals(1, assertNotNull(report.sessions.single().heartRate).sampleCount)
        assertTrue(report.unlinkedHeartRate.isEmpty())
    }

    @Test
    fun fleekDateOnlyAndMeasuredMidnightRemainDistinguishable() {
        val unknown = parseFleekDailyWorkouts(fleekCsv).single().workout
        val midnight = parseFleekDailyWorkouts(fleekCsv.replace("2026-11-11", "2026-11-11T00:00:00+09:00")).single().workout
        assertNull(unknown.startMillis)
        assertEquals(Instant.parse("2026-11-10T15:00:00Z").toEpochMilliseconds(), midnight.startMillis)
        assertNull(midnight.endMillis)
        val external = parseFleekDailyWorkouts("date,exercise,reps,duration(s),distance(m)\n2026-11-11T18:00:00,러닝,,1800,5000\n").single().workout
        assertEquals(DailyWorkoutKind.RUNNING, external.kind)
        assertEquals(5000.0, external.distanceMeters)
    }

    @Test
    fun ranksOverlappingStrengthSessionsAndShowsWatchSamplesOnceInTheirReviewCard() = runTest {
        val exercises = listOf(DailyWorkoutExercise("테스트 종목", listOf(DailyWorkoutSet(reps = 8))))
        val early = source(WorkoutOrigin.FITNESS, "Fitness App", "early", DailyWorkoutKind.STRENGTH, 8, 3600)
            .copy(exercises = exercises)
        val start = early.startMillis!! + 25 * 60_000
        val close = early.copy(id = "later", startMillis = start, endMillis = start + 1800_000, durationSeconds = 1800)
        val watch = close.copy(origin = WorkoutOrigin.HEALTH_CONNECT, writer = samsung, id = "watch", exercises = emptyList())
        val evening = source(WorkoutOrigin.FITNESS, "Fitness App", "evening", DailyWorkoutKind.STRENGTH, 19, 1200)
        val pulse = DailyHeartRateSample(samsung, watch.endMillis!!, 117.0)
        val outside = pulse.copy(timeMillis = day.start.toEpochMilliseconds() + 1000)
        val local = listOf(early, close, evening, watch)
        val reader = object : DailyWorkoutLocalReader {
            override fun read(day: WorkoutDay) = LocalDailyWorkouts(local, mapOf(watch.key to listOf(pulse)))
            override fun findRecord(recordId: String) = local.firstOrNull { it.origin == WorkoutOrigin.FITNESS && it.id == recordId }
                ?.let { LocalWorkoutReference(day.date.toString(), it.origin, it.id) }
        }
        val storage = MemoryStorage()
        val repo = DailyWorkoutRepository(storage, reader)
        val report = repo.saveWearables(day, DailyWearableRecords(heartRateSamples = listOf(outside)))
        val card = report.entries.single { it.candidates.isNotEmpty() }
        assertEquals(listOf(close.key, early.key), card.candidates.map { it.first.key })
        assertEquals(WorkoutMatchBasis.OVERLAP, card.candidates.first().basis)
        assertEquals(1800_000L, card.candidates.first().overlapMillis)
        assertEquals(3, card.sessions.size)
        assertEquals(1, card.sessions.mapNotNull { it.heartRate }.single().sampleCount)
        assertEquals(1, report.heartRateOutsideWorkouts.single().sampleCount)
        assertEquals(2, report.unlinkedHeartRate.single().sampleCount)
        val detail = assertNotNull(repo.loadForRecord(close.id, day.zone)?.entry)
        assertEquals(listOf(close.key, watch.key), detail.sessions.map { it.primary.key })
        assertNull(repo.loadForRecord(evening.id, day.zone)?.entry)
        val confirmed = repo.decide(day, detail.candidates.single(), true)
        assertTrue(confirmed.candidates.isEmpty())
        val reopened = DailyWorkoutRepository(storage, reader)
        assertEquals(1, reopened.loadForRecord(close.id, day.zone)?.entry?.sessions?.single()?.heartRate?.sampleCount)
        val undone = repo.undo(day, confirmed.decisions.single())
        val separate = repo.decide(day, undone.candidates.first(), false)
        assertFalse(separate.candidates.any { it.first.key == close.key && it.second.key == watch.key })
    }

    @Test
    fun distinguishesMissingTimesNearbyStartsAndBackToBackWorkouts() {
        val watch = source(WorkoutOrigin.HEALTH_CONNECT, samsung, "watch", DailyWorkoutKind.STRENGTH, 9, 1800)
        val native = watch.copy(origin = WorkoutOrigin.FITNESS, writer = "Fitness App", id = "native")
        fun candidates(vararg local: DailyWorkoutSource) = projectDailyWorkouts(day, local.toList() + watch, emptyList(), emptyList()).candidates
        val dateOnly = native.copy(startMillis = null, endMillis = null, durationSeconds = null)
        assertEquals(WorkoutMatchBasis.DATE_ONLY, candidates(dateOnly).single().basis)
        assertTrue(candidates(dateOnly, dateOnly.copy(id = "other")).isEmpty())
        assertEquals(listOf(WorkoutMatchBasis.OVERLAP), candidates(dateOnly.copy(id = "other"), native).map { it.basis })
        val watchStart = watch.startMillis!!
        val startOnly = native.copy(startMillis = watchStart - 9 * 60_000, endMillis = null, durationSeconds = null)
        assertEquals(WorkoutMatchBasis.NEAR_START, candidates(startOnly).single().basis)
        assertTrue(candidates(startOnly.copy(startMillis = watchStart - 11 * 60_000)).isEmpty())
        assertEquals(WorkoutMatchBasis.START_IN_INTERVAL, candidates(startOnly.copy(startMillis = watchStart + 15 * 60_000)).single().basis)
        assertTrue(candidates(native.copy(startMillis = watch.endMillis, endMillis = null)).isEmpty())
        assertTrue(candidates(native.copy(kind = DailyWorkoutKind.CYCLING)).isEmpty())
    }

    private fun source(origin: WorkoutOrigin, writer: String, id: String, kind: DailyWorkoutKind, hour: Int, duration: Int): DailyWorkoutSource {
        val start = day.start.toEpochMilliseconds() + hour * 3_600_000L
        return DailyWorkoutSource(origin, writer, id, kind.label, kind, start, start + duration * 1000L, duration)
    }

    private class MemoryStorage : DailyWorkoutStorage {
        private val files = mutableMapOf<String, String>()
        override fun read(name: String) = files[name]
        override fun write(name: String, text: String) { files[name] = text }
    }
}
