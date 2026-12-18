package pl.fiszki.app.data.settings

import android.util.Base64
import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import pl.fiszki.core.model.AiSettings
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.StudySettings
import pl.fiszki.core.ports.SettingsRepository

class DataStoreSettingsRepository(
    private val store: DataStore<Preferences>,
    private val cipher: SecretCipher,
    /** Keystore calls are IPC to a TEE, and the first key generation can take hundreds of ms. */
    private val cipherDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : SettingsRepository {

    private val prefs: Flow<Preferences> = store.data.catch { e ->
        if (e is IOException) {
            Log.e(TAG, "Settings could not be read, using defaults", e)
            emit(emptyPreferences())
        } else {
            throw e
        }
    }

    override val studySettings: Flow<StudySettings> = prefs.map { it.toStudySettings() }.distinctUntilChanged()

    override suspend fun getStudySettings(): StudySettings = studySettings.first()

    override suspend fun updateStudySettings(transform: (StudySettings) -> StudySettings) {
        store.edit { p ->
            val next = transform(p.toStudySettings()).sanitized()
            p[NEW_PER_DAY] = next.newPerDay
            p[REVIEW_CAP] = next.reviewCap
            p[DESIRED_RETENTION] = next.desiredRetention
            p[HANDOVER_DAYS] = next.handoverDays
            p[AUTO_PLAY_AUDIO] = next.autoPlayAudio
            p[DAY_START_HOUR] = next.dayStartHour
        }
    }

    override val aiSettings: Flow<AiSettings> = prefs.map { it.toAiSettings() }.distinctUntilChanged()

    override suspend fun getAiSettings(): AiSettings = aiSettings.first()

    override suspend fun updateAiSettings(baseUrl: String, model: String) {
        store.edit { p ->
            p[AI_BASE_URL] = baseUrl.trim().ifEmpty { AiSettings.DEFAULT_BASE_URL }
            p[AI_MODEL] = model.trim().ifEmpty { AiSettings.DEFAULT_MODEL }
        }
    }

    override suspend fun getApiKey(): String? {
        val encoded = prefs.first()[API_KEY] ?: return null
        return try {
            withContext(cipherDispatcher) { String(cipher.decrypt(Base64.decode(encoded, Base64.NO_WRAP)), Charsets.UTF_8) }
        } catch (e: Exception) {
            // The Keystore key can disappear (e.g. after a device restore); the stored value is then
            // useless, so drop it and let the user enter the key again.
            Log.w(TAG, "Stored API key could not be decrypted; removing it (${e.javaClass.simpleName})")
            store.edit { it.remove(API_KEY) }
            null
        }
    }

    override suspend fun setApiKey(key: String?) {
        val trimmed = key?.trim()
        if (trimmed.isNullOrEmpty()) {
            store.edit { it.remove(API_KEY) }
            return
        }
        val encoded = withContext(cipherDispatcher) {
            Base64.encodeToString(cipher.encrypt(trimmed.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        }
        store.edit { it[API_KEY] = encoded }
    }

    override val deckSelection: Flow<DeckSelection> =
        prefs.map { decodeSelection(it[DECK_SELECTION]) }.distinctUntilChanged()

    override suspend fun setDeckSelection(selection: DeckSelection) {
        store.edit { it[DECK_SELECTION] = encodeSelection(selection) }
    }

    override suspend fun getSeededStarterVersion(): Int = prefs.first()[SEEDED_STARTER_VERSION] ?: 0

    override suspend fun setSeededStarterVersion(version: Int) {
        store.edit { it[SEEDED_STARTER_VERSION] = version }
    }

    override suspend fun getSeededStarterKeys(): Set<String> = prefs.first()[SEEDED_STARTER_KEYS].orEmpty()

    override suspend fun setSeededStarterKeys(keys: Set<String>) {
        store.edit { it[SEEDED_STARTER_KEYS] = keys }
    }

    private fun Preferences.toStudySettings(): StudySettings {
        val defaults = StudySettings()
        return StudySettings(
            newPerDay = this[NEW_PER_DAY] ?: defaults.newPerDay,
            reviewCap = this[REVIEW_CAP] ?: defaults.reviewCap,
            desiredRetention = this[DESIRED_RETENTION] ?: defaults.desiredRetention,
            handoverDays = this[HANDOVER_DAYS] ?: defaults.handoverDays,
            autoPlayAudio = this[AUTO_PLAY_AUDIO] ?: defaults.autoPlayAudio,
            dayStartHour = this[DAY_START_HOUR] ?: defaults.dayStartHour,
        ).sanitized()
    }

    private fun Preferences.toAiSettings() = AiSettings(
        baseUrl = this[AI_BASE_URL] ?: AiSettings.DEFAULT_BASE_URL,
        model = this[AI_MODEL] ?: AiSettings.DEFAULT_MODEL,
        hasApiKey = this[API_KEY] != null,
    )

    companion object {
        private const val TAG = "FiszkiSettings"

        private val NEW_PER_DAY = intPreferencesKey("study.newPerDay")
        private val REVIEW_CAP = intPreferencesKey("study.reviewCap")
        private val DESIRED_RETENTION = doublePreferencesKey("study.desiredRetention")
        private val HANDOVER_DAYS = intPreferencesKey("study.handoverDays")
        private val AUTO_PLAY_AUDIO = booleanPreferencesKey("study.autoPlayAudio")
        private val DAY_START_HOUR = intPreferencesKey("study.dayStartHour")
        private val AI_BASE_URL = stringPreferencesKey("ai.baseUrl")
        private val AI_MODEL = stringPreferencesKey("ai.model")
        private val API_KEY = stringPreferencesKey("ai.apiKey.encrypted")
        private val DECK_SELECTION = stringPreferencesKey("home.deckSelection")
        private val SEEDED_STARTER_VERSION = intPreferencesKey("starter.seededVersion")
        private val SEEDED_STARTER_KEYS = stringSetPreferencesKey("starter.seededKeys")

        private const val ALL = "all"
        private const val UNASSIGNED = "u"

        /** "all", or comma-separated deck ids with an optional "u" for "Sans paquet". */
        internal fun encodeSelection(selection: DeckSelection): String = when (selection) {
            DeckSelection.All -> ALL
            is DeckSelection.Some -> (selection.deckIds.sorted().map(Long::toString) +
                listOfNotNull(UNASSIGNED.takeIf { selection.includeUnassigned })).joinToString(",")
        }

        internal fun decodeSelection(value: String?): DeckSelection {
            if (value == null || value == ALL) return DeckSelection.All
            val parts = value.split(',').map(String::trim).filter(String::isNotEmpty)
            val ids = parts.mapNotNull(String::toLongOrNull).toSet()
            val unassigned = UNASSIGNED in parts
            val selection = DeckSelection.Some(ids, unassigned)
            return if (selection.isEmpty) DeckSelection.All else selection
        }

        internal fun StudySettings.sanitized(): StudySettings = copy(
            newPerDay = newPerDay.coerceIn(StudySettings.NEW_PER_DAY_RANGE),
            reviewCap = reviewCap.coerceIn(StudySettings.REVIEW_CAP_RANGE),
            desiredRetention = desiredRetention.takeIf { !it.isNaN() }
                ?.coerceIn(StudySettings.DESIRED_RETENTION_RANGE) ?: StudySettings().desiredRetention,
            handoverDays = handoverDays.coerceIn(StudySettings.HANDOVER_DAYS_RANGE),
            dayStartHour = dayStartHour.coerceIn(0, 23),
        )
    }
}
