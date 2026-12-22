package com.nautilus.capturetest

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var status: TextView
    private lateinit var target: TextView
    private lateinit var logView: TextView
    private lateinit var buttons: EditText
    private lateinit var folder: EditText
    private lateinit var maxShots: EditText
    private lateinit var loadWait: EditText
    private lateinit var delay: EditText

    private val handler = Handler(Looper.getMainLooper())
    private val refresh = object : Runnable {
        override fun run() {
            showState()
            handler.postDelayed(this, 1000)
        }
    }

    @SuppressLint("BatteryLife") // 직접 설치해 쓰는 앱이라 스토어 정책과 무관하다
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        fun <T : View> add(view: T): T = view.also { root.addView(it) }
        fun label(text: String) = add(TextView(this).apply { this.text = text; setPadding(0, pad, 0, 0) })
        fun button(text: String, onClick: () -> Unit) =
            add(Button(this).apply { this.text = text; isAllCaps = false; setOnClickListener { onClick() } })
        fun field(title: String, value: String, type: Int): EditText {
            label(title)
            return add(EditText(this).apply { inputType = type; setText(value) })
        }

        label("1. 준비")
        status = add(TextView(this))
        button("접근성 설정 열기") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        button("배터리 최적화에서 빼기") {
            startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
            )
        }

        label("2. 무엇을 할지")
        target = add(TextView(this))
        button("대상 앱 고르기") { pickApp() }
        val number = InputType.TYPE_CLASS_NUMBER
        val text = InputType.TYPE_CLASS_TEXT
        buttons = field(
            "누를 버튼에 적힌 글자 (한 줄에 하나씩, 위부터 차례로. 비우면 안 누름)",
            prefs.buttons, text or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        )
        loadWait = field("앱 실행·버튼 누른 뒤 기다릴 시간(초)", "${prefs.loadWaitSec}", number)
        maxShots = field("최대 캡처 장수 (1~50)", "${prefs.maxShots}", number)
        folder = field("저장 폴더 (Pictures 아래)", prefs.folder, text)

        label("3. 실행")
        button("지금 바로 실행") { if (ready()) CaptureService.instance?.startRun() }
        delay = field("몇 분 뒤에 실행할지", "${prefs.delayMin}", number)
        button("예약 (누른 뒤 덮개를 덮으세요)") {
            if (ready()) {
                val at = System.currentTimeMillis() + prefs.delayMin * 60_000L
                Alarm.schedule(this, at)
                val time = SimpleDateFormat("HH:mm:ss", Locale.KOREA).format(Date(at))
                RunLog.add(this, "예약함: $time")
                toast("$time 에 실행합니다")
            }
        }
        button("예약 취소") { Alarm.cancel(this); RunLog.add(this, "예약 취소함") }

        label("4. 실행 기록")
        button("기록 지우기") { RunLog.clear(this) }
        logView = add(TextView(this).apply { setTextIsSelectable(true); textSize = 13f })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() { super.onResume(); handler.post(refresh) }

    override fun onPause() {
        handler.removeCallbacks(refresh)
        saveFields()
        super.onPause()
    }

    private fun showState() {
        fun mark(ok: Boolean) = if (ok) "✅" else "❌"
        val battery = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        val secure = getSystemService(KeyguardManager::class.java).isDeviceSecure
        status.text = listOf(
            "${mark(CaptureService.instance != null)} 접근성 서비스",
            "${mark(battery)} 배터리 최적화 제외",
            "${mark(!secure)} 화면 잠금 " + if (secure) "PIN·패턴이 있으면 화면이 꺼진 뒤 진행 못 함" else "없음 또는 밀어서 해제"
        ).joinToString("\n")
        target.text = "대상 앱: " + prefs.targetPackage.ifEmpty { "(고르지 않음)" }
        val log = RunLog.read(this).lines().filter { it.isNotEmpty() }.takeLast(200).reversed().joinToString("\n")
        if (logView.text.toString() != log) logView.text = log
    }

    private fun saveFields() {
        prefs.buttons = buttons.text.toString()
        prefs.folder = folder.text.toString().replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifEmpty { "CaptureTest" }
        maxShots.text.toString().toIntOrNull()?.let { prefs.maxShots = it }
        loadWait.text.toString().toIntOrNull()?.let { prefs.loadWaitSec = it }
        delay.text.toString().toIntOrNull()?.let { prefs.delayMin = it }
    }

    private fun ready(): Boolean {
        saveFields()
        val problem = when {
            CaptureService.instance == null -> "접근성 서비스를 먼저 켜 주세요"
            prefs.targetPackage.isEmpty() -> "대상 앱을 먼저 골라 주세요"
            else -> return true
        }
        toast(problem)
        return false
    }

    private fun pickApp() {
        val apps = packageManager
            .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .filter { it.activityInfo.packageName != packageName }
            .map { it.loadLabel(packageManager).toString() to it.activityInfo.packageName }
            .distinctBy { it.second }
            .sortedBy { it.first }
        AlertDialog.Builder(this)
            .setTitle("대상 앱")
            .setItems(apps.map { it.first }.toTypedArray()) { _, i ->
                prefs.targetPackage = apps[i].second
                showState()
            }
            .show()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
