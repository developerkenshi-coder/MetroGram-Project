package com.metrowin.metrogram.telegram

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.SafeBrowsingResponse
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.annotation.RequiresApi
import com.metrowin.metrogram.R
import java.net.URI

/**
 * What a mini app of a bot may open. Only `https`, a real name (no address of a network of the house, no `localhost`, no IP written out), the usual port, no name and password in the address.
 * It judges the page and every request it makes, so that a mini app cannot reach the router or a device of the local network through the phone. A name that a DNS answer points to a private
 * address (rebinding) is NOT caught here: the risk is written in `docs/telegram.md`.
 */
object TgWebGuard {
    fun allowed(url: String?): Boolean {
        val u = runCatching { URI(url ?: return false) }.getOrNull() ?: return false
        val host = u.host?.lowercase() ?: return false
        if (u.scheme?.lowercase() != "https" || u.userInfo != null || (u.port != -1 && u.port != 443)) return false
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local") || host.endsWith(".internal") || host.endsWith(".lan") || host.endsWith(".home.arpa") || !host.contains('.')) return false
        // An address written in numbers (v4, or v6 in brackets) is never taken: a bot has a name.
        if (host.startsWith("[") || host.all { it.isDigit() || it == '.' }) return false
        return true
    }
}

/** What an event of a page means: the key and value handed back to the app, or null when this kind of page may not say it. */
object TgWebEvents {
    fun read(type: String?, o: (String) -> String, pay: Boolean, game: Boolean, keyboard: Boolean): Pair<String, String>? {
        if (pay) return if (type == "payment_form_submit") o("credentials").takeIf { it.startsWith("{") }?.let { TgWebAppActivity.CREDENTIALS to it } else null
        return when (type) {
            "web_app_open_invoice" -> o("slug").takeIf { it.matches(Regex("[A-Za-z0-9_=-]{1,128}")) }?.let { TgWebAppActivity.SLUG to it }
            "web_app_open_tg_link" -> o("path_full").takeIf { it.startsWith("/") && it.length <= 2048 }?.let { TgWebAppActivity.LINK to "https://t.me$it" }
            "web_app_open_link" -> o("url").takeIf { it.startsWith("https://") && it.length <= 2048 }?.let { TgWebAppActivity.LINK to it }
            "web_app_switch_inline_query" -> TgWebAppActivity.QUERY to o("query").take(256)
            "web_app_data_send" -> o("data").takeIf { keyboard && it.isNotEmpty() && it.toByteArray().size <= 4096 }?.let { TgWebAppActivity.DATA to it }
            "share_game", "share_score" -> if (game) TgWebAppActivity.SHARE to type else null
            "web_app_close" -> TgWebAppActivity.CLOSE to ""
            else -> null
        }
    }
}

/**
 * The page of a mini app of a bot, kept as far from the rest of the app as the system allows: its own process (`:webapp`), so no memory, no TDLib, no file of the app are there; its own
 * folder of web data, emptied when the page closes; one narrow bridge from the page to the app (see `TgWebEvents`: nothing is read back); no access to files or to the content of the app; no
 * place, camera, microphone or any other permission; no windows of its own, no downloads, no picker of files; Safe Browsing on; the window is `FLAG_SECURE`; and, unless it is a payment, it closes as soon as it
 * leaves the screen, so the lock of the app cannot be gone around. The page gets the data Telegram gives for it (who the person is to that bot) in the address, and nothing else.
 */
class TgWebAppActivity : ComponentActivity() {
    private var web: WebView? = null

    // SetTextI18n: the bar shows a name and an address as they are, not a sentence to translate.
    @SuppressLint("SetJavaScriptEnabled", "SetTextI18n")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        val url = intent.getStringExtra(URL)
        if (!TgWebGuard.allowed(url)) { finish(); return }
        // Before Android 9 there is no suffix to set; the separate process is the same apart.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) runCatching { WebView.setDataDirectorySuffix("webapp") }
        val pay = intent.getBooleanExtra(PAY, false)
        val game = intent.getBooleanExtra(GAME, false)
        val w = WebView(this)
        web = w
        // The one thing a page may tell the app: a payment page its token, a mini app the invoice it wants paid (the app then asks). Nothing of the app is read by it.
        w.addJavascriptInterface(Proxy(pay, game, intent.getBooleanExtra(KEYBOARD, false)), "TelegramWebviewProxy")
        w.settings.apply {
            // A mini app is a page that runs scripts: that is the one thing allowed, and the scripts see no object of the app.
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            setGeolocationEnabled(false)
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            @Suppress("DEPRECATION")
            saveFormData = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            // A game plays its sounds; any other page waits for a touch.
            mediaPlaybackRequiresUserGesture = !game
            safeBrowsingEnabled = true
            cacheMode = WebSettings.LOAD_NO_CACHE
        }
        val title = TextView(this).apply { text = heading(url); setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; maxLines = 1 }
        w.setDownloadListener { _, _, _, _, _ -> }
        w.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) { title.text = heading(url) }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                // A page of the bank or of the provider goes back to Telegram when it has finished.
                if (pay && (request.url.scheme == "tg" || request.url.host == "t.me")) { finish(); return true }
                val ok = TgWebGuard.allowed(request.url.toString())
                if (!ok) com.metrowin.metrogram.ui.MetroToast.show(this@TgWebAppActivity, R.string.tg_r_app_blocked)
                return !ok
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                if (TgWebGuard.allowed(request.url.toString())) null else WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))

            override fun onReceivedSslError(view: WebView, handler: android.webkit.SslErrorHandler, error: android.net.http.SslError) { handler.cancel() }

            @RequiresApi(Build.VERSION_CODES.O_MR1)
            override fun onSafeBrowsingHit(view: WebView, request: WebResourceRequest, threatType: Int, callback: SafeBrowsingResponse) { callback.backToSafety(true) }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) { request.deny() }
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) { callback.invoke(origin, false, false) }
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message): Boolean = false
            override fun onShowFileChooser(view: WebView, callback: android.webkit.ValueCallback<Array<android.net.Uri>>, params: FileChooserParams): Boolean { callback.onReceiveValue(null); return true }
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.BLACK)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(24, 12, 24, 12)
            addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(Button(context).apply { text = getString(R.string.tg_r_app_close); setOnClickListener { finish() } })
        }
        setContentView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(bar); addView(w, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)) })
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() { if (w.canGoBack()) w.goBack() else finish() } })
        if (savedInstanceState == null) w.loadUrl(url!!)
    }

    /** The name and the host of the page that is on the screen now: the person sees where they type. */
    private fun heading(url: String?) = intent.getStringExtra(NAME).orEmpty() + "  " + (runCatching { URI(url!!).host }.getOrNull().orEmpty())

    /**
     * The only words a page can tell the app, one of them per page: nothing of the app is read back. A payment page its token; a mini app an invoice, a link (the app asks before it
     * opens), words for the box, and, only from a button of the keyboard, the answer to the bot; a game that it be shared.
     */
    private inner class Proxy(private val pay: Boolean, private val game: Boolean, private val keyboard: Boolean) {
        @android.webkit.JavascriptInterface
        fun postEvent(type: String?, data: String?) {
            // A game may send no data at all.
            val o = runCatching { org.json.JSONObject(data.orEmpty()) }.getOrNull() ?: org.json.JSONObject()
            val (key, value) = TgWebEvents.read(type, { o.optString(it) }, pay, game, keyboard) ?: return
            runOnUiThread { if (key == CLOSE) finish() else { setResult(RESULT_OK, Intent().putExtra(key, value)); finish() } }
        }
    }

    // Out of sight it is over: nothing of a mini app waits behind the lock of the app. A payment waits: the bank may ask to confirm in its own app.
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && !intent.getBooleanExtra(PAY, false)) finish()
    }

    override fun onDestroy() {
        web?.let { w ->
            w.stopLoading()
            w.clearCache(true)
            w.clearHistory()
            runCatching { CookieManager.getInstance().removeAllCookies(null); CookieManager.getInstance().flush() }
            runCatching { WebStorage.getInstance().deleteAllData() }
            (w.parent as? ViewGroup)?.removeView(w)
            w.destroy()
        }
        web = null
        super.onDestroy()
    }

    companion object {
        private const val URL = "url"
        private const val NAME = "name"
        private const val PAY = "pay"
        private const val GAME = "game"
        private const val KEYBOARD = "keyboard"
        const val SLUG = "slug"
        const val DATA = "data"
        const val LINK = "link"
        const val QUERY = "query"
        const val SHARE = "share"
        const val CLOSE = "close"
        const val CREDENTIALS = "credentials"

        fun intent(context: Context, name: String, url: String, pay: Boolean = false, game: Boolean = false, keyboard: Boolean = false): Intent =
            Intent(context, TgWebAppActivity::class.java).putExtra(NAME, name).putExtra(URL, url).putExtra(PAY, pay).putExtra(GAME, game).putExtra(KEYBOARD, keyboard)
    }
}
