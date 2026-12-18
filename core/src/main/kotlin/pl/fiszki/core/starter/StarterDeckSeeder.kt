package pl.fiszki.core.starter

import pl.fiszki.core.duplicates.DuplicateChecker
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordSource
import pl.fiszki.core.ports.CardRepository
import pl.fiszki.core.ports.Clock
import pl.fiszki.core.ports.DeckRepository
import pl.fiszki.core.ports.SettingsRepository
import pl.fiszki.core.ports.TransactionRunner
import pl.fiszki.core.ports.WordRepository
import pl.fiszki.core.words.WordSanitizer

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
    suspend fun seedIfNeeded(deck: StarterDeck): SeedResult {
        if (settings.getSeededStarterVersion() >= deck.version) return SeedResult(seeded = false)
        val result = transactions.inTransaction { seed(deck) }
        settings.setSeededStarterVersion(deck.version)
        return result
    }

    private suspend fun seed(deck: StarterDeck): SeedResult {
        val now = clock.nowMillis()
        var decksCreated = 0
        val deckIds = HashMap<String, Long>()
        for (info in deck.decks) {
            val existing = decks.findByBuiltinKey(info.id)
            deckIds[info.id] = existing?.id ?: decks.insert(
                Deck(name = info.name.trim(), builtin = true, builtinKey = info.id, createdAt = now),
            ).also { decksCreated++ }
        }
        val all = words.getAllWords()
        val builtinKeys = all.mapNotNullTo(HashSet()) { it.builtinKey }
        val checker = DuplicateChecker(all)
        var inserted = 0
        var attached = 0
        for (starter in deck.words) {
            if (starter.key in builtinKeys) continue
            val targetDecks = starter.decks.mapNotNullTo(LinkedHashSet()) { deckIds[it] }
            val word = WordSanitizer.clean(
                Word(
                    pl = starter.pl,
                    fr = starter.fr,
                    kind = starter.kind,
                    gender = starter.gender,
                    plPerfective = starter.plPerfective,
                    examplePl = starter.examplePl,
                    exampleFr = starter.exampleFr,
                    note = starter.note,
                    source = WordSource.BUILTIN,
                    builtinKey = starter.key,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
            if (!WordSanitizer.isComplete(word)) continue
            val exact = checker.check(word.toCandidate()).exact.firstOrNull()
            if (exact != null) {
                if (targetDecks.isNotEmpty()) words.addToDecks(exact.existing.id, targetDecks)
                attached++
                continue
            }
            val id = words.insert(word)
            cards.insert(Card.newPair(id, now))
            words.setDecks(id, targetDecks)
            checker.add(word.copy(id = id))
            builtinKeys += starter.key
            inserted++
        }
        return SeedResult(seeded = true, wordsInserted = inserted, wordsAttachedToExisting = attached, decksCreated = decksCreated)
    }
}

data class SeedResult(
    val seeded: Boolean,
    val wordsInserted: Int = 0,
    val wordsAttachedToExisting: Int = 0,
    val decksCreated: Int = 0,
)
