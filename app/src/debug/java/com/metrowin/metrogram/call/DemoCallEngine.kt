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

    override fun screen(context: Context, permission: android.content.Intent) = camera(context, false)

    /** Joins at once and then hears the first made-up voice speaking now and then. */
    override fun group(screen: CallCamera?, logPath: String, events: GroupEvents): GroupSession {
        val later = Handler(Looper.getMainLooper())
        return object : GroupSession {
            private var loud = false
            private val talk = object : Runnable {
                override fun run() {
                    loud = !loud
                    events.levels(intArrayOf(1001), floatArrayOf(if (loud) 0.6f else 0f))
                    later.postDelayed(this, 2_000)
                }
            }
            override fun payload() { later.post { events.payload(4242, "{}") } }
            override fun response(json: String) { later.postDelayed({ events.connected(true); talk.run() }, 800) }
            override fun mute(muted: Boolean) {}
            override fun camera(camera: CallCamera?) {}
            override fun sources(owners: Map<Int, Long>) {}
            override fun videos(asks: List<VideoAsk>) {}
            override fun video(endpoint: String, view: View?) {}
            override fun volume(source: Int, volume: Double) {}
            override fun stop() { later.removeCallbacksAndMessages(null) }
        }
    }
}
