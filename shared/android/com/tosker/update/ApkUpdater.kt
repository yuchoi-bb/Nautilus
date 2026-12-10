package com.tosker.update

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File

/**
 * 새 APK를 내려받아 설치 화면까지 띄운다.
 *
 * Tosker와 Nautilus가 같이 쓴다. 앱마다 다른 것은 이름뿐이다.
 * 쓰는 쪽에서 [register]를 onCreate 에, [unregister]를 onDestroy 에 불러 준다.
 */
class ApkUpdater(
    private val activity: ComponentActivity,
    /** 알림에 보일 앱 이름 */
    private val appLabel: String
) {

    private var downloadId: Long = -1L
    private var pendingApkFile: File? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val id = intent?.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L) ?: -1L
            if (id == downloadId && id != -1L) {
                pendingApkFile?.let { install(it) }
            }
        }
    }

    fun register() {
        ContextCompat.registerReceiver(
            activity,
            receiver,
            IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            ContextCompat.RECEIVER_EXPORTED
        )
    }

    fun unregister() {
        runCatching { activity.unregisterReceiver(receiver) }
    }

    /** 릴리즈 APK를 내려받는다. 다 받으면 설치 화면이 뜬다. */
    fun download(info: UpdateInfo) {
        runCatching {
            val dir = activity.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            val file = File(dir, info.apkName)
            if (file.exists()) file.delete()
            pendingApkFile = file

            val request = DownloadManager.Request(Uri.parse(info.apkUrl)).apply {
                setTitle("$appLabel ${info.tagName}")
                setDescription("업데이트 다운로드 중...")
                setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                )
                setDestinationInExternalFilesDir(
                    activity,
                    Environment.DIRECTORY_DOWNLOADS,
                    info.apkName
                )
                setMimeType("application/vnd.android.package-archive")
            }
            val dm = activity.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            downloadId = dm.enqueue(request)
            Toast.makeText(activity, "업데이트 다운로드를 시작합니다...", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(activity, "다운로드 실패: ${it.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun install(file: File) {
        runCatching {
            val uri = FileProvider.getUriForFile(
                activity, "${activity.packageName}.fileprovider", file
            )
            activity.startActivity(
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }.onFailure {
            Toast.makeText(activity, "설치 실행 실패: ${it.message}", Toast.LENGTH_LONG).show()
        }
    }
}
