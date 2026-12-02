package com.tosker.habit

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import java.util.Calendar

/**
 * 매일 저녁 습관 기록을 알리는 알림.
 *
 * 울릴 시각과 알림 내용은 두 앱이 같고, 눌렀을 때 열 화면과 아이콘만 다르다.
 * 그래서 그 둘만 앱에서 받아 쓴다.
 */
open class HabitReminderScheduler(
    /** 알람을 받을 BroadcastReceiver (앱마다 자기 것을 등록한다) */
    private val receiverClass: Class<out BroadcastReceiver>,
    /** 알림을 눌렀을 때 열 화면 */
    private val activityClass: Class<*>,
    /** 알림에 쓸 작은 아이콘 */
    private val iconRes: Int
) {

    /** 다음 알림을 예약한다. 이미 예약돼 있으면 덮어쓴다. */
    fun schedule(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val triggerAt = nextTriggerMillis()
        val pending = alarmPendingIntent(context)

        // 정확한 알람을 쓸 수 없는 기기에서는 대략적인 시각으로라도 예약한다.
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                alarmManager.canScheduleExactAlarms()

        runCatching {
            if (canExact) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            } else {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            }
        }
    }

    fun cancel(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarmManager.cancel(alarmPendingIntent(context))
    }

    /** 설정에 따라 예약하거나 취소한다. */
    fun apply(context: Context) {
        if (HabitStore(context).loadReminderEnabled()) schedule(context) else cancel(context)
    }

    fun showNotification(context: Context) {
        createChannel(context)

        val openApp = PendingIntent.getActivity(
            context,
            REQUEST_CODE,
            Intent(context, activityClass).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(iconRes)
            .setContentTitle("오늘 기록하셨나요?")
            .setContentText("눌러서 오늘 한 일을 체크하세요.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openApp)
            .build()

        runCatching {
            ContextCompat.getSystemService(context, NotificationManager::class.java)
                ?.notify(NOTIFICATION_ID, notification)
        }
    }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "습관 기록 알림",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply { description = "매일 저녁 습관 기록을 알립니다." }
        ContextCompat.getSystemService(context, NotificationManager::class.java)
            ?.createNotificationChannel(channel)
    }

    private fun alarmPendingIntent(context: Context): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQUEST_CODE,
            Intent(context, receiverClass),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    /** 오늘 시각이 지났으면 내일 같은 시각으로 */
    private fun nextTriggerMillis(): Long {
        val now = Calendar.getInstance()
        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, HOUR)
            set(Calendar.MINUTE, MINUTE)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (next.timeInMillis <= now.timeInMillis) next.add(Calendar.DAY_OF_YEAR, 1)
        return next.timeInMillis
    }

    companion object {
        /** 알림이 울릴 시각 (저녁 8시 3분) */
        const val HOUR = 20
        const val MINUTE = 3

        private const val CHANNEL_ID = "tosker_habit_reminder"
        private const val NOTIFICATION_ID = 2003
        private const val REQUEST_CODE = 2003
    }
}
