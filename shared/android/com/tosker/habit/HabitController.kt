package com.tosker.habit

import android.content.Context
import com.google.api.services.tasks.Tasks
import com.google.api.services.tasks.model.Task
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth

/**
 * 습관 격자와 한 줄 일기의 동작 전부.
 *
 * Google Tasks 목록 하나를 습관 기록으로 쓴다.
 *  - 습관  = 그 목록에 있는 할일 제목(중복 제거)
 *  - 한 것(V) = 완료 + 그 날짜
 *  - 안 한 것(X) = 미완료 + 메모에 [SKIP_MARKER]
 *  - 빈칸 = 기록 없음
 *
 * 화면이나 ViewModel에 기대지 않으므로 Tosker와 Nautilus가 그대로 같이 쓴다.
 *
 * @param service 로그인된 Tasks 서비스를 돌려준다. 로그인 전이면 null.
 * @param onError 사람에게 보여줄 오류 문구. 앱마다 보여주는 방법이 달라 밖으로 넘긴다.
 */
class HabitController(
    context: Context,
    private val scope: CoroutineScope,
    private val service: () -> Tasks?,
    private val onError: (String) -> Unit = {}
) {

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

    /**
     * 습관 줄 목록(순서 포함).
     *
     * 격자를 열지 않아도 설정 화면에서 순서를 바꿀 수 있어야 하므로
     * 격자 상태와 따로 들고 있는다.
     */
    private val _habits = MutableStateFlow<List<HabitDef>>(emptyList())
    val habits: StateFlow<List<HabitDef>> = _habits.asStateFlow()

    fun clearMessage() {
        _message.value = null
    }

    /** 오류를 격자 안에 띄우고, 앱이 따로 처리할 것이 있으면 그쪽에도 알린다. */
    private fun report(text: String) {
        _message.value = text
        onError(text)
    }

    var habitListId: String?
        get() = store.loadHabitListId()
        set(value) = store.saveHabitListId(value)

    var journalListId: String?
        get() = store.loadJournalListId()
        set(value) = store.saveJournalListId(value)

    // ── 열기 / 닫기 ───────────────────────────────────────────────

    /** 습관 목록을 읽어 그달 격자를 만든다. */
    fun open(month: YearMonth = YearMonth.now()) {
        val listId = habitListId
        val tasks = service()
        if (listId.isNullOrBlank()) {
            _state.value = HabitGridState.Error("설정에서 습관 목록을 먼저 지정하세요.")
            return
        }
        if (tasks == null) {
            _state.value = HabitGridState.Error("로그인이 필요합니다.")
            return
        }

        scope.launch {
            // 저장해 둔 게 있으면 먼저 보여주고, 뒤에서 조용히 새로 읽어 맞춘다.
            val cached = readCache(listId, month)
            _state.value = cached ?: HabitGridState.Loading
            // 저장해 둔 것은 격자를 바로 보여주는 데만 쓴다.
            // 여기서 _habits 까지 덮으면 방금 바꾼 순서가 옛 순서로 되돌아간다.
            if (cached != null && _habits.value.isEmpty()) _habits.value = cached.habits

            val journalId = journalListId
            val result = withContext(Dispatchers.IO) {
                runCatching { buildGrid(tasks, listId, journalId, month) }
            }

            when {
                result.isSuccess -> {
                    val loaded = result.getOrThrow()
                    _state.value = loaded
                    _habits.value = loaded.habits
                    writeCache(listId)
                    _message.value = null
                }
                // 새로 읽기에 실패해도 저장해 둔 게 있으면 그걸 계속 보여준다.
                cached != null ->
                    report("최신 기록을 불러오지 못해 저장된 내용을 보여줍니다.")
                else -> _state.value = HabitGridState.Error(
                    result.exceptionOrNull()?.message ?: "습관 기록을 불러오지 못했습니다."
                )
            }
        }
    }

    fun close() {
        _state.value = HabitGridState.Hidden
    }

    /** 보는 달을 앞뒤로 옮긴다. 0이면 지금 달을 다시 읽는다. */
    fun changeMonth(deltaMonths: Long) {
        val current = _state.value as? HabitGridState.Loaded ?: return
        open(current.month.plusMonths(deltaMonths))
    }

    private fun loadedMonth(): YearMonth =
        (_state.value as? HabitGridState.Loaded)?.month ?: YearMonth.now()

    // ── 격자 읽기 ─────────────────────────────────────────────────

    private fun buildGrid(
        tasks: Tasks,
        listId: String,
        journalId: String?,
        month: YearMonth
    ): HabitGridState.Loaded {
        val all = readAll(tasks, listId)
        // 돌려받은 차례 = 목록에 보이는 순서
        val apiOrder = all.withIndex().associate { (i, task) -> task.id to i }

        // 습관 = 이 목록에 있는 모든 할일의 제목(중복 제거).
        // 완료/미완료, 날짜 유무를 가리지 않는다.
        val habits = all
            .mapNotNull { task ->
                val title = task.title?.trim().orEmpty()
                if (title.isBlank()) null else title to task
            }
            .groupBy({ it.first }, { it.second })
            .map { (title, group) ->
                // 지울 때 쓸 "정의" 할일(날짜 없는 미완료)이 있으면 그 id를 든다.
                val definition = group.firstOrNull {
                    it.status != "completed" && it.due.isNullOrBlank()
                }
                definition to HabitDef(definition?.id ?: group.first().id.orEmpty(), title)
            }
            // 줄 순서가 열 때마다 바뀌지 않도록 못박는다.
            //
            // Tasks API는 목록을 이미 position 순서로 돌려준다. 그래서 position
            // 문자열을 직접 비교하지 않고 돌려받은 차례를 그대로 쓴다.
            // (문자열 비교는 자릿수가 다르면 "9..." 가 "10..." 보다 뒤로 가서
            //  순서를 바꿔도 그대로인 것처럼 보일 수 있다.)
            // 정의 할일이 없는 것은 뒤에 이름순으로 둔다.
            .sortedWith(
                compareBy(
                    { if (it.first == null) 1 else 0 },
                    { it.first?.let { task -> apiOrder[task.id] } ?: Int.MAX_VALUE },
                    { it.second.title }
                )
            )
            .map { it.second }

        // 날짜가 붙은 할일만 그달의 기록으로 본다.
        // 같은 이름·같은 날짜가 여러 개면 완료(V)를 우선한다.
        val marks = mutableMapOf<Pair<String, LocalDate>, HabitMark>()
        all.forEach { task ->
            val id = task.id ?: return@forEach
            val title = task.title?.trim().orEmpty()
            if (title.isBlank()) return@forEach
            val date = parseDueDate(task.due) ?: return@forEach
            if (YearMonth.from(date) != month) return@forEach

            val markState = when {
                task.status == "completed" -> HabitMarkState.DONE
                task.notes?.contains(SKIP_MARKER) == true -> HabitMarkState.SKIPPED
                else -> return@forEach
            }

            val key = title to date
            if (marks[key]?.state == HabitMarkState.DONE) return@forEach
            marks[key] = HabitMark(id, markState)
        }

        // 일기 목록이 지정돼 있으면 그달 한 줄 일기도 함께 읽는다.
        val journal = if (journalId.isNullOrBlank()) {
            emptyMap()
        } else {
            buildMap {
                readAll(tasks, journalId, limit = 500).forEach { task ->
                    val id = task.id ?: return@forEach
                    val text = task.title?.trim().orEmpty()
                    if (text.isBlank()) return@forEach
                    val date = parseDueDate(task.due) ?: return@forEach
                    if (YearMonth.from(date) != month) return@forEach
                    put(date, JournalEntry(id, date, text))
                }
            }
        }

        return HabitGridState.Loaded(month, habits, marks, journal)
    }

    /** 그 날짜의 할일만 읽는다. 날짜가 없는 할일(습관 정의)은 들어오지 않는다. */
    private fun readDay(tasks: Tasks, listId: String, date: LocalDate): List<Task> =
        tasks.tasks().list(listId)
            .setShowCompleted(true)
            .setShowHidden(true)
            .setDueMin(date.toTaskStamp())
            .setDueMax(date.plusDays(1).toTaskStamp())
            .setMaxResults(100)
            .execute()
            .items.orEmpty()
            // dueMax 는 경계를 포함할 수 있으므로 날짜를 한 번 더 확인한다.
            .filter { parseDueDate(it.due) == date }

    /** 목록의 할일을 끝까지(또는 [limit]까지) 읽는다. */
    private fun readAll(tasks: Tasks, listId: String, limit: Int = 1000): List<Task> {
        val all = mutableListOf<Task>()
        var pageToken: String? = null
        do {
            val response = tasks.tasks().list(listId)
                .setShowCompleted(true)
                .setShowHidden(true)
                .setPageToken(pageToken)
                .execute()
            all += response.items.orEmpty()
            pageToken = response.nextPageToken
        } while (!pageToken.isNullOrBlank() && all.size < limit)
        return all
    }

    // ── 칸 누르기 ─────────────────────────────────────────────────

    /**
     * 빈칸 → 한 것(V) → 안 한 것(X) → 빈칸 순으로 돈다.
     * 화면을 먼저 바꿔 바로 반응하게 하고, 통신이 실패하면 원래대로 되돌린다.
     *
     * 칸 하나는 (습관 이름, 날짜) 하나를 뜻한다. 그런데 Google Tasks에는
     * 같은 이름·같은 날짜의 할일이 여럿 있을 수 있다(단축버튼으로 찍은 것 등).
     * 그래서 기억해 둔 id 하나만 고치지 않고, 그 날짜의 같은 이름을 모두 찾아
     * 한꺼번에 맞춘다. 서버에 아직 안 올라간 기록(임시 id)도 이렇게 하면
     * 잘못된 id로 요청하는 일이 없다.
     */
    fun toggle(habitTitle: String, date: LocalDate) {
        // 아직 오지 않은 날은 기록할 수 없다.
        if (date.isAfter(LocalDate.now())) return
        val loaded = _state.value as? HabitGridState.Loaded ?: return
        val listId = habitListId ?: return
        val tasks = service() ?: return

        _message.value = null
        val key = habitTitle to date
        val before = loaded.marks[key]
        val next = when (before?.state) {
            null -> HabitMarkState.DONE
            HabitMarkState.DONE -> HabitMarkState.SKIPPED
            HabitMarkState.SKIPPED -> null // 다시 빈칸으로
        }

        val optimistic = loaded.marks.toMutableMap().apply {
            if (next == null) remove(key)
            else put(key, HabitMark(before?.taskId ?: PENDING_MARK, next))
        }
        _state.value = loaded.copy(marks = optimistic)
        writeCache(listId)

        scope.launch {
            val stamp = date.toTaskStamp()
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    // 그 칸에 해당하는 할일만 서버에서 다시 찾는다.
                    // 목록 전체를 읽으면 기록이 쌓일수록 한 번 누를 때마다
                    // 몇 초씩 걸리고, 그 사이 실패하면 체크가 되돌아간다.
                    val matching = readDay(tasks, listId, date).filter {
                        it.title?.trim() == habitTitle
                    }

                    when {
                        // 빈칸으로 — 그 날짜의 같은 이름을 모두 지운다.
                        next == null -> {
                            matching.forEach { task ->
                                task.id?.let { tasks.tasks().delete(listId, it).execute() }
                            }
                            null
                        }
                        // 아무것도 없으면 새로 만든다.
                        matching.isEmpty() -> tasks.tasks().insert(
                            listId,
                            Task().apply {
                                title = habitTitle
                                due = stamp
                                applyMark(next, stamp)
                            }
                        ).execute().id
                        // 있는 것들을 모두 같은 상태로 맞춘다.
                        // 하나라도 다른 상태로 남아 있으면 다시 읽을 때 되돌아 보인다.
                        else -> {
                            matching.forEach { task ->
                                val id = task.id ?: return@forEach
                                tasks.tasks().patch(
                                    listId,
                                    id,
                                    Task().apply { applyMark(next, stamp) }
                                ).execute()
                            }
                            matching.first().id
                        }
                    }
                }
            }

            val current = _state.value as? HabitGridState.Loaded
            if (current != null) {
                val fixed = current.marks.toMutableMap()
                if (result.isSuccess) {
                    val id = result.getOrNull()
                    if (next != null && id != null) fixed[key] = HabitMark(id, next)
                } else {
                    // 실패하면 원래 상태로 되돌린다.
                    if (before != null) fixed[key] = before else fixed.remove(key)
                }
                _state.value = current.copy(marks = fixed)
            }
            if (result.isFailure) {
                report(result.exceptionOrNull()?.message ?: "기록 변경 실패")
            }
            writeCache(listId)
        }
    }

    /** 할일 하나를 "한 것(V)" 또는 "안 한 것(X)" 모양으로 맞춘다. */
    private fun Task.applyMark(mark: HabitMarkState, stamp: String) {
        if (mark == HabitMarkState.DONE) {
            status = "completed"
            completed = stamp
            notes = ""
        } else {
            // Google Tasks에는 '건너뜀'이 없으므로 메모의 표시로 구분한다.
            status = "needsAction"
            completed = null
            notes = SKIP_MARKER
        }
    }

    // ── 습관 추가 / 이름 바꾸기 / 지우기 ──────────────────────────

    /** 습관을 새로 만든다(마감일 없는 미완료 할일). */
    fun add(title: String) {
        val clean = title.trim()
        if (clean.isBlank()) return
        val listId = habitListId ?: return
        val tasks = service() ?: return
        val month = loadedMonth()

        runAndReload(month, "습관 추가 실패") {
            tasks.tasks().insert(listId, Task().apply { this.title = clean }).execute()
        }
    }

    /**
     * 습관 이름을 바꾼다.
     * 습관은 "제목"으로 기록과 이어져 있어서, 정의뿐 아니라
     * 그 제목으로 남은 지난 기록까지 전부 같이 바꿔야 매칭이 유지된다.
     * 이미 [newTitle] 줄이 따로 있으면 두 줄이 하나로 합쳐진다.
     */
    fun rename(oldTitle: String, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isBlank() || clean == oldTitle) return
        val listId = habitListId ?: return
        val tasks = service() ?: return
        val month = loadedMonth()

        runAndReload(month, "이름 변경 실패") {
            readAll(tasks, listId)
                .filter { it.title?.trim() == oldTitle }
                .forEach { task ->
                    task.id?.let { id ->
                        tasks.tasks().patch(listId, id, Task().apply { title = clean }).execute()
                    }
                }
        }
    }

    /**
     * 습관 줄을 위아래로 옮긴다.
     *
     * 순서는 Google Tasks 목록의 순서(position)를 그대로 따르므로,
     * 여기서 옮기면 Tasks 앱에서도 같은 순서가 된다.
     * 옮기려는 습관에 "정의" 할일(날짜 없는 미완료)이 없으면 하나 만든다.
     * 그것이 곧 순서를 가지는 항목이기 때문이다.
     */
    fun move(title: String, up: Boolean) {
        val listId = habitListId ?: return
        val tasks = service() ?: return

        val current = _habits.value
        val index = current.indexOfFirst { it.title == title }
        if (index < 0) return
        val target = if (up) index - 1 else index + 1
        if (target !in current.indices) return

        // 화면을 먼저 바꿔 바로 반응하게 한다.
        val reordered = current.toMutableList().apply { add(target, removeAt(index)) }
        _habits.value = reordered
        (_state.value as? HabitGridState.Loaded)?.let { loaded ->
            _state.value = loaded.copy(habits = reordered)
        }

        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val all = readAll(tasks, listId)
                    fun definitionOf(name: String): Task? = all.firstOrNull {
                        it.title?.trim() == name &&
                                it.status != "completed" && it.due.isNullOrBlank()
                    }

                    val moving = definitionOf(title)
                        ?: tasks.tasks()
                            .insert(listId, Task().apply { this.title = title })
                            .execute()

                    // 새 순서에서 앞에 오는 것들 중, 순서를 가진 가장 가까운 것 뒤로 보낸다.
                    val previous = (target - 1 downTo 0)
                        .asSequence()
                        .mapNotNull { definitionOf(reordered[it].title) }
                        .firstOrNull()

                    tasks.tasks().move(listId, moving.id)
                        .apply { if (previous?.id != null) setPrevious(previous.id) }
                        .execute()
                }
            }

            if (result.isFailure) {
                report(result.exceptionOrNull()?.message ?: "순서 변경 실패")
            }
            // 서버 순서를 다시 읽어 맞춘다.
            // open() 을 쓰면 저장해 둔 옛 격자를 거쳐 가느라 순서가 한 번
            // 되돌아갔다 오므로, 목록만 다시 읽는다.
            refreshHabits()
        }
    }

    /**
     * 격자를 열지 않고 습관 목록만 읽어 온다.
     * 설정 화면에서 순서를 보여줄 때 쓴다.
     */
    fun refreshHabits() {
        val listId = habitListId ?: return
        val tasks = service() ?: return
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { buildGrid(tasks, listId, null, YearMonth.now()).habits }
            }
            result.onSuccess { list ->
                _habits.value = list
                (_state.value as? HabitGridState.Loaded)?.let { loaded ->
                    _state.value = loaded.copy(habits = list)
                    habitListId?.let { writeCache(it) }
                }
            }
        }
    }

    /**
     * 습관 한 줄을 지운다.
     * 기본은 정의만 지우고 지난 기록은 남긴다.
     * [alsoRecords]가 true면 그 제목의 기록까지 전부 지운다.
     */
    fun delete(title: String, alsoRecords: Boolean = false) {
        val listId = habitListId ?: return
        val tasks = service() ?: return
        val month = loadedMonth()

        runAndReload(month, "습관 삭제 실패") {
            readAll(tasks, listId)
                .filter { it.title?.trim() == title && (alsoRecords || it.status != "completed") }
                .forEach { task ->
                    task.id?.let { tasks.tasks().delete(listId, it).execute() }
                }
        }
    }

    /** 통신을 한 뒤 격자를 다시 읽는다. 실패하면 문구만 알린다. */
    private fun runAndReload(month: YearMonth, failMessage: String, work: () -> Unit) {
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { work() } }
            if (result.isSuccess) open(month)
            else report(result.exceptionOrNull()?.message ?: failMessage)
        }
    }

    // ── 한 줄 일기 ────────────────────────────────────────────────

    /** 저장을 누르지 않고 닫아도 글이 사라지지 않도록 임시로 적어 둔다. */
    fun saveDraft(date: LocalDate, text: String) = store.saveJournalDraft(date.toString(), text)

    fun loadDraft(date: LocalDate): String? = store.loadJournalDraft(date.toString())

    /**
     * 그날의 한 줄 일기를 저장한다.
     * 이미 그 날짜 글이 있으면 내용을 바꾸고, 없으면 새로 만든다.
     * 빈 글로 저장하면 그날 기록을 지운다.
     */
    fun saveJournal(date: LocalDate, text: String) {
        val listId = journalListId ?: return
        val tasks = service() ?: return
        val loaded = _state.value as? HabitGridState.Loaded ?: return
        val existing = loaded.journal[date]
        val clean = text.trim()

        scope.launch {
            val stamp = date.toTaskStamp()
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    when {
                        clean.isBlank() && existing != null -> {
                            tasks.tasks().delete(listId, existing.taskId).execute()
                            null
                        }
                        clean.isBlank() -> null
                        existing != null -> {
                            tasks.tasks()
                                .patch(listId, existing.taskId, Task().apply { title = clean })
                                .execute()
                            existing.taskId
                        }
                        else -> tasks.tasks().insert(
                            listId,
                            Task().apply {
                                title = clean
                                due = stamp
                            }
                        ).execute().id
                    }
                }
            }

            if (result.isFailure) {
                report(result.exceptionOrNull()?.message ?: "일기 저장 실패")
                return@launch
            }

            // 올라갔으니 임시 보관본은 지운다.
            store.saveJournalDraft(date.toString(), "")
            val current = _state.value as? HabitGridState.Loaded ?: return@launch
            val next = current.journal.toMutableMap()
            val newId = result.getOrNull()
            if (clean.isBlank() || newId == null) next.remove(date)
            else next[date] = JournalEntry(newId, date, clean)
            _state.value = current.copy(journal = next)
        }
    }

    // ── 기기에 저장해 두기 ────────────────────────────────────────

    private fun writeCache(listId: String) {
        val loaded = _state.value as? HabitGridState.Loaded ?: return
        runCatching {
            val obj = JSONObject()
            obj.put("habits", JSONArray().apply {
                loaded.habits.forEach { put(JSONObject().put("id", it.taskId).put("t", it.title)) }
            })
            obj.put("marks", JSONArray().apply {
                // 아직 서버에 안 올라간 기록(임시 id)은 저장하지 않는다.
                // 저장해 두면 다음에 열 때 그 id로 요청해 400이 난다.
                loaded.marks.filterValues { it.taskId != PENDING_MARK }.forEach { (key, mark) ->
                    put(
                        JSONObject()
                            .put("t", key.first)
                            .put("d", key.second.toString())
                            .put("id", mark.taskId)
                            .put("s", mark.state.name)
                    )
                }
            })
            obj.put("journal", JSONArray().apply {
                loaded.journal.values.forEach {
                    put(
                        JSONObject().put("id", it.taskId)
                            .put("d", it.date.toString())
                            .put("x", it.text)
                    )
                }
            })
            store.saveCache(listId, loaded.month.toString(), obj.toString())
        }
    }

    /** 기기에 저장해 둔 격자를 읽어온다. 없거나 깨졌으면 null. */
    private fun readCache(listId: String, month: YearMonth): HabitGridState.Loaded? =
        runCatching {
            val raw = store.loadCache(listId, month.toString()) ?: return null
            val obj = JSONObject(raw)

            val habitsArr = obj.getJSONArray("habits")
            val habits = (0 until habitsArr.length()).map { i ->
                val o = habitsArr.getJSONObject(i)
                HabitDef(o.getString("id"), o.getString("t"))
            }

            val marksArr = obj.getJSONArray("marks")
            val marks = buildMap {
                for (i in 0 until marksArr.length()) {
                    val o = marksArr.getJSONObject(i)
                    put(
                        o.getString("t") to LocalDate.parse(o.getString("d")),
                        HabitMark(o.getString("id"), HabitMarkState.valueOf(o.getString("s")))
                    )
                }
            }

            val journalArr = obj.optJSONArray("journal") ?: JSONArray()
            val journal = buildMap {
                for (i in 0 until journalArr.length()) {
                    val o = journalArr.getJSONObject(i)
                    val date = LocalDate.parse(o.getString("d"))
                    put(date, JournalEntry(o.getString("id"), date, o.getString("x")))
                }
            }

            HabitGridState.Loaded(month, habits, marks, journal)
        }.getOrNull()
}
