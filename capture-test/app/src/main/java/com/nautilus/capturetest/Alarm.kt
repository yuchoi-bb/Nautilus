package com.nautilus.capturetest

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

object Alarm {
    private fun fire(context: Context) = PendingIntent.getBroadcast(
        context, 0, Intent(context, AlarmReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun schedule(context: Context, at: Long) {
        val show = PendingIntent.getActivity(
            context, 1, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        // 알람 시계로 등록하면 깊은 절전 중에도 제시간에 울린다.
        context.getSystemService(AlarmManager::class.java)
            .setAlarmClock(AlarmManager.AlarmClockInfo(at, show), fire(context))
    }

    fun cancel(context: Context) =
        context.getSystemService(AlarmManager::class.java).cancel(fire(context))
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        RunLog.add(context, "알람 울림")
        val service = CaptureService.instance
        if (service == null) {
            RunLog.add(context, "실패: 접근성 서비스가 꺼져 있음")
        } else {
            service.startRun()
        }
    }
}
