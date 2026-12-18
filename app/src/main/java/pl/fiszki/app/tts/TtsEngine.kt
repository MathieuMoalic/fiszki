package pl.fiszki.app.tts

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import java.util.Locale

/** The slice of [TextToSpeech] the speaker uses, so tests can run without an engine. */
interface TtsEngine {
    /** A [TextToSpeech] LANG_* code. */
    fun isLanguageAvailable(locale: Locale): Int

    fun setLanguage(locale: Locale): Int

    /**
     * Whether a voice for [locale]'s language has its data on the device; null when the engine
     * lists no voice for it, so only [isLanguageAvailable] can tell.
     */
    fun voiceDataInstalled(locale: Locale): Boolean?

    fun setSpeechRate(rate: Float)

    fun speak(text: String, utteranceId: String): Int

    fun stop()

    fun shutdown()

    fun interface Factory {
        /** [onInit] is called once with whether the engine started. */
        fun create(onInit: (success: Boolean) -> Unit): TtsEngine
    }
}

class AndroidTtsEngine(context: Context, onInit: (Boolean) -> Unit) : TtsEngine {
    private val tts = TextToSpeech(context.applicationContext) { status -> onInit(status == TextToSpeech.SUCCESS) }

    override fun isLanguageAvailable(locale: Locale): Int = tts.isLanguageAvailable(locale)

    override fun setLanguage(locale: Locale): Int = tts.setLanguage(locale)

    override fun voiceDataInstalled(locale: Locale): Boolean? {
        val voices: List<Voice> = tts.voices.orEmpty().filter { it.locale.language == locale.language }
        if (voices.isEmpty()) return null
        return voices.any { TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty() }
    }

    override fun setSpeechRate(rate: Float) {
        tts.setSpeechRate(rate)
    }

    override fun speak(text: String, utteranceId: String): Int =
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)

    override fun stop() {
        tts.stop()
    }

    override fun shutdown() {
        tts.shutdown()
    }

    class Factory(private val context: Context) : TtsEngine.Factory {
        override fun create(onInit: (Boolean) -> Unit): TtsEngine = AndroidTtsEngine(context, onInit)
    }
}
