package com.nautilus.sheet

import com.nautilus.habit.HabitMarkState
import com.nautilus.habit.parseSheetDate
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.time.LocalDate

/**
 * Nautilus의 기록을 담는 Google 스프레드시트.
 *
 * 탭 네 개를 쓴다. 봐주기 말고는 웹의 web/sheet-store.js 와 같은 모양이어야 한다.
 *  - 습관: 이름                (줄 차례가 곧 화면 차례)
 *  - 기록: 날짜 | 습관 | 상태   (V = 한 것, X = 안 한 것, 비어 있으면 빈칸)
 *  - 일기: 날짜 | 내용
 *  - 봐주기: 날짜             (이용권을 써서 봐준 날)
 *
 * 줄을 지울 때는 칸만 비운다. 줄 자체를 없애면 아래 줄 번호가 밀려,
 * 폰과 웹에서 동시에 고칠 때 엉뚱한 줄을 건드릴 수 있다.
 *
 * 모든 함수가 네트워크를 쓰므로 백그라운드에서 부른다.
 */
class HabitSheet(private val api: GoogleApi, val id: String) {

    private class Row(val number: Int, val cells: List<String>) {
        operator fun get(i: Int): String = cells.getOrElse(i) { "" }.trim()
    }

    fun read(): SheetData {
        val (habitRows, markRows, journalRows, restRows) = readTabs(HABITS, MARKS, JOURNAL, REST)

        val marks = mutableMapOf<Pair<String, LocalDate>, HabitMarkState>()
        markRows.forEach { row ->
            val date = parseSheetDate(row[0]) ?: return@forEach
            val state = HabitMarkState.fromSymbol(row[2]) ?: return@forEach
            if (row[1].isEmpty()) return@forEach
            // 같은 칸이 여러 줄이면 한 것(V)을 우선한다.
            val key = row[1] to date
            if (marks[key] != HabitMarkState.DONE) marks[key] = state
        }

        val journal = mutableMapOf<LocalDate, String>()
        journalRows.forEach { row ->
            val date = parseSheetDate(row[0]) ?: return@forEach
            if (row[1].isNotEmpty()) journal[date] = row[1]
        }
        val rest = restRows.mapNotNull { parseSheetDate(it[0]) }.toSet()
        return SheetData(habitNames(habitRows), marks, journal, rest)
    }

    /** 칸 하나를 [state]로 맞춘다. null이면 빈칸으로 되돌린다. */
    fun setMark(title: String, date: LocalDate, state: HabitMarkState?) {
        val matching = readTabs(MARKS).single()
            .filter { it[1] == title && parseSheetDate(it[0]) == date }
        val symbol = state?.symbol.orEmpty()
        when {
            // 하나라도 다른 상태로 남으면 다시 읽을 때 되돌아 보이므로 모두 맞춘다.
            matching.isNotEmpty() -> write(matching.map { "'$MARKS'!C${it.number}" to listOf(listOf(symbol)) })
            state != null -> append(MARKS, listOf(date.toString(), title, symbol))
        }
    }

    /** 그날을 봐준 날로 하거나 취소한다. */
    fun setRest(date: LocalDate, on: Boolean) {
        val matching = readTabs(REST).single().filter { parseSheetDate(it[0]) == date }
        when {
            on && matching.isEmpty() -> append(REST, listOf(date.toString()))
            !on && matching.isNotEmpty() ->
                write(matching.map { "'$REST'!A${it.number}" to listOf(listOf("")) })
        }
    }

    fun addHabit(title: String) {
        if (title !in habitNames(readTabs(HABITS).single())) append(HABITS, listOf(title))
    }

    /** 이름은 기록과 이어져 있으므로 지난 기록까지 한 번에 바꾼다. */
    fun renameHabit(oldTitle: String, newTitle: String) {
        val (habitRows, markRows) = readTabs(HABITS, MARKS)
        // 새 이름이 이미 있으면 두 줄이 하나로 합쳐진다.
        val names = habitNames(habitRows).map { if (it == oldTitle) newTitle else it }.distinct()
        write(
            listOf(habitColumn(names, habitRows)) +
                markRows.filter { it[1] == oldTitle }
                    .map { "'$MARKS'!B${it.number}" to listOf(listOf(newTitle)) }
        )
    }

    /** 습관 줄을 [titles] 차례로 맞춘다. 그 사이 다른 기기에서 추가된 것은 뒤에 남긴다. */
    fun reorderHabits(titles: List<String>) {
        val rows = readTabs(HABITS).single()
        val names = habitNames(rows)
        write(listOf(habitColumn(titles.filter { it in names } + (names - titles.toSet()), rows)))
    }

    /** 습관 줄을 없앤다. 기록은 [alsoRecords]일 때만 지운다. */
    fun deleteHabit(title: String, alsoRecords: Boolean) {
        val (habitRows, markRows) = readTabs(HABITS, MARKS)
        val records = if (alsoRecords) markRows.filter { it[1] == title } else emptyList()
        write(
            listOf(habitColumn(habitNames(habitRows) - title, habitRows)) +
                records.map { "'$MARKS'!A${it.number}:C${it.number}" to listOf(listOf("", "", "")) }
        )
    }

    /** 그날의 한 줄 일기를 적는다. 빈 글이면 지운다. */
    fun saveJournal(date: LocalDate, text: String) {
        val matching = readTabs(JOURNAL).single().filter { parseSheetDate(it[0]) == date }
        when {
            matching.isNotEmpty() -> write(matching.map { "'$JOURNAL'!B${it.number}" to listOf(listOf(text)) })
            text.isNotEmpty() -> append(JOURNAL, listOf(date.toString(), text))
        }
    }

    // ── 시트 읽고 쓰기 ────────────────────────────────────────────

    private fun habitNames(rows: List<Row>): List<String> =
        rows.map { it[0] }.filter { it.isNotEmpty() }.distinct()

    /** 습관 열 전체를 새로 쓴다. 줄어든 만큼은 빈칸으로 덮는다. */
    private fun habitColumn(names: List<String>, before: List<Row>): Pair<String, List<List<String>>> {
        val size = maxOf(names.size, before.size, 1)
        return "'$HABITS'!A2:A${size + 1}" to List(size) { listOf(names.getOrElse(it) { "" }) }
    }

    /** 머리글을 뺀 줄들. 줄 번호는 시트에 보이는 번호 그대로다. */
    private fun readTabs(vararg tabs: String): List<List<Row>> {
        val query = tabs.joinToString("&") { "ranges=" + encode("'$it'!A2:C") }
        val ranges = api.get("${api.sheetsBase}/$id/values:batchGet?$query").getJSONArray("valueRanges")
        return tabs.indices.map { t ->
            val values = ranges.getJSONObject(t).optJSONArray("values") ?: JSONArray()
            List(values.length()) { r ->
                val cells = values.getJSONArray(r)
                Row(r + 2, List(cells.length()) { cells.optString(it) })
            }
        }
    }

    /** 여러 곳을 한 요청으로 고친다. 전부 되거나 전부 안 된다. */
    private fun write(updates: List<Pair<String, List<List<String>>>>) {
        val data = JSONArray()
        updates.forEach { (range, rows) ->
            data.put(JSONObject().put("range", range).put("values", JSONArray(rows.map { JSONArray(it) })))
        }
        // RAW: "=..."로 시작하는 글이 수식이 되거나 날짜가 바뀌지 않게 적은 그대로 넣는다.
        api.post(
            "${api.sheetsBase}/$id/values:batchUpdate",
            JSONObject().put("valueInputOption", "RAW").put("data", data)
        )
    }

    private fun append(tab: String, cells: List<String>) {
        api.post(
            "${api.sheetsBase}/$id/values/${encode("'$tab'!A:C")}:append" +
                "?valueInputOption=RAW&insertDataOption=INSERT_ROWS",
            JSONObject().put("values", JSONArray().put(JSONArray(cells)))
        )
    }

    companion object {
        const val FILE_NAME = "Nautilus"
        const val HABITS = "습관"
        const val MARKS = "기록"
        const val JOURNAL = "일기"
        const val REST = "봐주기"

        private val HEADERS = linkedMapOf(
            HABITS to listOf("습관"),
            MARKS to listOf("날짜", "습관", "상태"),
            JOURNAL to listOf("날짜", "내용"),
            REST to listOf("날짜")
        )
        private const val MIME = "application/vnd.google-apps.spreadsheet"

        /** 이 표시로 찾으므로 사람이 파일 이름을 바꾸거나 옮겨도 된다. */
        private const val MARK_KEY = "nautilusData"

        private fun encode(text: String): String =
            URLEncoder.encode(text, "UTF-8").replace("+", "%20")

        /**
         * Nautilus 시트를 찾고, 없으면 만든다.
         * @param knownId 이 기기에서 지난번에 쓴 시트
         */
        fun locate(api: GoogleApi, knownId: String?): HabitSheet {
            val id = find(api) ?: knownId?.takeIf { isAlive(api, it) } ?: create(api)
            ensureTabs(api, id)
            return HabitSheet(api, id)
        }

        /** 여럿이면 가장 먼저 만든 것. 그래야 모든 기기가 같은 시트를 고른다. */
        private fun find(api: GoogleApi): String? {
            val q = "properties has { key='$MARK_KEY' and value='1' } and mimeType='$MIME' and trashed=false"
            return api.get(
                "${api.driveBase}/files?q=${encode(q)}&orderBy=createdTime&pageSize=1&fields=${encode("files(id)")}"
            ).optJSONArray("files")?.optJSONObject(0)?.getString("id")
        }

        /** 방금 만든 시트는 검색에 늦게 잡힐 수 있어 id로 한 번 더 확인한다. */
        private fun isAlive(api: GoogleApi, id: String): Boolean = try {
            !api.get("${api.driveBase}/files/$id?fields=trashed").optBoolean("trashed")
        } catch (e: GoogleApiException) {
            if (e.code != 404) throw e
            false
        }

        private fun create(api: GoogleApi): String = api.post(
            "${api.driveBase}/files?fields=id",
            JSONObject()
                .put("name", FILE_NAME)
                .put("mimeType", MIME)
                .put("properties", JSONObject().put(MARK_KEY, "1"))
        ).getString("id")

        /** 빠진 탭을 머리글과 함께 만든다. 이미 있는 탭은 건드리지 않는다. */
        private fun ensureTabs(api: GoogleApi, id: String) {
            val sheets = api.get("${api.sheetsBase}/$id?fields=${encode("sheets.properties(sheetId,title)")}")
                .getJSONArray("sheets")
            val props = List(sheets.length()) { sheets.getJSONObject(it).getJSONObject("properties") }
            val titles = props.map { it.getString("title") }
            val missing = HEADERS.keys.filter { it !in titles }
            if (missing.isEmpty()) return

            val used = props.map { it.optInt("sheetId") }.toMutableSet()
            val requests = JSONArray()
            missing.forEach { title ->
                val sheetId = generateSequence(1) { it + 1 }.first { it !in used }.also { used += it }
                requests.put(
                    JSONObject().put(
                        "addSheet",
                        JSONObject().put(
                            "properties",
                            JSONObject().put("sheetId", sheetId).put("title", title)
                                .put("gridProperties", JSONObject().put("frozenRowCount", 1)
                                    .put("rowCount", 1000).put("columnCount", 6))
                        )
                    )
                )
                val header = JSONArray(HEADERS.getValue(title).map {
                    JSONObject().put("userEnteredValue", JSONObject().put("stringValue", it))
                })
                requests.put(
                    JSONObject().put(
                        "updateCells",
                        JSONObject()
                            .put("start", JSONObject().put("sheetId", sheetId)
                                .put("rowIndex", 0).put("columnIndex", 0))
                            .put("rows", JSONArray().put(JSONObject().put("values", header)))
                            .put("fields", "userEnteredValue")
                    )
                )
            }
            // 새로 만든 파일에 딸려 온 빈 기본 탭은 치운다.
            if (missing.size == HEADERS.size && props.size == 1) {
                requests.put(
                    JSONObject().put(
                        "deleteSheet", JSONObject().put("sheetId", props[0].optInt("sheetId"))
                    )
                )
            }
            api.post("${api.sheetsBase}/$id:batchUpdate", JSONObject().put("requests", requests))
        }
    }
}
