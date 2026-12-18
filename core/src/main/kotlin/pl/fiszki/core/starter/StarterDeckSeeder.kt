package pl.fiszki.core.starter

import pl.fiszki.core.duplicates.DuplicateChecker
import pl.fiszki.core.duplicates.DuplicateKind
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordSource
import pl.fiszki.core.ports.CardRepository
import pl.fiszki.core.ports.Clock
import pl.fiszki.core.ports.DeckRepository
import pl.fiszki.core.ports.DuplicateDismissalRepository
import pl.fiszki.core.ports.SettingsRepository
import pl.fiszki.core.ports.TransactionRunner
import pl.fiszki.core.ports.WordRepository
import pl.fiszki.core.words.WordSanitizer

/**
 * Seeds the starter deck on first launch and whenever [StarterDeck.version] is higher than the
 * version last seeded.
 *
 * - Only words and decks no earlier seeding offered are added ([SettingsRepository.getSeededStarterKeys]),
 *   so a starter word or deck the user deleted, or a word merged away on Doublons, never comes back.
 * - A word is inserted (source BUILTIN, with its card pair) only if no word has its builtinKey. A
 *   starter word that is an EXACT duplicate of a user word is not inserted: the user word just joins
 *   the starter word's decks.
 * - Existing words, their progress and the user's edits are never touched. A starter word the user
 *   never edited (still BUILTIN, updatedAt == createdAt) gets the asset's corrected text. A stored
 *   starter word joins the decks that are new in this seeding when the asset lists it there.
 * - Near duplicates between two starter words (e.g. lek / lęk) are deliberate minimal pairs: they
 *   are stored as dismissed so Doublons does not offer to merge them.
 *
 * Idempotent.
 */
class StarterDeckSeeder(
    private val words: WordRepository,
    private val decks: DeckRepository,
    private val cards: CardRepository,
    private val settings: SettingsRepository,
    private val dismissals: DuplicateDismissalRepository,
    private val transactions: TransactionRunner,
    private val clock: Clock,
) {
    suspend fun seedIfNeeded(deck: StarterDeck): SeedResult {
        if (settings.getSeededStarterVersion() >= deck.version) return SeedResult(seeded = false)
        val seen = settings.getSeededStarterKeys()
        val result = transactions.inTransaction { seed(deck, seen) }
        settings.setSeededStarterKeys(seen + deck.decks.map { deckKey(it.id) } + deck.words.map { wordKey(it.key) })
        settings.setSeededStarterVersion(deck.version)
        return result
    }

    private suspend fun seed(deck: StarterDeck, seen: Set<String>): SeedResult {
        val now = clock.nowMillis()
        var decksCreated = 0
        val deckIds = HashMap<String, Long>()
        for (info in deck.decks) {
            val existing = decks.findByBuiltinKey(info.id)
            when {
                existing != null -> deckIds[info.id] = existing.id
                deckKey(info.id) !in seen -> deckIds[info.id] = decks.insert(
                    Deck(name = info.name.trim(), builtin = true, builtinKey = info.id, createdAt = now),
                ).also { decksCreated++ }
            }
        }
        val all = words.getAllWords()
        val byBuiltinKey = all.filter { it.builtinKey != null }.associateByTo(HashMap()) { it.builtinKey!! }
        val checker = DuplicateChecker(all)
        var inserted = 0
        var attached = 0
        var refreshed = 0
        for (starter in deck.words) {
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
            val stored = byBuiltinKey[starter.key]
            if (stored != null) {
                if (refresh(stored, word, checker)) refreshed++
                // Only decks this seeding offers for the first time: a membership the user removed from
                // an older deck stays removed.
                val newDecks = starter.decks.filter { deckKey(it) !in seen }.mapNotNullTo(LinkedHashSet()) { deckIds[it] }
                if (newDecks.isNotEmpty()) words.addToDecks(stored.id, newDecks)
                continue
            }
            if (wordKey(starter.key) in seen) continue
            val targetDecks = starter.decks.mapNotNullTo(LinkedHashSet()) { deckIds[it] }
            val exact = checker.check(word.toCandidate()).exact.firstOrNull()
            if (exact != null) {
                if (targetDecks.isNotEmpty()) words.addToDecks(exact.existing.id, targetDecks)
                attached++
                continue
            }
            val id = words.insert(word)
            cards.insert(Card.newPair(id, now))
            words.setDecks(id, targetDecks)
            val withId = word.copy(id = id)
            checker.add(withId)
            byBuiltinKey[starter.key] = withId
            inserted++
        }
        val dismissed = dismissStarterPairs(checker, deck.words.mapTo(HashSet()) { it.key })
        return SeedResult(
            seeded = true,
            wordsInserted = inserted,
            wordsAttachedToExisting = attached,
            decksCreated = decksCreated,
            wordsRefreshed = refreshed,
            starterPairsDismissed = dismissed,
        )
    }

    /** Rewrites an untouched starter word with the asset's text, unless that would make it an exact duplicate. */
    private suspend fun refresh(stored: Word, fromAsset: Word, checker: DuplicateChecker): Boolean {
        if (stored.source != WordSource.BUILTIN || stored.updatedAt != stored.createdAt) return false
        val next = fromAsset.copy(id = stored.id, createdAt = stored.createdAt, updatedAt = stored.updatedAt)
        if (next == stored) return false
        if (checker.check(next.toCandidate(), excludeWordId = stored.id).isExact) return false
        words.update(next)
        checker.add(next)
        return true
    }

    private suspend fun dismissStarterPairs(checker: DuplicateChecker, starterKeys: Set<String>): Int {
        fun Word.isStarter() = source == WordSource.BUILTIN && builtinKey in starterKeys
        val pairs = checker.findPairs(dismissals.getDismissed())
            .filter { it.kind == DuplicateKind.NEAR && it.first.isStarter() && it.second.isStarter() }
        pairs.forEach { dismissals.dismiss(it.key) }
        return pairs.size
    }

    companion object {
        fun wordKey(builtinKey: String): String = "w:$builtinKey"

        fun deckKey(builtinKey: String): String = "d:$builtinKey"
    }
}

data class SeedResult(
    val seeded: Boolean,
    val wordsInserted: Int = 0,
    val wordsAttachedToExisting: Int = 0,
    val decksCreated: Int = 0,
    /** Untouched starter words whose text the new asset version corrected. */
    val wordsRefreshed: Int = 0,
    /** Near-duplicate pairs between two starter words, stored as dismissed. */
    val starterPairsDismissed: Int = 0,
)
