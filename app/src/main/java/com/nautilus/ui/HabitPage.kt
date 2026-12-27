package com.nautilus.ui

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import org.json.JSONObject

/** index.html 이 부르는 창구. 다른 스레드에서 불리므로 메인으로 넘긴다. */
private class PageBridge(private val onAction: (JSONObject) -> Unit) {
    private val main = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun send(json: String) {
        main.post { onAction(JSONObject(json)) }
    }
}

/**
 * 잔디·불꽃·화분·도장판이 있는 첫 화면.
 *
 * 저장소 맨 위의 index.html 을 APK에 그대로 담아 보여준다(app/build.gradle 의 copyPage).
 * 인터넷 페이지는 열지 않는다.
 *
 * @param state 화면에 보일 내용. 바뀔 때마다 페이지의 receive()로 넘긴다.
 * @param onAction 페이지에서 누른 것
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun HabitPage(state: String, onAction: (JSONObject) -> Unit, modifier: Modifier = Modifier) {
    var loaded by remember { mutableStateOf(false) }
    val currentOnAction by rememberUpdatedState(onAction)

    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                setBackgroundColor(Color.TRANSPARENT)
                settings.javaScriptEnabled = true
                addJavascriptInterface(PageBridge { currentOnAction(it) }, "NautilusApp")
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                    override fun onPageFinished(view: WebView, url: String) {
                        loaded = true
                    }
                }
                loadUrl("file:///android_asset/index.html")
            }
        },
        update = { view ->
            if (loaded && view.tag != state) {
                view.tag = state
                view.evaluateJavascript("receive($state)", null)
            }
        },
        onRelease = { it.destroy() }
    )
}
