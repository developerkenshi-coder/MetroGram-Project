package com.metrowin.metrogram.call

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.View

/** A made-up media engine for the made-up Telegram of the debug build: it connects after a moment and paints the video areas in one colour. */
object DemoCallEngine : CallEngine {
    override val versions = listOf("9.0.0")
    override val maxLayer = 92

    override fun start(config: CallConfig, events: CallEvents): CallSession {
        val later = Handler(Looper.getMainLooper())
        later.postDelayed({ events.state(EngineState.ESTABLISHED); events.signalBars(4) }, 1_500)
        return object : CallSession {
            override fun signaling(data: ByteArray) {}
            override fun mute(muted: Boolean) {}
            override fun network(type: Int) {}
            override fun camera(camera: CallCamera?) {}
            override fun remoteView(view: View?) {}
            override fun relayId() = 0L
            override fun stop(done: (String) -> Unit) { later.removeCallbacksAndMessages(null); done("demo") }
        }
    }

    override fun camera(context: Context, front: Boolean) = object : CallCamera {
        override fun flip(front: Boolean) {}
        override fun preview(view: View?) {}
        override fun close() {}
    }

    override fun videoView(context: Context) = View(context).apply { setBackgroundColor(Color.DKGRAY) }
}
