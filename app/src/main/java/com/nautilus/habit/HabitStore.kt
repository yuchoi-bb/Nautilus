package com.nautilus.habit

import android.content.Context

/** 기기에 남기는 것들. 기록 원본은 Google 스프레드시트에 있다. */
class HabitStore(context: Context) {

    private val prefs = context.getSharedPreferences("nautilus_settings", Context.MODE_PRIVATE)

    /** 계정마다 쓰는 스프레드시트 */
    fun loadSheetId(email: String): String? = prefs.getString("sheet_id_$email", null)

    fun saveSheetId(email: String, id: String) {
        prefs.edit().putString("sheet_id_$email", id).apply()
    }

    /** 저녁 알림을 켤지 */
    fun loadReminderEnabled(): Boolean = prefs.getBoolean(KEY_REMINDER, true)

    fun saveReminderEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REMINDER, enabled).apply()
    }

    /**
     * 격자를 시트·월 단위로 저장해 둔다.
     * 다음에 열 때 통신을 기다리지 않고 바로 보여주기 위한 것이다.
     */
    fun loadCache(sheetId: String, month: String): String? =
        prefs.getString("grid_${sheetId}_$month", null)

    fun saveCache(sheetId: String, month: String, json: String) {
        prefs.edit().putString("grid_${sheetId}_$month", json).apply()
    }

    /**
     * 한 줄 일기 임시 보관.
     * 저장을 누르지 않고 닫거나 앱이 꺼져도 적던 글이 날아가지 않게 한다.
     * 빈 글을 넣으면 지운다.
     */
    fun loadJournalDraft(date: String): String? =
        prefs.getString("journal_draft_$date", null)?.takeIf { it.isNotBlank() }

    fun saveJournalDraft(date: String, text: String) {
        prefs.edit().apply {
            if (text.isBlank()) remove("journal_draft_$date") else putString("journal_draft_$date", text)
        }.apply()
    }

    private companion object {
        const val KEY_REMINDER = "reminder_enabled"
    }
}
