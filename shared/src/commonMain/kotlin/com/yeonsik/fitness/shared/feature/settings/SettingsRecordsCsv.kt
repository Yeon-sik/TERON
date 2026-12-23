package com.yeonsik.fitness.shared.feature.settings

/** One column contract for both file pickers. Text fields are never spreadsheet formulas. */
object SettingsRecordsCsv {
    val header = listOf(
        "기록 유형", "날짜", "이름", "분류", "지속 시간(초)", "운동량(kg)", "체중(kg)",
        "칼로리(kcal)", "단백질(g)", "탄수화물(g)", "지방(g)", "평균 심박수"
    ).joinToString(",") + "\r\n"

    fun field(text: String, numeric: Boolean): String {
        val first = text.firstOrNull { !it.isWhitespace() && !it.isISOControl() && it.category != CharCategory.FORMAT }
        val safe = if (!numeric && first != null && first in "=+-@＝＋－＠") "'$text" else text
        return if (safe.any { it in ",\"\r\n" }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }

    fun workout(date: String, name: String, category: String, seconds: String, kg: String, bpm: String): String =
        listOf("운동", date, name, category, seconds, kg, "", "", "", "", "", bpm)
            .joinToString(",", postfix = "\r\n") { field(it, false) }

    fun weight(date: String, kg: Double): String =
        listOf("체중", date, "", "", "", "", kg.toString(), "", "", "", "", "")
            .joinToString(",", postfix = "\r\n") { field(it, false) }
}
