package com.yeonsik.fitness.shared.feature.body.data

import com.yeonsik.fitness.shared.core.account.AccountScope
import com.yeonsik.fitness.shared.feature.body.application.BodyMetricsApplicationService
import com.yeonsik.fitness.shared.feature.body.model.BodyProfile
import com.yeonsik.fitness.shared.feature.body.ui.LocalWeightSnapshot
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUUID
import platform.Foundation.create
import platform.Foundation.writeToURL
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

@OptIn(BetaInteropApi::class, ExperimentalForeignApi::class)
class IosBodyMetricsRepositoryTest {
    @Test
    fun build305BodyFileRetainsItsIdsOwnersAndPrecisionWhenReopened() = withStoreFile { file ->
        val fixture = """{"schemaVersion":1,"writeOrder":2,"owners":{
            "ios-local":{"entries":[{"id":"legacy-a","date":"2026-11-20","weightKg":102.05828325,"memo":"fixture","writeOrder":1}]},
            "other":{"entries":[{"id":"legacy-b","date":"2026-11-20","weightKg":81.5,"memo":"","writeOrder":2}]}}}"""
        check(NSString.create(string = fixture)
            .writeToURL(file, atomically = true, encoding = NSUTF8StringEncoding, error = null))
        val owner = AccountScope("ios-local")
        val store = IosBodyMetricsRepository(file)
        assertEquals(102.05828325, store.bodyMetricEntryById(owner, "legacy-a")?.weightKg)
        assertNull(store.bodyMetricEntryById(owner, "legacy-b"))
        assertEquals(fixture, NSString.create(contentsOfURL = file, encoding = NSUTF8StringEncoding, error = null)?.toString())
        store.addBodyMetric(owner, "2026-11-21", 72.75, "")
        val reopened = IosBodyMetricsRepository(file)
        assertEquals("fixture", reopened.bodyMetricEntryById(owner, "legacy-a")?.memo)
        assertEquals(81.5, reopened.bodyMetricEntryById(AccountScope("other"), "legacy-b")?.weightKg)
    }

    @Test
    fun persistsBodyCrudProfileAndOwnerIsolationAcrossInstances() = withStoreFile { file ->
        val ownerA = AccountScope("owner-a")
        val ownerB = AccountScope("owner-b")
        val initial = IosBodyMetricsRepository(file)

        val id = initial.addBodyMetric(ownerA, "2026-09-20", 70.5, "before breakfast")
        val reopened = IosBodyMetricsRepository(file)
        assertEquals(70.5, reopened.bodyMetricForDate(ownerA, "2026-09-20")?.weightKg)
        assertNull(reopened.bodyMetricForDate(ownerB, "2026-09-20"))
        assertEquals(id, reopened.addBodyMetric(ownerA, "2026-09-20", 70.4, "same day"))

        val other = initial.addBodyMetric(ownerA, "2026-09-21", 71.0, "existing date")
        reopened.updateBodyMetric(ownerA, id, "2026-09-21", 70.25, "after breakfast")
        val updated = IosBodyMetricsRepository(file)
        assertEquals("after breakfast", updated.bodyMetricEntryById(ownerA, id)?.memo)
        assertNull(updated.bodyMetricForDate(ownerA, "2026-09-20"))
        assertEquals(listOf(id, other), updated.bodyMetrics(ownerA, "2026-09-21").map { it.id })
        assertEquals(id, updated.addBodyMetric(ownerA, "2026-09-21", 70.0, "same day after move"))

        updated.saveBodyProfile(ownerA, BodyProfile(178, "", ""))
        assertEquals("178cm", initial.bodyProfile(ownerA).heightLabelKo())
        assertEquals("미설정", initial.bodyProfile(ownerB).heightLabelKo())
        reopened.saveBodyProfile(ownerA, BodyProfile.empty())
        assertEquals("미설정", initial.bodyProfile(ownerA).heightLabelKo())

        initial.deleteBodyMetric(ownerB, id)
        assertEquals(id, reopened.bodyMetricEntryById(ownerA, id)?.id)
        initial.deleteBodyMetric(ownerA, id)
        assertNull(IosBodyMetricsRepository(file).bodyMetricEntryById(ownerA, id))
        assertEquals(other, updated.latestBodyMetricOnOrBefore(ownerA, "2026-09-21")?.id)
    }

    @Test
    fun editTargetsTheSelectedRowWhenTwoWeightsShareADay() = withStoreFile { file ->
        val owner = AccountScope("ios-local")
        val day = "2026-09-20"
        val store = IosBodyMetricsRepository(file)
        val first = store.addBodyMetric(owner, day, 70.0, "morning")
        val latest = store.addBodyMetric(owner, "2026-09-21", 71.0, "")
        store.updateBodyMetric(owner, latest, day, 71.0, "evening")

        val snapshot = LocalWeightSnapshot(store.weightEntries(owner, day, day))
        val rows = snapshot.rows(day, MassUnit.KG)
        assertEquals(listOf(latest, first), rows.map { it.id })
        assertEquals(listOf(latest.lowercase(), first.lowercase()), snapshot.records.map { it.id })
        val service = BodyMetricsApplicationService(store, owner.ownerId)
        val selected = rows.last()
        val editor = service.load(owner, selected.date, selected.id)
        assertEquals("morning", editor.memo)
        service.save(owner, editor.recordId, day, 70.25, editor.memo)

        val reopened = IosBodyMetricsRepository(file)
        assertEquals(70.25, reopened.bodyMetricEntryById(owner, first)?.weightKg)
        assertEquals(71.0, reopened.bodyMetricEntryById(owner, latest)?.weightKg)
    }

    @Test
    fun preservesAnUnsupportedFileWhenAWriteIsAttempted() = withStoreFile { file ->
        val contents = """{"schemaVersion":2,"writeOrder":0,"owners":{}}"""
        check(NSString.create(string = contents)
            .writeToURL(file, atomically = true, encoding = NSUTF8StringEncoding, error = null))

        assertFailsWith<IllegalStateException> {
            IosBodyMetricsRepository(file).addBodyMetric(AccountScope("owner-a"), "2026-09-20", 75.0, "")
        }
        assertEquals(contents, NSString.create(
            contentsOfURL = file, encoding = NSUTF8StringEncoding, error = null
        )?.toString())
    }

    private fun withStoreFile(run: (NSURL) -> Unit) {
        val directory = checkNotNull(NSURL.fileURLWithPath(NSTemporaryDirectory())
            .URLByAppendingPathComponent(NSUUID().UUIDString, isDirectory = true))
        val manager = NSFileManager.defaultManager
        check(manager.createDirectoryAtURL(directory, true, null, null))
        try {
            run(checkNotNull(directory.URLByAppendingPathComponent("body-metrics.json")))
        } finally {
            manager.removeItemAtURL(directory, error = null)
        }
    }
}
