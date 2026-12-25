package app.anotelly.android

import android.annotation.SuppressLint
import android.graphics.Color
import android.net.Uri
import android.speech.tts.TextToSpeech
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import app.anotelly.core.ui.AtlasFiles
import app.anotelly.core.ui.AtlasState
import java.io.ByteArrayInputStream
import java.util.Locale

/** Says single words for the atlas; the system's WebView has no voice of its own. */
private class Voice(context: android.content.Context) {
    private var up = false; private var waiting: String? = null
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { s -> up = s == TextToSpeech.SUCCESS; if (up) waiting?.let(::say); waiting = null }
    fun say(t: String) { if (!up) { waiting = t; return }; tts.language = Locale.UK; tts.setSpeechRate(.9f); tts.speak(t, TextToSpeech.QUEUE_FLUSH, null, "atlas") }
    fun end() = tts.shutdown()
}

/** The 3D atlas in a WebView that knows no address but the atlas: its files come out of the app and nothing goes to the internet. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun AndroidAtlas(atlas: AtlasState, modifier: Modifier) {
    val context = LocalContext.current; val asked = remember { arrayOfNulls<ValueCallback<Array<Uri>>>(1) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> asked[0]?.onReceiveValue(if (u == null) null else arrayOf(u)); asked[0] = null }
    DisposableEffect(atlas) { val v = Voice(context); atlas.speak = v::say; onDispose { atlas.speak = null; v.end() } }
    AndroidView(
        modifier = modifier,
        factory = { c ->
            WebView(c).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT); setBackgroundColor(Color.TRANSPARENT)
                settings.apply { javaScriptEnabled = true; domStorageEnabled = true; allowFileAccess = false; allowContentAccess = true; blockNetworkLoads = false; setSupportZoom(false); textZoom = 100 }
                val view = this
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest) = true
                    override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse {
                        val u = r.url.toString(); val b = AtlasFiles.read(u) ?: return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                        val m = AtlasFiles.mime(r.url.path.orEmpty()); return WebResourceResponse(m, if (m.startsWith("text/")) "utf-8" else null, 200, "OK", mapOf("Cache-Control" to "no-store"), ByteArrayInputStream(b))
                    }
                    // Without this the whole app would end with the drawing process.
                    override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean { atlas.gone(); atlas.stopped = true; atlas.failed = true; return true }
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onShowFileChooser(v: WebView, done: ValueCallback<Array<Uri>>, p: FileChooserParams): Boolean { asked[0]?.onReceiveValue(null); asked[0] = done; return runCatching { pick.launch(arrayOf("*/*")); true }.getOrElse { asked[0] = null; false } }
                }
                addJavascriptInterface(object { @JavascriptInterface fun post(text: String) { view.post { if (atlas.run != null) atlas.hear(text) } } }, "AnotellyHost")
                atlas.run = { s -> evaluateJavascript(s, null) }; loadUrl(AtlasFiles.HOME)
            }
        },
        onRelease = { atlas.gone(); it.removeJavascriptInterface("AnotellyHost"); it.stopLoading(); it.destroy() },
    )
}
