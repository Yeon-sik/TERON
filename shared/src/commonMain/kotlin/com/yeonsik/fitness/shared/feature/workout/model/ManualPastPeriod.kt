package com.yeonsik.fitness.shared.feature.workout.model

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import kotlin.time.Duration.Companion.minutes

data class ManualPastPeriod(val day: String, val start: String, val end: String, val startMillis: Long, val endMillis: Long)

object ManualPastWorkoutRules {
    // The Android record contract stores the entered wall clock with a fixed +09:00 offset.
    private val recordZone = TimeZone.of("+09:00")
    private val clockPattern = Regex("([0-9]{1,2}):([0-9]{2})")
    fun defaultDay(now: Instant): String = now.toLocalDateTime(TimeZone.currentSystemDefault()).date.minus(1, DateTimeUnit.DAY).toString()

    fun read(day: String, time: String, minutes: String, now: Instant): ManualPastPeriod {
        val date = runCatching { LocalDate.parse(day.trim()) }.getOrNull()
        val clock = clockPattern.matchEntire(time.trim())
        val hour = clock?.groupValues?.get(1)?.toInt()
        val minute = clock?.groupValues?.get(2)?.toInt()
        require(date != null && hour != null && minute != null && minute in 0..59 &&
            (hour in 0..23 || (hour == 24 && minute == 0))) { "날짜는 YYYY-MM-DD, 시작 시각은 HH:mm 형식으로 입력하세요." }
        val duration = minutes.trim().toIntOrNull() ?: throw IllegalArgumentException("운동 시간은 숫자로 입력하세요.")
        require(duration in 1..1440) { "운동 시간은 1~1440분으로 입력하세요." }
        // java.time's SMART H:mm parser reads 24:00 as midnight on the selected date.
        val start = LocalDateTime(date, LocalTime(hour % 24, minute)).toInstant(recordZone)
        val end = start + duration.minutes
        require(end <= now) { "종료 시각이 현재보다 늦을 수 없습니다." }
        fun timestamp(instant: Instant): String {
            val local = instant.toLocalDateTime(recordZone)
            return "${local.date}T${local.hour.toString().padStart(2, '0')}:${local.minute.toString().padStart(2, '0')}+09:00"
        }
        return ManualPastPeriod(date.toString(), timestamp(start), timestamp(end), start.toEpochMilliseconds(), end.toEpochMilliseconds())
    }
}
