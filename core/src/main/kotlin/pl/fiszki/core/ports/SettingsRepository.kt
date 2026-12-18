package pl.fiszki.core.ports

import kotlinx.coroutines.flow.Flow
import pl.fiszki.core.model.AiSettings
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.StudySettings

interface SettingsRepository {
    val studySettings: Flow<StudySettings>

    suspend fun getStudySettings(): StudySettings

    suspend fun updateStudySettings(transform: (StudySettings) -> StudySettings)

    /** [AiSettings.hasApiKey] reflects whether a key is stored; the key itself never goes through a Flow. */
    val aiSettings: Flow<AiSettings>

    suspend fun getAiSettings(): AiSettings

    suspend fun updateAiSettings(baseUrl: String, model: String)

    /** Decrypted API key, or null when none is stored. Never log it. */
    suspend fun getApiKey(): String?

    /** Stores the key encrypted; null or blank removes it. */
    suspend fun setApiKey(key: String?)

    /** Last deck selection used on the home screen; defaults to [DeckSelection.All]. */
    val deckSelection: Flow<DeckSelection>

    suspend fun setDeckSelection(selection: DeckSelection)

    /** Version of the starter deck asset last seeded; 0 before the first seeding. */
    suspend fun getSeededStarterVersion(): Int

    suspend fun setSeededStarterVersion(version: Int)
}
