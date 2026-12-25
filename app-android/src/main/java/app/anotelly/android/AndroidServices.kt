package app.anotelly.android

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import app.anotelly.core.storage.SecretBox
import app.anotelly.core.ui.WebPage
import app.anotelly.core.ui.WebState
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Secrets sealed with a key that never leaves the device's key store. */
object AndroidSecrets : SecretBox {
    private const val NAME = "anotelly.secrets"; private const val MODE = "AES/GCM/NoPadding"
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(NAME, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(NAME, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build()); generateKey()
        }
    }
    override fun seal(data: ByteArray): ByteArray { val c = Cipher.getInstance(MODE).apply { init(Cipher.ENCRYPT_MODE, key()) }; return c.iv + c.doFinal(data) }
    override fun open(data: ByteArray): ByteArray? = runCatching { Cipher.getInstance(MODE).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12)) }.doFinal(data, 12, data.size - 12) }.getOrNull()
}

/** The web panel's browser: the system's WebView, closed off from the app's files and from other programs. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun AndroidBrowser(web: WebState, page: WebPage, modifier: Modifier) {
    var view by remember { mutableStateOf<WebView?>(null) }
    // A new one is made when the drawing process of the old one has ended.
    var made by remember { mutableStateOf(0) }
    androidx.compose.runtime.key(made) { AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                settings.apply { javaScriptEnabled = true; domStorageEnabled = true; allowFileAccess = false; allowContentAccess = false; builtInZoomControls = true; displayZoomControls = false; useWideViewPort = true; loadWithOverviewMode = true; mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW }
                fun told() { page.canBack = canGoBack(); page.canForward = canGoForward() }
                webViewClient = object : WebViewClient() {
                    // Only web pages: links that would start another app stay unanswered.
                    override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean = WebState.safe(r.url.toString()) == null
                    override fun onPageStarted(v: WebView, url: String, icon: Bitmap?) { page.loading = true; told() }
                    override fun onPageFinished(v: WebView, url: String) { page.loading = false; page.title = v.title.orEmpty(); told(); web.visited(url, page.title) }
                    override fun doUpdateVisitedHistory(v: WebView, url: String, again: Boolean) { if (page.url != null && WebState.safe(url) != null) page.url = url; told() }
                    // A heavy site can end the drawing process; without this the whole app ends with it. Back to the start page, not into the same site.
                    override fun onRenderProcessGone(v: WebView, d: android.webkit.RenderProcessGoneDetail): Boolean { view = null; page.url = null; page.title = ""; page.loading = false; made++; return true }
                }
                webChromeClient = object : WebChromeClient() { override fun onReceivedTitle(v: WebView, title: String?) { page.title = title.orEmpty() } }
                page.back = { goBack() }; page.forward = { goForward() }; page.reload = { reload() }; view = this
            }
        },
        onRelease = { it.stopLoading(); it.destroy(); page.back = {}; page.forward = {}; page.reload = {}; page.loading = false },
    ) }
    LaunchedEffect(view, page.url) { val v = view ?: return@LaunchedEffect; val u = page.url?.let(WebState::safe) ?: return@LaunchedEffect; if (v.url != u) v.loadUrl(u) }
}

/** Cookies, sign-ins and everything sites kept in the web panel. */
fun forgetWeb() { CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush(); WebStorage.getInstance().deleteAllData() }
