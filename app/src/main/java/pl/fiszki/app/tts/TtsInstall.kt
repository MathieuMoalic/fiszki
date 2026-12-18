package pl.fiszki.app.tts

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import android.util.Log

/** Opening the system screens that install a Polish voice. */
object TtsInstall {
    private const val TTS_SETTINGS_ACTION = "com.android.settings.TTS_SETTINGS"

    fun installVoiceIntent(): Intent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)

    fun ttsSettingsIntent(): Intent = Intent(TTS_SETTINGS_ACTION)

    /**
     * Opens the engine's voice installer, or the TTS settings when no engine handles it.
     * Returns false when neither screen exists.
     */
    fun openInstaller(context: Context): Boolean {
        for (intent in listOf(installVoiceIntent(), ttsSettingsIntent())) {
            if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
                return true
            } catch (e: ActivityNotFoundException) {
                continue
            } catch (e: SecurityException) {
                Log.w("FiszkiTts", "Cannot open ${intent.action}", e)
                continue
            }
        }
        return false
    }
}
