package com.metrowin.metrogram.telegram

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.metrowin.metrogram.ui.MetroActivity

/**
 * MetroGram: a Telegram client on the API of Telegram (an unofficial one). Kept out of screenshots and of the list of recent apps
 * for now always; the stage of security makes it an option. The client closes with the screen.
 */
class TelegramActivity : MetroActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        super.onCreate(savedInstanceState)
        offer(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        offer(intent)
    }

    /** A `t.me` link that the person chose to open with this app: only kept; the page asks before anything is opened or joined. */
    private fun offer(i: Intent?) { if (i?.action == Intent.ACTION_VIEW) TgIncoming.offer(i.data?.toString()) }

    override fun onStop() {
        super.onStop()
        TgPlayer.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) Telegram.release()
    }

    @Composable
    override fun Content() {
        val context = LocalContext.current
        TelegramScreen { Telegram.session(context) }
    }
}
