package com.yeonsik.fitness.shared.feature.settings

import com.yeonsik.fitness.shared.feature.dailyworkout.readFleekCsvRows
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SettingsFilesTest {
    @Test fun recordsCsvKeepsTheAndroidContractAndEscapesText() {
        val csv = SettingsRecordsCsv
        val rows = readFleekCsvRows(
            csv.header + csv.workout("2026-12-23", "\uFEFF＝1,\"제목\"", "strength/chest", "45", "15.5", "") +
                csv.weight("2026-12-23", 72.0)
        )
        assertEquals(listOf(12, 12, 12), rows.map { it.size })
        assertEquals("평균 심박수", rows[0].last())
        assertEquals("'\uFEFF＝1,\"제목\"", rows[1][2])
        assertEquals("15.5", rows[1][5])
        assertEquals("72.0", rows[2][6])
        assertEquals("-2.75", csv.field("-2.75", numeric = true))
        assertEquals("'\t-2.75", csv.field("\t-2.75", numeric = false))
    }

    @Test fun importKeepsTimeZoneOrderingAndSetTypeRules() {
        val csv = "\uFEFFdate,exercise,reps,weight(kg),duration(s)\r\n" +
            "2026-12-22T15:00:00Z,벤치,10,50,\r\n" +
            "2026-12-23T00:00:00,벤치,8,55,\r\n" +
            "2026-12-23T00:00:00,플랭크,,,30\r\n"
        val result = SettingsFleek.sessions(csv).single()
        assertEquals("2026-12-23", result.day)
        assertEquals(2, result.exercises.first().sets.size)
        assertEquals("FLEEK · 벤치 외 1종목", result.title)
        assertEquals(30, result.duration)
        assertEquals("weight_time", SettingsFleek.recordType("", true, true, false))
        assertEquals("assisted_weight_reps", SettingsFleek.recordType("", true, false, true))
        assertEquals("reps_only", SettingsFleek.recordType("", false, false, false))
        assertFailsWith<IllegalArgumentException> { SettingsFleek.sessions(csv + "bad,벤치,8,55,\r\n") }
        assertFailsWith<IllegalArgumentException> { SettingsFleek.sessions(csv + "2026-12-22,벤치,4,NaN,\r\n") }
    }
}
