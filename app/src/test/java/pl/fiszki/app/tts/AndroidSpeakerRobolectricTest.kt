package pl.fiszki.app.tts

import android.app.Application
import android.content.Intent
import android.speech.tts.TextToSpeech
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowTextToSpeech
import pl.fiszki.core.ports.SpeakerAvailability

/** Runs the real [AndroidTtsEngine] against Robolectric's TextToSpeech shadow. */
@RunWith(AndroidJUnit4::class)
class AndroidSpeakerRobolectricTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    private fun startedSpeaker(): Pair<AndroidSpeaker, ShadowTextToSpeech> {
        val speaker = TtsModule(app).speaker as AndroidSpeaker
        speaker.warmUp()
        ShadowLooper.idleMainLooper()
        val tts = ShadowTextToSpeech.getLastTextToSpeechInstance()
        assertNotNull("a TextToSpeech was created", tts)
        return speaker to shadowOf(tts)
    }

    @Test
    fun polishAvailableMeansReadyAndSpeaks() {
        ShadowTextToSpeech.addLanguageAvailability(Locale("pl", "PL"))
        val (speaker, shadow) = startedSpeaker()

        shadow.onInitListener.onInit(TextToSpeech.SUCCESS)
        ShadowLooper.idleMainLooper()
        assertEquals(SpeakerAvailability.READY, speaker.availability.value)

        speaker.speak("Dzień dobry")
        ShadowLooper.idleMainLooper()
        assertEquals("Dzień dobry", shadow.lastSpokenText)
    }

    @Test
    fun noPolishMeansMissingVoice() {
        val (speaker, shadow) = startedSpeaker()

        shadow.onInitListener.onInit(TextToSpeech.SUCCESS)
        ShadowLooper.idleMainLooper()

        assertEquals(SpeakerAvailability.MISSING_VOICE, speaker.availability.value)
    }

    @Test
    fun engineErrorMeansUnavailable() {
        val (speaker, shadow) = startedSpeaker()

        shadow.onInitListener.onInit(TextToSpeech.ERROR)
        ShadowLooper.idleMainLooper()

        assertEquals(SpeakerAvailability.UNAVAILABLE, speaker.availability.value)
        assertTrue(shadow.isShutdown)
    }

    @Test
    fun installerFallsBackAndNeverThrows() {
        val shadowApp = shadowOf(app)

        assertTrue(TtsInstall.openInstaller(app))
        val started = shadowApp.nextStartedActivity
        assertEquals(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA, started.action)
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertFalse(TtsInstall.installVoiceIntent().action.isNullOrEmpty())
    }
}
