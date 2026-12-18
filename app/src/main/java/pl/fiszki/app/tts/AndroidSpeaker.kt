package pl.fiszki.app.tts

import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.util.Log
import java.util.Locale
import java.util.concurrent.Executor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import pl.fiszki.core.ports.Speaker
import pl.fiszki.core.ports.SpeakerAvailability

/**
 * [Speaker] over Android TextToSpeech in pl-PL. The engine starts on the first [warmUp] or [speak];
 * every engine call is guarded so a broken or missing engine shows up as [availability], never as
 * an exception.
 *
 * All mutable state lives on [mainExecutor]: public calls only post work there, so they are safe
 * from any thread.
 *
 * Two behaviours beyond the port's contract: text passed to [speak] while the engine is starting is
 * kept (latest only) and spoken once READY, so auto-play of the first card is not lost to start-up
 * time; and [warmUp] while MISSING_VOICE or UNAVAILABLE starts a fresh engine, so returning from the
 * voice installer and calling it again picks up the new voice.
 */
class AndroidSpeaker(
    private val engineFactory: TtsEngine.Factory,
    private val mainExecutor: Executor = MainThreadExecutor,
    private val locale: Locale = POLISH,
    private val speechRate: Float = DEFAULT_SPEECH_RATE,
) : Speaker {

    private val state = MutableStateFlow(SpeakerAvailability.INITIALIZING)
    override val availability: StateFlow<SpeakerAvailability> = state.asStateFlow()

    private var engine: TtsEngine? = null
    private var startup: Startup? = null
    private var pendingText: String? = null
    private var utteranceCounter = 0L

    override fun warmUp() = onMain { startIfNeeded() }

    override fun speak(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return
        onMain {
            val ready = engine?.takeIf { state.value == SpeakerAvailability.READY }
            when {
                ready != null -> speakNow(ready, trimmed)
                startup != null -> pendingText = trimmed
                state.value == SpeakerAvailability.INITIALIZING -> {
                    pendingText = trimmed
                    startIfNeeded()
                }
                else -> Unit
            }
        }
    }

    override fun stop() = onMain {
        pendingText = null
        engine?.let { guarded("stop") { it.stop() } }
    }

    override fun shutdown() = onMain {
        startup = null
        pendingText = null
        engine?.let { guarded("shutdown") { it.shutdown() } }
        engine = null
        state.value = SpeakerAvailability.INITIALIZING
    }

    private fun startIfNeeded() {
        if (startup != null) return
        if (engine != null && state.value == SpeakerAvailability.READY) return
        engine?.let { guarded("shutdown") { it.shutdown() } }
        engine = null
        state.value = SpeakerAvailability.INITIALIZING

        val attempt = Startup()
        startup = attempt
        val created = guarded("create") {
            engineFactory.create { success -> onMain { attempt.initialized(success) } }
        }
        if (created == null) {
            startup = null
            pendingText = null
            state.value = SpeakerAvailability.UNAVAILABLE
        } else {
            attempt.created(created)
        }
    }

    /** One engine start; the init callback may arrive before or after the constructor returns. */
    private inner class Startup {
        private var created: TtsEngine? = null
        private var result: Boolean? = null

        fun created(engine: TtsEngine) {
            created = engine
            if (result != null) finish()
        }

        fun initialized(success: Boolean) {
            if (result != null) return
            result = success
            if (created != null) finish()
        }

        private fun finish() {
            val started = created ?: return
            if (startup !== this) {
                guarded("shutdown") { started.shutdown() }
                return
            }
            startup = null
            val availability = if (result == true) configure(started) else SpeakerAvailability.UNAVAILABLE
            if (availability == SpeakerAvailability.UNAVAILABLE) {
                guarded("shutdown") { started.shutdown() }
            } else {
                engine = started
            }
            state.value = availability
            val text = pendingText
            pendingText = null
            if (availability == SpeakerAvailability.READY && text != null) speakNow(started, text)
        }
    }

    private fun configure(engine: TtsEngine): SpeakerAvailability {
        val available = guarded("isLanguageAvailable") { engine.isLanguageAvailable(locale) }
            ?: return SpeakerAvailability.UNAVAILABLE
        if (available.isMissing()) return SpeakerAvailability.MISSING_VOICE
        val set = guarded("setLanguage") { engine.setLanguage(locale) } ?: return SpeakerAvailability.UNAVAILABLE
        if (set.isMissing()) return SpeakerAvailability.MISSING_VOICE
        // Some engines report the language as available while its voice data is not downloaded yet.
        if (guarded("voices") { engine.voiceDataInstalled(locale) } == false) return SpeakerAvailability.MISSING_VOICE
        guarded("setSpeechRate") { engine.setSpeechRate(speechRate) }
        return SpeakerAvailability.READY
    }

    private fun Int.isMissing() = this == TextToSpeech.LANG_MISSING_DATA || this == TextToSpeech.LANG_NOT_SUPPORTED

    private fun speakNow(engine: TtsEngine, text: String) {
        guarded("speak") { engine.speak(text, "fiszki-${++utteranceCounter}") }
    }

    private fun onMain(block: () -> Unit) {
        try {
            mainExecutor.execute {
                try {
                    block()
                } catch (e: Exception) {
                    Log.w(TAG, "TTS task failed", e)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "TTS task rejected", e)
        }
    }

    private inline fun <T> guarded(what: String, block: () -> T): T? = try {
        block()
    } catch (e: Exception) {
        Log.w(TAG, "TTS $what failed", e)
        null
    }

    /** TextToSpeech must be created on a looper thread, and its callbacks arrive on the main one. */
    object MainThreadExecutor : Executor {
        private val handler by lazy { Handler(Looper.getMainLooper()) }

        override fun execute(command: Runnable) {
            if (Looper.myLooper() == Looper.getMainLooper()) command.run() else handler.post(command)
        }
    }

    companion object {
        val POLISH: Locale = Locale("pl", "PL")

        /** Slightly slower than normal speech, easier for a learner to follow. */
        const val DEFAULT_SPEECH_RATE = 0.9f
        private const val TAG = "FiszkiTts"
    }
}
