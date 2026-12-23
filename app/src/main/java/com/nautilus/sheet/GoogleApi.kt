package com.nautilus.sheet

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Google이 돌려준 오류. [message]는 그대로 사람에게 보여줄 수 있다. */
class GoogleApiException(val code: Int, message: String) : IOException(message)

/** 접근 토큰을 준다. 네트워크를 쓸 수 있으므로 백그라운드에서만 부른다. */
interface TokenSource {
    fun token(): String

    /** 만료된 토큰을 버린다. 다음 [token]은 새것을 준다. */
    fun invalidate(token: String)
}

/** Drive·Sheets REST를 부르는 얇은 껍데기 */
class GoogleApi(
    private val tokens: TokenSource,
    val driveBase: String = "https://www.googleapis.com/drive/v3",
    val sheetsBase: String = "https://sheets.googleapis.com/v4/spreadsheets"
) {

    fun get(url: String): JSONObject = request("GET", url, null)
    fun post(url: String, body: JSONObject): JSONObject = request("POST", url, body)

    private fun request(method: String, url: String, body: JSONObject?): JSONObject {
        val token = tokens.token()
        return try {
            send(method, url, body, token)
        } catch (e: GoogleApiException) {
            if (e.code != 401) throw e
            // 401은 요청이 처리되지 않았다는 뜻이라 다시 보내도 두 번 적히지 않는다.
            tokens.invalidate(token)
            send(method, url, body, tokens.token())
        }
    }

    private fun send(method: String, url: String, body: JSONObject?, token: String): JSONObject {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
        }
        try {
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                val raw = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val detail = runCatching {
                    JSONObject(raw).getJSONObject("error").getString("message")
                }.getOrNull()
                throw GoogleApiException(code, detail ?: "요청 실패 ($code)")
            }
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            return if (text.isBlank()) JSONObject() else JSONObject(text)
        } finally {
            conn.disconnect()
        }
    }
}
