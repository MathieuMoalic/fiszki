package pl.fiszki.core.backup

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.Gender
import pl.fiszki.core.model.WordKind
import pl.fiszki.core.model.WordSource

/**
 * The full JSON backup (Réglages > Exporter). Ids are the store's ids at export time and only link
 * records within the file. Neither the API key nor the AI provider settings are included.
 */
@Serializable
data class BackupFile(
    val format: String = FORMAT,
    val formatVersion: Int = FORMAT_VERSION,
    val exportedAt: Long,
    val settings: BackupSettings,
    val decks: List<BackupDeck>,
    val words: List<BackupWord>,
    val memberships: List<BackupMembership>,
    val cards: List<BackupCard>,
    val reviewLogs: List<BackupReviewLog>,
    val dismissedDuplicates: List<BackupWordPair> = emptyList(),
    val seededStarterVersion: Int = 0,
    /** [pl.fiszki.core.ports.SettingsRepository.getSeededStarterKeys]; absent in older files. */
    val seededStarterKeys: List<String>? = null,
) {
    companion object {
        const val FORMAT = "fiszki-backup"
        const val FORMAT_VERSION = 1

        val json = Json {
            prettyPrint = true
            ignoreUnknownKeys = true
            encodeDefaults = true
            explicitNulls = false
        }

        fun encode(file: BackupFile): String = json.encodeToString(serializer(), file)

        fun decode(text: String): BackupFile = json.decodeFromString(serializer(), text)
    }
}

@Serializable
data class BackupSettings(
    val newPerDay: Int,
    val reviewCap: Int,
    val desiredRetention: Double,
    val handoverDays: Int,
    val autoPlayAudio: Boolean,
    val dayStartHour: Int = 4,
    /** Written by older versions only and ignored on import: the stored API key must not follow a file to another host. */
    val aiBaseUrl: String? = null,
    val aiModel: String? = null,
)

@Serializable
data class BackupDeck(
    val id: Long,
    val name: String,
    val builtin: Boolean,
    val builtinKey: String? = null,
    val createdAt: Long = 0,
)

@Serializable
data class BackupWord(
    val id: Long,
    val pl: String,
    val fr: String,
    val kind: WordKind,
    val gender: Gender? = null,
    val plPerfective: String? = null,
    val examplePl: String? = null,
    val exampleFr: String? = null,
    val note: String? = null,
    val source: WordSource,
    val builtinKey: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class BackupMembership(
    val wordId: Long,
    val deckId: Long,
)

@Serializable
data class BackupCard(
    val id: Long,
    val wordId: Long,
    val direction: Direction,
    val status: CardStatus,
    val state: FsrsState,
    val step: Int? = null,
    val stability: Double? = null,
    val difficulty: Double? = null,
    val due: Long,
    val lastReview: Long? = null,
    val reps: Int,
    val lapses: Int,
    val scheduledDays: Int,
    val activatedByHandover: Boolean = false,
)

@Serializable
data class BackupReviewLog(
    val id: Long,
    val cardId: Long,
    /** 1 = Encore .. 4 = Facile. */
    val rating: Int,
    val reviewedAt: Long,
    val elapsedDays: Int,
    val scheduledDays: Int,
    val stateBefore: FsrsState,
    val stabilityAfter: Double,
    val difficultyAfter: Double,
    val durationMs: Long,
)

@Serializable
data class BackupWordPair(
    val lowId: Long,
    val highId: Long,
)
