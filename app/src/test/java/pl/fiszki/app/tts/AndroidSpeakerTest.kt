package pl.fiszki.app.tts

import android.speech.tts.TextToSpeech
import java.util.Locale
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import pl.fiszki.core.ports.SpeakerAvailability

class AndroidSpeakerTest {
    private class FakeEngine(
        var languageResult: Int = TextToSpeech.LANG_COUNTRY_AVAILABLE,
        var voiceInstalled: Boolean? = true,
        var throwOnSpeak: Boolean = false,
    ) : TtsEngine {
        val spoken = mutableListOf<String>()
        var language: Locale? = null
        var stopped = 0
        var shutDown = false

        override fun isLanguageAvailable(locale: Locale) = languageResult
        override fun setLanguage(locale: Locale): Int {
            language = locale
            return languageResult
        }
        override fun voiceDataInstalled(locale: Locale) = voiceInstalled
        override fun setSpeechRate(rate: Float) = Unit
        override fun speak(text: String, utteranceId: String): Int {
            if (throwOnSpeak) throw IllegalStateException("engine died")
            spoken += text
            return TextToSpeech.SUCCESS
        }
        override fun stop() {
            stopped++
        }
        override fun shutdown() {
            shutDown = true
        }
    }

    /** Captures the init callback so each test decides when and how the engine starts. */
    private class FakeFactory(private val engines: () -> FakeEngine = { FakeEngine() }) : TtsEngine.Factory {
        val created = mutableListOf<FakeEngine>()
        var pendingInit: ((Boolean) -> Unit)? = null
        var initSynchronously: Boolean? = null
        var throwOnCreate = false

        override fun create(onInit: (Boolean) -> Unit): TtsEngine {
            if (throwOnCreate) throw RuntimeException("no TTS service")
            val engine = engines()
            created += engine
            initSynchronously?.let { onInit(it) } ?: run { pendingInit = onInit }
            return engine
        }

        fun finishInit(success: Boolean) {
            pendingInit!!.invoke(success)
            pendingInit = null
        }
    }

    private val direct = Executor { it.run() }

    @Test
    fun startsLazilyAndBecomesReadyWithPolish() {
        val factory = FakeFactory()
        val speaker = AndroidSpeaker(factory, direct)
        assertEquals(SpeakerAvailability.INITIALIZING, speaker.availability.value)
        assertTrue(factory.created.isEmpty())

        speaker.warmUp()
        speaker.warmUp()
        assertEquals(1, factory.created.size)
        factory.finishInit(true)

        assertEquals(SpeakerAvailability.READY, speaker.availability.value)
        assertEquals(Locale("pl", "PL"), factory.created.single().language)
        speaker.speak("  Dzień dobry ")
        assertEquals(listOf("Dzień dobry"), factory.created.single().spoken)
    }

    @Test
    fun textSpokenWhileStartingIsPlayedOnceReady() {
        val factory = FakeFactory()
        val speaker = AndroidSpeaker(factory, direct)

        speaker.speak("pierwszy")
        speaker.speak("drugi")
        factory.finishInit(true)

        assertEquals(listOf("drugi"), factory.created.single().spoken)
    }

    @Test
    fun initCallbackBeforeConstructorReturnsIsHandled() {
        val factory = FakeFactory().apply { initSynchronously = true }
        val speaker = AndroidSpeaker(factory, direct)

        speaker.speak("tak")

        assertEquals(SpeakerAvailability.READY, speaker.availability.value)
        assertEquals(listOf("tak"), factory.created.single().spoken)
    }

    @Test
    fun missingPolishDataIsReported() {
        val factory = FakeFactory { FakeEngine(languageResult = TextToSpeech.LANG_MISSING_DATA) }
        val speaker = AndroidSpeaker(factory, direct)

        speaker.speak("nie")
        factory.finishInit(true)

        assertEquals(SpeakerAvailability.MISSING_VOICE, speaker.availability.value)
        assertTrue(factory.created.single().spoken.isEmpty())
    }

    @Test
    fun unsupportedLanguageIsAMissingVoice() {
        val factory = FakeFactory { FakeEngine(languageResult = TextToSpeech.LANG_NOT_SUPPORTED) }
        val speaker = AndroidSpeaker(factory, direct)

        speaker.warmUp()
        factory.finishInit(true)

        assertEquals(SpeakerAvailability.MISSING_VOICE, speaker.availability.value)
    }

    @Test
    fun voiceListedButNotDownloadedIsAMissingVoice() {
        val factory = FakeFactory { FakeEngine(voiceInstalled = false) }
        val speaker = AndroidSpeaker(factory, direct)

        speaker.warmUp()
        factory.finishInit(true)

        assertEquals(SpeakerAvailability.MISSING_VOICE, speaker.availability.value)
    }

    @Test
    fun unknownVoiceListTrustsLanguageAvailability() {
        val factory = FakeFactory { FakeEngine(voiceInstalled = null) }
        val speaker = AndroidSpeaker(factory, direct)

        speaker.warmUp()
        factory.finishInit(true)

        assertEquals(SpeakerAvailability.READY, speaker.availability.value)
    }

    @Test
    fun failedInitIsUnavailableAndShutsTheEngineDown() {
        val factory = FakeFactory()
        val speaker = AndroidSpeaker(factory, direct)

        speaker.warmUp()
        factory.finishInit(false)
        speaker.speak("cisza")

        assertEquals(SpeakerAvailability.UNAVAILABLE, speaker.availability.value)
        assertTrue(factory.created.single().shutDown)
        assertTrue(factory.created.single().spoken.isEmpty())
    }

    @Test
    fun noEngineAtAllIsUnavailableNotACrash() {
        val factory = FakeFactory().apply { throwOnCreate = true }
        val speaker = AndroidSpeaker(factory, direct)

        speaker.warmUp()
        speaker.speak("nic")
        speaker.stop()
        speaker.shutdown()

        assertEquals(SpeakerAvailability.INITIALIZING, speaker.availability.value)
    }

    @Test
    fun warmUpAfterMissingVoiceStartsAFreshEngine() {
        var installed = false
        val factory = FakeFactory {
            FakeEngine(languageResult = if (installed) TextToSpeech.LANG_AVAILABLE else TextToSpeech.LANG_MISSING_DATA)
        }
        val speaker = AndroidSpeaker(factory, direct)
        speaker.warmUp()
        factory.finishInit(true)
        assertEquals(SpeakerAvailability.MISSING_VOICE, speaker.availability.value)

        installed = true
        speaker.warmUp()
        factory.finishInit(true)

        assertEquals(SpeakerAvailability.READY, speaker.availability.value)
        assertEquals(2, factory.created.size)
        assertTrue(factory.created[0].shutDown)
    }

    @Test
    fun engineErrorsNeverEscape() {
        val factory = FakeFactory { FakeEngine(throwOnSpeak = true) }
        val speaker = AndroidSpeaker(factory, direct)
        speaker.warmUp()
        factory.finishInit(true)

        speaker.speak("boom")
        speaker.stop()

        assertEquals(SpeakerAvailability.READY, speaker.availability.value)
    }

    @Test
    fun shutdownReleasesAndALaterSpeakRestarts() {
        val factory = FakeFactory()
        val speaker = AndroidSpeaker(factory, direct)
        speaker.warmUp()
        factory.finishInit(true)

        speaker.shutdown()
        assertTrue(factory.created[0].shutDown)
        assertEquals(SpeakerAvailability.INITIALIZING, speaker.availability.value)

        speaker.speak("znowu")
        factory.finishInit(true)
        assertEquals(listOf("znowu"), factory.created[1].spoken)
    }

    @Test
    fun shutdownDuringStartDiscardsTheLateEngine() {
        val factory = FakeFactory()
        val speaker = AndroidSpeaker(factory, direct)
        speaker.speak("za późno")

        speaker.shutdown()
        factory.finishInit(true)

        assertEquals(SpeakerAvailability.INITIALIZING, speaker.availability.value)
        assertTrue(factory.created.single().shutDown)
        assertTrue(factory.created.single().spoken.isEmpty())
    }

    @Test
    fun stopDropsPendingText() {
        val factory = FakeFactory()
        val speaker = AndroidSpeaker(factory, direct)
        speaker.speak("nie mów")

        speaker.stop()
        factory.finishInit(true)

        assertTrue(factory.created.single().spoken.isEmpty())
    }
}
