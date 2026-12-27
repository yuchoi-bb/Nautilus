package com.nautilus.sheet

import com.nautilus.habit.HabitMarkState
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * 시트에 담긴 것 전부. 고치는 함수는 새 값을 돌려주며,
 * [HabitSheet]가 시트에 하는 일과 결과가 같아야 한다(화면을 먼저 바꾸는 데 쓴다).
 */
data class SheetData(
    /** 시트에 적힌 차례 = 화면에 보이는 차례 */
    val habits: List<String> = emptyList(),
    val marks: Map<Pair<String, LocalDate>, HabitMarkState> = emptyMap(),
    val journal: Map<LocalDate, String> = emptyMap(),
    /** 이용권으로 봐준 날 */
    val rest: Set<LocalDate> = emptySet()
) {
    fun withMark(title: String, date: LocalDate, state: HabitMarkState?): SheetData {
        val key = title to date
        return copy(marks = if (state == null) marks - key else marks + (key to state))
    }

    fun withRest(date: LocalDate, on: Boolean) = copy(rest = if (on) rest + date else rest - date)

    fun withHabit(title: String) = copy(habits = (habits + title).distinct())

    fun renamed(oldTitle: String, newTitle: String): SheetData {
        val moved = LinkedHashMap<Pair<String, LocalDate>, HabitMarkState>()
        marks.forEach { (key, state) ->
            val to = if (key.first == oldTitle) newTitle to key.second else key
            // 두 습관이 합쳐질 때는 한 것(V)을 우선한다.
            if (moved[to] != HabitMarkState.DONE) moved[to] = state
        }
        return copy(
            habits = habits.map { if (it == oldTitle) newTitle else it }.distinct(),
            marks = moved
        )
    }

    fun reordered(titles: List<String>) =
        copy(habits = titles.filter { it in habits } + (habits - titles.toSet()))

    fun without(title: String, alsoRecords: Boolean) = copy(
        habits = habits - title,
        marks = if (alsoRecords) marks.filterKeys { it.first != title } else marks
    )

    fun withJournal(date: LocalDate, text: String) =
        copy(journal = if (text.isEmpty()) journal - date else journal + (date to text))

    /** 화면(index.html)에 넘기고 기기에 저장해 두는 모양 */
    fun toJson(): JSONObject {
        val byHabit = JSONObject()
        marks.forEach { (key, state) ->
            val days = byHabit.optJSONObject(key.first) ?: JSONObject().also { byHabit.put(key.first, it) }
            days.put(key.second.toString(), state.symbol)
        }
        val days = JSONObject()
        journal.forEach { (date, text) -> days.put(date.toString(), text) }
        return JSONObject()
            .put("habits", JSONArray(habits))
            .put("marks", byHabit)
            .put("journal", days)
            .put("rest", JSONArray(rest.map { it.toString() }))
    }

    companion object {
        fun fromJson(obj: JSONObject): SheetData {
            val habits = obj.getJSONArray("habits")
            val rest = obj.getJSONArray("rest")
            val marks = HashMap<Pair<String, LocalDate>, HabitMarkState>()
            val byHabit = obj.getJSONObject("marks")
            byHabit.keys().forEach { title ->
                val days = byHabit.getJSONObject(title)
                days.keys().forEach { day ->
                    HabitMarkState.fromSymbol(days.getString(day))
                        ?.let { marks[title to LocalDate.parse(day)] = it }
                }
            }
            val journal = HashMap<LocalDate, String>()
            val days = obj.getJSONObject("journal")
            days.keys().forEach { journal[LocalDate.parse(it)] = days.getString(it) }
            return SheetData(
                habits = List(habits.length()) { habits.getString(it) },
                marks = marks,
                journal = journal,
                rest = List(rest.length()) { LocalDate.parse(rest.getString(it)) }.toSet()
            )
        }
    }
}
