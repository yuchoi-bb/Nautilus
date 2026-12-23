package com.nautilus

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.nautilus.habit.HabitController
import com.nautilus.habit.HabitDef
import com.nautilus.habit.HabitGridState
import com.nautilus.sheet.AccountTokenSource
import com.nautilus.sheet.GoogleApi
import com.nautilus.update.UpdateChecker
import com.nautilus.update.UpdateInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed class AuthState {
    object Loading : AuthState()
    object LoggedOut : AuthState()
    data class LoggedIn(val email: String) : AuthState()
}

data class NautilusUiState(
    val authState: AuthState = AuthState.Loading,
    val authError: String? = null,
    val habitGridState: HabitGridState = HabitGridState.Hidden,
    /** 습관 격자 안에서 보여줄 알림 (체크 실패 등) */
    val habitMessage: String? = null,
    /** 설정 화면에서 순서를 바꿀 습관 줄 목록 */
    val habits: List<HabitDef> = emptyList(),
    /** 기록이 담긴 Google 스프레드시트 */
    val sheetId: String? = null,
    val reminderEnabled: Boolean = true,
    /** 더 새로운 릴리즈가 있으면 그 정보 */
    val updateInfo: UpdateInfo? = null
)

/**
 * Nautilus는 습관 기록만 하는 앱이다.
 *
 * 격자와 일기의 동작은 전부 [HabitController]에 있고, 여기서는 로그인만 맡는다.
 */
class NautilusViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(NautilusUiState())
    val uiState: StateFlow<NautilusUiState> = _uiState.asStateFlow()

    private val habits = HabitController(application, viewModelScope)

    init {
        _uiState.update {
            it.copy(reminderEnabled = habits.store.loadReminderEnabled())
        }
        viewModelScope.launch {
            habits.sheetId.collect { id ->
                _uiState.update { it.copy(sheetId = id) }
            }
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

    fun onSignInSuccess(signedIn: GoogleSignInAccount, context: Context) {
        val account = signedIn.account
        if (account == null) {
            onSignInFailure("Google 계정 정보를 받지 못했습니다. 다시 로그인하세요.")
            return
        }
        _uiState.update {
            it.copy(authState = AuthState.LoggedIn(account.name), authError = null)
        }
        habits.signIn(account.name, GoogleApi(AccountTokenSource(context, account)))
    }

    fun onSignInFailure(message: String) {
        _uiState.update { it.copy(authState = AuthState.LoggedOut, authError = message) }
    }

    fun setLoggedOut() {
        habits.signOut()
        _uiState.update {
            it.copy(authState = AuthState.LoggedOut, authError = null)
        }
    }

    // ── 설정 ─────────────────────────────────────────────────────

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

    // ── 격자 (전부 컨트롤러로 넘긴다) ───────────────────────────

    fun changeHabitMonth(delta: Long) = habits.changeMonth(delta)
    fun toggleHabitMark(title: String, date: java.time.LocalDate) = habits.toggle(title, date)
    fun addHabit(title: String) = habits.add(title)
    fun renameHabit(oldTitle: String, newTitle: String) = habits.rename(oldTitle, newTitle)
    fun applyHabitOrder(titles: List<String>) = habits.applyOrder(titles)
    fun deleteHabit(title: String, alsoRecords: Boolean) = habits.delete(title, alsoRecords)
    fun saveJournal(date: java.time.LocalDate, text: String) = habits.saveJournal(date, text)
    fun saveJournalDraft(date: java.time.LocalDate, text: String) = habits.saveDraft(date, text)
    fun loadJournalDraft(date: java.time.LocalDate): String? = habits.loadDraft(date)
    fun clearHabitMessage() = habits.clearMessage()
}
