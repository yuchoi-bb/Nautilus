package com.tosker.update

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** 최신 릴리즈 정보 */
data class UpdateInfo(
    val versionName: String,        // 예: "1.1.0" (v 접두사 제거됨)
    val tagName: String,            // 예: "v1.1.0"
    val apkUrl: String,             // APK 다운로드 URL
    val apkName: String             // 예: "tosker-v1.1.0-debug.apk"
)

/**
 * GitHub 릴리즈에서 새 APK가 있는지 본다.
 *
 * Tosker와 Nautilus가 같이 쓴다. 어느 저장소를 볼지는 [repoPath]로 받는다.
 */
object UpdateChecker {

    /**
     * 최신 릴리즈가 지금 버전보다 높으면 그 정보를, 아니면 null.
     * 네트워크를 쓰므로 반드시 백그라운드 스레드에서 호출할 것.
     *
     * @param repoPath "소유자/저장소" (예: "yuchoi-bb/Tosker")
     */
    fun fetchIfUpdateAvailable(repoPath: String, currentVersionName: String): UpdateInfo? {
        val latest = fetchLatestRelease(repoPath) ?: return null
        return if (isNewer(latest.versionName, currentVersionName)) latest else null
    }

    private fun fetchLatestRelease(repoPath: String): UpdateInfo? {
        val api = "https://api.github.com/repos/$repoPath/releases/latest"
        return runCatching {
            val conn = (URL(api).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Accept", "application/vnd.github+json")
                connectTimeout = 10_000
                readTimeout = 10_000
            }
            conn.use { c ->
                if (c.responseCode != 200) return null
                val body = c.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val tag = json.optString("tag_name").ifBlank { return null }

                val assets = json.optJSONArray("assets") ?: return null
                var apkUrl: String? = null
                var apkName: String? = null
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name")
                    if (name.endsWith(".apk")) {
                        apkUrl = asset.optString("browser_download_url")
                        apkName = name
                        break
                    }
                }
                if (apkUrl.isNullOrBlank() || apkName.isNullOrBlank()) return null

                UpdateInfo(
                    versionName = tag.removePrefix("v"),
                    tagName = tag,
                    apkUrl = apkUrl,
                    apkName = apkName
                )
            }
        }.getOrNull()
    }

    /** "1.2.0" vs "1.1.0" 처럼 점 구분 숫자 버전을 비교. latest > current 면 true */
    private fun isNewer(latest: String, current: String): Boolean {
        val l = parse(latest)
        val c = parse(current)
        val n = maxOf(l.size, c.size)
        for (i in 0 until n) {
            val lv = l.getOrElse(i) { 0 }
            val cv = c.getOrElse(i) { 0 }
            if (lv != cv) return lv > cv
        }
        return false
    }

    private fun parse(v: String): List<Int> =
        v.removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }

    private inline fun <T> HttpURLConnection.use(block: (HttpURLConnection) -> T): T {
        try {
            return block(this)
        } finally {
            disconnect()
        }
    }
}
