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
import android.widget.Toast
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

/**
 * The page of a mini app of a bot, kept as far from the rest of the app as the system allows: its own process (`:webapp`), so no memory, no TDLib, no file of the app are there; its own
 * folder of web data, emptied when the page closes; no bridge from the page to the app (`addJavascriptInterface` is never used); no access to files or to the content of the app; no
 * place, camera, microphone or any other permission; no windows of its own, no downloads, no picker of files; Safe Browsing on; the window is `FLAG_SECURE`; and it closes as soon as it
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
        val w = WebView(this)
        web = w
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
            mediaPlaybackRequiresUserGesture = true
            safeBrowsingEnabled = true
            cacheMode = WebSettings.LOAD_NO_CACHE
        }
        w.setDownloadListener { _, _, _, _, _ -> }
        w.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val ok = TgWebGuard.allowed(request.url.toString())
                if (!ok) Toast.makeText(this@TgWebAppActivity, R.string.tg_r_app_blocked, Toast.LENGTH_SHORT).show()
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
            addView(TextView(context).apply { text = intent.getStringExtra(NAME).orEmpty() + "  " + (runCatching { URI(url!!).host }.getOrNull().orEmpty()); setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; maxLines = 1 }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(Button(context).apply { text = getString(R.string.tg_r_app_close); setOnClickListener { finish() } })
        }
        setContentView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(bar); addView(w, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)) })
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() { if (w.canGoBack()) w.goBack() else finish() } })
        if (savedInstanceState == null) w.loadUrl(url!!)
    }

    // Out of sight it is over: nothing of a mini app waits behind the lock of the app.
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) finish()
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

        fun intent(context: Context, name: String, url: String): Intent = Intent(context, TgWebAppActivity::class.java).putExtra(NAME, name).putExtra(URL, url)
    }
}
