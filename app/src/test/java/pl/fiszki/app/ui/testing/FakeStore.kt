package pl.fiszki.app.ui.testing

import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import pl.fiszki.core.duplicates.WordPair
import pl.fiszki.core.model.AiSettings
import pl.fiszki.core.model.Card
import pl.fiszki.core.model.CardStateCounts
import pl.fiszki.core.model.CardStatus
import pl.fiszki.core.model.CardWithWord
import pl.fiszki.core.model.Deck
import pl.fiszki.core.model.DeckSelection
import pl.fiszki.core.model.DeckWithCount
import pl.fiszki.core.model.Direction
import pl.fiszki.core.model.FsrsState
import pl.fiszki.core.model.ReviewLog
import pl.fiszki.core.model.StudySettings
import pl.fiszki.core.model.Word
import pl.fiszki.core.model.WordWithDecks
import pl.fiszki.core.ports.CardRepository
import pl.fiszki.core.ports.Clock
import pl.fiszki.core.ports.DeckRepository
import pl.fiszki.core.ports.DuplicateDismissalRepository
import pl.fiszki.core.ports.ReviewLogRepository
import pl.fiszki.core.ports.SettingsRepository
import pl.fiszki.core.ports.TransactionRunner
import pl.fiszki.core.ports.WordRepository

class TestClock(
    var now: Long = Instant.parse("2026-12-18T10:00:00Z").toEpochMilli(),
    private val zoneId: ZoneId = ZoneId.of("Europe/Warsaw"),
) : Clock {
    override fun nowMillis(): Long = now
    override fun zone(): ZoneId = zoneId
}

/** One in-memory collection behind every repository port, so the fakes stay consistent with each other. */
class FakeStore(val clock: TestClock = TestClock()) {
    val words = MutableStateFlow<Map<Long, Word>>(emptyMap())
    val decks = MutableStateFlow<Map<Long, Deck>>(emptyMap())
    val memberships = MutableStateFlow<Set<Pair<Long, Long>>>(emptySet())
    val cards = MutableStateFlow<Map<Long, Card>>(emptyMap())
    val logs = MutableStateFlow<Map<Long, ReviewLog>>(emptyMap())
    val dismissed = MutableStateFlow<Set<WordPair>>(emptySet())
    private var nextId = 1000L

    fun newId(): Long = nextId++

    val wordRepository = FakeWordRepository(this)
    val deckRepository = FakeDeckRepository(this)
    val cardRepository = FakeCardRepository(this)
    val reviewLogRepository = FakeReviewLogRepository(this)
    val dismissalRepository = FakeDismissalRepository(this)
    val settingsRepository = FakeSettingsRepository()
    val transactionRunner = object : TransactionRunner {
        override suspend fun <T> inTransaction(block: suspend () -> T): T = block()
    }

    fun deckIdsOf(wordId: Long): Set<Long> = memberships.value.filter { it.first == wordId }.map { it.second }.toSet()

    fun inSelection(wordId: Long, selection: DeckSelection): Boolean = when (selection) {
        DeckSelection.All -> true
        is DeckSelection.Some -> {
            val ids = deckIdsOf(wordId)
            ids.any { it in selection.deckIds } || (selection.includeUnassigned && ids.isEmpty())
        }
    }

    /** Test helper: a word with its two cards (PL_FR active, FR_PL locked) and decks. */
    fun addWord(word: Word, deckIds: Set<Long> = emptySet(), plFrStability: Double? = null): Word {
        val id = if (word.id != 0L) word.id else newId()
        val stored = word.copy(id = id)
        words.update { it + (id to stored) }
        memberships.update { m -> m + deckIds.map { id to it } }
        Card.newPair(id, clock.now).forEach { card ->
            val cid = newId()
            val c = if (card.direction == Direction.PL_FR && plFrStability != null) {
                card.copy(state = FsrsState.REVIEW, stability = plFrStability, difficulty = 5.0)
            } else {
                card
            }
            cards.update { it + (cid to c.copy(id = cid)) }
        }
        return stored
    }

    fun addDeck(name: String, id: Long = newId()): Deck {
        val deck = Deck(id = id, name = name, createdAt = clock.now)
        decks.update { it + (id to deck) }
        return deck
    }
}

class FakeWordRepository(private val s: FakeStore) : WordRepository {
    private fun withDecks(w: Word) = WordWithDecks(w, s.deckIdsOf(w.id))

    override fun observeWords(selection: DeckSelection): Flow<List<WordWithDecks>> =
        combine(s.words, s.memberships) { words, _ ->
            words.values.filter { s.inSelection(it.id, selection) }
                .sortedBy { it.pl.lowercase() }
                .map(::withDecks)
        }

    override fun observeWord(id: Long): Flow<WordWithDecks?> =
        combine(s.words, s.memberships) { words, _ -> words[id]?.let(::withDecks) }

    override fun observeCount(): Flow<Int> = s.words.map { it.size }
    override suspend fun getWord(id: Long): Word? = s.words.value[id]
    override suspend fun getWordWithDecks(id: Long): WordWithDecks? = s.words.value[id]?.let(::withDecks)
    override suspend fun getWords(ids: Collection<Long>): List<Word> = ids.mapNotNull { s.words.value[it] }
    override suspend fun getAllWords(): List<Word> = s.words.value.values.toList()
    override suspend fun getAllWordsWithDecks(): List<WordWithDecks> = s.words.value.values.map(::withDecks)
    override suspend fun findByBuiltinKey(key: String): Word? = s.words.value.values.firstOrNull { it.builtinKey == key }

    override suspend fun insert(word: Word): Long {
        val id = if (word.id != 0L) word.id else s.newId()
        s.words.update { it + (id to word.copy(id = id)) }
        return id
    }

    override suspend fun update(word: Word) {
        s.words.update { it + (word.id to word) }
    }

    override suspend fun delete(id: Long) {
        val cardIds = s.cards.value.values.filter { it.wordId == id }.map { it.id }.toSet()
        s.words.update { it - id }
        s.cards.update { it - cardIds }
        s.logs.update { logs -> logs.filterValues { it.cardId !in cardIds } }
        s.memberships.update { m -> m.filterNot { it.first == id }.toSet() }
    }

    override suspend fun setDecks(wordId: Long, deckIds: Set<Long>) {
        s.memberships.update { m -> m.filterNot { it.first == wordId }.toSet() + deckIds.map { wordId to it } }
    }

    override suspend fun addToDecks(wordId: Long, deckIds: Set<Long>) {
        s.memberships.update { m -> m + deckIds.map { wordId to it } }
    }

    override suspend fun removeFromDeck(wordId: Long, deckId: Long) {
        s.memberships.update { it - (wordId to deckId) }
    }

    override suspend fun getDeckIds(wordId: Long): Set<Long> = s.deckIdsOf(wordId)
    override suspend fun getAllMemberships(): List<Pair<Long, Long>> = s.memberships.value.toList()

    override suspend fun deleteAll() {
        s.words.value = emptyMap()
        s.memberships.value = emptySet()
        s.cards.value = emptyMap()
        s.logs.value = emptyMap()
    }
}

class FakeDeckRepository(private val s: FakeStore) : DeckRepository {
    override fun observeDecks(): Flow<List<DeckWithCount>> = combine(s.decks, s.memberships, s.words) { decks, m, words ->
        decks.values.sortedBy { it.name.lowercase() }.map { d ->
            DeckWithCount(d, m.count { it.second == d.id && it.first in words })
        }
    }

    override fun observeUnassignedCount(): Flow<Int> = combine(s.words, s.memberships) { words, m ->
        words.keys.count { id -> m.none { it.first == id } }
    }

    override suspend fun getDecks(): List<Deck> = s.decks.value.values.sortedBy { it.name.lowercase() }
    override suspend fun getDeck(id: Long): Deck? = s.decks.value[id]
    override suspend fun findByBuiltinKey(key: String): Deck? = s.decks.value.values.firstOrNull { it.builtinKey == key }
    override suspend fun findByName(name: String): Deck? =
        s.decks.value.values.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

    override suspend fun insert(deck: Deck): Long {
        val id = if (deck.id != 0L) deck.id else s.newId()
        s.decks.update { it + (id to deck.copy(id = id)) }
        return id
    }

    override suspend fun rename(id: Long, name: String) {
        s.decks.update { decks -> decks[id]?.let { decks + (id to it.copy(name = name)) } ?: decks }
    }

    override suspend fun delete(id: Long) {
        s.decks.update { it - id }
        s.memberships.update { m -> m.filterNot { it.second == id }.toSet() }
    }

    override suspend fun deleteAll() {
        s.decks.value = emptyMap()
        s.memberships.value = emptySet()
    }
}

class FakeCardRepository(private val s: FakeStore) : CardRepository {
    override suspend fun getCard(id: Long): Card? = s.cards.value[id]
    override suspend fun getCardWithWord(id: Long): CardWithWord? =
        s.cards.value[id]?.let { c -> s.words.value[c.wordId]?.let { CardWithWord(c, it) } }

    override suspend fun getCardsForWord(wordId: Long): List<Card> = s.cards.value.values.filter { it.wordId == wordId }
    override suspend fun getCard(wordId: Long, direction: Direction): Card? =
        s.cards.value.values.firstOrNull { it.wordId == wordId && it.direction == direction }

    override suspend fun getActiveCards(selection: DeckSelection): List<CardWithWord> = observeActiveCards(selection).first()

    override fun observeActiveCards(selection: DeckSelection): Flow<List<CardWithWord>> =
        combine(s.cards, s.words, s.memberships) { cards, words, _ ->
            cards.values.filter { it.status == CardStatus.ACTIVE && s.inSelection(it.wordId, selection) }
                .mapNotNull { c -> words[c.wordId]?.let { CardWithWord(c, it) } }
        }

    override fun observeAllCards(): Flow<List<Card>> = s.cards.map { it.values.toList() }

    override fun observeStateCounts(): Flow<CardStateCounts> = s.cards.map { cards ->
        val c = cards.values
        CardStateCounts(
            new = c.count { it.status == CardStatus.ACTIVE && it.state == FsrsState.NEW },
            learning = c.count { it.status == CardStatus.ACTIVE && it.state == FsrsState.LEARNING },
            review = c.count { it.status == CardStatus.ACTIVE && it.state == FsrsState.REVIEW },
            relearning = c.count { it.status == CardStatus.ACTIVE && it.state == FsrsState.RELEARNING },
            locked = c.count { it.status == CardStatus.LOCKED },
            retired = c.count { it.status == CardStatus.RETIRED },
        )
    }

    override suspend fun getAllCards(): List<Card> = s.cards.value.values.toList()

    override suspend fun insert(cards: List<Card>): List<Long> = cards.map { card ->
        val id = if (card.id != 0L) card.id else s.newId()
        s.cards.update { it + (id to card.copy(id = id)) }
        id
    }

    override suspend fun update(card: Card) {
        s.cards.update { it + (card.id to card) }
    }

    override suspend fun update(cards: List<Card>) = cards.forEach { update(it) }

    override suspend fun delete(id: Long) {
        s.cards.update { it - id }
    }

    override suspend fun deleteAll() {
        s.cards.value = emptyMap()
    }
}

class FakeReviewLogRepository(private val s: FakeStore) : ReviewLogRepository {
    override suspend fun insert(log: ReviewLog): Long {
        val id = if (log.id != 0L) log.id else s.newId()
        s.logs.update { it + (id to log.copy(id = id)) }
        return id
    }

    override suspend fun insert(logs: List<ReviewLog>) = logs.forEach { insert(it) }
    override suspend fun delete(id: Long) {
        s.logs.update { it - id }
    }

    override suspend fun getForCard(cardId: Long): List<ReviewLog> = s.logs.value.values.filter { it.cardId == cardId }
    override suspend fun getSince(fromMillis: Long): List<ReviewLog> =
        s.logs.value.values.filter { it.reviewedAt >= fromMillis }.sortedBy { it.reviewedAt }

    override fun observeSince(fromMillis: Long): Flow<List<ReviewLog>> =
        s.logs.map { logs -> logs.values.filter { it.reviewedAt >= fromMillis }.sortedBy { it.reviewedAt } }

    override suspend fun getAll(): List<ReviewLog> = s.logs.value.values.toList()
    override suspend fun countNewIntroducedSince(fromMillis: Long): Int = s.logs.value.values.count { log ->
        log.reviewedAt >= fromMillis && log.stateBefore == FsrsState.NEW &&
            s.cards.value[log.cardId]?.activatedByHandover != true
    }

    override suspend fun countReviewsSince(fromMillis: Long): Int =
        s.logs.value.values.count { it.reviewedAt >= fromMillis && it.stateBefore == FsrsState.REVIEW }

    override suspend fun moveLogs(fromCardId: Long, toCardId: Long) {
        s.logs.update { logs -> logs.mapValues { (_, l) -> if (l.cardId == fromCardId) l.copy(cardId = toCardId) else l } }
    }

    override suspend fun deleteAll() {
        s.logs.value = emptyMap()
    }
}

class FakeDismissalRepository(private val s: FakeStore) : DuplicateDismissalRepository {
    override fun observeDismissed(): Flow<Set<WordPair>> = s.dismissed
    override suspend fun getDismissed(): Set<WordPair> = s.dismissed.value
    override suspend fun dismiss(pair: WordPair) {
        s.dismissed.update { it + pair }
    }

    override suspend fun forgetWord(wordId: Long) {
        s.dismissed.update { set -> set.filterNot { it.contains(wordId) }.toSet() }
    }

    override suspend fun deleteAll() {
        s.dismissed.value = emptySet()
    }
}

class FakeSettingsRepository : SettingsRepository {
    private val study = MutableStateFlow(StudySettings())
    private val ai = MutableStateFlow(AiSettings())
    private var apiKey: String? = null
    private val selection = MutableStateFlow<DeckSelection>(DeckSelection.All)
    private var seeded = 0

    val storedApiKey: String? get() = apiKey

    override val studySettings: StateFlow<StudySettings> = study.asStateFlow()
    override suspend fun getStudySettings(): StudySettings = study.value
    override suspend fun updateStudySettings(transform: (StudySettings) -> StudySettings) {
        study.update(transform)
    }

    override val aiSettings: StateFlow<AiSettings> = ai.asStateFlow()
    override suspend fun getAiSettings(): AiSettings = ai.value
    override suspend fun updateAiSettings(baseUrl: String, model: String) {
        ai.update { it.copy(baseUrl = baseUrl, model = model) }
    }

    override suspend fun getApiKey(): String? = apiKey
    override suspend fun setApiKey(key: String?) {
        apiKey = key?.takeIf { it.isNotBlank() }
        ai.update { it.copy(hasApiKey = apiKey != null) }
    }

    override val deckSelection: Flow<DeckSelection> = selection
    override suspend fun setDeckSelection(selection: DeckSelection) {
        this.selection.value = selection
    }

    override suspend fun getSeededStarterVersion(): Int = seeded
    override suspend fun setSeededStarterVersion(version: Int) {
        seeded = version
    }

    var seededKeys: Set<String> = emptySet()
    override suspend fun getSeededStarterKeys(): Set<String> = seededKeys
    override suspend fun setSeededStarterKeys(keys: Set<String>) {
        seededKeys = keys
    }
}
