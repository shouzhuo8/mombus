package com.mom.bus.voice

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Says sentences in Mandarin with a speech engine the phone has, a little slower than normal.
 *
 * Phones differ in what they ship: the default engine may not be set, or may not speak Chinese.
 * So the default engine is tried first and, when it is no good, every other engine installed.
 * Until an engine is up (it takes a moment after launch) the last sentence given is kept and said then.
 * The voice plays on the media volume, which the app makes sure is turned up.
 */
class Speaker(context: Context) {
    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var engine: TextToSpeech? = null
    private val candidates: List<String?> = engines()

    @Volatile
    private var ready = false
    private var waiting: String? = null
    private var tried = 0
    private var count = 0

    /** Runs on the main thread once it is known whether the phone has a voice that speaks Chinese. */
    var onSettled: ((Boolean) -> Unit)? = null

    init {
        connect()
    }

    /** The phone's default engine first (null), then every engine installed, without repeats. */
    private fun engines(): List<String?> {
        val installed = try {
            context.packageManager
                .queryIntentServices(Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE), 0)
                .mapNotNull { it.serviceInfo?.packageName }
                .distinct()
        } catch (error: Exception) {
            emptyList()
        }
        return listOf<String?>(null) + installed
    }

    private fun connect() {
        if (tried >= candidates.size) {
            main.post { onSettled?.invoke(false) }
            return
        }
        engine = TextToSpeech(context, { status -> initialise(status == TextToSpeech.SUCCESS) }, candidates[tried])
    }

    private fun initialise(success: Boolean) {
        var speech: TextToSpeech? = if (success) engine else null
        if (speech != null) {
            val language = speech.setLanguage(Locale.SIMPLIFIED_CHINESE)
            if (language == TextToSpeech.LANG_MISSING_DATA || language == TextToSpeech.LANG_NOT_SUPPORTED) speech = null
        }
        if (speech == null) {
            // This engine is no good: try the next one the phone has.
            main.post {
                engine?.shutdown()
                engine = null
                tried += 1
                connect()
            }
            return
        }
        speech.setSpeechRate(SPEECH_RATE)
        speech.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        ready = true
        val pending = waiting
        waiting = null
        main.post {
            onSettled?.invoke(true)
            if (pending != null) say(pending)
        }
    }

    /** Replaces whatever is being said. */
    fun speak(sentence: String) {
        if (sentence.isBlank()) return
        if (ready) say(sentence) else waiting = sentence
    }

    private fun say(sentence: String) {
        engine?.speak(sentence, TextToSpeech.QUEUE_FLUSH, null, "say-${++count}")
    }

    fun shutdown() {
        ready = false
        onSettled = null
        engine?.shutdown()
        engine = null
    }

    private companion object {
        const val SPEECH_RATE = 0.85f
    }
}
