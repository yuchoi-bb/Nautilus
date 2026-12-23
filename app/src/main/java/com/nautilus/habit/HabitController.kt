package com.nautilus.habit

import android.content.Context
import com.nautilus.sheet.GoogleApi
import com.nautilus.sheet.HabitSheet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth

/**
 * 습관 격자와 한 줄 일기의 동작 전부.
 * 기록은 [HabitSheet](Google 스프레드시트)에 있고, 여기서는 화면 상태를 맡는다.
 */
class HabitController(context: Context, private val scope: CoroutineScope) {

    val store = HabitStore(context)

    private val _state = MutableStateFlow<HabitGridState>(HabitGridState.Hidden)
    val state: StateFlow<HabitGridState> = _state.asStateFlow()

    /**
     * 사람에게 보여줄 알림 한 줄.
     *
     * 격자는 전체 화면 창으로 뜨기 때문에, 그 뒤에 있는 화면에 오류를 띄우면
     * 아무것도 안 보인 채 체크만 되돌아간다. 그래서 여기에 담아 두고
     * 격자 안에서 보여준다.
     */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** 습관 줄 목록(순서 포함). 설정 화면에서도 쓰므로 격자 상태와 따로 든다. */
    private val _habits = MutableStateFlow<List<HabitDef>>(emptyList())
    val habits: StateFlow<List<HabitDef>> = _habits.asStateFlow()

    /** 지금 쓰는 스프레드시트 id. 아직 못 찾았으면 null. */
    private val _sheetId = MutableStateFlow<String?>(null)
    val sheetId: StateFlow<String?> = _sheetId.asStateFlow()

    /** 로그인 한 번에 하나. 로그아웃하면 통째로 버린다. */
    private class Session(val email: String, val api: GoogleApi) {
        var sheet: HabitSheet? = null
    }

    private var session: Session? = null

    /**
     * 시트에 가는 일은 누른 차례대로 하나씩 한다.
     * 같은 칸을 빠르게 두 번 눌렀을 때 줄이 두 개 생기는 일을 막는다.
     */
    private val mutex = Mutex()

    /** 화면을 먼저 바꿀 때마다 오른다. 읽는 사이 바뀌었는지 알아내는 데 쓴다. */
    private var edits = 0

    /** 가장 나중에 연 것만 화면에 올리기 위한 번호 */
    private var openRequest = 0

    fun clearMessage() {
        _message.value = null
    }

    fun signIn(email: String, api: GoogleApi) {
        session = Session(email, api)
        _sheetId.value = store.loadSheetId(email)
        open()
    }

    fun signOut() {
        session = null
        _sheetId.value = null
        _habits.value = emptyList()
        _message.value = null
        _state.value = HabitGridState.Hidden
    }

    /** 시트에 가서 [work]를 한다. 시트가 아직 없으면 이때 만들어진다. */
    private suspend fun <T> withSheet(session: Session, work: (HabitSheet) -> T): Result<T> =
        mutex.withLock {
            withContext(Dispatchers.IO) {
                runCatching {
                    val sheet = session.sheet
                        ?: HabitSheet.locate(session.api, store.loadSheetId(session.email)).also {
                            session.sheet = it
                            store.saveSheetId(session.email, it.id)
                        }
                    work(sheet)
                }
            }
        }

    // ── 열기 ──────────────────────────────────────────────────────

    /** 시트를 읽어 그달 격자를 만든다. */
    fun open(month: YearMonth = YearMonth.now()) {
        val session = session
        if (session == null) {
            _state.value = HabitGridState.Error("로그인이 필요합니다.")
            return
        }
        val request = ++openRequest

        scope.launch {
            // 저장해 둔 게 있으면 먼저 보여주고, 뒤에서 조용히 새로 읽어 맞춘다.
            val cached = store.loadSheetId(session.email)?.let { readCache(it, month) }
            _state.value = cached ?: HabitGridState.Loading
            // 여기서 _habits 까지 덮으면 방금 바꾼 순서가 옛 순서로 되돌아간다.
            if (cached != null && _habits.value.isEmpty()) _habits.value = cached.habits

            while (true) {
                val editsBefore = edits
                val result = withSheet(session) { it.read() }
                if (request != openRequest || session !== this@HabitController.session) return@launch
                // 읽는 사이에 칸을 눌렀으면 읽은 것이 이미 옛것이다. 다시 읽는다.
                if (result.isSuccess && editsBefore != edits) continue

                result.onSuccess { data ->
                    _sheetId.value = session.sheet?.id
                    val loaded = HabitGridState.Loaded(
                        month = month,
                        habits = data.habits.map { HabitDef(it) },
                        marks = data.marks.filterKeys { YearMonth.from(it.second) == month },
                        journal = data.journal
                            .filterKeys { YearMonth.from(it) == month }
                            .mapValues { (date, text) -> JournalEntry(date, text) }
                    )
                    _state.value = loaded
                    _habits.value = loaded.habits
                    writeCache()
                }.onFailure { error ->
                    // 새로 읽기에 실패해도 저장해 둔 게 있으면 그걸 계속 보여준다.
                    if (cached != null) {
                        _message.value = "최신 기록을 불러오지 못해 저장된 내용을 보여줍니다. (${error.message})"
                    } else {
                        _state.value = HabitGridState.Error(
                            error.message ?: "습관 기록을 불러오지 못했습니다."
                        )
                    }
                }
                return@launch
            }
        }
    }

    /** 보는 달을 앞뒤로 옮긴다. 0이면 지금 달을 다시 읽는다. */
    fun changeMonth(deltaMonths: Long) {
        open(loadedMonth().plusMonths(deltaMonths))
    }

    private fun loadedMonth(): YearMonth =
        (_state.value as? HabitGridState.Loaded)?.month ?: YearMonth.now()

    // ── 칸 누르기 ─────────────────────────────────────────────────

    /**
     * 빈칸 → 한 것(V) → 안 한 것(X) → 빈칸 순으로 돈다.
     * 화면을 먼저 바꿔 바로 반응하게 하고, 통신이 실패하면 원래대로 되돌린다.
     */
    fun toggle(habitTitle: String, date: LocalDate) {
        // 아직 오지 않은 날은 기록할 수 없다.
        if (date.isAfter(LocalDate.now())) return
        val loaded = _state.value as? HabitGridState.Loaded ?: return
        val session = session ?: return

        _message.value = null
        val before = loaded.marks[habitTitle to date]
        val next = when (before) {
            null -> HabitMarkState.DONE
            HabitMarkState.DONE -> HabitMarkState.SKIPPED
            HabitMarkState.SKIPPED -> null // 다시 빈칸으로
        }
        edits++
        showMark(habitTitle, date, next)

        scope.launch {
            withSheet(session) { it.setMark(habitTitle, date, next) }.onFailure { error ->
                val current = _state.value as? HabitGridState.Loaded
                // 그 사이 또 눌렀으면 나중 것이 결과를 정하므로 건드리지 않는다.
                if (current != null && current.marks[habitTitle to date] == next) {
                    showMark(habitTitle, date, before)
                }
                _message.value = error.message ?: "기록 변경 실패"
            }
        }
    }

    private fun showMark(title: String, date: LocalDate, mark: HabitMarkState?) {
        val loaded = _state.value as? HabitGridState.Loaded ?: return
        if (YearMonth.from(date) != loaded.month) return
        val key = title to date
        _state.value = loaded.copy(
            marks = if (mark == null) loaded.marks - key else loaded.marks + (key to mark)
        )
        writeCache()
    }

    // ── 습관 추가 / 이름 바꾸기 / 순서 / 지우기 ───────────────────

    fun add(title: String) {
        val clean = title.trim()
        if (clean.isNotEmpty()) changeAndReload("습관 추가 실패") { it.addHabit(clean) }
    }

    fun rename(oldTitle: String, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty() || clean == oldTitle) return
        changeAndReload("이름 변경 실패") { it.renameHabit(oldTitle, clean) }
    }

    /** 설정에서 화살표로 다 옮긴 다음 "저장"을 눌렀을 때 한 번에 적용한다. */
    fun applyOrder(titles: List<String>) {
        if (titles.isNotEmpty()) changeAndReload("순서 저장 실패") { it.reorderHabits(titles) }
    }

    /** 기본은 습관 줄만 지우고 지난 기록은 시트에 남긴다. */
    fun delete(title: String, alsoRecords: Boolean = false) =
        changeAndReload("습관 삭제 실패") { it.deleteHabit(title, alsoRecords) }

    private fun changeAndReload(failMessage: String, work: (HabitSheet) -> Unit) {
        val session = session ?: return
        scope.launch {
            withSheet(session, work)
                .onSuccess {
                    _message.value = null
                    open(loadedMonth())
                }
                .onFailure { _message.value = it.message ?: failMessage }
        }
    }

    // ── 한 줄 일기 ────────────────────────────────────────────────

    /** 저장을 누르지 않고 닫아도 글이 사라지지 않도록 임시로 적어 둔다. */
    fun saveDraft(date: LocalDate, text: String) = store.saveJournalDraft(date.toString(), text)

    fun loadDraft(date: LocalDate): String? = store.loadJournalDraft(date.toString())

    /** 그날의 한 줄 일기를 저장한다. 빈 글로 저장하면 그날 기록을 지운다. */
    fun saveJournal(date: LocalDate, text: String) {
        val session = session ?: return
        val clean = text.trim()

        scope.launch {
            withSheet(session) { it.saveJournal(date, clean) }
                .onFailure { _message.value = it.message ?: "일기 저장 실패" }
                .onSuccess {
                    // 올라갔으니 임시 보관본은 지운다.
                    store.saveJournalDraft(date.toString(), "")
                    edits++
                    val current = _state.value as? HabitGridState.Loaded ?: return@launch
                    if (YearMonth.from(date) != current.month) return@launch
                    _state.value = current.copy(
                        journal = if (clean.isEmpty()) current.journal - date
                        else current.journal + (date to JournalEntry(date, clean))
                    )
                    writeCache()
                }
        }
    }

    // ── 기기에 저장해 두기 ────────────────────────────────────────

    private fun writeCache() {
        val loaded = _state.value as? HabitGridState.Loaded ?: return
        val id = _sheetId.value ?: return
        val obj = JSONObject()
            .put("habits", JSONArray(loaded.habits.map { it.title }))
            .put("marks", JSONArray(loaded.marks.map { (key, mark) ->
                JSONObject().put("t", key.first).put("d", key.second.toString()).put("s", mark.name)
            }))
            .put("journal", JSONArray(loaded.journal.values.map {
                JSONObject().put("d", it.date.toString()).put("x", it.text)
            }))
        store.saveCache(id, loaded.month.toString(), obj.toString())
    }

    /** 기기에 저장해 둔 격자를 읽어온다. 없거나 깨졌으면 null. */
    private fun readCache(id: String, month: YearMonth): HabitGridState.Loaded? =
        runCatching {
            val obj = JSONObject(store.loadCache(id, month.toString()) ?: return null)
            val habits = obj.getJSONArray("habits")
            HabitGridState.Loaded(
                month = month,
                habits = List(habits.length()) { HabitDef(habits.getString(it)) },
                marks = obj.getJSONArray("marks").objects().associate {
                    (it.getString("t") to LocalDate.parse(it.getString("d"))) to
                        HabitMarkState.valueOf(it.getString("s"))
                },
                journal = obj.getJSONArray("journal").objects().associate {
                    val date = LocalDate.parse(it.getString("d"))
                    date to JournalEntry(date, it.getString("x"))
                }
            )
        }.getOrNull()

    private fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }
}
