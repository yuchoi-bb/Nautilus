package com.nautilus.habit

import java.time.LocalDate
import java.time.YearMonth

/** 칸 하나의 상태. 빈칸은 기록 자체가 없는 것이므로 여기 없다. */
enum class HabitMarkState(
    /** 스프레드시트에 적는 글자 */
    val symbol: String
) {
    DONE("V"),
    SKIPPED("X");

    companion object {
        fun fromSymbol(text: String): HabitMarkState? =
            entries.firstOrNull { it.symbol.equals(text.trim(), ignoreCase = true) }
    }
}

/** 격자의 가로 한 줄 = 습관 하나 */
data class HabitDef(val title: String)

/** 한 줄 일기 하나 */
data class JournalEntry(val date: LocalDate, val text: String)

sealed class HabitGridState {
    object Hidden : HabitGridState()
    object Loading : HabitGridState()
    data class Loaded(
        val month: YearMonth,
        val habits: List<HabitDef>,
        /** (습관 이름, 날짜) → 기록 */
        val marks: Map<Pair<String, LocalDate>, HabitMarkState>,
        /** 날짜 → 그날 한 줄 일기 */
        val journal: Map<LocalDate, JournalEntry> = emptyMap(),
        /** 이용권으로 봐준 날 */
        val rest: Set<LocalDate> = emptySet()
    ) : HabitGridState()
    data class Error(val message: String) : HabitGridState()
}

private val DATE_PATTERN = Regex("""^\s*(\d{4})\D+(\d{1,2})\D+(\d{1,2})\D*$""")

/**
 * 시트의 날짜 칸을 읽는다.
 * 앱은 "2026-12-23"으로 적지만, 사람이 시트에서 직접 고치면
 * "2026. 12. 23"처럼 바뀔 수 있어 둘 다 받는다.
 */
fun parseSheetDate(text: String): LocalDate? {
    val (y, m, d) = DATE_PATTERN.find(text)?.destructured ?: return null
    return runCatching { LocalDate.of(y.toInt(), m.toInt(), d.toInt()) }.getOrNull()
}
