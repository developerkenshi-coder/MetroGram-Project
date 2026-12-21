package com.metrowin.metrogram.notify

import android.content.Context
import android.speech.tts.TextToSpeech
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowTextToSpeech

/** The speech of the system and the buttons of the headset, on the Robolectric shadows. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SystemSpeakerTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun idle() = shadowOf(android.os.Looper.getMainLooper()).idle()

    private fun shadowOfTts(speaker: SystemSpeaker): ShadowTextToSpeech {
        val f = SystemSpeaker::class.java.getDeclaredField("tts").apply { isAccessible = true }
        return shadowOf(f.get(speaker) as TextToSpeech)
    }

    /** The engine of the system answers that it is ready (the shadow waits for the test to say so). */
    private fun ready(speaker: SystemSpeaker) { shadowOfTts(speaker).onInitListener.onInit(TextToSpeech.SUCCESS); idle() }

    @Test fun whatIsSaidIsSpoken() {
        val speaker = SystemSpeaker(context)
        speaker.speak("hello", {})
        ready(speaker)
        assertEquals("hello", shadowOfTts(speaker).lastSpokenText)
    }

    @Test fun aLongTextIsCutAtTheLimit() {
        val speaker = SystemSpeaker(context)
        speaker.speak("x".repeat(SystemSpeaker.MAX_SPOKEN + 100), {})
        ready(speaker)
        assertEquals(SystemSpeaker.MAX_SPOKEN, shadowOfTts(speaker).lastSpokenText.length)
    }

    @Test fun theEndOfTheUtteranceTellsTheCallerOnceAndNotForAnotherId() {
        var done = 0
        val speaker = SystemSpeaker(context)
        speaker.speak("hello", { done++ })
        ready(speaker)
        val f = SystemSpeaker::class.java.getDeclaredField("tts").apply { isAccessible = true }
        val tts = f.get(speaker) as TextToSpeech
        val l = TextToSpeech::class.java.getDeclaredField("mUtteranceProgressListener").apply { isAccessible = true }
        val listener = l.get(tts) as android.speech.tts.UtteranceProgressListener
        // The shadow ends the utterance by itself: the caller was told once; another id tells nothing more.
        assertEquals(1, done)
        listener.onDone("another")
        assertEquals(1, done)
    }

    @Test fun anEngineThatFailsToStartStillEndsTheReading() {
        var done = 0
        val speaker = SystemSpeaker(context)
        speaker.speak("hello", { done++ })
        shadowOfTts(speaker).onInitListener.onInit(TextToSpeech.ERROR)
        idle()
        assertEquals(1, done)
    }

    @Test fun stopLetsGoOfTheEngine() {
        val speaker = SystemSpeaker(context)
        speaker.speak("hello", {})
        ready(speaker)
        speaker.stop()
        assertTrue(shadowOfTts(speaker).isStopped)
    }

    @Test fun theHeadsetKeysCanBeArmedAndReleasedAndReleasedAgain() {
        val keys = HeadsetKeys(context, ttl = 1000)
        keys.arm({}, {})
        idle()
        keys.release()
        idle()
        keys.release()
        idle()
    }
}
