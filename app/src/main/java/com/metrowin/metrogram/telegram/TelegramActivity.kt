package com.metrowin.metrogram.telegram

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
    }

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
