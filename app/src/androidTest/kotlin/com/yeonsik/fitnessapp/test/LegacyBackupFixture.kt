package com.yeonsik.fitnessapp.test

import org.json.JSONObject

/** Match the tables that the old exporter actually wrote. Tests remove obsolete columns separately. */
internal fun JSONObject.useLegacyBackupTableSet(version: Int) {
    require(version in 54..56)
    put("databaseVersion", version)
    val tables = getJSONObject("tables")
    tables.remove("fitness_information_applications")
    tables.remove("fitness_information_deliveries")
    tables.remove("fitness_health_export_receipts")
    tables.remove("fitness_information_inbox")
    tables.remove("fitness_information_drafts")
    if (version < 56) tables.remove("workout_setup_notes")
    if (version < 55) tables.remove("workout_manual_exercise_links")
}
