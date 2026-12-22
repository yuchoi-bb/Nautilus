package com.nautilus.capturetest

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.Rect
import android.os.Environment
import android.os.PowerManager
import android.provider.MediaStore
import android.view.Display
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class CaptureService : AccessibilityService() {

    /** 더 진행할 수 없을 때 이유를 담아 던진다. */
    private class Stop(message: String) : Exception(message)

    private val running = AtomicBoolean(false)
    private val power by lazy { getSystemService(PowerManager::class.java) }
    private val keyguard by lazy { getSystemService(KeyguardManager::class.java) }
    private var screenLock: PowerManager.WakeLock? = null
    private var wakeCount = 0

    // 덮개 때문에 화면이 다시 꺼지는지 보려고 남긴다.
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!running.get()) return
            log(if (intent.action == Intent.ACTION_SCREEN_OFF) "※ 화면이 꺼짐" else "※ 화면이 켜짐")
        }
    }

    override fun onServiceConnected() {
        instance = this
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        })
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
            unregisterReceiver(screenReceiver)
        }
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    private fun log(message: String) = RunLog.add(this, message)

    fun startRun() {
        if (!running.compareAndSet(false, true)) {
            log("이미 실행 중이라 건너뜀")
            return
        }
        val cpu = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "capturetest:cpu")
        cpu.acquire(15 * 60_000L)
        Thread {
            val wasOff = !power.isInteractive
            try {
                run(wasOff)
            } catch (e: Stop) {
                log("실패: ${e.message}")
            } catch (e: Throwable) {
                log("실패(예상 못 한 오류): $e")
            } finally {
                WakeActivity.close()
                performGlobalAction(GLOBAL_ACTION_HOME)
                screenLock?.takeIf { it.isHeld }?.release()
                screenLock = null
                if (wasOff) {
                    Thread.sleep(500)
                    performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
                }
                log("── 끝 ──")
                running.set(false)
                if (cpu.isHeld) cpu.release()
            }
        }.start()
    }

    private fun run(wasOff: Boolean) {
        val prefs = Prefs(this)
        wakeCount = 0
        log("시작: 화면 ${if (wasOff) "꺼짐" else "켜짐"}, 잠금 ${if (keyguard.isKeyguardLocked) "있음" else "없음"}")

        wakeScreen()
        unlock()
        openApp(prefs.targetPackage, prefs.loadWaitSec)

        prefs.buttons.lines().map { it.trim() }.filter { it.isNotEmpty() }.forEach {
            clickButton(it)
            Thread.sleep(prefs.loadWaitSec * 1000L)
        }
        captureScrolling(prefs)
    }

    // ── 화면 켜기 ────────────────────────────────────────────

    @Suppress("DEPRECATION") // 화면을 켜는 다른 방법은 WakeActivity 뿐이라 둘 다 쓴다
    private fun wakeScreen() {
        wakeCount++
        screenLock?.takeIf { it.isHeld }?.release()
        screenLock = power.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
            "capturetest:screen"
        ).apply { acquire(15 * 60_000L) }

        if (!power.isInteractive || keyguard.isKeyguardLocked) {
            startActivity(Intent(this, WakeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        if (!waitFor(5000) { power.isInteractive }) {
            throw Stop("화면을 켜지 못함 (덮개가 닫혀 있으면 덮개가 막는 것일 수 있음)")
        }
        // 덮개가 화면을 바로 다시 끄는지 잠깐 지켜본다.
        Thread.sleep(1500)
        if (!power.isInteractive) {
            if (wakeCount >= 3) throw Stop("화면을 켜도 바로 다시 꺼짐 (덮개 센서 때문으로 보임)")
            log("화면이 바로 다시 꺼져 다시 켬")
            wakeScreen()
        }
    }

    private fun ensureScreenOn() {
        if (power.isInteractive) return
        if (wakeCount >= 3) throw Stop("작업 중 화면이 계속 꺼짐")
        log("작업 중 화면이 꺼져 다시 켬")
        wakeScreen()
        unlock()
    }

    private fun unlock() {
        if (!waitFor(6000) { !keyguard.isKeyguardLocked }) {
            throw Stop(
                if (keyguard.isDeviceSecure) "PIN·패턴 잠금이 걸려 있어 풀 수 없음"
                else "잠금 화면을 풀지 못함"
            )
        }
        WakeActivity.close()
        log("화면 켜짐, 잠금 풀림")
    }

    // ── 앱 실행과 버튼 ───────────────────────────────────────

    private fun openApp(pkg: String, waitSec: Int) {
        val intent = packageManager.getLaunchIntentForPackage(pkg)
            ?: throw Stop("대상 앱을 찾을 수 없음: $pkg")
        // 지난번에 보던 화면이 아니라 늘 첫 화면에서 시작하게 한다.
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
        if (!waitFor(20_000) { rootInActiveWindow?.packageName == pkg }) {
            throw Stop("대상 앱이 앞에 뜨지 않음 (지금 화면: ${rootInActiveWindow?.packageName})")
        }
        log("앱 실행됨: $pkg")
        Thread.sleep(waitSec * 1000L)
    }

    private fun allNodes(): List<AccessibilityNodeInfo> {
        val out = mutableListOf<AccessibilityNodeInfo>()
        fun walk(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 80) return
            if (node.isVisibleToUser) out += node
            for (i in 0 until node.childCount) walk(node.getChild(i), depth + 1)
        }
        walk(rootInActiveWindow, 0)
        return out
    }

    private fun findButton(name: String): AccessibilityNodeInfo? {
        val nodes = allNodes()
        fun labels(n: AccessibilityNodeInfo) =
            listOfNotNull(n.text?.toString(), n.contentDescription?.toString()).map { it.trim() }
        return nodes.firstOrNull { n -> labels(n).any { it.equals(name, true) } }
            ?: nodes.firstOrNull { it.viewIdResourceName?.substringAfterLast('/') == name }
            ?: nodes.firstOrNull { n -> labels(n).any { it.contains(name, true) } }
    }

    private fun clickButton(name: String) {
        ensureScreenOn()
        var found: AccessibilityNodeInfo? = null
        if (!waitFor(10_000) { findButton(name).also { found = it } != null }) {
            val seen = allNodes().mapNotNull { (it.text ?: it.contentDescription)?.toString()?.trim() }
                .filter { it.isNotEmpty() && it.length <= 20 }.distinct().take(30)
            throw Stop("버튼 '$name'을 못 찾음. 화면에 보이는 글자: $seen")
        }
        val bounds = Rect().also { found!!.getBoundsInScreen(it) }
        var node = found
        while (node != null && !node.isClickable) node = node.parent
        if (node?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true) {
            log("버튼 누름: $name")
        } else {
            val tap = Path().apply { moveTo(bounds.exactCenterX(), bounds.exactCenterY()) }
            if (!gesture(GestureDescription.StrokeDescription(tap, 0, 60))) throw Stop("버튼 '$name' 터치 실패")
            log("버튼 위치를 터치함: $name (${bounds.centerX()}, ${bounds.centerY()})")
        }
    }

    // ── 스크롤 캡처 ──────────────────────────────────────────

    private fun captureScrolling(prefs: Prefs) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val dir = File(cacheDir, "shots").apply { deleteRecursively(); mkdirs() }
        val files = mutableListOf<File>()
        val sigs = mutableListOf<Array<IntArray>>()
        val moves = mutableListOf<Stitcher.Move>()

        val first = screenshot()
        val area = scrollArea(first.width, first.height)
        log("스크롤 영역: ${area.toShortString()} / 화면 ${first.width}x${first.height}")
        if (isBlank(first, area)) log("주의: 화면이 한 가지 색뿐임. 이 앱이 캡처를 막는 것일 수 있음")

        fun keep(shot: Bitmap, sig: Array<IntArray>) {
            val file = File(dir, "${files.size}.png")
            file.outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
            save("${stamp}_%02d.png".format(files.size + 1), prefs.folder) { out ->
                file.inputStream().use { it.copyTo(out) }
            }
            files += file
            sigs += sig
            shot.recycle()
        }
        keep(first, signature(first, area))

        val distance = (area.height() * 0.6f).toInt()
        var stuck = 0
        while (files.size < prefs.maxShots) {
            ensureScreenOn()
            if (stuck == 0) swipeUp(area, distance) else scrollByAction()
            Thread.sleep(1000)
            val shot = screenshot()
            if (shot.width != area.widthOfScreen || shot.height != area.heightOfScreen) {
                throw Stop("캡처 중 화면이 회전함. 그때까지의 낱장 ${files.size}장은 저장됨")
            }
            val sig = signature(shot, area)
            val move = Stitcher.findMove(sigs.last(), sig, distance)
            if (move == Stitcher.Move.None) {
                shot.recycle()
                // 더 불러오는 중일 수 있어 다른 방법으로 한 번 더 해 본다.
                if (++stuck >= 2) { log("더 내려가지 않음: 맨 아래"); break }
                Thread.sleep(1500)
                continue
            }
            stuck = 0
            moves += move
            keep(shot, sig)
            log("${files.size}번째 캡처: " + if (move is Stitcher.Move.By) "${move.px}px 내려감" else "겹치는 곳을 못 찾아 통째로 붙임")
        }
        if (files.size == prefs.maxShots && prefs.maxShots > 1) log("최대 장수 ${prefs.maxShots}장에 닿음")
        if (files.size > 1) stitch(files, sigs, moves, area, stamp, prefs.folder)
        log("성공: 낱장 ${files.size}장 저장, 위치 Pictures/${prefs.folder}")
        dir.deleteRecursively()
    }

    /** 스크롤되는 영역과 그때의 화면 크기. */
    private class Area(val rect: Rect, val widthOfScreen: Int, val heightOfScreen: Int) {
        fun height() = rect.height()
        fun toShortString(): String = rect.toShortString()
        /** 화면 폭을 거의 다 쓰면 상단·하단 바까지 넣고, 좌우로 나뉜 화면이면 그 칸만 쓴다. */
        val wide get() = rect.width() >= widthOfScreen * 0.9
    }

    private fun scrollNode(): AccessibilityNodeInfo? = allNodes().filter { n ->
        val name = n.className?.toString().orEmpty()
        n.isScrollable && "Pager" !in name && "Horizontal" !in name &&
            Rect().also { n.getBoundsInScreen(it) }.let { it.height() > 200 && it.width() > 200 }
    }.maxByOrNull { n -> Rect().also { n.getBoundsInScreen(it) }.let { it.width() * it.height() } }

    private fun scrollArea(width: Int, height: Int): Area {
        val insets = getSystemService(WindowManager::class.java).maximumWindowMetrics.windowInsets
            .getInsetsIgnoringVisibility(WindowInsets.Type.systemBars())
        // 시계가 바뀌면 비교가 틀어지므로 상태 표시줄은 뺀다.
        val rect = Rect(0, insets.top, width, height - insets.bottom)
        val node = scrollNode()
        if (node == null) {
            log("스크롤되는 부분을 못 찾아 화면 전체를 밀어 봄")
        } else {
            val bounds = Rect().also { node.getBoundsInScreen(it) }
            if (!rect.intersect(bounds)) log("스크롤 영역이 화면 밖이라 화면 전체를 씀")
        }
        return Area(rect, width, height)
    }

    private fun swipeUp(area: Area, distance: Int) {
        val x = area.rect.exactCenterX()
        val from = area.rect.top + area.height() * 0.85f
        val to = from - distance
        val move = GestureDescription.StrokeDescription(
            Path().apply { moveTo(x, from); lineTo(x, to) }, 0, 700, true
        )
        // 손을 떼기 전에 잠깐 멈춰야 관성으로 더 밀려가지 않는다.
        val hold = move.continueStroke(Path().apply { moveTo(x, to) }, 0, 300, false)
        if (!gesture(move) || !gesture(hold)) log("스크롤 동작이 취소됨")
    }

    private fun scrollByAction() {
        val node = scrollNode() ?: return
        val down = AccessibilityAction.ACTION_SCROLL_DOWN
        node.performAction(
            if (down in node.actionList) down.id else AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        )
    }

    private fun gesture(stroke: GestureDescription.StrokeDescription): Boolean {
        val latch = CountDownLatch(1)
        var ok = false
        val sent = dispatchGesture(
            GestureDescription.Builder().addStroke(stroke).build(),
            object : GestureResultCallback() {
                override fun onCompleted(d: GestureDescription?) { ok = true; latch.countDown() }
                override fun onCancelled(d: GestureDescription?) { latch.countDown() }
            }, null
        )
        return sent && latch.await(5, TimeUnit.SECONDS) && ok
    }

    private fun screenshot(): Bitmap {
        var error = 0
        repeat(5) {
            ensureScreenOn()
            val latch = CountDownLatch(1)
            var shot: Bitmap? = null
            takeScreenshot(Display.DEFAULT_DISPLAY, { it.run() }, object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    result.hardwareBuffer.use { buffer ->
                        val hw = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                        shot = hw?.copy(Bitmap.Config.ARGB_8888, false)
                        hw?.recycle()
                    }
                    latch.countDown()
                }
                override fun onFailure(code: Int) { error = code; latch.countDown() }
            })
            latch.await(10, TimeUnit.SECONDS)
            shot?.let { return it }
            Thread.sleep(1100) // 너무 자주 찍으면 거절되므로 쉬었다 다시 찍는다
        }
        throw Stop("화면 캡처 실패 (오류 코드 $error)")
    }

    private fun signature(bitmap: Bitmap, area: Area): Array<IntArray> {
        val r = area.rect
        val width = (r.width() * 0.96).toInt() // 오른쪽 스크롤 막대는 뺀다
        val n = Stitcher.BUCKETS
        val row = IntArray(width)
        return Array(r.height()) { y ->
            bitmap.getPixels(row, 0, width, r.left, r.top + y, width, 1)
            val sum = IntArray(n)
            val count = IntArray(n)
            for (x in 0 until width) {
                val p = row[x]
                val b = x * n / width
                sum[b] += ((p shr 16 and 255) * 3 + (p shr 8 and 255) * 6 + (p and 255)) / 10
                count[b]++
            }
            IntArray(n) { sum[it] / maxOf(1, count[it]) }
        }
    }

    private fun isBlank(bitmap: Bitmap, area: Area): Boolean {
        val sig = signature(bitmap, area)
        val base = sig[0][0]
        return sig.all { row -> row.all { kotlin.math.abs(it - base) <= 1 } }
    }

    private fun stitch(
        files: List<File>, sigs: List<Array<IntArray>>, moves: List<Stitcher.Move>,
        area: Area, stamp: String, folder: String
    ) {
        val left = if (area.wide) 0 else area.rect.left
        val width = if (area.wide) area.widthOfScreen else area.rect.width()
        val slices = Stitcher.plan(sigs, moves)
            .map { Stitcher.Slice(it.frame, it.from + area.rect.top, it.to + area.rect.top) }
            .toMutableList()
        if (area.wide) {
            slices[0] = slices[0].copy(from = 0)
            if (area.rect.bottom < area.heightOfScreen) {
                slices += Stitcher.Slice(files.size - 1, area.rect.bottom, area.heightOfScreen)
            }
        }

        // 메모리를 넘지 않도록 아주 길면 여러 파일로 나눈다.
        val maxHeight = 40_000_000 / width
        val parts = mutableListOf(mutableListOf<Stitcher.Slice>())
        for (s in slices) {
            val used = parts.last().sumOf { it.to - it.from }
            if (used > 0 && used + (s.to - s.from) > maxHeight) parts += mutableListOf<Stitcher.Slice>()
            parts.last() += s
        }
        parts.forEachIndexed { i, part ->
            val height = part.sumOf { it.to - it.from }
            val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            var y = 0
            for (s in part) {
                val src = BitmapFactory.decodeFile(files[s.frame].path)
                val h = s.to - s.from
                canvas.drawBitmap(src, Rect(left, s.from, left + width, s.to), Rect(0, y, width, y + h), null)
                src.recycle()
                y += h
            }
            val name = "${stamp}_long" + (if (parts.size > 1) "_${i + 1}" else "") + ".png"
            save(name, folder) { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
            out.recycle()
            log("긴 이미지 저장: $name (${width}x$height)")
        }
    }

    private fun save(name: String, folder: String, write: (java.io.OutputStream) -> Unit) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$folder")
        }
        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw Stop("저장 실패: $name")
        (contentResolver.openOutputStream(uri) ?: throw Stop("저장 실패: $name")).use(write)
    }

    private fun waitFor(ms: Long, check: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            if (check()) return true
            Thread.sleep(200)
        }
        return check()
    }

    companion object {
        @Volatile var instance: CaptureService? = null
            private set
    }
}
