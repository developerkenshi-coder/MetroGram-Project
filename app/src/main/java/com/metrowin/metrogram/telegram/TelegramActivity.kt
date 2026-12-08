package com.metrowin.metrogram.telegram

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import com.metrowin.metrogram.notify.LocalAskNotifications
import com.metrowin.metrogram.notify.TgOpen
import com.metrowin.metrogram.ui.MetroActivity

/**
 * MetroGram: a Telegram client on the API of Telegram (an unofficial one). Kept out of screenshots and of the list of recent apps
 * for now always; the stage of security makes it an option. The client closes with the screen unless the service of the real time mode (or a job) still uses it, see [Telegram].
 */
class TelegramActivity : MetroActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        super.onCreate(savedInstanceState)
        Telegram.use("screen")
        offer(intent)
    }

    override fun onStart() {
        super.onStart()
        Telegram.foreground = true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        offer(intent)
    }

    /** A `t.me` link that the person chose to open with this app: only kept; the page asks before anything is opened or joined. */
    private fun offer(i: Intent?) {
        if (i?.action == Intent.ACTION_VIEW) TgIncoming.offer(i.data?.toString())
        // A notification or a shortcut: only an id (or "new message") is kept until the account is ready.
        TgOpen.offer(i)
    }

    override fun onStop() {
        super.onStop()
        Telegram.foreground = false
        TgPlayer.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) Telegram.drop("screen")
    }

    @Composable
    override fun Content() {
        val context = LocalContext.current
        CompositionLocalProvider(LocalAskNotifications provides true) { TelegramScreen { Telegram.session(context) } }
    }
}
