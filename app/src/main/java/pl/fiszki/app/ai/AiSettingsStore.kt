package pl.fiszki.app.ai

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import pl.fiszki.core.model.AiSettings

/** Process-wide singleton: DataStore refuses two instances on the same file. */
val Context.aiSettingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "ai_settings")

/**
 * The AI half of [pl.fiszki.core.ports.SettingsRepository]: base URL and model in DataStore, and the
 * API key stored only as [SecretCipher] ciphertext. The key is never logged and never part of a Flow.
 */
class AiSettingsStore(
    private val dataStore: DataStore<Preferences>,
    private val cipher: SecretCipher,
) {
    val aiSettings: Flow<AiSettings> = dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs ->
            AiSettings(
                baseUrl = prefs[BASE_URL]?.takeIf { it.isNotBlank() } ?: AiSettings.DEFAULT_BASE_URL,
                model = prefs[MODEL]?.takeIf { it.isNotBlank() } ?: AiSettings.DEFAULT_MODEL,
                hasApiKey = !prefs[API_KEY_CIPHERTEXT].isNullOrEmpty(),
            )
        }
        .distinctUntilChanged()

    suspend fun getAiSettings(): AiSettings = aiSettings.first()

    /** Blank values fall back to the defaults. */
    suspend fun updateAiSettings(baseUrl: String, model: String) {
        dataStore.edit { prefs ->
            prefs[BASE_URL] = baseUrl.trim().ifEmpty { AiSettings.DEFAULT_BASE_URL }
            prefs[MODEL] = model.trim().ifEmpty { AiSettings.DEFAULT_MODEL }
        }
    }

    /** Null when no key is stored or it can no longer be decrypted (the Keystore key was lost). */
    suspend fun getApiKey(): String? {
        val stored = try {
            dataStore.data.first()[API_KEY_CIPHERTEXT]
        } catch (e: IOException) {
            null
        } ?: return null
        return try {
            cipher.decrypt(Base64.getDecoder().decode(stored)).toString(Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    /** Null or blank removes the key. */
    suspend fun setApiKey(key: String?) {
        val trimmed = key?.trim().orEmpty()
        if (trimmed.isEmpty()) {
            dataStore.edit { it.remove(API_KEY_CIPHERTEXT) }
            return
        }
        val blob = Base64.getEncoder().encodeToString(cipher.encrypt(trimmed.toByteArray(Charsets.UTF_8)))
        dataStore.edit { it[API_KEY_CIPHERTEXT] = blob }
    }

    companion object {
        private val BASE_URL = stringPreferencesKey("base_url")
        private val MODEL = stringPreferencesKey("model")
        private val API_KEY_CIPHERTEXT = stringPreferencesKey("api_key_ciphertext")

        fun create(context: Context): AiSettingsStore =
            AiSettingsStore(context.applicationContext.aiSettingsDataStore, KeystoreSecretCipher())
    }
}
