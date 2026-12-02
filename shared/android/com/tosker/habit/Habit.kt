package com.tosker.habit

import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/**
 * 습관 기록에 쓰이는 값들.
 *
 * 이 폴더(shared/)의 파일은 Tosker와 Nautilus 두 앱이 그대로 같이 쓴다.
 * 어느 한쪽에만 필요한 것은 여기 두지 않는다.
 */

/** 칸 하나의 상태. 빈칸은 기록 자체가 없는 것이므로 여기 없다. */
enum class HabitMarkState { DONE, SKIPPED }

/** 그 날짜의 기록 하나 */
data class HabitMark(val taskId: String, val state: HabitMarkState)

/** 한 줄 일기 하나 */
data class JournalEntry(val taskId: String, val date: LocalDate, val text: String)

/** 격자의 가로 한 줄 = 습관 하나 */
data class HabitDef(val taskId: String, val title: String)

sealed class HabitGridState {
    object Hidden : HabitGridState()
    object Loading : HabitGridState()
    data class Loaded(
        val month: YearMonth,
        val habits: List<HabitDef>,
        /** (습관 이름, 날짜) → 기록 */
        val marks: Map<Pair<String, LocalDate>, HabitMark>,
        /** 날짜 → 그날 한 줄 일기 */
        val journal: Map<LocalDate, JournalEntry> = emptyMap()
    ) : HabitGridState()
    data class Error(val message: String) : HabitGridState()
}

/**
 * "안 한 것(X)" 표시.
 * Google Tasks에는 '건너뜀' 상태가 없어서, 미완료 할일의 메모에 이 표시를 남겨
 * 평범한 할일과 구분한다.
 */
const val SKIP_MARKER = "[tosker:skip]"

/** 서버에 아직 올라가지 않은 기록의 임시 id */
internal const val PENDING_MARK = "__pending__"

/** Google Tasks의 마감일(RFC3339)에서 날짜만 꺼낸다. */
fun parseDueDate(due: String?): LocalDate? {
    if (due.isNullOrBlank()) return null
    return runCatching { LocalDate.parse(due.substring(0, 10)) }.getOrNull()
}

/** Google Tasks가 받는 마감일 형식으로 적는다(UTC 자정). */
internal fun LocalDate.toTaskStamp(): String =
    atStartOfDay(java.time.ZoneId.of("UTC"))
        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"))
