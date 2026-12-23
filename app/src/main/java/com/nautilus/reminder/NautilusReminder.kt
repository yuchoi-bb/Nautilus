package com.nautilus.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.nautilus.MainActivity
import com.nautilus.R
import com.nautilus.habit.HabitReminderScheduler
import com.nautilus.habit.HabitStore

/**
 * Nautilus의 저녁 알림.
 * 시각과 알림 내용은 HabitReminderScheduler에 있고,
 * 여기서는 눌렀을 때 열 화면과 아이콘만 정한다.
 */
object NautilusReminder : HabitReminderScheduler(
    receiverClass = NautilusReminderReceiver::class.java,
    activityClass = MainActivity::class.java,
    iconRes = R.drawable.ic_habit
)

/** 예약된 시각에 알림을 띄우고 다음 날을 다시 예약한다. */
class NautilusReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (HabitStore(context).loadReminderEnabled()) {
            NautilusReminder.showNotification(context)
        }
        // setExact는 1회성이라 매번 다시 걸어야 한다.
        NautilusReminder.apply(context)
    }
}

/** 재부팅하면 예약이 사라지므로 다시 건다. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == Intent.ACTION_BOOT_COMPLETED) NautilusReminder.apply(context)
    }
}
