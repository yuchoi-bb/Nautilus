package com.nautilus.habit

import android.content.Context
import com.nautilus.sheet.GoogleApi
import com.nautilus.sheet.HabitSheet
import com.nautilus.sheet.SheetData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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

    /** 월간 격자에 보일 한 달 */
    val state: StateFlow<HabitGridState> = _state.asStateFlow()

    private val _data = MutableStateFlow<SheetData?>(null)

    /** 시트에 담긴 것 전부. 아직 못 읽었으면 null. */
    val data: StateFlow<SheetData?> = _data.asStateFlow()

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

    /** 시트에 있다고 확인된 것 */
    private var confirmed: SheetData? = null

    /** 화면에는 이미 반영했지만 시트에는 아직 못 적은 것들. 누른 차례대로다. */
    private val pending = mutableListOf<(SheetData) -> SheetData>()

    private var month = YearMonth.now()
    private var loadError: String? = null

    /** 확인된 것 위에 아직 못 적은 것을 얹어 화면을 만든다. */
    private fun publish() {
        val now = confirmed?.let { base -> pending.fold(base) { data, change -> change(data) } }
        _data.value = now
        _habits.value = now?.habits.orEmpty().map { HabitDef(it) }
        _state.value = when {
            now != null -> HabitGridState.Loaded(
                month = month,
                habits = now.habits.map { HabitDef(it) },
                marks = now.marks.filterKeys { YearMonth.from(it.second) == month },
                journal = now.journal.filterKeys { YearMonth.from(it) == month }
                    .mapValues { (date, text) -> JournalEntry(date, text) },
                rest = now.rest
            )
            loadError != null -> HabitGridState.Error(loadError!!)
            else -> HabitGridState.Loading
        }
    }

    private fun confirm(session: Session, data: SheetData) {
        confirmed = data
        session.sheet?.let { store.saveCache(it.id, data.toJson().toString()) }
        publish()
    }

    fun clearMessage() {
        _message.value = null
    }

    fun signIn(email: String, api: GoogleApi) {
        signOut()
        session = Session(email, api)
        val id = store.loadSheetId(email)
        _sheetId.value = id
        // 저장해 둔 게 있으면 먼저 보여주고, 뒤에서 조용히 새로 읽어 맞춘다.
        confirmed = id?.let { store.loadCache(it) }
            ?.let { runCatching { SheetData.fromJson(JSONObject(it)) }.getOrNull() }
        refresh()
    }

    fun signOut() {
        session = null
        confirmed = null
        pending.clear()
        month = YearMonth.now()
        loadError = null
        _sheetId.value = null
        _message.value = null
        publish()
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

    // ── 읽기 ──────────────────────────────────────────────────────

    /** 시트를 다시 읽는다. */
    fun refresh() {
        val session = session ?: return
        loadError = null
        publish()
        scope.launch {
            val result = withSheet(session) { it.read() }
            if (session !== this@HabitController.session) return@launch
            result.onSuccess {
                _sheetId.value = session.sheet?.id
                confirm(session, it)
            }.onFailure { error ->
                if (confirmed != null) {
                    _message.value = "최신 기록을 불러오지 못해 저장된 내용을 보여줍니다. (${error.message})"
                } else {
                    loadError = error.message ?: "습관 기록을 불러오지 못했습니다."
                    publish()
                }
            }
        }
    }

    /** 월간 격자에서 보는 달을 앞뒤로 옮긴다. 0이면 시트를 다시 읽는다. */
    fun changeMonth(deltaMonths: Long) {
        month = month.plusMonths(deltaMonths)
        if (deltaMonths == 0L) refresh() else publish()
    }

    // ── 고치기 ────────────────────────────────────────────────────

    /**
     * 화면을 먼저 바꾸고([change]) 시트에 적는다([work]).
     * 적지 못하면 그 변경만 빼서 화면을 되돌리고 이유를 알린다.
     */
    private fun edit(
        change: (SheetData) -> SheetData,
        work: (HabitSheet) -> Unit,
        onSaved: () -> Unit = {}
    ) {
        val session = session ?: return
        if (confirmed == null) return
        // 같은 람다가 재사용되어도 서로 다른 항목이 되도록 감싼다.
        val item = object : (SheetData) -> SheetData {
            override fun invoke(data: SheetData) = change(data)
        }
        pending += item
        _message.value = null
        publish()

        scope.launch {
            val result = withSheet(session, work)
            if (session !== this@HabitController.session) return@launch
            pending -= item
            result.onSuccess {
                confirm(session, change(confirmed ?: return@launch))
                onSaved()
            }.onFailure {
                publish()
                _message.value = "저장하지 못했습니다. (${it.message})"
            }
        }
    }

    /** 빈칸 → 한 것(V) → 안 한 것(X) → 빈칸 순으로 돈다. */
    fun toggle(habitTitle: String, date: LocalDate) {
        val next = when (_data.value?.marks?.get(habitTitle to date)) {
            null -> HabitMarkState.DONE
            HabitMarkState.DONE -> HabitMarkState.SKIPPED
            HabitMarkState.SKIPPED -> null // 다시 빈칸으로
        }
        setMark(habitTitle, date, next)
    }

    fun setMark(title: String, date: LocalDate, state: HabitMarkState?) {
        // 아직 오지 않은 날은 기록할 수 없다.
        if (date.isAfter(LocalDate.now())) return
        edit({ it.withMark(title, date, state) }, { it.setMark(title, date, state) })
    }

    /** 이용권을 쓰거나 취소한다. 장수는 화면에서 센다. */
    fun setRest(date: LocalDate, on: Boolean) =
        edit({ it.withRest(date, on) }, { it.setRest(date, on) })

    fun add(title: String) {
        val clean = title.trim()
        if (clean.isNotEmpty()) edit({ it.withHabit(clean) }, { it.addHabit(clean) })
    }

    fun rename(oldTitle: String, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty() || clean == oldTitle) return
        edit({ it.renamed(oldTitle, clean) }, { it.renameHabit(oldTitle, clean) })
    }

    /** 설정에서 화살표로 다 옮긴 다음 "저장"을 눌렀을 때 한 번에 적용한다. */
    fun applyOrder(titles: List<String>) {
        if (titles.isNotEmpty()) edit({ it.reordered(titles) }, { it.reorderHabits(titles) })
    }

    /** 기본은 습관 줄만 지우고 지난 기록은 시트에 남긴다. */
    fun delete(title: String, alsoRecords: Boolean = false) =
        edit({ it.without(title, alsoRecords) }, { it.deleteHabit(title, alsoRecords) })

    // ── 한 줄 일기 ────────────────────────────────────────────────

    /** 저장을 누르지 않고 닫아도 글이 사라지지 않도록 임시로 적어 둔다. */
    fun saveDraft(date: LocalDate, text: String) = store.saveJournalDraft(date.toString(), text)

    fun loadDraft(date: LocalDate): String? = store.loadJournalDraft(date.toString())

    /** 그날의 한 줄 일기를 저장한다. 빈 글로 저장하면 그날 기록을 지운다. */
    fun saveJournal(date: LocalDate, text: String) {
        val clean = text.trim()
        edit({ it.withJournal(date, clean) }, { it.saveJournal(date, clean) }) {
            // 올라갔으니 임시 보관본은 지운다. 그 사이 더 쓴 글이 있으면 남긴다.
            if (loadDraft(date)?.trim() == clean) saveDraft(date, "")
        }
    }
}
