package com.metrowin.metrogram.call

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.telegram.messenger.voip.PlaybackTap

/**
 * Live captions of what the other side says. Only the recognizer that runs on the phone is used (Android 13 and later): the voice of a call never goes to a server.
 * The language is the one of the phone, and it needs to be installed for offline recognition.
 */
object CallCaptions {
    private val state = MutableStateFlow("")
    val text: StateFlow<String> = state

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var pipe: Array<ParcelFileDescriptor>? = null

    fun supported(context: Context) = Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    fun start(context: Context) {
        if (Build.VERSION.SDK_INT >= 33 && supported(context)) main.post { listen(context.applicationContext) }
    }

    fun stop() {
        main.post {
            PlaybackTap.sink = null
            recognizer?.destroy()
            recognizer = null
            pipe?.forEach { runCatching { it.close() } }
            pipe = null
            state.value = ""
        }
    }

    @RequiresApi(33)
    private fun listen(context: Context) {
        recognizer?.destroy()
        pipe?.forEach { runCatching { it.close() } }
        val ends = ParcelFileDescriptor.createPipe()
        pipe = ends
        // The audio thread must never wait: what does not fit in the queue is lost.
        val queue = ArrayBlockingQueue<ByteArray>(50)
        var started = false
        PlaybackTap.sink = PlaybackTap.Sink { pcm, rate, channels ->
            queue.offer(pcm)
            if (!started) {
                started = true
                main.post { begin(context, ends[0], rate, channels) }
                thread(name = "captions") {
                    runCatching {
                        ParcelFileDescriptor.AutoCloseOutputStream(ends[1]).use { out -> while (pipe === ends) queue.poll(1, java.util.concurrent.TimeUnit.SECONDS)?.let(out::write) }
                    }
                }
            }
        }
    }

    @RequiresApi(33)
    private fun begin(context: Context, source: ParcelFileDescriptor, rate: Int, channels: Int) {
        val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            private fun show(b: Bundle?) {
                b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { state.value = it.takeLast(240) }
            }
            override fun onPartialResults(partialResults: Bundle?) = show(partialResults)
            override fun onSegmentResults(segmentResults: Bundle) = show(segmentResults)
            override fun onResults(results: Bundle?) { show(results); again() }
            override fun onError(error: Int) {
                // Silence ends a session: a new one starts. Anything else (no language on the phone) ends the captions.
                if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) again()
            }
            private fun again() { if (recognizer === r) listen(context) }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        r.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, source)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, channels)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, rate)
                .putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE),
        )
    }
}
