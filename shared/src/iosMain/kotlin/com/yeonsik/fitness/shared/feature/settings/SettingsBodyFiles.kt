package com.yeonsik.fitness.shared.feature.settings

import com.yeonsik.fitness.shared.core.account.AccountScope
import com.yeonsik.fitness.shared.feature.body.data.IosBodyMetricsRepository
import com.yeonsik.fitness.shared.feature.development.IosDevelopmentRepository

/** Called on the file worker. A backup cannot select an account or supply a destination path. */
object SettingsBodyFiles {
    private val scope = AccountScope("ios-local")

    @Throws(Exception::class)
    fun snapshot(): String = IosBodyMetricsRepository().backupOwner(scope)

    @Throws(Exception::class)
    fun merge(payload: String, commit: Boolean): String =
        IosBodyMetricsRepository().restoreOwner(scope, payload, commit)

    @Throws(Exception::class)
    fun development(): String = IosDevelopmentRepository().backupOwner(scope)

    @Throws(Exception::class)
    fun mergeDevelopment(payload: String, commit: Boolean): String =
        IosDevelopmentRepository().restoreOwner(scope, payload, commit)

    @Throws(Exception::class)
    fun csvRows(): String = IosBodyMetricsRepository().weightEntries(scope, "0001-01-01", "9999-12-31")
        .joinToString("") { SettingsRecordsCsv.weight(it.date, it.weightKg) }
}
