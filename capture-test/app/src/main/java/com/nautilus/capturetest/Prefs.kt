package com.nautilus.capturetest

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var targetPackage: String
        get() = sp.getString("pkg", "")!!
        set(v) = sp.edit().putString("pkg", v).apply()

    /** 한 줄에 버튼 하나. 위에서부터 차례로 누른다. */
    var buttons: String
        get() = sp.getString("buttons", "")!!
        set(v) = sp.edit().putString("buttons", v).apply()

    var folder: String
        get() = sp.getString("folder", "CaptureTest")!!
        set(v) = sp.edit().putString("folder", v).apply()

    var maxShots: Int
        get() = sp.getInt("maxShots", 10)
        set(v) = sp.edit().putInt("maxShots", v.coerceIn(1, 50)).apply()

    var loadWaitSec: Int
        get() = sp.getInt("loadWait", 5)
        set(v) = sp.edit().putInt("loadWait", v.coerceIn(1, 60)).apply()

    var delayMin: Int
        get() = sp.getInt("delayMin", 1)
        set(v) = sp.edit().putInt("delayMin", v.coerceIn(1, 1440)).apply()
}

/** 덮개를 덮은 채 돌린 결과를 나중에 볼 수 있도록 파일에 남긴다. */
object RunLog {
    private fun file(context: Context) = File(context.filesDir, "run.log")

    @Synchronized
    fun add(context: Context, message: String) {
        android.util.Log.i("CaptureTest", message)
        val time = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.KOREA).format(Date())
        file(context).appendText("$time  $message\n")
    }

    @Synchronized
    fun read(context: Context): String = file(context).takeIf { it.exists() }?.readText().orEmpty()

    @Synchronized
    fun clear(context: Context) { file(context).delete() }
}
