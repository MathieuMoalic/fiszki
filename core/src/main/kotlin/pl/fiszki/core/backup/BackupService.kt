package pl.fiszki.core.backup

import pl.fiszki.core.ports.CardRepository
import pl.fiszki.core.ports.Clock
import pl.fiszki.core.ports.DeckRepository
import pl.fiszki.core.ports.DuplicateDismissalRepository
import pl.fiszki.core.ports.ReviewLogRepository
import pl.fiszki.core.ports.SettingsRepository
import pl.fiszki.core.ports.TransactionRunner
import pl.fiszki.core.ports.WordRepository

enum class ImportMode {
    /** Wipe the collection and restore the file as is (ids kept). Settings are restored too. */
    REPLACE,
    /**
     * Add to the collection: decks matched by builtinKey then by name; words go through the
     * DuplicateChecker (an EXACT duplicate keeps the existing word and only joins the file's decks);
     * new words come with their cards and logs (ids remapped). Settings are left alone.
     */
    MERGE,
}

class BackupService(
    private val words: WordRepository,
    private val decks: DeckRepository,
    private val cards: CardRepository,
    private val logs: ReviewLogRepository,
    private val dismissals: DuplicateDismissalRepository,
    private val settings: SettingsRepository,
    private val transactions: TransactionRunner,
    private val clock: Clock,
) {
    suspend fun export(): BackupFile = TODO("core agent")

    /** Validates [file] (format name and version) before touching anything; one transaction. */
    suspend fun import(file: BackupFile, mode: ImportMode): ImportResult = TODO("core agent")
}

data class ImportResult(
    val decksAdded: Int,
    val wordsAdded: Int,
    /** MERGE: words skipped as exact duplicates of existing ones. */
    val wordsAlreadyPresent: Int,
    val cardsAdded: Int,
    val reviewLogsAdded: Int,
)

class BackupFormatException(message: String) : Exception(message)
