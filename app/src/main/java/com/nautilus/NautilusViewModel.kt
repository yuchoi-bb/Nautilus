package com.nautilus

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.api.client.googleapis.extensions.android.gms.auth.GoogleAccountCredential
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.tasks.Tasks
import com.google.api.services.tasks.TasksScopes
import com.tosker.habit.HabitController
import com.tosker.habit.HabitDef
import com.tosker.habit.HabitGridState
import com.tosker.update.UpdateChecker
import com.tosker.update.UpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Google Tasks 목록 하나 */
data class TaskListItem(val id: String, val title: String)

sealed class AuthState {
    object Loading : AuthState()
    object LoggedOut : AuthState()
    data class LoggedIn(val email: String) : AuthState()
}

data class NautilusUiState(
    val authState: AuthState = AuthState.Loading,
    val authError: String? = null,
    val taskLists: List<TaskListItem> = emptyList(),
    val habitGridState: HabitGridState = HabitGridState.Hidden,
    /** 습관 격자 안에서 보여줄 알림 (체크 실패 등) */
    val habitMessage: String? = null,
    /** 설정 화면에서 순서를 바꿀 습관 줄 목록 */
    val habits: List<HabitDef> = emptyList(),
    val habitListId: String? = null,
    val journalListId: String? = null,
    val reminderEnabled: Boolean = true,
    /** 사람에게 보여줄 한 줄 알림 */
    val message: String? = null,
    /** 더 새로운 릴리즈가 있으면 그 정보 */
    val updateInfo: UpdateInfo? = null
)

/**
 * Nautilus는 습관 기록만 하는 앱이다.
 *
 * 격자와 일기의 동작은 전부 shared/ 의 [HabitController]에 있고,
 * 그 파일은 Tosker와 그대로 같이 쓴다. 여기서는 로그인과 목록 선택만 맡는다.
 */
class NautilusViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(NautilusUiState())
    val uiState: StateFlow<NautilusUiState> = _uiState.asStateFlow()

    private var tasksService: Tasks? = null

    private val habits = HabitController(
        context = application,
        scope = viewModelScope,
        service = { tasksService }
        // 습관 쪽 오류는 컨트롤러가 들고 있다가 격자 창 안에서 보여준다.
    )

    init {
        _uiState.update {
            it.copy(
                habitListId = habits.habitListId,
                journalListId = habits.journalListId,
                reminderEnabled = habits.store.loadReminderEnabled()
            )
        }
        viewModelScope.launch {
            habits.state.collect { grid ->
                _uiState.update { it.copy(habitGridState = grid) }
            }
        }
        viewModelScope.launch {
            habits.message.collect { text ->
                _uiState.update { it.copy(habitMessage = text) }
            }
        }
        viewModelScope.launch {
            habits.habits.collect { list ->
                _uiState.update { it.copy(habits = list) }
            }
        }
    }

    // ── 로그인 ───────────────────────────────────────────────────

    fun onSignInSuccess(account: GoogleSignInAccount, context: Context) {
        val credential = GoogleAccountCredential
            .usingOAuth2(context, setOf(TasksScopes.TASKS))
            .also { it.selectedAccount = account.account }

        tasksService = Tasks.Builder(
            NetHttpTransport(),
            GsonFactory.getDefaultInstance(),
            credential
        ).setApplicationName("Nautilus").build()

        _uiState.update {
            it.copy(authState = AuthState.LoggedIn(account.email.orEmpty()), authError = null)
        }
        loadTaskLists()
    }

    fun onSignInFailure(message: String) {
        _uiState.update { it.copy(authState = AuthState.LoggedOut, authError = message) }
    }

    fun setLoggedOut() {
        tasksService = null
        habits.close()
        _uiState.update { NautilusUiState(authState = AuthState.LoggedOut) }
    }

    private fun loadTaskLists() {
        val service = tasksService ?: return
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    service.tasklists().list().execute().items.orEmpty().map {
                        TaskListItem(it.id, it.title.orEmpty())
                    }
                }
            }
            if (result.isSuccess) {
                _uiState.update { it.copy(taskLists = result.getOrThrow()) }
                // 습관 목록이 이미 정해져 있으면 바로 격자를 연다.
                if (!habits.habitListId.isNullOrBlank()) habits.open()
            } else {
                _uiState.update {
                    it.copy(message = result.exceptionOrNull()?.message ?: "목록을 불러오지 못했습니다.")
                }
            }
        }
    }

    // ── 설정 ─────────────────────────────────────────────────────

    fun setHabitList(listId: String?) {
        habits.habitListId = listId
        _uiState.update { it.copy(habitListId = listId) }
        if (!listId.isNullOrBlank()) habits.open()
    }

    fun setJournalList(listId: String?) {
        habits.journalListId = listId
        _uiState.update { it.copy(journalListId = listId) }
        habits.changeMonth(0)
    }

    fun setReminderEnabled(enabled: Boolean) {
        habits.store.saveReminderEnabled(enabled)
        _uiState.update { it.copy(reminderEnabled = enabled) }
    }

    /** GitHub 최신 릴리즈가 지금 버전보다 높으면 업데이트 버튼을 띄운다. */
    fun checkForUpdate(currentVersionName: String) {
        viewModelScope.launch {
            val info = withContext(Dispatchers.IO) {
                runCatching {
                    UpdateChecker.fetchIfUpdateAvailable("yuchoi-bb/Nautilus", currentVersionName)
                }.getOrNull()
            }
            if (info != null) _uiState.update { it.copy(updateInfo = info) }
        }
    }

    fun dismissUpdate() {
        _uiState.update { it.copy(updateInfo = null) }
    }

    fun clearMessage() {
        _uiState.update { it.copy(message = null) }
    }

    // ── 격자 (전부 공용 코드로 넘긴다) ───────────────────────────

    fun openHabitGrid() = habits.open()
    fun changeHabitMonth(delta: Long) = habits.changeMonth(delta)
    fun toggleHabitMark(title: String, date: java.time.LocalDate) = habits.toggle(title, date)
    fun addHabit(title: String) = habits.add(title)
    fun renameHabit(oldTitle: String, newTitle: String) = habits.rename(oldTitle, newTitle)
    fun applyHabitOrder(titles: List<String>) = habits.applyOrder(titles)
    fun refreshHabits() = habits.refreshHabits()
    fun deleteHabit(title: String, alsoRecords: Boolean) = habits.delete(title, alsoRecords)
    fun saveJournal(date: java.time.LocalDate, text: String) = habits.saveJournal(date, text)
    fun saveJournalDraft(date: java.time.LocalDate, text: String) = habits.saveDraft(date, text)
    fun loadJournalDraft(date: java.time.LocalDate): String? = habits.loadDraft(date)
    fun clearHabitMessage() = habits.clearMessage()
}
