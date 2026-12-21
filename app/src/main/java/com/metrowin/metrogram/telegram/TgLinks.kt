package com.metrowin.metrogram.telegram

import androidx.core.net.toUri
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle

/**
 * Opening a link outside the app: in a tab of the browser that shows over this window (Custom Tabs) or in the browser itself, by choice. Either way the page is drawn and kept by
 * the browser, in its own storage: this app never loads a web page into a view of its own for a link, so a page cannot reach what the app keeps. The tab is asked for with the
 * documented extras of the Custom Tabs protocol, with no library (the library only adds those extras), so nothing new is shipped.
 */
object TgLinks {
    const val SERVICE_ACTION = "android.support.customtabs.action.CustomTabsService"
    const val EXTRA_SESSION = "android.support.customtabs.extra.SESSION"
    const val EXTRA_TOOLBAR_COLOR = "android.support.customtabs.extra.TOOLBAR_COLOR"

    /** The browser that makes the tab: the default browser of the phone if it can, else the first that can; null when none can (then the link opens as a plain page). */
    fun pickProvider(canMakeTabs: List<String>, defaultBrowser: String?): String? = defaultBrowser?.takeIf { it in canMakeTabs } ?: canMakeTabs.firstOrNull()

    /** The intent that opens [url] in a tab of [provider] with the toolbar in [toolbar] (an ARGB colour); null for an address that is not http or https. */
    fun tabIntent(url: String, provider: String?, toolbar: Int): Intent? {
        val uri = url.toUri()
        if (uri.scheme != "https" && uri.scheme != "http") return null
        return Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply {
            provider?.let { setPackage(it) }
            // The presence of this key is what makes the browser show a tab; the binder is empty because no session is kept.
            putExtras(Bundle().apply { putBinder(EXTRA_SESSION, null) })
            putExtra(EXTRA_TOOLBAR_COLOR, toolbar or 0xFF000000.toInt())
        }
    }

    /** Opens [url] as chosen ([inTab]); false when nothing on the phone could open it. */
    fun open(context: Context, url: String, inTab: Boolean, toolbar: Int): Boolean {
        val pm = context.packageManager
        if (inTab) {
            val providers = runCatching { pm.queryIntentServices(Intent(SERVICE_ACTION), 0).map { it.serviceInfo.packageName } }.getOrDefault(emptyList())
            val default = runCatching { pm.resolveActivity(Intent(Intent.ACTION_VIEW, "https://".toUri()), 0)?.activityInfo?.packageName }.getOrNull()
            val provider = pickProvider(providers, default)
            if (provider != null) tabIntent(url, provider, toolbar)?.let { if (runCatching { context.startActivity(it) }.isSuccess) return true }
        }
        return runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
    }
}
