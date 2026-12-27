package com.nautilus.sheet

import com.nautilus.habit.HabitMarkState.DONE
import com.nautilus.habit.HabitMarkState.SKIPPED
import com.nautilus.habit.parseSheetDate
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

/** 앱이 쓰는 요청만 흉내 내는 가짜 Drive·Sheets */
private class FakeGoogle : Dispatcher() {
    class Tab(val sheetId: Int, val title: String, val rows: MutableList<MutableList<String>> = mutableListOf())
    class File(val id: String, val tabs: MutableList<Tab>, var trashed: Boolean = false)

    val files = mutableListOf<File>()
    var validToken = "t1"

    override fun dispatch(request: RecordedRequest): MockResponse {
        if (request.getHeader("Authorization") != "Bearer $validToken") return MockResponse().setResponseCode(401)
        val body = request.body.readUtf8().takeIf { it.isNotEmpty() }?.let { JSONObject(it) }
        val result = handle(request.method!!, request, body)
            ?: return MockResponse().setResponseCode(404).setBody("""{"error":{"message":"File not found"}}""")
        return MockResponse().setBody(result.toString())
    }

    private fun handle(method: String, request: RecordedRequest, body: JSONObject?): JSONObject? {
        val url = request.requestUrl!!
        val path = "/" + url.pathSegments.joinToString("/")
        if (path == "/drive/files" && method == "GET") {
            assertTrue(url.queryParameter("q")!!.contains("nautilusData"))
            val found = files.firstOrNull { !it.trashed }
            return JSONObject().put("files", JSONArray(listOfNotNull(found?.let { JSONObject().put("id", it.id) })))
        }
        if (path == "/drive/files") {
            assertEquals("1", body!!.getJSONObject("properties").getString("nautilusData"))
            files += File("file${files.size + 1}", mutableListOf(Tab(0, "시트1")))
            return JSONObject().put("id", files.last().id)
        }
        val file = files.firstOrNull { path.contains("/${it.id}") } ?: return null
        when {
            path.startsWith("/drive/") -> return JSONObject().put("trashed", file.trashed)
            path.endsWith("/values:batchGet") -> {
                val ranges = url.queryParameterValues("ranges").map { range ->
                    val (tab, row, _) = locate(file, range!!)
                    JSONObject().put("values", JSONArray(tab.rows.drop(row).map { JSONArray(it) }))
                }
                return JSONObject().put("valueRanges", JSONArray(ranges))
            }
            path.endsWith("/values:batchUpdate") -> {
                assertEquals("RAW", body!!.getString("valueInputOption"))
                body.getJSONArray("data").forEach { item ->
                    item as JSONObject
                    val (tab, row, col) = locate(file, item.getString("range"))
                    item.getJSONArray("values").forEachIndexed { r, cells ->
                        (cells as JSONArray).forEachIndexed { c, v -> put(tab, row + r, col + c, v.toString()) }
                    }
                }
            }
            path.endsWith(":append") -> {
                val range = path.substringAfter("/values/").removeSuffix(":append")
                locate(file, range).first.rows +=
                    body!!.getJSONArray("values").getJSONArray(0).map { it.toString() }.toMutableList()
            }
            path.endsWith(":batchUpdate") -> body!!.getJSONArray("requests").forEach { item ->
                item as JSONObject
                item.optJSONObject("addSheet")?.getJSONObject("properties")?.let {
                    file.tabs += Tab(it.getInt("sheetId"), it.getString("title"))
                }
                item.optJSONObject("updateCells")?.let { update ->
                    val id = update.getJSONObject("start").getInt("sheetId")
                    val cells = update.getJSONArray("rows").getJSONObject(0).getJSONArray("values")
                    file.tabs.first { it.sheetId == id }.rows += cells.map {
                        (it as JSONObject).getJSONObject("userEnteredValue").getString("stringValue")
                    }.toMutableList()
                }
                item.optJSONObject("deleteSheet")?.let { gone ->
                    file.tabs.removeAll { it.sheetId == gone.getInt("sheetId") }
                }
            }
            else -> return JSONObject().put("sheets", JSONArray(file.tabs.map {
                JSONObject().put("properties", JSONObject().put("sheetId", it.sheetId).put("title", it.title))
            }))
        }
        return JSONObject()
    }

    private fun locate(file: File, range: String): Triple<Tab, Int, Int> {
        val (title, col, row) = Regex("""^'(.+)'!([A-Z])(\d*)(?::[A-Z]\d*)?$""").find(range)!!.destructured
        return Triple(file.tabs.first { it.title == title }, (row.toIntOrNull() ?: 1) - 1, col[0] - 'A')
    }

    private fun put(tab: Tab, row: Int, col: Int, value: String) {
        while (tab.rows.size <= row) tab.rows += mutableListOf<String>()
        while (tab.rows[row].size <= col) tab.rows[row] += ""
        tab.rows[row][col] = value
    }
}

class HabitSheetTest {
    private val google = FakeGoogle()
    private val server = MockWebServer()
    private lateinit var api: GoogleApi
    private val day = LocalDate.of(2026, 12, 1)

    @Before
    fun start() {
        server.dispatcher = google
        server.start()
        api = GoogleApi(
            object : TokenSource {
                private var current = "t1"
                override fun token() = current
                override fun invalidate(token: String) { current = "t2" }
            },
            driveBase = server.url("/drive").toString(),
            sheetsBase = server.url("/sheets").toString()
        )
    }

    @After
    fun stop() = server.shutdown()

    private fun open(knownId: String? = null) = HabitSheet.locate(api, knownId)
    private fun rows(title: String) = google.files[0].tabs.first { it.title == title }.rows

    @Test
    fun `처음에는 만들고 다음부터는 같은 시트를 쓴다`() {
        val sheet = open()
        assertEquals(listOf("습관", "기록", "일기", "봐주기"), google.files[0].tabs.map { it.title })
        assertEquals(sheet.id, open().id)
        assertEquals(1, google.files.size)
    }

    @Test
    fun `휴지통에 넣은 시트는 버리고 새로 만든다`() {
        val old = open().id
        google.files[0].trashed = true
        assertNotEquals(old, open(old).id)
    }

    @Test
    fun `칸을 돌려도 줄은 하나만 쓴다`() {
        val sheet = open()
        sheet.setMark("운동", day, DONE)
        sheet.setMark("운동", day, SKIPPED)
        assertEquals(mapOf(("운동" to day) to SKIPPED), sheet.read().marks)
        sheet.setMark("운동", day, null)
        assertTrue(sheet.read().marks.isEmpty())
        sheet.setMark("운동", day, DONE)
        assertEquals(listOf("2026-12-01", "운동", "V"), rows("기록")[1])
        assertEquals(2, rows("기록").size)
    }

    @Test
    fun `순서를 바꿔도 그 사이 추가된 습관은 남는다`() {
        val sheet = open()
        listOf("가", "나", "다").forEach(sheet::addHabit)
        sheet.reorderHabits(listOf("나", "가"))
        assertEquals(listOf("나", "가", "다"), sheet.read().habits)
    }

    @Test
    fun `이름을 바꾸면 지난 기록도 따라가고 같은 이름은 합쳐진다`() {
        val sheet = open()
        listOf("운동", "독서").forEach(sheet::addHabit)
        sheet.setMark("운동", day, DONE)
        sheet.renameHabit("운동", "독서")
        assertEquals(listOf("독서"), sheet.read().habits)
        assertEquals(mapOf(("독서" to day) to DONE), sheet.read().marks)
    }

    @Test
    fun `습관만 지우면 기록이 남고 기록까지 지우면 없어진다`() {
        val sheet = open()
        listOf("운동", "독서").forEach { sheet.addHabit(it); sheet.setMark(it, day, DONE) }
        sheet.deleteHabit("운동", alsoRecords = false)
        assertEquals(listOf("독서"), sheet.read().habits)
        assertEquals(2, sheet.read().marks.size)
        sheet.deleteHabit("운동", alsoRecords = true)
        assertEquals(setOf("독서" to day), sheet.read().marks.keys)
    }

    @Test
    fun `일기를 적고 고치고 지운다`() {
        val sheet = open()
        sheet.saveJournal(day, "첫 줄")
        sheet.saveJournal(day, "고친 줄\n둘째 줄")
        assertEquals(mapOf(day to "고친 줄\n둘째 줄"), sheet.read().journal)
        sheet.saveJournal(day, "")
        assertTrue(sheet.read().journal.isEmpty())
    }

    @Test
    fun addsRestTabToOldSheetAndKeepsRecords() {
        open().setMark("운동", day, DONE)
        google.files[0].tabs.removeAll { it.title == "봐주기" }
        val sheet = open()
        sheet.setRest(day, true)
        sheet.setRest(day, true)
        assertEquals(setOf(day), sheet.read().rest)
        assertEquals(2, rows("봐주기").size)
        sheet.setRest(day, false)
        assertTrue(sheet.read().rest.isEmpty())
        assertEquals(mapOf(("운동" to day) to DONE), sheet.read().marks)
    }

    @Test
    fun localChangesMatchSheet() {
        val sheet = open()
        var local = SheetData()
        fun both(change: SheetData.() -> SheetData, work: HabitSheet.() -> Unit) {
            local = local.change()
            sheet.work()
            assertEquals(local, sheet.read())
        }
        listOf("가", "나", "다").forEach { both({ withHabit(it) }, { addHabit(it) }) }
        both({ withMark("가", day, DONE) }, { setMark("가", day, DONE) })
        both({ withMark("나", day, SKIPPED) }, { setMark("나", day, SKIPPED) })
        both({ withRest(day, true) }, { setRest(day, true) })
        both({ withJournal(day, "첫\n둘") }, { saveJournal(day, "첫\n둘") })
        both({ reordered(listOf("다", "가")) }, { reorderHabits(listOf("다", "가")) })
        assertEquals(local, SheetData.fromJson(JSONObject(local.toJson().toString())))
        both({ renamed("가", "나") }, { renameHabit("가", "나") })
        both({ without("나", true) }, { deleteHabit("나", true) })
        both({ withJournal(day, "") }, { saveJournal(day, "") })
    }

    @Test
    fun `토큰이 만료되면 새로 받아 한 번 더 보낸다`() {
        val sheet = open()
        google.validToken = "t2"
        sheet.addHabit("운동")
        assertEquals(listOf("운동"), sheet.read().habits)
    }

    @Test
    fun `사람이 고친 날짜 모양도 읽는다`() {
        assertEquals(LocalDate.of(2026, 12, 3), parseSheetDate("2026. 12. 3"))
        assertNull(parseSheetDate("2026-02-30"))
        assertNull(parseSheetDate("날짜"))
    }
}
