package pl.fiszki.app.tts

import android.content.Context
import pl.fiszki.core.ports.Speaker

/** Android TextToSpeech adapter for [Speaker] (pl-PL, lazy init, never crashes). */
class TtsModule(private val context: Context) {
    val speaker: Speaker by lazy { AndroidSpeaker(AndroidTtsEngine.Factory(context.applicationContext)) }
}
