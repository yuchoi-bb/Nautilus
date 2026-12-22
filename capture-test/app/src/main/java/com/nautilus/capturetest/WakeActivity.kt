package com.nautilus.capturetest

import android.app.Activity
import android.app.KeyguardManager
import android.os.Bundle
import android.view.WindowManager

class WakeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // 밀어서 잠금이면 바로 풀린다. PIN·패턴이면 풀리지 않는다.
        getSystemService(KeyguardManager::class.java).requestDismissKeyguard(this, null)
    }

    override fun onDestroy() {
        if (current === this) current = null
        super.onDestroy()
    }

    companion object {
        @Volatile private var current: WakeActivity? = null
        fun close() { current?.let { a -> a.runOnUiThread { a.finish() } } }
    }
}
