package com.tosker.habit

import android.content.Context

/**
 * 습관 기록이 기기에 남기는 것들.
 *
 * Tosker의 SettingsStore와 같은 파일·같은 키를 쓴다.
 * 그래서 Tosker 안에서는 두 곳이 늘 같은 값을 본다.
 * Nautilus에서는 앱이 다르니 자기만의 파일이 된다.
 */
class HabitStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** 습관을 담아 둔 Google Tasks 목록 */
    fun loadHabitListId(): String? =
        prefs.getString(KEY_HABIT_LIST, null)?.takeIf { it.isNotBlank() }

    fun saveHabitListId(listId: String?) {
        prefs.edit().apply {
            if (listId.isNullOrBlank()) remove(KEY_HABIT_LIST) else putString(KEY_HABIT_LIST, listId)
        }.apply()
    }

    /** 한 줄 일기를 담아 둔 Google Tasks 목록 */
    fun loadJournalListId(): String? =
        prefs.getString(KEY_JOURNAL_LIST, null)?.takeIf { it.isNotBlank() }

    fun saveJournalListId(listId: String?) {
        prefs.edit().apply {
            if (listId.isNullOrBlank()) remove(KEY_JOURNAL_LIST) else putString(KEY_JOURNAL_LIST, listId)
        }.apply()
    }

    /** 저녁 알림을 켤지 */
    fun loadReminderEnabled(): Boolean = prefs.getBoolean(KEY_REMINDER, true)

    fun saveReminderEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REMINDER, enabled).apply()
    }

    /**
     * 격자를 목록·월 단위로 저장해 둔다.
     * 다음에 열 때 통신을 기다리지 않고 바로 보여주기 위한 것이다.
     */
    fun loadCache(listId: String, month: String): String? =
        prefs.getString(cacheKey(listId, month), null)

    fun saveCache(listId: String, month: String, json: String) {
        prefs.edit().putString(cacheKey(listId, month), json).apply()
    }

    /**
     * 한 줄 일기 임시 보관.
     * 저장을 누르지 않고 닫거나 앱이 꺼져도 적던 글이 날아가지 않게 한다.
     * 빈 글을 넣으면 지운다.
     */
    fun loadJournalDraft(date: String): String? =
        prefs.getString(draftKey(date), null)?.takeIf { it.isNotBlank() }

    fun saveJournalDraft(date: String, text: String) {
        prefs.edit().apply {
            if (text.isBlank()) remove(draftKey(date)) else putString(draftKey(date), text)
        }.apply()
    }

    private fun cacheKey(listId: String, month: String) = "habit_cache2_${listId}_$month"
    private fun draftKey(date: String) = "journal_draft_$date"

    companion object {
        const val PREFS = "tosker_settings"
        const val KEY_HABIT_LIST = "habit_list_id"
        const val KEY_JOURNAL_LIST = "journal_list_id"
        const val KEY_REMINDER = "reminder_enabled"
    }
}
