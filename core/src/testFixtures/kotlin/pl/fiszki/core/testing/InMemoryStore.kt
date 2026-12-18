package pl.fiszki.core.testing

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
import pl.fiszki.core.ports.DeckRepository
import pl.fiszki.core.ports.DuplicateDismissalRepository
import pl.fiszki.core.ports.ReviewLogRepository
import pl.fiszki.core.ports.SettingsRepository
import pl.fiszki.core.ports.TransactionRunner
import pl.fiszki.core.ports.WordRepository

/**
 * In-memory implementation of every :core repository port, with the same semantics the Room
 * adapters promise (cascading deletes, one card per (word, direction), ids kept on insert when
 * non-zero). [transactions] rolls the whole store back when its block throws.
 */
class InMemoryStore(
    initialStudySettings: StudySettings = StudySettings(),
) {
    data class State(
        val words: Map<Long, Word> = emptyMap(),
        val decks: Map<Long, Deck> = emptyMap(),
        val memberships: Set<Pair<Long, Long>> = emptySet(),
        val cards: Map<Long, Card> = emptyMap(),
        val logs: Map<Long, ReviewLog> = emptyMap(),
        val dismissed: Set<WordPair> = emptySet(),
        val studySettings: StudySettings = StudySettings(),
        val aiBaseUrl: String = AiSettings.DEFAULT_BASE_URL,
        val aiModel: String = AiSettings.DEFAULT_MODEL,
        val apiKey: String? = null,
        val deckSelection: DeckSelection = DeckSelection.All,
        val seededStarterVersion: Int = 0,
        val seededStarterKeys: Set<String> = emptySet(),
        val nextId: Long = 1,
    )

    val state = MutableStateFlow(State(studySettings = initialStudySettings))

    /** Number of transactions that committed, for tests asserting atomic writes. */
    var committedTransactions: Int = 0
        private set

    private inline fun update(transform: (State) -> State) {
        state.value = transform(state.value)
    }

    private fun allocateId(requested: Long): Long {
        if (requested != 0L) {
            update { it.copy(nextId = maxOf(it.nextId, requested + 1)) }
            return requested
        }
        val id = state.value.nextId
        update { it.copy(nextId = id + 1) }
        return id
    }

    private fun State.deckIdsOf(wordId: Long): Set<Long> =
        memberships.filter { it.first == wordId }.mapTo(LinkedHashSet()) { it.second }

    private fun State.matches(wordId: Long, selection: DeckSelection): Boolean = when (selection) {
        DeckSelection.All -> true
        is DeckSelection.Some -> {
            val ids = deckIdsOf(wordId)
            ids.any { it in selection.deckIds } || (selection.includeUnassigned && ids.isEmpty())
        }
    }

    private fun State.activeCards(selection: DeckSelection): List<CardWithWord> =
        cards.values
            .filter { it.status == CardStatus.ACTIVE && matches(it.wordId, selection) }
            .mapNotNull { card -> words[card.wordId]?.let { CardWithWord(card, it) } }
            .sortedBy { it.card.id }

    private fun State.wordsWithDecks(selection: DeckSelection): List<WordWithDecks> =
        words.values
            .filter { matches(it.id, selection) }
            .sortedBy { it.pl.lowercase() }
            .map { WordWithDecks(it, deckIdsOf(it.id)) }

    val words: WordRepository = object : WordRepository {
        override fun observeWords(selection: DeckSelection): Flow<List<WordWithDecks>> =
            state.map { it.wordsWithDecks(selection) }.distinctUntilChanged()

        override fun observeWord(id: Long): Flow<WordWithDecks?> =
            state.map { s -> s.words[id]?.let { WordWithDecks(it, s.deckIdsOf(id)) } }.distinctUntilChanged()

        override fun observeCount(): Flow<Int> = state.map { it.words.size }.distinctUntilChanged()

        override suspend fun getWord(id: Long): Word? = state.value.words[id]

        override suspend fun getWordWithDecks(id: Long): WordWithDecks? =
            state.value.let { s -> s.words[id]?.let { WordWithDecks(it, s.deckIdsOf(id)) } }

        override suspend fun getWords(ids: Collection<Long>): List<Word> = ids.mapNotNull { state.value.words[it] }

        override suspend fun getAllWords(): List<Word> = state.value.words.values.sortedBy { it.id }

        override suspend fun getAllWordsWithDecks(): List<WordWithDecks> = state.value.wordsWithDecks(DeckSelection.All)

        override suspend fun findByBuiltinKey(key: String): Word? = state.value.words.values.firstOrNull { it.builtinKey == key }

        override suspend fun insert(word: Word): Long {
            require(word.id == 0L || word.id !in state.value.words) { "word ${word.id} exists" }
            val id = allocateId(word.id)
            update { it.copy(words = it.words + (id to word.copy(id = id))) }
            return id
        }

        override suspend fun update(word: Word) {
            require(word.id in state.value.words) { "no word ${word.id}" }
            update { it.copy(words = it.words + (word.id to word)) }
        }

        override suspend fun delete(id: Long) {
            update { s ->
                val cardIds = s.cards.values.filter { it.wordId == id }.map { it.id }.toSet()
                s.copy(
                    words = s.words - id,
                    cards = s.cards - cardIds,
                    logs = s.logs.filterValues { it.cardId !in cardIds },
                    memberships = s.memberships.filterTo(LinkedHashSet()) { it.first != id },
                )
            }
        }

        override suspend fun setDecks(wordId: Long, deckIds: Set<Long>) {
            update { s ->
                s.copy(memberships = s.memberships.filterTo(LinkedHashSet()) { it.first != wordId } + deckIds.filter { it in s.decks }.map { wordId to it })
            }
        }

        override suspend fun addToDecks(wordId: Long, deckIds: Set<Long>) {
            update { s -> s.copy(memberships = s.memberships + deckIds.filter { it in s.decks }.map { wordId to it }) }
        }

        override suspend fun removeFromDeck(wordId: Long, deckId: Long) {
            update { it.copy(memberships = it.memberships - (wordId to deckId)) }
        }

        override suspend fun getDeckIds(wordId: Long): Set<Long> = state.value.deckIdsOf(wordId)

        override suspend fun getAllMemberships(): List<Pair<Long, Long>> = state.value.memberships.toList()

        override suspend fun deleteAll() {
            update { it.copy(words = emptyMap(), cards = emptyMap(), logs = emptyMap(), memberships = emptySet()) }
        }
    }

    val decks: DeckRepository = object : DeckRepository {
        override fun observeDecks(): Flow<List<DeckWithCount>> = state.map { s ->
            s.decks.values.sortedBy { it.name.lowercase() }.map { d -> DeckWithCount(d, s.memberships.count { it.second == d.id }) }
        }.distinctUntilChanged()

        override fun observeUnassignedCount(): Flow<Int> = state.map { s ->
            s.words.keys.count { id -> s.memberships.none { it.first == id } }
        }.distinctUntilChanged()

        override suspend fun getDecks(): List<Deck> = state.value.decks.values.sortedBy { it.name.lowercase() }

        override suspend fun getDeck(id: Long): Deck? = state.value.decks[id]

        override suspend fun findByBuiltinKey(key: String): Deck? = state.value.decks.values.firstOrNull { it.builtinKey == key }

        override suspend fun findByName(name: String): Deck? =
            state.value.decks.values.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

        override suspend fun insert(deck: Deck): Long {
            require(deck.id == 0L || deck.id !in state.value.decks) { "deck ${deck.id} exists" }
            val id = allocateId(deck.id)
            update { it.copy(decks = it.decks + (id to deck.copy(id = id))) }
            return id
        }

        override suspend fun rename(id: Long, name: String) {
            update { s -> s.copy(decks = s.decks + (id to s.decks.getValue(id).copy(name = name))) }
        }

        override suspend fun delete(id: Long) {
            update { s -> s.copy(decks = s.decks - id, memberships = s.memberships.filterTo(LinkedHashSet()) { it.second != id }) }
        }

        override suspend fun deleteAll() {
            update { it.copy(decks = emptyMap(), memberships = emptySet()) }
        }
    }

    val cards: CardRepository = object : CardRepository {
        override suspend fun getCard(id: Long): Card? = state.value.cards[id]

        override suspend fun getCardWithWord(id: Long): CardWithWord? =
            state.value.let { s -> s.cards[id]?.let { c -> s.words[c.wordId]?.let { CardWithWord(c, it) } } }

        override suspend fun getCardsForWord(wordId: Long): List<Card> =
            state.value.cards.values.filter { it.wordId == wordId }.sortedBy { it.direction }

        override suspend fun getCard(wordId: Long, direction: Direction): Card? =
            state.value.cards.values.firstOrNull { it.wordId == wordId && it.direction == direction }

        override suspend fun getActiveCards(selection: DeckSelection): List<CardWithWord> = state.value.activeCards(selection)

        override fun observeActiveCards(selection: DeckSelection): Flow<List<CardWithWord>> =
            state.map { it.activeCards(selection) }.distinctUntilChanged()

        override fun observeAllCards(): Flow<List<Card>> = state.map { it.cards.values.sortedBy { c -> c.id } }.distinctUntilChanged()

        override fun observeStateCounts(): Flow<CardStateCounts> = state.map { s ->
            val all = s.cards.values
            val active = all.filter { it.status == CardStatus.ACTIVE }
            CardStateCounts(
                new = active.count { it.state == FsrsState.NEW },
                learning = active.count { it.state == FsrsState.LEARNING },
                review = active.count { it.state == FsrsState.REVIEW },
                relearning = active.count { it.state == FsrsState.RELEARNING },
                locked = all.count { it.status == CardStatus.LOCKED },
                retired = all.count { it.status == CardStatus.RETIRED },
            )
        }.distinctUntilChanged()

        override suspend fun getAllCards(): List<Card> = state.value.cards.values.sortedBy { it.id }

        override suspend fun insert(cards: List<Card>): List<Long> = cards.map { card ->
            val s = state.value
            require(card.wordId in s.words) { "card for missing word ${card.wordId}" }
            require(card.id == 0L || card.id !in s.cards) { "card ${card.id} exists" }
            requireUnique(card)
            val id = allocateId(card.id)
            update { it.copy(cards = it.cards + (id to card.copy(id = id))) }
            id
        }

        override suspend fun update(card: Card) {
            require(card.id in state.value.cards) { "no card ${card.id}" }
            require(card.wordId in state.value.words) { "card for missing word ${card.wordId}" }
            requireUnique(card)
            update { it.copy(cards = it.cards + (card.id to card)) }
        }

        override suspend fun update(cards: List<Card>) = cards.forEach { update(it) }

        override suspend fun delete(id: Long) {
            update { s -> s.copy(cards = s.cards - id, logs = s.logs.filterValues { it.cardId != id }) }
        }

        override suspend fun deleteAll() {
            update { it.copy(cards = emptyMap(), logs = emptyMap()) }
        }

        private fun requireUnique(card: Card) {
            val clash = state.value.cards.values.firstOrNull {
                it.id != card.id && it.wordId == card.wordId && it.direction == card.direction
            }
            require(clash == null) { "word ${card.wordId} already has a ${card.direction} card (${clash?.id})" }
        }
    }

    val logs: ReviewLogRepository = object : ReviewLogRepository {
        override suspend fun insert(log: ReviewLog): Long {
            require(log.cardId in state.value.cards) { "log for missing card ${log.cardId}" }
            require(log.id == 0L || log.id !in state.value.logs) { "log ${log.id} exists" }
            val id = allocateId(log.id)
            update { it.copy(logs = it.logs + (id to log.copy(id = id))) }
            return id
        }

        override suspend fun insert(logs: List<ReviewLog>) {
            logs.forEach { insert(it) }
        }

        override suspend fun delete(id: Long) {
            update { it.copy(logs = it.logs - id) }
        }

        override suspend fun getForCard(cardId: Long): List<ReviewLog> =
            state.value.logs.values.filter { it.cardId == cardId }.sortedWith(compareBy({ it.reviewedAt }, { it.id }))

        override suspend fun getSince(fromMillis: Long): List<ReviewLog> = state.value.since(fromMillis)

        override fun observeSince(fromMillis: Long): Flow<List<ReviewLog>> = state.map { it.since(fromMillis) }.distinctUntilChanged()

        override suspend fun getAll(): List<ReviewLog> = state.value.since(Long.MIN_VALUE)

        override suspend fun countNewIntroducedSince(fromMillis: Long): Int {
            val s = state.value
            return s.since(fromMillis).count { it.stateBefore == FsrsState.NEW && s.cards[it.cardId]?.activatedByHandover != true }
        }

        override suspend fun countReviewsSince(fromMillis: Long): Int =
            state.value.since(fromMillis).count { it.stateBefore == FsrsState.REVIEW }

        override suspend fun moveLogs(fromCardId: Long, toCardId: Long) {
            update { s -> s.copy(logs = s.logs.mapValues { (_, l) -> if (l.cardId == fromCardId) l.copy(cardId = toCardId) else l }) }
        }

        override suspend fun deleteAll() {
            update { it.copy(logs = emptyMap()) }
        }
    }

    private fun State.since(fromMillis: Long): List<ReviewLog> =
        logs.values.filter { it.reviewedAt >= fromMillis }.sortedWith(compareBy({ it.reviewedAt }, { it.id }))

    val settings: SettingsRepository = object : SettingsRepository {
        override val studySettings: Flow<StudySettings> = state.map { it.studySettings }.distinctUntilChanged()

        override suspend fun getStudySettings(): StudySettings = state.value.studySettings

        override suspend fun updateStudySettings(transform: (StudySettings) -> StudySettings) {
            update { it.copy(studySettings = transform(it.studySettings)) }
        }

        override val aiSettings: Flow<AiSettings> = state.map { it.aiSettings() }.distinctUntilChanged()

        override suspend fun getAiSettings(): AiSettings = state.value.aiSettings()

        override suspend fun updateAiSettings(baseUrl: String, model: String) {
            update { it.copy(aiBaseUrl = baseUrl, aiModel = model) }
        }

        override suspend fun getApiKey(): String? = state.value.apiKey

        override suspend fun setApiKey(key: String?) {
            update { it.copy(apiKey = key?.takeIf { k -> k.isNotBlank() }) }
        }

        override val deckSelection: Flow<DeckSelection> = state.map { it.deckSelection }.distinctUntilChanged()

        override suspend fun setDeckSelection(selection: DeckSelection) {
            update { it.copy(deckSelection = selection) }
        }

        override suspend fun getSeededStarterVersion(): Int = state.value.seededStarterVersion

        override suspend fun setSeededStarterVersion(version: Int) {
            update { it.copy(seededStarterVersion = version) }
        }

        override suspend fun getSeededStarterKeys(): Set<String> = state.value.seededStarterKeys

        override suspend fun setSeededStarterKeys(keys: Set<String>) {
            update { it.copy(seededStarterKeys = keys) }
        }
    }

    private fun State.aiSettings() = AiSettings(baseUrl = aiBaseUrl, model = aiModel, hasApiKey = apiKey != null)

    val dismissals: DuplicateDismissalRepository = object : DuplicateDismissalRepository {
        override fun observeDismissed(): Flow<Set<WordPair>> = state.map { it.dismissed }.distinctUntilChanged()

        override suspend fun getDismissed(): Set<WordPair> = state.value.dismissed

        override suspend fun dismiss(pair: WordPair) {
            update { it.copy(dismissed = it.dismissed + pair) }
        }

        override suspend fun forgetWord(wordId: Long) {
            update { s -> s.copy(dismissed = s.dismissed.filterTo(LinkedHashSet()) { !it.contains(wordId) }) }
        }

        override suspend fun deleteAll() {
            update { it.copy(dismissed = emptySet()) }
        }
    }

    private var transactionDepth = 0

    val transactions: TransactionRunner = object : TransactionRunner {
        override suspend fun <T> inTransaction(block: suspend () -> T): T {
            val snapshot = state.value
            transactionDepth++
            try {
                val result = block()
                if (transactionDepth == 1) committedTransactions++
                return result
            } catch (t: Throwable) {
                state.value = snapshot
                throw t
            } finally {
                transactionDepth--
            }
        }
    }
}
