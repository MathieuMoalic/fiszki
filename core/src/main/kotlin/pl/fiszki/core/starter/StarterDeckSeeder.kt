package pl.fiszki.core.starter

import pl.fiszki.core.ports.CardRepository
import pl.fiszki.core.ports.Clock
import pl.fiszki.core.ports.DeckRepository
import pl.fiszki.core.ports.SettingsRepository
import pl.fiszki.core.ports.TransactionRunner
import pl.fiszki.core.ports.WordRepository

/**
 * Seeds the starter deck on first launch and whenever [StarterDeck.version] is higher than the
 * version last seeded. Missing decks are created by builtinKey (never renamed back). A word is
 * inserted (source BUILTIN, with its card pair) only if no word has its builtinKey; existing words,
 * their progress and the user's edits are never touched. A starter word that is an EXACT duplicate
 * of a user word is not inserted: the user word just joins the starter word's decks. Idempotent.
 */
class StarterDeckSeeder(
    private val words: WordRepository,
    private val decks: DeckRepository,
    private val cards: CardRepository,
    private val settings: SettingsRepository,
    private val transactions: TransactionRunner,
    private val clock: Clock,
) {
    suspend fun seedIfNeeded(deck: StarterDeck): SeedResult = TODO("core agent")
}

data class SeedResult(
    val seeded: Boolean,
    val wordsInserted: Int = 0,
    val wordsAttachedToExisting: Int = 0,
    val decksCreated: Int = 0,
)
